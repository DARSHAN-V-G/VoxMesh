# Project Plan: On-Device Real-Time Bidirectional Voice Call Translation (English ↔ Hindi)

> **Working Title:** **VoxMesh**  
> **Repository Root:** `D:\College Projects\FinalYearProject2`  
> **Target Platform:** Standard ARM64 Android smartphones (`arm64-v8a`, `minSdk 26`, target `4 GB+ RAM`, no root, no cloud AI APIs, no NPU lock-in)  
> **Core Language Pair:** **English (`en`) ↔ Hindi (`hi`)** (plus Hinglish code-switch evaluation)  
> **Status:** Implementation blueprint (verified 2026-12-21; ready for an AI coding agent to execute phase by phase)

---

## 1. Aim, Problem Statement & Research Contributions

### 1.1 Problem
Real-time bidirectional voice call translation (e.g., Samsung Live Translate) is either locked to proprietary flagship hardware or depends on cloud AI APIs that add latency, recurring cost, and voice-privacy risks. Existing open-source projects solve only fragments of the problem:
- They rely on nearby **Bluetooth LE** instead of remote internet calls (`niedev/RTranslator`).
- They run **half-duplex** on flagship NPU hardware (`KhangPham205/onevoice-link-native`).
- Or they fork RTranslator v2 and relay plaintext transcripts over a server with muted audio tracks, duplicate messages, and speakerphone echo loops (`thekarampuri/OneVoice`).

### 1.2 Aim & Objective
Build an **open-source, fully on-device, real-time bidirectional voice call translation Android app** enabling two remote speakers—**one speaking English only, the other speaking Hindi only**—to converse seamlessly over the internet via peer-to-peer **WebRTC**, with all AI inference running locally on commodity Android CPUs.

### 1.3 Key Architectural Insight: Directional Per-Phone Loading
Because each participant speaks a single known language:
- **English caller's phone (Role `EN`):** loads `EN ASR` + `EN→HI NMT` + `EN TTS`
- **Hindi caller's phone (Role `HI`):** loads `HI ASR` + `HI→EN NMT` + `HI TTS`

This eliminates:
1. Live **Language Identification (LID)** models (drops closed-source Google ML Kit and eliminates dual-ASR routing bugs).
2. Loading both NMT directions and both TTS voices simultaneously (**cuts disk & active RAM nearly in half**).
3. Sending raw voice to the cloud (**DTLS-encrypted WebRTC DataChannel** carries translated text only by default; optional raw Opus track is strictly for faint background voice or research benchmarking).

### 1.4 Publishable Final-Year Research Contributions
1. **WebRTC-Codec-Aware Telephony Adaptation:** Fine-tune compact streaming ASR models on **8 kHz bandlimited, Opus-compressed (8–16 kbps), packet-loss-augmented (PLC)** Hindi, Indian-accented English, and Hinglish audio (targeting the documented 11.6% → 41.7% Hindi telephony WER gap in Chauhan et al., AACL-IJCNLP 2026).
2. **Knowledge-Distilled, Single-Pair On-Device NMT:** Distill `ai4bharat/indictrans2-*-dist-200M` (teacher) into **`Helsinki-NLP/opus-mt-en-hi` / `hi-en`** (~75M student, INT8 ~81 MB) and benchmark against **vocabulary-pruned IndicTrans2**.
3. **Cascaded vs. Direct S2TT Pareto Benchmark on Commodity Android CPUs:** Measure **LAAL, TTFA, RTF (minute 1 vs. minute 10 thermal throttling), peak RSS, battery drain, WER/CER, BLEU, chrF++, and COMET** comparing RTranslator-style baseline vs. our optimized streaming cascade vs. a compact direct S2TT model.
4. **True Echo-Isolated Full-Duplex WebRTC Translation:** Solve the speakerphone self-translation loop and DataChannel double-send/head-of-line blocking bugs present in prior open-source forks.

---

## 2. Prior Work Analysis & Exact Lessons Learned

| Project | License / Base | Transport & Audio | AI Stack | Verified Flaws / Constraints | What We Reuse vs. Skip |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **OneVoice (Ermes Logic)** | Commercial (closed) | Cloud-backed; browser guest links | Cloud AI (21 langs) | Paid (€4.89+/mo), server-dependent, closed source | **Skip:** Zero code reuse; cite only as commercial benchmark. |
| **`KhangPham205/onevoice-link-native`** | Apache-2.0 (`Kotlin + C++ JNI + Rust`) | Offline, single phone / shared BT earbuds (no WebRTC) | Silero VAD + GIPFormer + Parakeet-TDT-CTC-110M + MarianMT + Kokoro EN / VieNeu-TTS (`sherpa-onnx` + QNN NPU) | Locked to Snapdragon 8 Gen 2 NPU; strictly half-duplex; 1.7 GB peak RSS; p50 TTFA 3.06–3.4 s + 1 s wait; VI↔EN only; dual-ASR routing fails on accented EN & consecutive turns | **Reuse:** `sherpa-onnx` offline bundled-TTS + Silero VAD pattern. **Skip:** QNN NPU lock-in, half-duplex, dual-ASR LID routing. |
| **`niedev/RTranslator`** (`2.1.5` stable; `3.0.0-beta2` prerelease) | Apache-2.0 (`Java/Kotlin + C++ JNI`) | Bluetooth LE nearby (`BluetoothCommunicator`), no internet calls | v2: amplitude VAD + Whisper-Small INT8 + NLLB-600M INT8 + ML Kit + System TTS. v3-beta: Silero VAD + FastText/Lingua + Bergamot / MADLAD-400 3B / HY-MT 1.5 1.8B | ≥6 GB RAM (1.3 GB for NLLB alone); ~1.2 GB download; no WebRTC; Hindi flagged under *"Support low quality languages"*; utterance-based; OEM background throttling | **Reuse:** Foreground-service pattern, model-downloader concept, ONNX/INT8 engineering ideas. **Skip:** BLE transport, 600M–3B multilingual NMT, System TTS, ML Kit, NLLB CC-BY-NC license. |
| **`thekarampuri/OneVoice`** (fork of RTranslator `2.1.4`) | Claims Apache-2.0 (missing `LICENSE` file) | WebRTC `125.6422.06` DataChannel + FastAPI WS relay (`Backend/main.py`) | Same as RTranslator v2.1.4 (Whisper-Small + NLLB-600M + ML Kit + System TTS + `AudioSource.MIC` amplitude VAD) | **6 verified code bugs:** (1) `localAudioTrack` permanently muted—not audio WebRTC; (2) `sendTranslationViaPeer` dual-sends every sentence over **both** WS relay AND DataChannel with **no deduplication** (double translation/TTS); (3) `AudioSource.MIC` + speakerphone ON + `shouldDeactivateMicDuringTTS()=false` causes **echo feedback loops**; (4) README claims zero cloud text, yet WS relay sends **plaintext transcripts** through server; (5) Hardcoded `ngrok-free.dev` URL & **committed TURN credentials** in `CallConfig.java`; (6) Unauthenticated backend, `allow_origins=["*"]`, open `/rooms` endpoint, `wss://` hardcoded, unescaped `"|||"` separator, debug signing on release | **Reuse as pattern only:** Minimal FastAPI SDP/ICE room signaling concept + `WebRtcClient` ICE-queueing pattern. **Use as baseline** in our paper to beat cleanly. **Do NOT fork directly.** |

