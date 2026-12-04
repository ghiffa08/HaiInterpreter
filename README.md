# HaiInterpreter (`Hai 口译`)

Real-time Android voice & text interpreter built for conferences, travel, and everyday bilingual conversations — tuned especially for **Traditional Chinese (Taiwan `zh-TW`)**, **Simplified Chinese (`zh-CN`)**, and **Indonesian (`id`)**.

[![Android](https://img.shields.io/badge/Platform-Android%2010%2B-FF5A1F?style=flat-square)](#download--setup)
[![Release APK](https://img.shields.io/badge/Release-v3.0.0--beta2-1C1917?style=flat-square)](https://github.com/ghiffa08/HaiInterpreter/releases/latest)
[![Landing Page](https://img.shields.io/badge/Landing-React%20%2B%20Vite-FF5A1F?style=flat-square)](#landing-page-vercel)
[![License](https://img.shields.io/badge/License-Apache--2.0-57534E?style=flat-square)](#credits--license)

---

## Download & Setup

- **Download Latest APK:** [HaiInterpreter.apk (GitHub Releases)](https://github.com/ghiffa08/HaiInterpreter/releases/latest/download/HaiInterpreter.apk)
- **Minimum Android:** Android 10+ (API 29+) with microphone permission

### First-Time App Setup
1. **Install & Choose Languages:** Install `HaiInterpreter.apk`, grant microphone permission, and select your language pair (e.g., `Tionghoa (Taiwan) ⇄ Indonesia`).
2. **Download Offline Models (Recommended):** Open **Settings → Model Manager** to download **Whisper ONNX** (speech recognition) and **Mozilla (`id` / `zh`)** or **HY-MT / NLLB** (local translation) for zero-quota offline operation.
3. **Add Gemini API Key (Optional):** Add a Google Gemini API key in **Settings** to enable **Smart Hybrid** mode (context-aware translation & natural Cloud TTS for Translate & Walkie-Talkie).

---

## Core Modes

| Mode | Best For | Engine Pipeline |
| :--- | :--- | :--- |
| **Translate & Instant Mic** | Quick typing, 1-tap voice questions, instant playback | Android `RecognizerIntent` → `DeepMindClient` / Local Translator → Fast TTS (`QUEUE_FLUSH`) |
| **Walkie-Talkie (2-Way)** | Face-to-face Push-to-Talk or automatic alternating speech | `Recorder` (Silero VAD) → `DeepMindClient` Multimodal / `Whisper` → Cloud/Local TTS |
| **Live Interpreter (TWS Ready)** | Seminars, talks, meetings with simultaneous listening | Streaming `SpeechRecognizer` + Wait-K clause slicer → `DeepMindClient.translateInterpreterClause` / `Mozilla` Local + `Whisper` fallback → Local TTS (`setLiveCatchUp`) |

---

## Architecture Highlights

- **Simultaneous Streaming Clause Slicer:** [`InterpreterService`](app/src/main/java/nie/translator/rtranslator/voice_translation/_interpreter_mode/InterpreterService.java) streams partial speech transcripts, aligns revised prefixes (`committedText`), and dispatches clauses on punctuation, Wait-K length thresholds, or `520ms` micro-pauses into an unbounded `LinkedBlockingQueue` so no spoken clauses are silently dropped.
- **Smart Hybrid & Multi-Model Resilience:** [`DeepMindClient`](app/src/main/java/nie/translator/rtranslator/tools/DeepMindClient.java) cascades across Gemini models with per-model cooldowns, circuit breaking, and LRU caches, seamlessly falling back to on-device models when offline.
- **Full-Duplex TWS Audio Routing:** [`AudioRoutingManager`](app/src/main/java/nie/translator/rtranslator/tools/AudioRoutingManager.java) keeps the microphone active while playing translated audio into wired or Bluetooth/TWS earphones, and pauses/flushes cleanly on phone speaker output.

---

## Project Structure

```text
.
├── app/                      # Android app (Java, ONNX Runtime, Silero VAD, SentencePiece)
│   └── src/main/java/nie/translator/rtranslator/
│       ├── tools/            # DeepMindClient, TTS, AudioRoutingManager, SpeechTextFilter
│       └── voice_translation/
│           ├── _text_translation/   # Translate & instant mic fragment
│           ├── _walkie_talkie_mode/ # 2-way Walkie-Talkie service & UI
│           └── _interpreter_mode/   # Simultaneous Live Interpreter service & UI
├── landing/                  # Modern React + Vite + Tailwind v4 landing page (Vercel-ready)
└── README.md
```

---

## Build From Source (Android)

```bash
# Build debug APK and run unit tests
./gradlew assembleDebug testDebugUnitTest

# Output APK path
# app/build/outputs/apk/debug/app-debug.apk
```

---

## Landing Page (Vercel)

The [`landing/`](landing/) directory contains the official product landing page built with **React 19**, **Vite 6**, **Tailwind CSS v4**, **Motion (`motion/react`)**, and **Lucide Icons**, synced to the latest GitHub Release APK download link.

### Local Preview
```bash
cd landing
npm install
npm run dev
```

### Deploy to Vercel
1. Import this repository in [Vercel](https://vercel.com/new).
2. Set **Root Directory** to `landing`.
3. Vercel automatically detects `landing/vercel.json` (`npm run build` → `dist/`) and deploys.

---

## Credits & License

- Maintained by **[ghiffa.dev](https://ghiffa.dev)**
- Built upon [RTranslator](https://github.com/niedev/RTranslator) by Luca Martino, licensed under the **Apache License 2.0**.
