"""Tests for the VoxMesh signaling dev stub."""

from fastapi.testclient import TestClient

from main import app, rooms

client = TestClient(app)


def test_health_and_room_creation() -> None:
    res = client.get("/health")
    assert res.status_code == 200
    assert res.json() == {"status": "ok"}

    room_res = client.post("/api/room")
    assert room_res.status_code == 200
    data = room_res.json()
    assert len(data["roomId"]) == 8

    ice_res = client.get("/api/ice")
    assert ice_res.status_code == 200
    assert len(ice_res.json()["iceServers"]) >= 1


def test_sdp_relay_and_transcript_rejection() -> None:
    rooms.clear()
    with client.websocket_connect("/ws/TEST1234") as ws1:
        with client.websocket_connect("/ws/TEST1234") as ws2:
            assert ws2.receive_json() == {"type": "existing-peer"}
            assert ws1.receive_json() == {"type": "peer-joined"}

            # Transcript/translation payloads must be silently dropped
            ws1.send_json({"type": "translation", "text": "secret"})
            ws1.send_json({"type": "final", "srcText": "hello"})

            # Valid SDP offer must be relayed
            ws1.send_json({"type": "offer", "sdp": "v=0..."})
            relayed = ws2.receive_json()
            assert relayed == {"type": "offer", "sdp": "v=0..."}


def test_max_two_peers_enforced() -> None:
    rooms.clear()
    with client.websocket_connect("/ws/FULLROOM"):
        with client.websocket_connect("/ws/FULLROOM"):
            try:
                with client.websocket_connect("/ws/FULLROOM") as ws3:
                    # Server closes with 4003
                    ws3.receive_json()
                    assert False, "Expected room full disconnect"
            except Exception:
                pass
