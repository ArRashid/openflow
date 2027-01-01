# Privacy Policy — OpenFlow

OpenFlow is an offline-first voice dictation app. This policy describes what
stays on your device and what leaves it, matching RULES.md P1–P12.

## Data collected

- **None by default.** Dictation, language packs, dictionary and snippets are
  stored only on your device (`noBackupFilesDir`). No analytics, advertising,
  or tracking SDKs are included.
- **Microphone audio** is processed on-device by the TinyASR recogniser and is
  never transmitted, logged, or written to disk.
- **Transcripts** are not logged. Logs contain states, counts and reasons only.

## When data leaves the device

- **Pack downloads** fetch model files from Hugging Face (`resolve/<pinned
  revision>/models/…`), SHA-256-verified before install. No account, key or
  transcript is sent.
- **Optional polishing** sends the text you choose to the URL you configure
  yourself, only after a consent step; the exact address is shown before you
  confirm. Polishing is off by default and stays off unless you enable it.

## Retention

- Packs and dictionary entries persist until you delete them.
- History, if enabled, is stored on-device only and can be cleared from Settings.

## Your controls

- Delete any pack, dictionary entry, snippet or history item at any time.
- Turn detection and polishing off in Settings; both default to off.
