# 🎯 OpenFlow

> Open-source, offline-first voice dictation for Android: speak in any app and get clean, punctuated text. An alternative to Wispr Flow, powered by [TinyASR](https://github.com/dkaraush/tinyasr).

> ⚠️ **Status: Phase 0.1 scaffold.** The app builds (lint, tests, build, debug APK) and launches on an emulator. No dictation engine is wired yet — that is Phase 0.2+.

```mermaid
flowchart LR
    A[Speak] --> B[TinyASR<br/>on the phone]
    B --> C[Offline cleanup<br/>fillers, dictionary, snippets]
    C --> D{AI polish on?}
    D -->|No, default| F[Text in your app]
    D -->|Yes, opt-in| E[LLM you choose] --> F
```

## ⚡ What it does

| Feature | How it works | Phase |
|---|---|---|
| Voice keyboard | Switch to it, speak, return to your usual keyboard | 1 |
| Live preview | Words appear in the keyboard panel as you talk | 1 |
| Punctuation and capitals | Produced by TinyASR itself | 1 |
| English and Hindi | Tuned and tested; switch with one key | 1 |
| Filler removal | Offline rules drop "um" and "uh" | 2 |
| Personal dictionary | Your names and jargon, spelled your way | 2 |
| Snippets | Say "my address", get the full text | 2 |
| AI polish (opt-in) | Fixes self-corrections, adjusts tone | 3 |
| Floating bubble (opt-in) | Dictate beside any keyboard | 4 |
| Other TinyASR languages | Downloadable, marked "untuned" | 5 |

## 🔐 Privacy

| Data | Where it goes |
|---|---|
| Audio | Memory only. Never written to disk, never uploaded |
| Transcript | Stays on the phone unless **you** turn on a remote AI provider |
| History | Off by default; stored locally when on |
| Password fields | Dictation is blocked |
| Analytics and accounts | None |

The network is used for two things: downloading language packs, and the AI provider you configure, if any.

## 📚 Languages and models

| Pack | Covers | Download | WER, FLEURS | Status |
|---|---|---|---|---|
| `en-ru-uk` | English, Russian, Ukrainian | 31.9 MiB | English 7.8% | Launch focus |
| `hi-mr-ur` | Hindi, Marathi, Urdu | 30.4 MiB | Hindi 10.4% | Launch focus |
| Other packs | TinyASR lists 75 languages in total | 28.7–37.9 MiB | [Benchmark](https://dkaraush.github.io/tinyasr/benchmark.html) | Untuned |

WER is word error rate (lower is better), as published by TinyASR. We have not measured it ourselves.

> ⚠️ **Hinglish is a known weak spot.** TinyASR recognises one language per recording, and the Hindi pack does not include English.

## 📋 Requirements

| Item | Planned value |
|---|---|
| Android | 9 (API 28) or newer |
| CPU | 64-bit ARM (`arm64-v8a`); `x86_64` for emulators |
| Free memory | About 100–120 MiB for one loaded model (TinyASR's figure) |
| Permissions | Microphone. Accessibility only if you enable the bubble |

## 🔧 Build

```bash
git clone <repo-url>
cd OpenFlow
./gradlew lint test build          # Windows: .\gradlew.bat lint test build
./gradlew :app:assembleDebug
```

Verified on this checkout: `lint test build` all green, `:app:assembleDebug` produces a debug APK, and the launcher activity opens on an emulator (`adb shell am start`, no crash).

| Tool | Version |
|---|---|
| Gradle | 9.9.4 (wrapper) |
| Android Gradle Plugin | 9.5.3 |
| Kotlin | 2.5.0 |
| JDK | 17 |
| JUnit | 6.1.3 |
| Android NDK | Not wired yet — Phase 0.2 only |

## 🗺️ Roadmap

| Phase | Outcome |
|---|---|
| 0. Proof | TinyASR transcribes a WAV file on a real phone |
| 1. Voice keyboard | Dictate into any text field, offline |
| 2. Cleanup | Fillers, dictionary, snippets, history |
| 3. AI polish | Opt-in LLM with safe fallback |
| 4. Bubble | Opt-in floating button |
| 5. Reach | More languages, auto-detect, F-Droid and Play releases |

## 📎 Project documents

| File | Read it for |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | Components, data flows, trade-offs, open questions |
| [RULES.md](RULES.md) | Coding rules, privacy rules, tests, build order |
| [IMPLEMENTATION.md](IMPLEMENTATION.md) | Step-by-step build and test plan for AI agents, with progress |
| [CHANGELOG.md](CHANGELOG.md) | What changed, per phase |

## ⚖️ Licence and credits

| Component | Licence | Note |
|---|---|---|
| OpenFlow | Apache-2.0 | `LICENSE` in this repo |
| TinyASR code and models | Apache-2.0 | Was GPL-3.0 until late December 2026; pin a commit after the change |
| Silero VAD | MIT | Speech detection, shipped with the TinyASR models |

OpenFlow is not affiliated with Wispr Flow or Telegram.
