# Bubble spike (Phase 4.1)

Status: **needs human — no phone attached**. `adb devices` returned no devices on
2027-01-01, so none of the phone-only questions below have evidence yet. The
agent layers for 4.2 (rules, service, sink, overlay, foreground service) were
built on emulator-testable logic; they do **not** settle this gate.

## Questions (from IMPLEMENTATION.md 4.1)

| # | Question | Evidence |
|---|---|---|
| 1 | Does the armed service keep mic access on Android 14+, app closed, screen on/off for 1 hour? | Not run |
| 2 | Can it insert text on Android 13+ (Accessibility `InputMethod`)? | Not run |
| 3 | Can it insert on Android 9–12 (`ACTION_SET_TEXT`)? | Not run |
| 4 | Battery cost of 8 hours armed and idle? | Not run |

## Method for the human (real phone)

1. Arm the bubble in Settings, enable the accessibility service, close the app.
2. Wait 1 hour (screen on and off), then dictate into WhatsApp, Gmail and Chrome.
3. Record: audio silent or not, insertion correctness and cursor, battery delta
   over 8 hours armed idle.

## Decision

Human gate: build, change, or drop the bubble. Do not mark 4.1/4.2 `done`
until a phone run records the answers above.
