"""Tests for MongoDB benchmark metrics endpoints and HTML dashboard."""

from typing import Any, Dict, List

from fastapi.testclient import TestClient

import main as stub_main
from metrics_db import MetricsRepository


class FakeCollection:
    """Minimal in-memory MongoDB collection double for unit testing."""

    def __init__(self) -> None:
        self.docs: Dict[str, Dict[str, Any]] = {}

    def update_one(self, filt: Dict[str, Any], update: Dict[str, Any], upsert: bool = False) -> None:
        doc_id = filt["_id"]
        if doc_id not in self.docs and upsert:
            self.docs[doc_id] = {"_id": doc_id, "participants": [], "transmissions": []}
            for k, v in update.get("$setOnInsert", {}).items():
                self.docs[doc_id][k] = v

        doc = self.docs[doc_id]
        for k, v in update.get("$addToSet", {}).items():
            items = v.get("$each", [v]) if isinstance(v, dict) else [v]
            for item in items:
                if item not in doc[k]:
                    doc[k].append(item)
        for k, v in update.get("$push", {}).items():
            doc[k].append(v)

    def find(self, query: Dict[str, Any]) -> "FakeCursor":
        matched = [
            d for d in self.docs.values()
            if all(d.get(k) == v for k, v in query.items())
        ]
        return FakeCursor(matched)


class FakeCursor:
    def __init__(self, items: List[Dict[str, Any]]) -> None:
        self.items = items

    def sort(self, key: str, direction: int) -> "FakeCursor":
        self.items.sort(key=lambda d: d.get(key, ""), reverse=(direction < 0))
        return self

    def limit(self, n: int) -> List[Dict[str, Any]]:
        return self.items[:n]


def test_metrics_post_group_and_dashboard() -> None:
    fake_col = FakeCollection()
    stub_main.metrics_repo = MetricsRepository(fake_col)
    client = TestClient(stub_main.app)

    payload = {
        "utt_id": "u-1",
        "call_session_id": "call_TEST1234_1000",
        "room_id": "TEST1234",
        "model_version": "0.1.0-baseline",
        "sender_user": "Alice",
        "receiver_user": "Raj",
        "direction": "EN->HI",
        "src_text": "Hello",
        "tgt_text": "नमस्ते",
        "asr_ms": 60,
        "nmt_ms": 140,
        "net_ms": 20,
        "tts_prep_ms": 30,
        "tts_ms": 300,
        "compute_ms": 500,
        "ttfa_ms": 250,
        "rss_mb": 400,
        "thermal_status": 0,
        "device_model": "Pixel 7",
    }
    res = client.post("/api/metrics", json=payload)
    assert res.status_code == 200

    res2 = client.get("/api/metrics")
    assert res2.status_code == 200
    data = res2.json()
    assert len(data["calls"]) == 1
    assert data["calls"][0]["participants"] == ["Alice", "Raj"]
    assert data["summaries"][0]["total_transmissions"] == 1
    assert data["summaries"][0]["avg_ttfa_ms"] == 250.0

    dash = client.get("/dashboard")
    assert dash.status_code == 200
    assert "VoxMesh Benchmark Dashboard" in dash.text
