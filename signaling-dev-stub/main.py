"""Minimal FastAPI WebSocket signaling stub for local VoxMesh development.

Relays ONLY SDP/ICE handshake messages (no transcripts or audio).
Member 5 will harden this into backend/ with HMAC room tokens and TURN creds.
"""

from __future__ import annotations

import json
import secrets
from typing import Dict, List

from fastapi import FastAPI, WebSocket, WebSocketDisconnect

app = FastAPI(title="VoxMesh Signaling Dev Stub", version="0.1.0")

# Unambiguous base32 alphabet (no 0/O, 1/I/L)
ROOM_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
MAX_PEERS_PER_ROOM = 2
ALLOWED_RELAY_TYPES = frozenset(
    {
        "offer",
        "answer",
        "ice-candidate",
        "ping",
        "pong",
    }
)

rooms: Dict[str, List[WebSocket]] = {}


@app.get("/health")
async def health() -> dict[str, str]:
    """Liveness check."""
    return {"status": "ok"}


@app.post("/api/room")
async def create_room() -> dict[str, str]:
    """Generate a random 8-character room code for dev testing."""
    code = "".join(secrets.choice(ROOM_ALPHABET) for _ in range(8))
    return {"roomId": code, "token": "dev-stub-token"}


@app.get("/api/ice")
async def get_ice_servers() -> dict[str, list[dict[str, str]]]:
    """Return public STUN servers for local dev."""
    return {
        "iceServers": [
            {"urls": "stun:stun.l.google.com:19302"},
            {"urls": "stun:stun1.l.google.com:19302"},
        ]
    }


@app.websocket("/ws/{room_id}")
async def websocket_endpoint(websocket: WebSocket, room_id: str) -> None:
    """Relay allowlisted SDP/ICE messages between at most 2 peers in a room."""
    peers = rooms.setdefault(room_id, [])
    if len(peers) >= MAX_PEERS_PER_ROOM:
        await websocket.close(code=4003, reason="Room full")
        return

    await websocket.accept()
    has_existing = len(peers) > 0
    peers.append(websocket)

    try:
        if has_existing:
            await websocket.send_json({"type": "existing-peer"})
            await _broadcast(room_id, websocket, {"type": "peer-joined"})

        while True:
            raw = await websocket.receive_text()
            try:
                msg = json.loads(raw)
            except json.JSONDecodeError:
                continue

            msg_type = msg.get("type")
            if msg_type not in ALLOWED_RELAY_TYPES:
                # Privacy guard: never relay transcripts, translations, or unknown types
                continue

            if msg_type == "ping":
                await websocket.send_json({"type": "pong"})
                continue

            await _broadcast(room_id, websocket, msg)
    except WebSocketDisconnect:
        pass
    finally:
        if websocket in peers:
            peers.remove(websocket)
        await _broadcast(room_id, websocket, {"type": "peer-left"})
        if not peers:
            rooms.pop(room_id, None)


async def _broadcast(room_id: str, sender: WebSocket, payload: dict) -> None:
    """Send payload to the other peer in the room."""
    for peer in list(rooms.get(room_id, [])):
        if peer is not sender:
            try:
                await peer.send_json(payload)
            except Exception:
                pass
