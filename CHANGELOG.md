# Changelog

All notable changes to OpenFlow are documented here. The format is based on Keep a Changelog.

## [0.0.0] — 2026-12-31 (Phase 0.1 scaffold)

### Added
- Gradle 9.9.4 wrapper + version catalogue (`gradle/libs.versions.toml`): AGP 9.5.3, Kotlin 2.5.0, JUnit 6.1.3. All versions pinned; no dynamic versions.
- Module graph per ARCHITECTURE.md (RULES.md):
  - `:dictation` (anchor; no project dependencies — enforced by unit test)
  - `:text` (pure JVM Kotlin; no `android.*` imports — enforced by unit test)
  - `:asr`, `:data`, `:llm`, `:ime`, `:bubble` (Android library; all wire `api()`/`implementation` of `:dictation`)
  - `:app` — empty launcher Activity showing "OpenFlow". No Compose yet.
- `.gitignore`, `LICENSE` (Apache-2.0), `NOTICE`, `.github/workflows/ci.yml` (lint + test + build).
- Dependency-check unit tests: `:dictation` for "no project dependencies", `:text` for "no android imports".

### Changed
- None yet.
- Phase 0.2 (TinyASR build, models, JNI) is blocked on model downloads and a real phone.

## [Unreleased]

- None.

<!-- Maintained by maintainers on the same PR that touches the artifact they change. -->
