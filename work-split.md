# Team Work Split: VoxMesh (5 CSE Students)

**Goal:** Build an offline, on-device, real-time **English ↔ Hindi** voice call translation Android app with fine-tuned models.  
**Strategy:** **1 student** builds the full Android app and plugs in ready-made Hugging Face models. The **other 4 students** fine-tune/distill the models and deliver drop-in model packs.  
**Deep Specs:** [implementation.md](./implementation.md) (Android app & baseline models) · [plan.md](./plan.md) (training, datasets & research benchmarks).

---

## 1. Overview Table

| Member | Role | Owns | Models | Done When |
| :--- | :--- | :--- | :--- | :--- |
| **Member 1** | **Android App Lead** | `android/`, `signaling-dev-stub/` | Wires baseline HF stack (`silero_vad`, `indic-lekhan`, `zipformer-en-20M`, `opus-mt`, Piper `hi`/`en`) | 2-phone live call works offline with baseline models and supports `.zip` model swap |
| **Member 2** | **Hindi ASR Lead** | `ml/augment/`, `ml/asr/*hi*`, `ml/eval/eval_asr.py` | Fine-tunes `Henil1/indic-lekhan` | Shared phone-audio augmentation ready; fine-tuned Hindi ASR beats baseline on noisy calls |
| **Member 3** | **English ASR & Hinglish Lead** | `ml/asr/*en*`, `ml/asr/train_lora_whisper.py` | Fine-tunes `zipformer-en-20M` (+ LoRA-Whisper Hinglish & `moonshine-tiny` check) | Fine-tuned English ASR beats baseline on Indian-accented phone audio; Hinglish eval done |
| **Member 4** | **NMT Lead (`EN↔HI`)** | `ml/nmt/`, `ml/eval/eval_nmt.py` | Distills `indictrans2-*-dist-200M` → `opus-mt-en-hi` & `hi-en` | Both INT8 CTranslate2 translation packs beat raw `opus-mt` on conversational & noisy text |
| **Member 5** | **TTS, Backend & Eval Lead** | `ml/tts/`, `backend/`, `ml/eval/analyze_android_logs.py` | Adapts Hindi & English Piper VITS voices (+ `Kokoro-82M` quality check) | Clearer HI/EN TTS packs ready, hardened signaling server live, device benchmark charts generated |

---

## 2. How Work Connects

Everyone works in parallel from Day 1. Member 1 uses swappable model slots, so Members 2–5 plug in their final `.zip` packs later with **zero Android code changes**.

```mermaid
flowchart LR
    M2["Member 2: Hindi ASR"] -->|"shared audio aug"| M3["Member 3: English ASR"]
    M2 -->|"HI ASR errors"| M4["Member 4: NMT (EN↔HI)"]
    M3 -->|"EN ASR errors"| M4
    M2 -->|"HI ASR pack"| M1["Member 1: Android App"]
    M3 -->|"EN ASR pack"| M1
    M4 -->|"NMT packs"| M1
    M5["Member 5: HI/EN TTS<br/>+ Backend + Eval"] -->|"TTS packs + backend"| M1
    M1 -->|"device logs"| M5
```

---

## 3. Member Scope (Short Guide)

### Member 1 — Android App & Baseline Integration
- **Build:** Kotlin + Jetpack Compose + C++ JNI app (`arm64-v8a`), audio echo isolation, WebRTC dual-channel call, and `manifest.json` `.zip` model loader.
- **Integrate:** Wire all ready-made Hugging Face baseline models from `implementation.md` so the app works end-to-end before fine-tuning finishes.
- **Hand off:** Baseline device timings and a working **Import Local Pack** flow for Members 2–5.

### Member 2 — Hindi Streaming ASR
- **Build:** Shared WebRTC/Opus/noise augmentation script and shared WER/CER evaluator (reused by Member 3).
- **Train:** Fine-tune `Henil1/indic-lekhan` on conversational + telephony Hindi (`IndicVoices`, `Kathbath`, `Gram Vaani`).
- **Hand off:** Exported INT8 ONNX packs (`320ms` & `640ms`, using `joiner-hi.int8.onnx`), sample Hindi dev errors for Member 4, and clean vs. telephony WER results.

### Member 3 — English Streaming ASR & Hinglish
- **Train:** Fine-tune `zipformer-en-20M` on Indian-accented English + WebRTC audio (`LibriSpeech`, `Svarah` with ≥50% held-out test speakers, `Common Voice`).
- **Compare:** Run quick ablations for Hinglish LoRA-Whisper (`CoSTA`) and `moonshine-tiny`.
- **Hand off:** Exported INT8 ONNX pack, sample English dev errors for Member 4, and WER results.

### Member 4 — Bidirectional NMT (`EN→HI` & `HI→EN`)
- **Train:** Distill `IndicTrans2` into `opus-mt-en-hi` and `opus-mt-hi-en` using filtered `BPCC` data plus simulated/real ASR errors. Keep `IN22-Conv/Gen` strictly for evaluation.
- **Compare:** Benchmark against raw `opus-mt` and vocab-pruned `IndicTrans2`.
- **Hand off:** Both CTranslate2 INT8 packs (checked on desktop first) and `BLEU` / `chrF++` / `COMET` results.

### Member 5 — Hindi & English TTS, Backend & Benchmarks
- **Train / Tune:** Adapt Hindi & English Piper VITS voices for live-call clarity and Indian pronunciation (start from stock voices, fine-tune/tune `espeak-ng` rules, compare against `Kokoro-82M`).
- **Support:** Harden Member 1's dev signaling stub into `backend/` (HMAC auth, SDP/ICE only) and build `analyze_android_logs.py` to plot device latency, RAM, and battery results.
- **Hand off:** HI/EN TTS packs (with `espeak-ng-data/`), deployed signaling server, and final benchmark charts/tables.

---

## 4. Handoff Contract (For Humans & AI Agents)

Each model owner delivers a folder/archive matching `manifest.json` in `implementation.md`:

```text
voxmesh-<EN|HI>-<version>.zip
├── manifest.json   # version, file paths, bytes, sha256
├── vad/            # Silero VAD (Member 1)
├── asr/            # Member 2 (HI) or Member 3 (EN)
├── nmt/            # Member 4 (EN->HI or HI->EN, CTranslate2 INT8)
└── tts/            # Member 5 (Piper ONNX + tokens.txt + espeak-ng-data/)
```

**Before handing off a pack:**
- Verify it runs on desktop (`sherpa-onnx` for VAD/ASR/TTS, CTranslate2 for NMT).
- Include the exact `sha256` hash and license note.
- Add before/after metric scores to `docs/benchmark_results/`.

---

## 5. Golden Rules (Do Not Break)

1. **No duplicate ONNX Runtime:** Never add `onnxruntime-android` alongside `sherpa-onnx` (use CTranslate2 C++ for NMT).
2. **Privacy by design:** Signaling server relays SDP/ICE only; transcripts stay strictly on encrypted WebRTC DataChannels.
3. **Model & license hygiene:** Keep `joiner-hi.int8.onnx` for Hindi, keep `espeak-ng-data/` for Piper, and label `Gram Vaani` checkpoints **research-only**.
4. **Git hygiene:** Use separate feature branches; never commit secrets, tokens, keystores, datasets, or large checkpoints.
