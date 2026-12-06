# MyLife AI

Offline Android voice assistant for Tamil, English and Tanglish. Built with Kotlin, Jetpack Compose and Room.
**You never need Android Studio, Flutter or the Android SDK on your laptop.** Every build runs on GitHub Actions.

## Get the APK (no installs)
1. Open the repo on GitHub, then the **Actions** tab, then **Android build**.
2. Every push builds automatically. To start a build by hand: **Run workflow**.
3. When the run is green, open it and download **MyLifeAI-debug-apk** under *Artifacts*.
4. Unzip it on your phone, open the `.apk` and allow "install unknown apps" for your file manager.

Release build: add these repository secrets (Settings, then Secrets and variables, then Actions):
`MYLIFE_KEYSTORE_BASE64`, `MYLIFE_KEYSTORE_PASSWORD`, `MYLIFE_KEY_ALIAS`, `MYLIFE_KEY_PASSWORD`.
Then run the workflow with **build_release** ticked. No signing key is ever stored in the repo.

## Try it
Assistant tab: press the mic, or type.
- `Naalaiku morning meeting task add pannu`, then MyLife asks *"Tomorrow morning meeting task add pannava?"*, you say `yes`, and it replies *"Task saved."*
- `inniki saayangalam 6 manikku medicine remind pannu`
- `naalaiku enna task irukku` / `inniki summary sollu`
- `meeting mudinjiduchu` / `meeting task delete pannu`
- `torch podu` / `volume kammi pannu` / `WhatsApp open pannu` / `bluetooth settings open pannu`
- `kaalaila 6 manikku alarm vei` / `call 9876543210` (opens the dialer only, never calls by itself)

## Status
See [docs/PLAN.md](docs/PLAN.md) for the milestone checklist: what works now and what is pending.
Model choices for 4 GB RAM phones, with licenses: [docs/MODELS.md](docs/MODELS.md).

## Project layout
```
app/src/main/java/com/mylife/ai/
  nlu/         Tanglish normalizer, rule-based intent parser, strict JSON intent validator (allowlist)
  assistant/   Conversation controller (confirmation flow) and the action executor
  data/        Room database: tasks + local action log
  reminders/   AlarmManager reminders, notifications, reboot re-scheduling
  phone/       Flashlight, volume, open app, settings pages, alarm, dialer (fixed Android APIs only)
  voice/       Speech input/output (milestone 1: Android on-device recognizer + system TTS)
  ui/, MainActivity.kt   Compose screens: Assistant, Tasks, Setup & privacy
.github/workflows/android.yml   Cloud build: unit tests, lint, debug APK, optional signed release
```
