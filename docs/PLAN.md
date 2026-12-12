# MyLife AI: implementation plan and checklist

Legend: [x] done and tested · [~] code written, waiting for its first CI build or phone test · [ ] pending

## Milestone 1: foundation (this commit)
- [~] Gradle project (Kotlin 2.0.21, AGP 8.5.2, Compose, Room, minSdk 26 / Android 8.0)
- [~] GitHub Actions: unit tests, Android Lint, debug APK artifact, manual run, signed release from secrets
- [x] Tanglish/Tamil/English normalizer (Latin and Tamil-script variants)
- [x] Rule-based intent parser: add/list/complete/delete task, daily summary, alarm, flashlight, volume, open app, settings page, dialer, erase data, yes/no
- [x] Strict JSON intent validator: intent allowlist, per-intent parameter allowlist, value checks (ready for LLM output)
- [x] Spoken confirmation for sensitive actions (add task, delete, alarm, dialer, erase all)
- [x] 18 JVM unit tests, run locally with the Kotlin 2.0.21 compiler: all pass
- [~] Room storage: tasks (category, priority, due time, repeat, done/history) and a local action log
- [~] Reminders: AlarmManager + notifications, re-armed after reboot; daily/weekly repeat creates the next occurrence
- [~] Phone actions: flashlight, media volume, launch app by name, settings pages, alarm, dialer
- [~] Voice: mic button, Android on-device recognizer (Android 12+), system TTS replies
- [~] Screens: Assistant chat, Tasks with search/history, Setup & privacy (permissions, battery guidance, erase data, action log)
- [ ] First green CI build (Android code has not been compiled yet; the APK only exists once Actions passes)

## Milestone 2: wake word + offline speech (whisper.cpp, sherpa-onnx)
- [ ] whisper.cpp built for arm64-v8a/armeabi-v7a through CMake in CI, JNI bridge
- [ ] sherpa-onnx keyword spotter for "Hey MyLife" (prebuilt Android AAR/so)
- [ ] Microphone foreground service (type `microphone`) with a persistent "listening" notification and a stop button
- [ ] Battery/background guidance per manufacturer; restart only where Android allows
- [ ] Model manager: download or import model files into app storage with SHA-256 check (never inside the APK)

## Milestone 3: local LLM + life management extras
- [ ] llama.cpp JNI with GBNF grammar forcing intent JSON; output still goes through IntentValidator
- [ ] On-device benchmark screen (RAM, tokens/s) to choose 0.5B or 1.5B model
- [ ] Calendar integration (CalendarContract), daily/weekly schedule view, spoken weekly summary
- [ ] Edit task by voice ("meeting time 10 manikku maathu")
- [ ] Backup/restore to a user-chosen file (Storage Access Framework), no cloud
- [ ] Brightness (WRITE_SETTINGS permission flow)

## Milestone 2b: offline assistant hardening (2026-12-12, see IMPLEMENTATION_REPORT.md)
- [x] No stored conversation: `action_log` table dropped (migration 1→2), in-memory log, session cleared on end/idle (unit tests)
- [x] Explicit notes: save / list / search by voice, call notes (unit tests); [~] Room migration on a real install
- [x] Follow-ups: it/adhu, "naalaiku?", again, note question (unit tests)
- [x] Fuzzy command words and installed-app matching (unit tests)
- [x] Verified replies: task/note read back, volume before/after, torch errors
- [~] Incoming calls: ringing/in-call state, announce, answer/decline by voice (needs phone test)
- [ ] Smaller 4-bit model: Qwen3-0.6B int4 (347 MB). Phone test: does NOT load in MediaPipe (HF tokenizer); needs the LiteRT-LM SDK
- [x] Local AI can never answer/decline calls or erase data (unit test)

## Milestone 4: optional advanced control
- [ ] Notification reading via NotificationListenerService (only after the user grants access)
- [ ] Optional Accessibility Service for user-directed steps in other apps (not every app screen can be controlled)
- [ ] Contact lookup for "Amma-ku call pannu" (READ_CONTACTS), always via the dialer, with confirmation
- [ ] Instrumented tests (Room, receivers) on a CI emulator
- [ ] Tamil TTS voice tested on real phones and documented
