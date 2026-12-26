"""Minimal FastAPI WebSocket signaling stub for local VoxMesh development.

Relays ONLY SDP/ICE handshake messages (no transcripts or audio).
Member 5 will harden this into backend/ with HMAC room tokens and TURN creds.
"""

from __future__ import annotations

import csv
import io
import json
import secrets
from pathlib import Path
from typing import Dict, List, Optional

from fastapi import FastAPI, HTTPException, Query, WebSocket, WebSocketDisconnect
from fastapi.responses import HTMLResponse, JSONResponse, StreamingResponse

from metrics_db import MetricsRepository, TransmissionMetricIn

app = FastAPI(title="VoxMesh Signaling Dev Stub", version="0.1.0")
metrics_repo: Optional[MetricsRepository] = None

try:
    metrics_repo = MetricsRepository.from_env()
except Exception:
    metrics_repo = None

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


@app.post("/api/metrics")
async def record_metrics(payload: TransmissionMetricIn) -> dict[str, str]:
    """Persist per-transmission benchmark metrics into MongoDB grouped by call."""
    if metrics_repo is None:
        raise HTTPException(status_code=503, detail="MongoDB not configured")
    call_id = metrics_repo.record_transmission(payload)
    return {"status": "ok", "call_session_id": call_id}


@app.get("/api/metrics")
async def list_metrics(model_version: Optional[str] = Query(default=None)) -> dict:
    """Return aggregated summaries and call-grouped transmissions."""
    if metrics_repo is None:
        return {"summaries": [], "calls": [], "warning": "MongoDB not connected"}
    return metrics_repo.get_summary_and_calls(model_version=model_version)


@app.get("/api/metrics/export")
async def export_metrics(format: str = Query(default="json")):
    """Export all stored transmissions as JSON or CSV for paper evaluation."""
    if metrics_repo is None:
        raise HTTPException(status_code=503, detail="MongoDB not configured")
    data = metrics_repo.get_summary_and_calls(limit=500)
    if format.lower() == "csv":
        buf = io.StringIO()
        writer = csv.writer(buf)
        writer.writerow([
            "call_session_id", "room_id", "model_version", "utt_id",
            "sender_user", "receiver_user", "direction", "src_text", "tgt_text",
            "asr_ms", "nmt_ms", "net_ms", "tts_prep_ms", "tts_ms",
            "compute_ms", "ttfa_ms", "rss_mb", "thermal_status", "device_model", "ts",
        ])
        for call in data["calls"]:
            for tx in call.get("transmissions", []):
                writer.writerow([
                    call.get("_id", ""), call.get("room_id", ""), call.get("model_version", ""),
                    tx.get("utt_id", ""), tx.get("sender_user", ""), tx.get("receiver_user", ""),
                    tx.get("direction", ""), tx.get("src_text", ""), tx.get("tgt_text", ""),
                    tx.get("asr_ms", 0), tx.get("nmt_ms", 0), tx.get("net_ms", 0),
                    tx.get("tts_prep_ms", 0), tx.get("tts_ms", 0), tx.get("compute_ms", 0),
                    tx.get("ttfa_ms", 0), tx.get("rss_mb", 0), tx.get("thermal_status", 0),
                    tx.get("device_model", ""), tx.get("ts", ""),
                ])
        buf.seek(0)
        return StreamingResponse(
            iter([buf.getvalue()]),
            media_type="text/csv",
            headers={"Content-Disposition": "attachment; filename=voxmesh_benchmarks.csv"},
        )
    return JSONResponse(content=data)


@app.get("/dashboard", response_class=HTMLResponse)
async def dashboard() -> HTMLResponse:
    """Serve the HTML benchmark dashboard."""
    html_path = Path(__file__).parent / "dashboard.html"
    return HTMLResponse(content=html_path.read_text(encoding="utf-8"))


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
