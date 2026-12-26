"""MongoDB storage and aggregation for VoxMesh per-call benchmark metrics."""

from __future__ import annotations

import os
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

from pydantic import BaseModel, Field
from pymongo import MongoClient


class TransmissionMetricIn(BaseModel):
    utt_id: str
    call_session_id: str
    room_id: str
    model_version: str = "0.1.0-baseline"
    sender_user: str
    receiver_user: str
    direction: str
    src_text: str = ""
    tgt_text: str = ""
    asr_ms: int = Field(ge=0)
    nmt_ms: int = Field(ge=0)
    net_ms: int = Field(ge=0)
    tts_prep_ms: int = Field(ge=0, default=0)
    tts_ms: int = Field(ge=0)
    compute_ms: int = Field(ge=0)
    ttfa_ms: int = Field(ge=0)
    rss_mb: int = Field(ge=0)
    thermal_status: int = Field(ge=0)
    device_model: str = "unknown"


class MetricsRepository:
    """Stores transmissions grouped by call_session_id in MongoDB `calls` collection."""

    def __init__(self, calls_collection: Any) -> None:
        self.calls = calls_collection

    @classmethod
    def from_env(cls) -> "MetricsRepository":
        uri = os.getenv("MONGODB_URI", "mongodb://localhost:27017")
        db_name = os.getenv("MONGODB_DB", "voxmesh_benchmarks")
        client = MongoClient(uri, serverSelectionTimeoutMS=2500)
        db = client[db_name]
        return cls(db["calls"])

    def record_transmission(self, item: TransmissionMetricIn) -> str:
        now_iso = datetime.now(timezone.utc).isoformat()
        tx_doc = {
            "utt_id": item.utt_id,
            "sender_user": item.sender_user,
            "receiver_user": item.receiver_user,
            "direction": item.direction,
            "src_text": item.src_text,
            "tgt_text": item.tgt_text,
            "asr_ms": item.asr_ms,
            "nmt_ms": item.nmt_ms,
            "net_ms": item.net_ms,
            "tts_prep_ms": item.tts_prep_ms,
            "tts_ms": item.tts_ms,
            "compute_ms": item.compute_ms,
            "ttfa_ms": item.ttfa_ms,
            "rss_mb": item.rss_mb,
            "thermal_status": item.thermal_status,
            "device_model": item.device_model,
            "ts": now_iso,
        }
        self.calls.update_one(
            {"_id": item.call_session_id},
            {
                "$setOnInsert": {
                    "room_id": item.room_id,
                    "model_version": item.model_version,
                    "started_at": now_iso,
                },
                "$addToSet": {
                    "participants": {"$each": [item.sender_user, item.receiver_user]}
                },
                "$push": {"transmissions": tx_doc},
            },
            upsert=True,
        )
        return item.call_session_id

    def get_summary_and_calls(self, model_version: Optional[str] = None, limit: int = 30) -> Dict[str, Any]:
        query: Dict[str, Any] = {}
        if model_version:
            query["model_version"] = model_version

        call_docs = list(self.calls.find(query).sort("started_at", -1).limit(limit))
        by_version: Dict[str, List[Dict[str, Any]]] = {}
        calls_by_version: Dict[str, int] = {}

        for doc in call_docs:
            ver = doc.get("model_version", "unknown")
            calls_by_version[ver] = calls_by_version.get(ver, 0) + 1
            for tx in doc.get("transmissions", []):
                by_version.setdefault(ver, []).append(tx)

        summaries = []
        for ver, txs in by_version.items():
            n = len(txs)
            ttfas = sorted(t["ttfa_ms"] for t in txs)
            summaries.append(
                {
                    "model_version": ver,
                    "total_calls": calls_by_version.get(ver, 0),
                    "total_transmissions": n,
                    "avg_asr_ms": round(sum(t["asr_ms"] for t in txs) / n, 1),
                    "avg_nmt_ms": round(sum(t["nmt_ms"] for t in txs) / n, 1),
                    "avg_net_ms": round(sum(t["net_ms"] for t in txs) / n, 1),
                    "avg_tts_ms": round(sum(t["tts_ms"] for t in txs) / n, 1),
                    "avg_compute_ms": round(sum(t["compute_ms"] for t in txs) / n, 1),
                    "avg_ttfa_ms": round(sum(ttfas) / n, 1),
                    "p50_ttfa_ms": ttfas[n // 2],
                    "p95_ttfa_ms": ttfas[min(n - 1, int(n * 0.95))],
                    "avg_rss_mb": round(sum(t["rss_mb"] for t in txs) / n, 1),
                }
            )

        return {"summaries": summaries, "calls": call_docs}
