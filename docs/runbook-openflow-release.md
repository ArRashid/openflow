---
title: runbook-openflow-release
status: draft
author: OpenFlow maintainers
lastupdate: 2027-01-01
reviewby: 2027-07-01
system: OpenFlow
tags: [runbook, release, github, f-droid, signing]
---

# Publish an OpenFlow version

A tag `v<version>` makes GitHub build, sign and publish `OpenFlow-<version>.apk`.

## Steps

| # | Step |
|---|---|
| 1 | In `app/build.gradle.kts`, raise `versionName` and `versionCode` (the code must always go up) |
| 2 | Write `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (500 characters at most) and a section in `CHANGELOG.md` |
| 3 | `./gradlew lint test`, then try a release build on a phone: R8 runs only in release builds |
| 4 | Commit, `git tag v<version>`, `git push origin main v<version>` |
| 5 | Check with `gh run watch`, then `gh release view v<version>` |
| 6 | F-Droid updates itself within a day. To do it at once, run the pipeline at https://gitlab.com/ArRashid/fdroid |

## Signing

| Item | Where |
|---|---|
| Key (alias `openflow`) and password | `openflow-release.keystore` and `openflow-release.password.txt` in `~/Android/keys` |
| Backup | Both files in the private repo `ArRashid/signing-keys` |
| CI secrets | `OPENFLOW_KEYSTORE_BASE64`, `OPENFLOW_KEYSTORE_PASSWORD` |
| Certificate SHA-256 | `670209c2a41a1418e504a9b01021e6c1852e2abb3441812f5e13288818515b50` |

If the key or password is lost, no installed phone can be updated again. Never replace this key.

## Rules

- Never change the app ID `io.github.arrashid.openflow`.
- Never rebuild or replace a published version. Publish a higher one.
- Rollback: `gh release delete v<version> --cleanup-tag`. Phones that already updated need a higher version.
