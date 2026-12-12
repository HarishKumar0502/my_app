# Friday

Android voice assistant for Tamil, English and Tanglish, with a HUD-style interface, a "Hey Friday" wake word
that works on the lock screen, a voice lock, YouTube song playback and an optional on-device AI model.
Built with Kotlin, Jetpack Compose and Room. **You never need Android Studio or the Android SDK on your laptop.**
Every build runs on GitHub Actions.

## Get the APK (no installs)
1. Open the repo on GitHub, then the **Actions** tab, then **Android build**.
2. Every push builds automatically. To start a build by hand: **Run workflow**.
3. When the run is green, open it and download **MyLifeAI-debug-apk** under *Artifacts*.
4. Unzip it on your phone, open the `.apk` and allow "install unknown apps" for your file manager.

Release build: add these repository secrets (Settings, then Secrets and variables, then Actions):
`MYLIFE_KEYSTORE_BASE64`, `MYLIFE_KEYSTORE_PASSWORD`, `MYLIFE_KEY_ALIAS`, `MYLIFE_KEY_PASSWORD`.
Then run the workflow with **build_release** ticked. No signing key is ever stored in the repo.

## First-time setup on the phone (SETUP tab)
1. **Permissions**: allow Microphone, Notifications, "Display over other apps" and (Android 14+) "Full-screen on lock screen".
   Set battery to "No restrictions" (Xiaomi/Vivo/Oppo/Realme: also allow auto-start).
2. **Hey Friday**: download the wake word model (36 MB) and the voice lock model (14 MB), turn on
   "Listen for Hey Friday", then **Train my voice** (say "Hey Friday" three times).
   Adjust Strictness with the "last match" number if it ignores you or wakes for others.
3. **Speech**: language "தமிழ் + Tanglish", engine "Best accuracy" (Google speech service, best Tamil) or "Offline only".
4. **Voice**: pick a voice, speed, pitch; "Install Tamil voice" adds a Tamil TTS voice.
5. **Local AI** (optional, no API key): download Qwen2.5 0.5B (522 MB, 4 GB phones), Qwen3 0.6B 4-bit (347 MB; does not load
   in this version, see the implementation report) or Qwen2.5 1.5B (1.5 GB, 6 GB+), or import a `.task` model.

## Try it
Tap the glowing core, or say **"Hey Friday"** (works with the screen locked):
- `YouTube la Anirudh song podu` / `யூடியூப்ல விஜய் பாட்டு போடு` / `play arabic kuthu` / `spotify la melody songs play pannu`
- `time enna` / `torch podu` / `volume kammi pannu` / `WhatsApp open pannu`
- `Naalaiku morning meeting task add pannu`, then Friday asks *"Tomorrow morning meeting task add pannava?"*, you say `aama`
- `inniki saayangalam 6 manikku medicine remind pannu` / `naalaiku enna task irukku` / `inniki summary sollu`
- `kaalaila 6 manikku alarm vei` / `call 9876543210` (opens the dialer only, never calls by itself)
- Notes (saved only when you say "note"): `note pannu: bike level 2-la park pannirukken` / `milk vaanganum nu note pannu` /
  `en notes kaattu` / `wifi pathi note thedu` / after a call: `call note: Ravi will send the quote`
- Follow-ups: `inniku enna task irukku` then `naalaiku?` / `adha delete pannu` / `thirumba pannu` (do it again)
- Calls (SETUP → Calls, **new, not yet tested on a phone**): while it rings, `Hey Friday, call edu` answers,
  `call cut pannu` declines
- With local AI: free questions, answered in Tanglish (small models make mistakes)

## Privacy: what is stored
Only tasks/reminders, notes you explicitly asked for, settings, your voiceprint and downloaded models, all on the phone.
Conversations, voice commands and AI answers are **never saved**: the chat and the action log live in memory and are
cleared when a conversation ends (voice screen closes or 3 idle minutes) or the app closes. The local AI needs no API key
or account. The model comes from a public Hugging Face repo and runs fully on the phone.

## Honest limits
- Over the lock screen Friday answers, adds tasks, sets reminders, torch, volume, time. Opening YouTube or any other app
  asks for your fingerprint/PIN first: Android does not let apps open on top of the lock screen.
- YouTube may show search results instead of auto-playing the first song; that depends on the YouTube app version.
- Voice lock reduces wakes from other people; it is not a security lock like a fingerprint.
- After a phone restart, open Friday once: Android 14+ does not let a microphone service start at boot.
- Always-on listening uses some battery.
- Calls: Android gives apps no access to the call audio, so Friday cannot talk to callers. It can announce a ringing
  call and answer/decline it when you ask. "Hey Friday" pauses during a call.

## Status
See [docs/PLAN.md](docs/PLAN.md) for the milestone checklist: what works now and what is pending.
Latest milestone, gap analysis and test evidence: [docs/IMPLEMENTATION_REPORT.md](docs/IMPLEMENTATION_REPORT.md).
Model choices for 4 GB RAM phones, with licenses: [docs/MODELS.md](docs/MODELS.md).

## Project layout
```
app/src/main/java/com/mylife/ai/
  nlu/         Tanglish normalizer, rule-based intent parser, strict JSON intent validator (allowlist)
  assistant/   Conversation controller (confirmation flow) and the action executor
  data/        Room database: tasks + explicit notes; in-memory session log (never saved)
  reminders/   AlarmManager reminders, notifications, reboot re-scheduling
  phone/       Flashlight, volume, open app, settings pages, alarm, dialer, incoming calls (fixed Android APIs only)
  voice/       Speech recognizer with automatic fallback, TTS voice selection, one-turn voice session
  wake/        "Hey Friday" (Vosk), voice lock, microphone foreground service, lock-screen voice screen
  llm/         On-device AI (MediaPipe LLM Inference); output still goes through the intent validator
  models/      Model download / import (never bundled in the APK)
  ui/, MainActivity.kt   HUD theme, animated core, screens: Friday, Tasks, Setup
.github/workflows/android.yml   Cloud build: unit tests, lint, debug APK, optional signed release
```