---

## 3. Selected Hugging Face Models (English ↔ Hindi)

All sizes below are **verified from Hugging Face / official docs** unless explicitly marked `[est.]`.

### 3.1 Production Deployment Stack (Per-Phone Directional)

| Stage | Role | Hugging Face Repo / Model | Params / Verified Disk Size | License | Streaming | Key Implementation Details |
| :--- | :--- | :--- | :--- | :--- | :---: | :--- |
| **VAD** | Both | **Silero VAD** (bundled via `sherpa-onnx` or `snakers4/silero-vad`) | ~260K / **~2 MB** ONNX | `MIT` | ✓ | 16 kHz mono, **512-sample (32 ms)** chunks, `< 1 ms` CPU latency on ARM64. |
| **ASR (HI)** | `HI` phone | **`Henil1/indic-lekhan`** (Icefall Zipformer transducer) | **25.8M / 28 MB INT8** (`99 MB` FP32) | `CC-BY-4.0` | ✓ | Use **`320ms/`** (low latency) or **`640ms/`** (accuracy ablate). **MUST load `joiner-hi.onnx`** (restricts script to Devanagari; do NOT use `joiner-auto.onnx`). `bpe.model` (1,500 pieces), `tokens.txt`, `16 kHz` mono. Ships **`pytorch/epoch-45-full.pt`** & **`avg-epochs-43-45.pt`** to resume fine-tuning! |
| **ASR (EN)** | `EN` phone | **`csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17`** *(primary)* | ~20M / **~44 MB INT8** (`42.8 MB` encoder + `<1 MB` dec/joiner) | `Apache-2.0` | ✓ | Shares the **exact same `sherpa-onnx` C++ Zipformer runtime** as `indic-lekhan` (minimal APK size & memory). Trained on LibriSpeech—**fine-tune on Indian-accented English (`Svarah` + accented CV)**. |
| **ASR (EN alt)** | `EN` ablation | **`moonshine-ai/moonshine-tiny`** (`onnx-community/moonshine-tiny-ONNX`) | **27.1M / ~32 MB INT8** (`19.8 MB` decoder) | `MIT` | Chunked | Variable-length RoPE encoder-decoder (avoids Whisper's 30 s padding). Evaluate against Zipformer-EN-20M on accuracy/latency. |
| **NMT (Student, EN→HI)** | `EN` phone | **`Helsinki-NLP/opus-mt-en-hi`** (distilled from IndicTrans2) | ~75.9M / **~81 MB INT8** (`78 MB` CTranslate2 `model.bin` + ~2–3 MB `spm`/`vocab`) | `Apache-2.0` | Clause | Raw quality is weak (`16.1 BLEU` Tatoeba) — **must distill from `IndicTrans2` teacher** before deploying! |
| **NMT (Student, HI→EN)** | `HI` phone | **`Helsinki-NLP/opus-mt-hi-en`** (distilled from IndicTrans2) | ~75.9M / **~81 MB INT8** `[est. mirror of en-hi]` | `Apache-2.0` | Clause | Same MarianNMT 6+6 architecture; `ct2-opus-mt-converter --quantization int8` for CTranslate2 Android. |
| **TTS (HI)** | `HI` phone | **`rhasspy/piper-voices`** → `hi/hi_IN/rohan/medium/hi_IN-rohan-medium.onnx` *(also `pratham`, `priyamvada`)* | VITS / **63.2 MB ONNX** | `MIT` repo *(verify dataset card: IndicTTS attribution)* | Clause | 22.05 kHz (resample or play via `AudioTrack` directly); fast CPU RTF `~0.11–0.25` on ARM64. |
| **TTS (EN)** | `EN` phone | **`rhasspy/piper-voices`** → `en/en_US/lessac/medium` *(or `en_US-amy-medium`)* | VITS / **~63 MB ONNX** `[est. ~30–63 MB]` | `MIT` repo *(verify voice card)* | Clause | Note: `rhasspy/piper-voices` has **no official `en_IN`** voice; `en_US` or `en_GB` is used. |

### 3.2 Teacher, Fine-Tuning & Research Baseline Models (Offline / Cloud GPU Training & Paper Ablations)

| Role | Hugging Face Repo | Params / Size | License / Access | Purpose in Project |
| :--- | :--- | :--- | :--- | :--- |
| **NMT Teacher (EN→HI)** | **`ai4bharat/indictrans2-en-indic-dist-200M`** | ~200–300M (~280–320 MB INT8 `[est.]`) | `MIT` *(**gated HF repo**)* | Pseudo-label conversational `BPCC` pairs to distill `opus-mt-en-hi`. Also test **Hindi+English vocab pruning** as a quality-first mobile option. Requires `IndicTransToolkit` (`IndicProcessor`). |
| **NMT Teacher (HI→EN)** | **`ai4bharat/indictrans2-indic-en-dist-200M`** | ~200–300M (~280–320 MB INT8 `[est.]`) | `MIT` *(**gated HF repo**)* | Pseudo-label Hindi→English pairs to distill `opus-mt-hi-en`. |
| **ASR HI Teacher / Strong Baseline** | **`ai4bharat/indicconformer_stt_hi_hybrid_ctc_rnnt_large`** | 120M (~198 MB INT8 community port `[est.]`) | `MIT` *(**gated HF repo**)* | High-accuracy non-streaming Hindi baseline & pseudo-labeler (`AI4Bharat/NeMo`). |
| **ASR Hinglish / Unified LoRA Branch** | **`vasista22/whisper-hindi-small`** *(or `openai/whisper-tiny` / `base`)* | 244M (`tiny` 39M, `base` 74M) | `Apache-2.0` | **9.02% WER FLEURS HI** (vs. **87.3%** raw `whisper-small` on CV-11!). Fine-tune with **LoRA** for intra-sentential Hinglish code-switching comparison. |
| **Direct S2TT Research Branch** | **Custom ASR-encoder + compact MT-decoder** *(or compare **`espnet/owsm_v4_base_102M`**)* | ~80–150M INT8 target | `CC-BY-4.0` / `Apache-2.0` | Whisper `task="translate"` is **X→EN only** (cannot do `EN→HI`). Build/evaluate bidirectional compact S2TT against the cascade for the paper. |
| **TTS Quality Baseline** | **`hexgrad/Kokoro-82M`** (`lang_code='h'`, voices `hf_alpha/beta`, `hm_omega/psi`) | 82M (~300+ MB unquantized `[est.]`) | `Apache-2.0` | Offline MOS/naturalness comparison against Piper (`~0.9–1.5x` RTF on mobile CPU makes it borderline for live calls). |

### 3.3 Explicitly Excluded Models (Do Not Use)
- **`facebook/nllb-200-distilled-600M`**, **`facebook/seamless-m4t-v2-large`** (2.3B / 9 GB), **`facebook/mms-tts-hin`** (36.3M): **`CC-BY-NC-4.0`** (non-commercial) and/or far above budget.
- **`FunAudioLLM/SenseVoiceSmall`**: **No Hindi support** (`en`, `zh`, `yue`, `ja`, `ko` only).
- **`google/madlad400-3b-mt`**, **`ai4bharat/indic-parler-tts`** (0.9B), **`ai4bharat/indic-conformer-600m-multilingual`** (600M): exceed phone disk/RAM/CPU latency budgets.
- **Android System TTS**: inconsistent offline Hindi availability, poor prosody, variable latency across OEMs.

---

## 4. Public Open Datasets (Fine-Tuning, Distillation & Benchmarking)

| Dataset | Exact ID / Source | Size / Content | License & Access | Exact Usage |
| :--- | :--- | :--- | :--- | :--- |
| **IndicVoices (Hindi)** | `ai4bharat/IndicVoices` | 23.7K hrs total (11.2K transcribed, 745 GB, 22 langs; pull Hindi subset only) | `CC-BY-4.0` *(**gated HF**; direct e2enetworks `.tgz` mirrors exist)* | **Primary Hindi ASR fine-tuning** (natural conversational & extempore Hindi). |
| **Kathbath (Hindi)** | `ai4bharat/Kathbath` | 1,684 hrs (~806k rows across 12 langs; filter `hindi`) | `CC-BY-4.0` (HF metadata; annotations noted CC-BY/CC0) | **Clean read-speech replay anchor** (prevents catastrophic forgetting during telephony LoRA). |
| **Shrutilipi (Hindi)** | `ai4bharat/Shrutilipi` | Large mined broadcast/read corpus | `CC-BY-4.0` | Optional Hindi ASR scale-up if GPU budget allows. |
| **Gram Vaani Hindi ASR** | OpenSLR 118 (`openslr.org/118`) | Real 8 kHz Indian telephony Hindi | **Academic / research only** *(email `contact@gramvaani.org` for commercial use)* | **Telephony domain adaptation + primary real-phone eval set** (reproduces the `arXiv:2512.16401` gap). |
| **Svarah (Indian English)** | `ai4bharat/Svarah` | **~9.6 hrs**, 117 Indian-accented English speakers | `CC-BY-4.0` | **Eval / small adaptation for Indian English** (hold out a clean speaker-disjoint test split!). |
| **LibriSpeech / Common Voice** | `openslr/librispeech_asr`, Mozilla Common Voice (`en`, `hi`) | Large read/crowd speech | `CC-BY-4.0` / `CC0 1.0` *(check latest MDC terms)* | English ASR fine-tuning base (`train-clean-100` + `train-other-360` subset mixed with accented EN) + cross-domain eval. |
| **BPCC (Bharat Parallel Corpus)** | `ai4bharat/BPCC` | ~230M bitext pairs across Indic langs (filter `eng_Latn` ↔ `hin_Deva`) | `CC0` (`Mined`/`BT`), `CC-BY-4.0` (`H-Wiki`/`Daily`) *(**gated HF**)* | **NMT knowledge distillation:** filter 500K–2M short conversational sentences (≤25 words) for `IndicTrans2` → `OPUS-MT` distillation. |
| **IN22-Gen & IN22-Conv** | `ai4bharat/IN22-Gen`, `ai4bharat/IN22-Conv` | 1,024 general + **1,503 conversational** sentences | `CC-BY-4.0` | **Primary NMT evaluation** (report BLEU, chrF++, COMET on both; NEVER train on these!). |
| **FLEURS (`hi_in`, `en_in`)** | `google/fleurs` | Parallel speech + text eval | `CC-BY-4.0` | Cross-benchmark ASR WER & end-to-end S2TT eval. |
| **CoSTA Hinglish** | `aclanthology.org/2025.coling-main.618/` | Code-switched Hindi–English S2TT | Academic (COLING 2025) | **Hinglish code-switch S2TT evaluation** benchmark. |

> **Before starting training:** Accept HF gated repo licenses for `ai4bharat/IndicVoices`, `ai4bharat/BPCC`, `ai4bharat/indictrans2-*`, and `ai4bharat/indicconformer_*`. Never commit HF tokens or dataset credentials to git.

---

## 5. Model Fine-Tuning, Distillation & Quantization Pipeline (`ml/`)

### 5.1 Realistic WebRTC Telephony Augmentation (Applied On-the-Fly During ASR Training)
Use `torchaudio` / `ffmpeg` / `audiomentations` so models survive real phone calls without hurting clean speech:
- **Sample-rate / bandlimiting (40% prob):** Downsample `16 kHz → 8 kHz` (low-pass 300–3,400 Hz) → resample back to `16 kHz`.
- **Opus codec compression (40% prob):** Encode/decode via `libopus` at random bitrates **`{8, 12, 16, 24} kbps`**, `20 ms` frame size.
- **Simulated packet loss / PLC (25% prob):** Random frame drops (`2%–8%`) with zero-fill or repetition concealment.
- **Additive noise + RIR (35% prob):** Mix background café/traffic/fan noise (MUSAN / DNS-Challenge subset) at SNR `5–20 dB` + mild room impulse response.
- **Gain & clipping jitter (20% prob):** Random gain `-12 dB to +6 dB`.
- **Replay ratio (anti-forgetting):** Mix **70% telephony/augmented target** + **30% clean speech** (`Kathbath` / `LibriSpeech`) per batch, following `arXiv:2512.16401`.

### 5.2 Pipeline A — Hindi Streaming ASR (`Henil1/indic-lekhan`)
1. Clone `k2-fsa/icefall` matching `indic-lekhan`'s Zipformer recipe (`--causal 1 --chunk-size 16,32,64,-1 --left-context-frames 64,128,256,-1`).
2. Download `pytorch/epoch-45-full.pt`, `bpe.model`, `tokens.txt` from `Henil1/indic-lekhan`.
3. Prepare Lhotse cuts manifests (`IndicVoices-hi` conversational + `Gram Vaani` train + `Kathbath-hi` replay). Normalize Devanagari Unicode (`NFC`, strip stray punctuation/Latin unless training Hinglish branch).
4. Resume fine-tuning (`lr = 1e-4` cosine decay, 5–10 epochs, SpecAugment + Section 5.1 augmentations). Track WER on **clean** (`Kathbath-dev`, `FLEURS-hi`), **conversational** (`IndicVoices-dev`), and **telephony** (`Gram Vaani-test`).
5. Average best checkpoints → export **both `320ms` and `640ms`** streaming ONNX (`encoder`, `decoder`, **`joiner-hi`**) → apply **dynamic INT8 quantization** (verify WER delta `< 0.5%` absolute vs. FP32).

### 5.3 Pipeline B — English Streaming ASR (`sherpa-onnx` Zipformer-EN-20M)
1. Start from the Icefall Zipformer-EN-20M checkpoint (or fine-tune `moonshine-tiny` with LoRA in parallel for the ablation).
2. Train on a balanced mix of **general English** (`LibriSpeech` subset) + **Indian-accented English** (speaker-disjoint train split of `Svarah` + Indian-accented `Common Voice EN`) + Section 5.1 augmentations.
   - *Data warning:* `Svarah` is only ~9.6 hrs — use **at least 50% speaker-disjoint held-out test**, or supplement with NPTEL/IndicVoices-EN/Common Voice `en_IN` accent metadata so you never overfit.
3. Export streaming `encoder.int8.onnx`, `decoder.int8.onnx`, `joiner.int8.onnx` + `tokens.txt`.

### 5.4 Pipeline C — NMT Knowledge Distillation (`IndicTrans2` → `OPUS-MT`)
1. **Curate conversational bitext (`ml/nmt/prepare_bitext.py`):**
   - Pull `BPCC-Daily` + filtered `BPCC-Mined` (`eng_Latn` ↔ `hin_Deva`).
   - Filter: length `2–25` words (phone utterance length!), length ratio `0.5–2.0`, remove URLs/HTML/excess digits, deduplicate, and decontaminate against **`IN22-Gen`** & **`IN22-Conv`** (exact + normalized substring match).
2. **Generate teacher pseudo-labels (offline GPU):**
   - Run `ai4bharat/indictrans2-en-indic-dist-200M` (beam=4) over English source sentences → save `(en_src, hi_teacher)`.
   - Run `ai4bharat/indictrans2-indic-en-dist-200M` (beam=4) over Hindi source sentences → save `(hi_src, en_teacher)`.
   - Also inject **20% simulated ASR noise** (lowercase, no punctuation, dropped fillers, common homophone/schwa errors from running your actual ASR on dev audio!) on the source side so the MT model learns to translate **messy spoken transcripts**, not just clean Wikipedia text!
3. **Train students (`ml/nmt/train_opus_student.py`):**
   - Initialize from `Helsinki-NLP/opus-mt-en-hi` and `Helsinki-NLP/opus-mt-hi-en`.
   - Seq2Seq cross-entropy (optionally mix 50% gold human bitext + 50% teacher pseudo-labels; label smoothing `0.1`, `lr = 3e-5`–`5e-5`, fp16/bf16 on CUDA).
   - Evaluate on `IN22-Conv`, `IN22-Gen`, and **ASR-error-injected `IN22-Conv`** (`BLEU`, `chrF++`, `COMET`).
4. **Export for Android (`ml/nmt/export_ct2.py`):**
   - **Primary (recommended — avoids `libonnxruntime.so` clash!):** Convert via **`ct2-opus-mt-converter --quantization int8`** → produces `model.bin` (~78 MB) + `source.spm` + `target.spm` + `shared_vocabulary.json`.
   - **Alternative (ablation):** Export split ONNX INT8 (`encoder.onnx` + `decoder_with_past.onnx`) via Hugging Face `optimum`.
5. **Ablation C2 — Vocab-Pruned `IndicTrans2`:** Write `ml/nmt/prune_indictrans2.py` to strip non-Latin/non-Devanagari tokens from `IndicTrans2` embeddings & LM head (keeping special/FLORES tags), quantize INT8, and compare disk/RAM/latency/BLEU against distilled `OPUS-MT`.

### 5.5 Pipeline D — Hinglish LoRA-Whisper & Direct S2TT Research Branch
- **LoRA-Whisper (`vasista22/whisper-hindi-small` / `openai/whisper-tiny`):** Apply PEFT LoRA (`r=16, alpha=32` on `q_proj, v_proj, k_proj, out_proj`) on mixed Hindi + English + synthetic/real code-switched utterances (`arXiv:2406.06619` recipe). Evaluate on **CoSTA Hinglish** and `Gram Vaani`.
- **Direct S2TT Ablation:** Pair the fine-tuned **Zipformer/Whisper encoder** with a lightweight **projected cross-attention Marian decoder** trained on `(audio, target_text)` triplets from `FLEURS` / `IndicVoices` (pseudo-labeled by `IndicTrans2`). Evaluate strictly as a research ablation against the cascaded pipeline.

---

## 6. Complete System & Android App Architecture

### 6.1 Technology Stack & Native Runtime Decision
- **Android Core:** **Kotlin** + **Jetpack Compose** (or thin React Native UI shell via TurboModule/JSI *only* if your college rubric strictly requires React Native — **never pass raw PCM audio over the JS bridge**). Recommend pure **Kotlin + Compose + C++ JNI** for lowest overhead and simplest debugging.
- **Native Runtime Conflict Rule (CRITICAL):**
  > **`sherpa-onnx` bundles its own `libonnxruntime.so`.** Adding `com.microsoft.onnxruntime:onnxruntime-android` separately causes duplicate-symbol / `OrtGetApiBase` crashes!
  > **Chosen solution:** Run **Silero VAD + Zipformer Streaming ASR + Piper VITS TTS** through **`sherpa-onnx`** (`com.github.k2-fsa.sherpa-onnx:sherpa-onnx`), and run **OPUS-MT NMT** through **`CTranslate2` C++ (JNI, built with Ruy/ARM64 NEON, INT8)**! Zero duplicate `libonnxruntime.so`, faster autoregressive CPU decoding on ARM64, and clean `arm64-v8a` APK packaging.
  > *(Alternative if you insist on ONNX for NMT: compile a small C++ wrapper against `sherpa-onnx`'s bundled ORT headers instead of adding a second AAR.)*
- **WebRTC:** `io.github.webrtc-sdk:android:125.6422.06`
- **Networking:** `OkHttp 4.12.0` (WebSocket signaling), `kotlinx.serialization` (JSON framing — NO unescaped `"|||"` delimiters!)
- **Storage:** Room (opt-in local call transcript history) + DataStore (role/settings)
- **Target ABIs:** `arm64-v8a` only (shrinks APK size massively). `minSdk 26`, `compileSdk 35`, `targetSdk 35`.

### 6.2 Repository Structure
```text
FinalYearProject2/
├── plan.md                          # This document
├── LICENSE                          # Apache-2.0 (include explicitly!)
├── README.md                        # Setup, licenses, model credits
├── backend/                         # Minimal SDP/ICE Signaling Server
│   ├── main.py                      # FastAPI WebSocket relay (NO transcripts!)
│   ├── auth.py                      # Short-lived HMAC room token generation/verify
│   ├── requirements.txt
│   ├── Dockerfile
│   └── render.yaml
├── ml/                              # Python / PyTorch / CUDA training & export
│   ├── augment/webrtc_augment.py    # 8kHz, Opus 8-24kbps, PLC, MUSAN noise
│   ├── asr/
│   │   ├── train_zipformer_hi.sh    # Icefall resume Indic-Lekhan + export
│   │   ├── train_zipformer_en.sh    # Icefall Zipformer-EN-20M + Svarah
│   │   └── train_lora_whisper.py    # Hinglish LoRA-Whisper ablation
│   ├── nmt/
│   │   ├── prepare_bitext.py        # BPCC filter, dedupe, IN22 decon
│   │   ├── distill_labels.py        # IndicTrans2 teacher pseudo-labeling + ASR noise
│   │   ├── train_opus_student.py    # OPUS-MT fine-tune
│   │   ├── prune_indictrans2.py     # Optional 22-lang -> En+Hi vocab prune
│   │   └── export_ct2.py            # CTranslate2 INT8 + SHA-256 manifest
│   ├── s2tt/train_direct_s2tt.py    # Optional direct S2TT research ablation
│   └── eval/
│       ├── eval_asr.py              # WER / CER clean vs WebRTC-degraded
│       ├── eval_nmt.py              # BLEU / chrF++ / COMET on IN22-Conv/Gen
│       └── analyze_android_logs.py  # Parses device JSONL -> TTFA, LAAL, RTF, RSS plots
├── android/
│   ├── build.gradle.kts
│   ├── settings.gradle.kts          # Includes jitpack.io
│   └── app/
│       ├── build.gradle.kts         # abiFilters("arm64-v8a"), CMake, R8 release config
│       └── src/main/
│           ├── cpp/
│           │   ├── CMakeLists.txt
│           │   ├── nmt_jni.cpp      # CTranslate2 ARM64 INT8 + SentencePiece JNI wrapper
│           │   └── sentencepiece_bridge.cpp
│           └── java/com/vaanilocal/app/
│               ├── VaaniApp.kt
│               ├── model/           # Models, WireProtocol.kt, Role (EN | HI), CallState
│               ├── models_mgr/      # ModelManifest.kt, ModelDownloader.kt, Sha256Verifier.kt
│               ├── audio/           # CallAudioEngine.kt, EchoGuard.kt, ClauseChunker.kt, PcmRingBuffer.kt
│               ├── ai/              # SherpaAsrEngine.kt, CTranslateNmtEngine.kt, PiperTtsEngine.kt, PipelineOrchestrator.kt
│               ├── webrtc/          # SignalingClient.kt, WebRtcCallClient.kt, IceConfigProvider.kt
│               ├── service/         # TranslationCallService.kt (FOREGROUND_SERVICE_MICROPHONE)
│               ├── storage/         # AppDatabase.kt (Room), SettingsStore.kt
│               ├── bench/           # BenchmarkLogger.kt (JSONL metrics), ThermalMonitor.kt
│               └── ui/              # RoleSetupScreen, CallLobbyScreen, LiveCallScreen, ModelManagerScreen, SettingsScreen
└── docs/
    ├── paper_outline.md
    └── benchmark_results/           # Generated CSV/plots for paper
```

### 6.3 End-to-End Runtime Flow & Threading Model

```mermaid
flowchart LR
    subgraph EN["English Phone (Role = EN)"]
        E1["AudioRecord<br/>(VOICE_COMMUNICATION, 16kHz)"] --> E2["Silero VAD (32ms)<br/>+ ClauseChunker"]
        E2 --> E3["sherpa-onnx Zipformer-EN<br/>(streaming INT8, 2t)"]
        E3 -->|"partial"| E4["CTranslate2 OPUS-MT<br/>(en->hi INT8, beam=1, 2t)"]
        E3 -->|"final"| E4
        E6["Piper EN TTS<br/>(sherpa-onnx, 2t)"] --> E7["AudioTrack<br/>(USAGE_VOICE_COMMUNICATION)"]
    end

    subgraph SIG["FastAPI Signaling (SDP/ICE ONLY)"]
        S1["Auth Token + Room Relay<br/>NO transcript text!"]
    end

    subgraph HI["Hindi Phone (Role = HI)"]
        H1["AudioRecord<br/>(VOICE_COMMUNICATION, 16kHz)"] --> H2["Silero VAD (32ms)<br/>+ ClauseChunker"]
        H2 --> H3["sherpa-onnx Indic-Lekhan<br/>(joiner-hi INT8, 2t)"]
        H3 -->|"partial / final"| H4["CTranslate2 OPUS-MT<br/>(hi->en INT8, beam=1, 2t)"]
        H6["Piper HI TTS<br/>(rohan-medium, 2t)"] --> H7["AudioTrack<br/>(USAGE_VOICE_COMMUNICATION)"]
    end

    E4 -->|"DC1 tx-final (ordered, JSON)"| H6
    E4 -.->|"DC2 tx-partial (unordered, 0 retr.)"| H6
    H4 -->|"DC1 tx-final (ordered, JSON)"| E6
    H4 -.->|"DC2 tx-partial (unordered, 0 retr.)"| E6
    EN -.->|"WSS SDP/ICE"| S1
    HI -.->|"WSS SDP/ICE"| S1
```

**Dedicated Dispatcher / Thread Allocation (prevents priority inversion & thermal spikes):**
- `audioCaptureThread` (`Process.THREAD_PRIORITY_URGENT_AUDIO`): reads `512` float samples (32 ms) from `AudioRecord` → pushes to lock-free `PcmRingBuffer` (never blocks on AI!).
- `vadAsrExecutor` (single sequential thread; `sherpa-onnx` internal `numThreads = 2`): drains ring buffer → Silero VAD → Zipformer `acceptWaveform` → emits `partial` / `final` text + `EndpointEvent`.
- `nmtExecutor` (single sequential thread; CTranslate2 `inter_threads=1, intra_threads=2`): translates `partial` (debounced 250 ms, droppable if newer arrives!) and `final` (priority queue, never dropped).
- `ttsExecutor` (single sequential thread; `sherpa-onnx` `numThreads = 2`): synthesizes incoming `tx-final` clauses → streams PCM into `AudioTrack` (`MODE_STREAM`, `USAGE_VOICE_COMMUNICATION`, `CONTENT_TYPE_SPEECH`).
- `webrtcExecutor`: OkHttp WS + WebRTC callbacks (posts UI events to `Main`).
- **Thermal Adaptation (`ThermalMonitor`):** Poll `PowerManager.getCurrentThermalStatus()`. At `THERMAL_STATUS_MODERATE`+, disable `tx-partial` NMT translation (keep `tx-final` only) and cap threads to `2` to prevent hard throttling mid-call.

### 6.4 Audio Pipeline & Echo Isolation (Fixing `thekarampuri/OneVoice`)
1. `AudioManager.mode = AudioManager.MODE_IN_COMMUNICATION`. Respect wired/Bluetooth SCO/BLE headset first; fall back to earpiece or speakerphone per user toggle.
2. Open `AudioRecord` with **`MediaRecorder.AudioSource.VOICE_COMMUNICATION`**, `16000 Hz`, `CHANNEL_IN_MONO`, `ENCODING_PCM_16BIT` (convert to `[-1f, 1f]` float for `sherpa-onnx`). Attach `AcousticEchoCanceler` and `NoiseSuppressor` if `isAvailable()`.
3. Play Piper TTS via `AudioTrack` configured with **`AudioAttributes.USAGE_VOICE_COMMUNICATION` + `CONTENT_TYPE_SPEECH`** so Android routes TTS directly into the hardware AEC reference loop!
4. **`EchoGuard` soft-suppression (belt-and-suspenders on speakerphone):**
   - If user is on **headset / earpiece**: full-duplex always ON (no acoustic leakage).
   - If user is on **speakerphone**: while TTS is actively playing, raise Silero VAD speech threshold (e.g., `0.50 → 0.80`) and compare mic RMS against active TTS output envelope; suppress obvious self-echo while still letting loud human barge-in break through! Add a user-visible **"Push-to-Talk"** fallback button for noisy environments.

### 6.5 Adaptive Clause Chunker (Solving English SVO ↔ Hindi SOV)
Word-by-word translation produces broken verb order across SVO (EN) ↔ SOV (HI). Implement **`ClauseChunker.kt`**:
- **Min speech duration before emitting:** `300 ms` (ignores coughs/clicks).
- **Soft endpoint (clause commit):** flush `isFinal = true` when ANY of:
  1. Silero VAD silence ≥ **`450 ms`** (configurable `350–800 ms`; default `500 ms` mid-range).
  2. Natural clause pause (`≥ 250 ms` silence) **AND** transcript contains clause boundary punctuation / conjunction (`,`, `.`, `?`, `।`, `and`, `but`, `because`, `तो`, `और`, `लेकिन`, `क्योंकि`) **AND** ≥ `5` words accumulated.
  3. Hard max clause cap: **`8 seconds`** or **`20 words`** (splits at last silence trough to prevent long latency stalls and buffer overflow).
- **Partials:** Emit `tx-partial` at most every `250 ms` for live caption UI ONLY (never fed to TTS!).

### 6.6 WebRTC Dual DataChannel & Wire Protocol
Create **two** DataChannels from the initiator (answerer registers both in `onDataChannel`):
- **`tx-final`** (`ordered = true`, reliable SCTP): carries `final`, `call_end`, `hello`, `ping_rtt`, `ack`.
- **`tx-partial`** (`ordered = false`, `maxRetransmits = 0`): carries `partial` caption updates (drops stale packets instead of stalling the call!).
- **Optional `raw-audio` track:** disabled by default (`enabled = false`). Enable **only** when user turns on *"Faint original voice"* OR *"Benchmark Opus mode"*.

```kotlin
// WireProtocol.kt (kotlinx.serialization — UTF-8 JSON, NO "|||" separator!)
@Serializable
sealed interface WireMsg {
    val v: Int        // protocol version = 1
    val msgId: String // UUIDv4 for strict receiver deduplication (LRU cache of 512 IDs)
    val tsMs: Long    // sender monotonic/synced timestamp for latency telemetry
}
// Subtypes:
// Hello(role: "EN"|"HI", appVersion: String, protocolVersion: Int)
// Partial(seq: Int, uttId: String, srcText: String, tgtText: String)
// Final(seq: Int, uttId: String, srcLang: String, tgtLang: String, srcText: String, tgtText: String, speechEndTsMs: Long, asrDoneMs: Long, nmtDoneMs: Long)
// Ack(ackMsgId: String, recvTsMs: Long, ttsStartTsMs: Long?)
// CallEnd(reason: String)
```
**Strict Privacy Rule:** `WireMsg` travels **ONLY over DTLS-encrypted WebRTC DataChannels**. The signaling server **must reject** any `translation`, `partial`, or `final` message types!

### 6.7 Hardened FastAPI Signaling Server (`backend/main.py`)
- **Endpoints:**
  - `GET /health` → `{"status": "ok"}` (NO `/rooms` enumeration endpoint!)
  - `POST /api/room` → creates random 8-char room code (base32, no ambiguous chars) + returns short-lived **HMAC-signed JWT/token** (`ttl = 15 min`, max 2 participants per room).
  - `GET /api/ice` (authenticated with room token) → returns STUN list + **short-lived metered/coturn TURN credentials** from env vars (NEVER hardcoded in Android!).
  - `WSS /ws/{room_id}?token=...` → verifies HMAC token, enforces max 2 peers, checks origin/rate limit (max 20 msgs/sec/socket), relays **strictly allowlisted types**: `{"offer", "answer", "ice-candidate", "peer-joined", "existing-peer", "peer-left", "ping", "pong"}`. Drops anything else and closes on malformed bursts.
- **Protocol support:** Client accepts `http://` → `ws://` (local LAN dev) and `https://` → `wss://` (production) properly from `BuildConfig.SIGNALING_BASE_URL` (no hardcoded ngrok URLs!).
- **Call State Machine:** `IDLE → CONNECTING_SIG → WAITING_PEER → ICE_NEGOTIATING → CONNECTED ↔ RECONNECTING (10 s grace + ICE restart) → ENDED`.

### 6.8 Model Manager & Storage (`models_mgr/`)
- Host exported model archives on **GitHub Releases / Hugging Face Hub** with a signed `manifest.json` (`modelId`, `role`, `version`, `url`, `bytes`, `sha256`, `license`).
- On first launch: user picks **`I speak English`** (`EN`) or **`I speak Hindi`** (`HI`), checks free storage (`≥ 2.5×` download size), downloads **only their role's pack (~145–190 MB)** using resumable HTTP (`Range`), verifies **SHA-256**, extracts atomically to `context.filesDir/models/<role>/<version>/`, and caches a ready flag.
- **Zero telemetry, opt-in local history:** Transcript history in Room is **OFF by default** (privacy-first toggle). No cloud backup (`android:allowBackup="false"`).

### 6.9 Minimal UI Screens (Jetpack Compose)
1. **Role & Onboarding Screen:** Pick `English` or `Hindi` (large clear cards), mic/notification permissions, download role model pack with progress + SHA-256 verification state.
2. **Call Lobby Screen:** Create Call (shows 6–8 char code + share button) or Join Call (paste code), Headset/Speaker selector, Privacy badge (*"On-device AI · Encrypted P2P"*).
3. **Live Call Screen:** Dual scrolling live captions (You vs. Remote), live partial shimmer (replaced smoothly by final), **optional Latency HUD** (for demos/paper: `ASR | NMT | Net | TTS | Total ms`), Mute, Speaker/Headset toggle, **Push-to-Talk fallback**, End Call.
4. **Settings & Benchmark Screen:** Endpoint silence slider (`350–900 ms`), `320ms` vs `640ms` Hindi ASR toggle, local history toggle, optional *"Faint original voice"*, **Developer Benchmark Mode** (logs JSONL + runs synthetic test-audio replay for reproducible paper numbers!).

---

## 7. Budgets (Disk, RAM & End-to-End Latency)

### 7.1 Per-Phone Disk & RAM Budget
| Resource | `EN` Phone | `HI` Phone | Basis |
| :--- | :--- | :--- | :--- |
| Silero VAD | ~2 MB | ~2 MB | Verified |
| Streaming ASR (INT8) | ~44 MB (`zipformer-en-20M`) or ~32 MB (`moonshine-tiny`) | **28 MB** (`indic-lekhan`) | Verified |
| NMT 1-dir (CTranslate2 INT8) | ~81 MB (`opus-mt-en-hi`) | ~81 MB (`opus-mt-hi-en`) | Verified (`en-hi`); `hi-en` est. mirror |
| Piper TTS `medium` (own lang) | ~30–63 MB `[est.]` | **63.2 MB** (`rohan-medium`) | Verified (`hi_IN`); `en_US` est. |
| **Total Model Disk / Phone** | **~145–190 MB** | **~174 MB** | *vs. ~1,200 MB RTranslator v2 / OneVoice* |
| **Target Peak Runtime RSS** | **~350–500 MB** `[est.]` | **~350–500 MB** `[est.]` | *Fits 4 GB RAM budget phones (vs. 1.3–2.0 GB RTranslator)* |

### 7.2 Modeled Post-Speech End-to-End Latency (Target vs. Baselines)
*(Analytical estimates from published ARM64 benchmarks; **must be replaced by measured JSONL logs in Phase 5**.)*

| Mode (2.5 s utterance) | Endpoint Wait | ASR Tail | NMT | WebRTC DC (1-way) | TTS TTFA | Total Post-Speech |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Proposed Best (clause stream, flagship)** | 400 ms | 50 ms | 80 ms | 30 ms | 140 ms (1st clause) | **~700 ms** |
| **Proposed Typical (mid-range SD 6/7-series)** | 500 ms | 70 ms | 200 ms | 60 ms | 480 ms (full 2.5 s) | **~1.31 s** |
| **Proposed Budget / Throttled + TURN** | 1,000 ms | 180 ms | 400 ms | 220 ms | 1,425 ms | **~3.23 s** |
| **RTranslator v2 / OneVoice (modeled)** | 1,300 ms | 1,000 ms | 600 ms | 60 ms | 450 ms | **~3.41 s** |
| **`onevoice-link-native` (published SD 8 Gen 2)** | 1,000 ms | — | — | — | — | **~4.06–4.40 s** |

*Linguistic note:* Because English is **SVO** and Hindi is **SOV**, clause-level chunking (`450–600 ms` silence / punctuation) avoids awkward word-order rewrites and wrong verb placement.

---

## 8. Security, Privacy & Licensing Checklist

- [ ] Include explicit root **`LICENSE`** file (`Apache-2.0`).
- [ ] **No secrets in git:** TURN credentials, HMAC signing key, and HF tokens injected via env vars / `local.properties` / CI secrets. Keep `.env.example` clean.
- [ ] **Zero transcript cloud leakage:** Signaling server strictly drops non-SDP/ICE message types and logs **no** user payloads or IPs beyond ephemeral rate limiting.
- [ ] **TLS everywhere in prod:** `wss://` signaling + DTLS-SRTP/SCTP WebRTC; allow `ws://` only for `BuildConfig.DEBUG` LAN IPs.
- [ ] **Release hardening:** `isMinifyEnabled = true`, `isShrinkResources = true`, real release keystore (never `signingConfigs.debug`).
- [ ] **License compliance table in `README.md`:** Credit `Henil1/indic-lekhan` (`CC-BY-4.0`), `IndicVoices`/`Kathbath`/`Svarah`/`IN22` (`CC-BY-4.0`), `BPCC` (`CC0`/`CC-BY-4.0`), `opus-mt` (`Apache-2.0`), `sherpa-onnx` (`Apache-2.0`), and individual Piper voice dataset cards (e.g., IndicTTS). Clearly flag **`Gram Vaani` (OpenSLR 118)** as **academic/research-only** if fine-tuned weights are redistributed! *(Tip: keep a clean commercial-safe checkpoint trained without Gram Vaani, and a separate research checkpoint with Gram Vaani for paper ablations.)*

---

## 9. Research Evaluation & Paper Benchmark Harness

### 9.1 Core Ablation Matrix
| ID | System / Configuration | Measures |
| :--- | :--- | :--- |
| **B0** | RTranslator v2 / `thekarampuri/OneVoice` baseline (`Whisper-Small` + `NLLB-600M` + System TTS) | Disk, RAM, TTFA, WER, BLEU, echo loop rate |
| **B1** | Off-the-shelf Proposed (`indic-lekhan` + `zipformer-en-20M` + raw `opus-mt` + Piper) | Gain from directional loading + streaming Zipformer + Piper |
| **B2** | **Distilled NMT** (`opus-mt` distilled from `IndicTrans2` + ASR noise) vs. raw `opus-mt` vs. vocab-pruned `IndicTrans2` | BLEU / chrF++ / COMET vs. RAM & ms/sentence |
| **B3** | **Telephony-Adapted ASR** (clean baseline vs. WebRTC/Opus/PLC fine-tuned + replay) on clean vs. **Gram Vaani** vs. **Opus 8–16 kbps** | Relative WER/CER reduction + catastrophic forgetting check |
| **B4** | **Chunking & Streaming** (`320ms` vs `640ms` Zipformer; `400ms` vs `600ms` vs `1000ms` endpoint; clause vs. full utterance) | **LAAL** vs. BLEU / COMET Pareto curve |
| **B5** | **Cascaded vs. Direct S2TT** (and Hinglish **LoRA-Whisper** on **CoSTA**) | End-to-end quality, latency, peak RSS |
| **B6** | **Echo Isolation** (`AudioSource.MIC` baseline vs. `VOICE_COMMUNICATION` + AEC + `EchoGuard`) | False self-trigger rate (%) on speakerphone vs. headset |
| **B7** | **10-Minute Thermal Call** on **2 phones** (1 budget ~4 GB RAM, 1 mid-range ~6–8 GB RAM) | RTF (min 1 vs min 10), battery % drain, peak RSS, P50/P95/P99 RTT |

### 9.2 Device Benchmark Log Format (`BenchmarkLogger.kt` → JSONL)
Emit one JSON line per finalized utterance:
```json
{
  "uttId": "u-001", "role": "EN", "device": "SM-A546E", "mode": "dc-clause",
  "speechStartMs": 1000, "speechEndMs": 3500, "endpointFiredMs": 4000,
  "asrFinalMs": 4068, "nmtDoneMs": 4240, "dcSentMs": 4241,
  "peerRecvMs": 4295, "peerTtsStartMs": 4435, "peerTtsDoneMs": 4810,
  "rssMb": 412, "thermalStatus": 0, "batteryTempC": 33.4,
  "rtfAsr": 0.11, "rtfTts": 0.18, "srcLenChars": 41, "tgtLenChars": 38
}
```
Compute `TTFA = peerTtsStartMs - speechEndMs`, `computeTime`, `networkOneWay`, and **AL/LAAL** in `ml/eval/analyze_android_logs.py`.

---

## 10. Phased Implementation Roadmap (with Exit Gates)

- **Phase 0 — Repo Scaffold & Gated Access**
  - Initialize `LICENSE`, `.gitignore`, `.env.example`, `backend/`, `ml/`, `android/`.
  - Accept HF gated repos (`IndicVoices`, `BPCC`, `indictrans2-*`, `indicconformer_*`).
  - *Exit gate:* Clean project builds empty APK (`arm64-v8a`) and FastAPI `/health` returns `200`.
- **Phase 1 — Hardened Signaling & Dual-DataChannel WebRTC Call**
  - Build `backend/main.py` + `auth.py` (no transcript relay, HMAC room token, ephemeral ICE endpoint).
  - Build `SignalingClient.kt`, `WebRtcCallClient.kt` (two DataChannels: `tx-final` + `tx-partial`, `msgId` LRU dedupe, reconnect + call-end handling over DataChannel).
  - *Exit gate:* Two physical phones on different networks (Wi-Fi + 4G) connect, send `Final` + `Partial` JSON with **zero duplicates**, and cleanly survive a 5 s drop.
- **Phase 2 — Off-the-Shelf On-Device AI Pipeline (`B1`)**
  - Integrate `sherpa-onnx` (`Silero VAD` + `indic-lekhan` with `joiner-hi.onnx` + `zipformer-en-20M` + Piper `hi_IN-rohan-medium` & `en_US-lessac-medium`).
  - Build CTranslate2 ARM64 JNI wrapper (`nmt_jni.cpp`) for raw `opus-mt-en-hi` / `hi-en` INT8.
  - Wire `AudioRecord(VOICE_COMMUNICATION)` + `EchoGuard` + `ClauseChunker` + `ModelDownloader` (SHA-256).
  - *Exit gate:* End-to-end **offline-AI live translated call** works between two Android phones with **0 duplicate `.so` crashes** and **0 self-echo loops** on speakerphone.
- **Phase 3 — ML Fine-Tuning & Distillation (`B2`, `B3`, `B5`)**
  - Build `ml/augment/webrtc_augment.py`.
  - Run `IndicTrans2 → OPUS-MT` distillation (+ ASR-error injection) & export CTranslate2 INT8.
  - Resume fine-tune `indic-lekhan` (`IndicVoices` + `Kathbath` + `Gram Vaani` + WebRTC aug) & adapt `zipformer-en-20M` (speaker-disjoint `Svarah` + `LibriSpeech`).
  - Run optional LoRA-Whisper Hinglish & direct S2TT ablations.
  - *Exit gate:* Distilled `OPUS-MT` beats raw `OPUS-MT` on `IN22-Conv` (target `+5 to +15 BLEU / chrF++`); adapted ASR cuts WER on `Gram Vaani` / Opus-degraded test sets with `< 1%` regression on clean speech.
- **Phase 4 — Swap Fine-Tuned Models, Polish UI & Thermal Hardening**
  - Ship new SHA-256 model packs via `ModelManager`, add latency HUD, Push-to-Talk fallback, and thermal throttle downgrade (`tx-partial` off at `MODERATE+`).
  - Run **Security Reviewer** check on signaling auth, token handling, and manifest permissions.
  - *Exit gate:* Release APK (`minifyEnabled=true`, signed keystore) runs stable 10-minute calls on both a 4 GB and 6–8 GB phone.
- **Phase 5 — Benchmarking & Research Paper Drafting**
  - Execute full ablation table (`B0–B7`), generate reproducible plots/tables from JSONL logs, write paper draft, open-source code + anonymized eval scripts + model cards.
  - *Exit gate:* Every table/number in paper traces directly to a script and raw log in `docs/benchmark_results/`.

---

## 11. Key Risks & Mitigations

| Risk | Mitigation |
| :--- | :--- |
| **`libonnxruntime.so` duplicate symbol crash** (`sherpa-onnx` + `onnxruntime-android`) | Use **CTranslate2 C++** for NMT (no second ONNX Runtime AAR). |
| **Speakerphone echo / self-translation loop** | `AudioSource.VOICE_COMMUNICATION` + `USAGE_VOICE_COMMUNICATION` + `EchoGuard` adaptive VAD threshold + Push-to-Talk fallback. |
| **Head-of-line blocking on flaky 4G** | Separate `tx-partial` (`ordered=false, maxRetransmits=0`) from `tx-final` (`ordered=true`). |
| **`Gram Vaani` license limits redistribution** | Train & publish two clearly labeled weights: **public CC-compatible** (without Gram Vaani) and **academic-eval-only** (with Gram Vaani). |
| **Thermal throttling degrades Piper/ASR after 5–10 min** | Pin `numThreads=2`, drop `tx-partial` NMT when `THERMAL_STATUS_MODERATE+`, verify minute-1 vs minute-10 RTF. |
| **`indic-lekhan` mixes Urdu/Tamil/Telugu script** | Hardcode **`joiner-hi.onnx`** (never `joiner-auto.onnx`). |
| **React Native bridge drops PCM frames** | Keep audio/AI/WebRTC **100% native Kotlin/C++**; expose only high-level caption/state events if wrapping with React Native UI. |
| **`Svarah` is small (~9.6 hrs) for EN training** | Keep ≥50% speakers strictly held-out for test; supplement training with `LibriSpeech` + Indian-accented `Common Voice EN` + WebRTC aug. |

---

## 12. Quick Rules for the AI Coding Agent Implementing This Plan

1. **Read licenses before pulling or bundling** any model/dataset; never commit `.env`, TURN passwords, keystores, or HF tokens.
2. **Never add `com.microsoft.onnxruntime:onnxruntime-android`** alongside `sherpa-onnx` without resolving `libonnxruntime.so` ownership explicitly.
3. **Never relay transcript text** (`partial`, `final`, `translation`) through `backend/main.py`—DataChannel only.
4. **Always verify `msgId` deduplication** on incoming `Final` messages and keep `tx-final` / `tx-partial` channels separate.
5. **Measure before claiming**—replace every `[est.]` figure in Section 7 with actual device logs from `BenchmarkLogger.kt`.
6. **Commit modularly per Phase** with unit tests for `WireProtocol` serialization/dedupe, `ClauseChunker` SVO/SOV splitting, `EchoGuard`, `Sha256Verifier`, and FastAPI token/allowlist validation.
