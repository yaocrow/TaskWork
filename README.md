# TaskWork

TaskWork is an Android AI-agent client that combines multi-provider chat with accessibility-driven phone control. It can read the current screen, decide the next step, and execute taps, scrolls and text input locally. Offline Mandarin ASR and PP-OCR models are bundled, so screen understanding and voice input do not depend on a cloud round-trip.

**Current release:** `v0.69.0` (`versionCode` 259). This repository contains the buildable source, Gradle wrapper, offline models and third-party notices. Release APKs are distributed separately.

## Download

- [Latest release](https://github.com/yaocrow/TaskWork/releases/latest) — Android APK and SHA-256 checksums.

## Features

- **Multi-provider chat** — OpenAI Chat Completions-compatible APIs, Anthropic Messages, Google Gemini and Ollama; streaming responses, multi-turn context, provider switching and conversation history.
- **Phone control** — accessibility UI tree plus optional screenshots and on-device OCR; the model plans the next action and the app executes it on the device. Interactive tasks go through a preview and explicit confirmation.
- **Independent verification** — completion state and verification evidence are represented separately, so a finished task is not presented as verified unless a verification result exists.
- **Offline voice and OCR** — Mandarin ASR (Vosk) and PP-OCR mobile models are included under `app/src/main/assets/models/`; no first-run model download is required.
- **Attachments** — images, PDF, Word, PPT and Excel documents, plus system share-to-app import.
- **Task records** — recent task records and evidence, with single-record deletion from the home screen and task detail.
- **Long-homework budget** — for homework/quiz/worksheet tasks, action, step and timeout budgets expand from `50 / 60 / 600` to `360 / 360 / 1800` when the user has not changed those defaults.
- **Safety boundaries** — high-risk actions require confirmation by default; coordinate-only taps and controls without readable labels are always kept behind confirmation.

## Build

Requirements:

- JDK 17
- Android SDK 36
- Android Studio or the included Gradle wrapper

Create `local.properties` with your SDK path, or set `ANDROID_HOME`. A release build also needs a keystore; copy `keystore.properties.example` to `keystore.properties` and fill in your own values. Neither file is tracked.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

On Windows use `gradlew.bat`. Release builds are produced with `:app:assembleRelease`; without a keystore the release build remains unsigned.

## Repository layout

```text
app/                         Android app, JVM tests and instrumentation hooks
app/libs/                    Local AARs (Vosk, ONNX Runtime)
app/src/main/assets/models/  Offline ASR and OCR models
demotarget/                  Minimal target app used for local UI verification
docs/                        Architecture, ADRs, feasibility and licensing notes
gradle/                      Gradle wrapper and version catalog
```

The repository intentionally does not track `build/`, `.gradle/`, `.kotlin/`, APKs, logs, local SDK paths, signing keys or `keystore.properties`.

## Verification status

- `:app:testDebugUnitTest`: 145 suites / 1192 cases, 0 failures, 0 errors, 0 skipped.
- `:app:assembleRelease`: succeeded in 11m 56s.
- Release APK: 214,267,468 bytes; SHA-256 `6D098C24AEC73D4709FC799A4106918FBA6C9A096CFEE4E383925DE69C1474A1`.
- The 0.69.0 APK has **not** been installed or regression-tested on a physical device. The long-homework element list and budget changes are covered by JVM tests only.

## Documentation

- [Architecture and decisions](docs/ARCHITECTURE-0.62.md)
- [ADR-001: execution kernel consistency and lifecycle](docs/ADR-001-执行内核一致性与生命周期.md)
- [ADR-002: resumable runs and independent completion verification](docs/ADR-002-通用断点恢复与独立完成复核.md)
- [ADR-003: unified action protocol](docs/ADR-003-统一动作协议.md)
- [ADR-004: confirmation and verification semantics](docs/ADR-004-统一手机任务确认与复核语义.md)
- [Android feasibility audit](docs/ANDROID_FEASIBILITY.md)
- [Source origin and clean-room statement](docs/SOURCE_ORIGIN.md)
- [Licensing review](docs/LICENSING.md)
- [Third-party notices](THIRD_PARTY_NOTICES.md)

## Security and privacy

- Provider API keys are configured at runtime and are not part of this repository.
- `local.properties`, `keystore.properties`, `*.jks`, APKs, build outputs and logs are excluded by `.gitignore`.
- Task evidence and screen captures may contain sensitive on-device content; review before sharing exports.

## License

No open-source license is granted by this repository. The source is published for viewing and review; all rights remain with the author. Third-party components retain their own licenses, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and reviewed in [docs/LICENSING.md](docs/LICENSING.md).

## 中文简介

TaskWork 是一个 Android 手机 AI Agent 客户端：支持多家大模型对话，并通过无障碍读屏、可选截图和本地 OCR 观察屏幕，在本机执行点击、滚动和输入。仓库内置离线中文语音识别与 PP-OCR 模型，开箱即可构建；交互式手机任务在执行前需要预览确认，完成状态与独立复核证据分开呈现。当前版本为 `v0.69.0`（`versionCode` 259），构建与验证情况见上文。