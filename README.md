# VoxMesh

**On-Device Real-Time Bidirectional Voice Call Translation (`English ↔ Hindi`) for Android**

VoxMesh connects an English speaker and a Hindi speaker over peer-to-peer **WebRTC**, running **VAD → Streaming ASR → NMT → Offline TTS** 100% locally on standard ARM64 Android CPUs (`4 GB+ RAM`, no cloud AI APIs, no NPU lock-in).

---

## Architecture Highlights
- **Directional Per-Phone Loading:**
  - **English Phone (`EN`):** `Silero VAD` + `Zipformer-EN-20M` + `OPUS-MT (EN→HI)` + `Piper EN TTS`
  - **Hindi Phone (`HI`):** `Silero VAD` + `Indic-Lekhan (320ms, joiner-hi)` + `OPUS-MT (HI→EN)` + `Piper HI TTS`
- **Privacy by Design:** The FastAPI signaling server relays **only** SDP/ICE handshake messages. Translated text travels strictly over DTLS-encrypted WebRTC DataChannels (`tx-final` + `tx-partial`) with `msgId` deduplication.
- **Echo Isolation:** Uses Android `VOICE_COMMUNICATION` hardware AEC/NS, `EchoGuard` adaptive VAD thresholds, and a Push-to-Talk (`Mode: PTT`) fallback.

---

## Prerequisites & Shared Google Drive Assets

Because GitHub does not store large binaries, download the **3 `.zip` files** from the shared Google Drive folder (ask the repo owner for the Drive link):

1. **`ctranslate2_arm64_android.zip`** — Prebuilt `libctranslate2.so` (`RUY` ARM64 INT8) + `libsentencepiece.a` + headers.
   - Extract directly into `android/app/src/main/` so you have:
     - `android/app/src/main/jniLibs/arm64-v8a/libctranslate2.so`
     - `android/app/src/main/cpp/third_party/ctranslate2/...`
     - `android/app/src/main/cpp/third_party/sentencepiece/...`
2. **`voxmesh-EN-baseline.zip`** — Copy to the **English speaker's phone**.
3. **`voxmesh-HI-baseline.zip`** — Copy to the **Hindi speaker's phone**.

You also need **`sherpa-onnx-1.13.8.aar`** placed at `android/app/libs/sherpa-onnx-1.13.8.aar` (download from [k2-fsa/sherpa-onnx v1.13.8](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.8)).

*(If you ever need to regenerate these packs from scratch, run `ml/build_ctranslate2_android.ipynb` and `ml/build_baseline_packs.ipynb` in Google Colab.)*

---

## 1. Run the Signaling Server (Laptop / PC)

Requires **Python 3.10+** (e.g. Python 3.12):

```powershell
cd signaling-dev-stub
py -3.12 -m pip install -r requirements.txt

# Run unit tests
py -3.12 -m pytest test_stub.py -v

# Start the server on your LAN (replace with your laptop's Wi-Fi IP when building the app)
py -3.12 -m uvicorn main:app --host 0.0.0.0 --port 8000
```

Find your laptop's LAN IP with `ipconfig` (e.g. `192.168.0.103`).

---

## 2. Build & Install the Android App

Requires **Android Studio** (JDK 17 JBR + Android SDK API 35 + NDK + CMake `3.22.1`):

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
cd android

# Run Android unit tests
.\gradlew.bat testDebugUnitTest --no-daemon

# Build APK pointing to your laptop's signaling IP
.\gradlew.bat assembleDebug -PSIGNALING_BASE_URL=http://<YOUR_LAPTOP_IP>:8000 --no-daemon
```

The APK is generated at:
`android/app/build/outputs/apk/debug/app-debug.apk`

To install directly via USB (with **USB Debugging** enabled):
```powershell
.\gradlew.bat installDebug -PSIGNALING_BASE_URL=http://<YOUR_LAPTOP_IP>:8000 --no-daemon
```

---

## 3. Running a 2-Phone Translated Call

1. Ensure both phones and your laptop are on the **same Wi-Fi network** and `uvicorn` is running.
2. **Phone 1 (English speaker):** Open **VoxMesh** → select **I speak English** → tap **Import Local Model Pack (.zip)** → pick `voxmesh-EN-baseline.zip` → tap **Continue to Call Lobby** → tap **Create New Call Room**.
3. **Phone 2 (Hindi speaker):** Open **VoxMesh** → select **I speak Hindi** → tap **Import Local Model Pack (.zip)** → pick `voxmesh-HI-baseline.zip` → tap **Continue to Call Lobby** → enter the 8-character room code → tap **Join Call**.
4. Once status shows **`CONNECTED`**, speak naturally (or switch to **`Mode: PTT`** if both phones are in the same room to avoid speaker pickup).

---

## Repository Structure

```text
├── android/                  # Kotlin + Jetpack Compose + C++ JNI Android app (arm64-v8a)
├── signaling-dev-stub/       # Minimal FastAPI WebSocket SDP/ICE signaling server
├── ml/                       # Google Colab notebooks to build CTranslate2 & baseline .zip packs
├── project/plan.md           # Full technical & research blueprint
├── project/work-split.md     # 5-member team work split & model handoff contract
├── LICENSE                   # Apache-2.0
└── .gitignore
```

---

## License

Licensed under the **Apache License 2.0** — see [LICENSE](./LICENSE).  
Model & dataset attributions (`Silero VAD`, `Henil1/indic-lekhan`, `Zipformer-EN-20M`, `Helsinki-NLP/opus-mt`, `Piper`, `IndicVoices`, `Kathbath`, `Svarah`, `BPCC`, `Gram Vaani`) are documented in [plan.md](./plan.md).
