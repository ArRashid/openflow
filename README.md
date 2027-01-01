# 🎯 OpenFlow

> Open-source, offline-first voice dictation for Android: speak in any app and get clean, punctuated text. An alternative to Wispr Flow, powered by [TinyASR](https://github.com/dkaraush/tinyasr).

> ⚠️ **Status: usable on the emulator, not yet proven on a phone.** The voice keyboard, setup, language packs, offline cleanup, dictionary, snippets, history and opt-in AI polish are built. Dictation was checked on an emulator with a recorded clip in place of the microphone. Accuracy, speed, real microphone capture and other apps still need a real phone. The floating bubble (Phase 4) is built but not yet proven on a phone, and the store release (Phase 5) is not built. Per-step detail is in [IMPLEMENTATION.md](IMPLEMENTATION.md).

**Install:** get `OpenFlow-<version>.apk` from the [latest release](https://github.com/ArRashid/openflow/releases/latest), or add the F-Droid repo `https://arrashid.gitlab.io/fdroid/repo`. Then open OpenFlow and follow the four steps.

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
| English, Hindi and Bengali | Launch languages; switch with one key | 1 |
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
| `bn` | Bengali | 34.2 MiB | Bengali 14.4% | Launch focus |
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
git clone https://github.com/ArRashid/openflow.git
cd openflow
./gradlew lint test build          # Windows: .\gradlew.bat lint test build
./gradlew :app:assembleDebug
```

Verified on this checkout (this machine, Windows + emulator `nf36`): `./gradlew.bat :app:assembleDebug` all green; fresh install + `adb shell am start` of the debug driver `TinyAsrCheckActivity` produces a fully green logcat run (see IMPLEMENTATION.md for the evidence). `gradlew lint test build` is green on this checkout. The `:app` launcher activity opens without error.

| Tool | Version |
|---|---|
| Gradle | 9.9.4 (wrapper) |
| Android Gradle Plugin | 9.5.3 |
| Kotlin | 2.5.0 |
| JDK | 17 |
| JUnit | 6.1.3 |
| Android NDK | r28+ (28.2.13676358) — `:asr` links `libtinyasr.a` via CMake; CI verifies 16 KB alignment (N11) |

## 🗺️ Roadmap

| Phase | Outcome |
|---|---|
| 0. Proof | TinyASR transcribes a WAV file on a real phone  *(agent layers done — emulator structural run green; 50× load/free, known-clip WER and the WAV exit themselves still need a phone)* |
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
| [CONTRIBUTING.md](CONTRIBUTING.md) | How to help |
| [SECURITY.md](SECURITY.md) | How to report a security problem |

## ⚖️ Licence and credits

| Component | Licence | Note |
|---|---|---|
| OpenFlow | Apache-2.0 | `LICENSE` in this repo |
| TinyASR code and models | Apache-2.0 | Was GPL-3.0 until late December 2026; pin a commit after the change |
| Silero VAD | MIT | Speech detection, shipped with the TinyASR models |

OpenFlow is not affiliated with Wispr Flow or Telegram.
