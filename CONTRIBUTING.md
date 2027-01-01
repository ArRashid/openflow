# 🧩 Contributing to OpenFlow

> Everybody can help: code, language checks, tests on real phones, or a clear bug report.

1. Open an issue first for a new feature. Small fixes need none.
2. Fork, then branch from `main`: `feat/`, `fix/`, `docs/` or `chore/`.
3. Use Conventional Commits.
4. Open a pull request.

## 📋 Before you open a pull request

| Check | How |
|---|---|
| Tests, lint and build pass | `./gradlew test lint assembleDebug` |
| Privacy rules hold | Read [RULES.md](RULES.md): no audio, text or keys in logs or test names |
| Tried on a phone, if it touches the keyboard or microphone | Name the phone in the pull request |

Never commit keystores, API keys, `local.properties` or model files.

## ⚖️ Licence of your work

By opening a pull request you agree that your work is published under Apache-2.0.
