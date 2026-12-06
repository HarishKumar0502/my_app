# Friday voice engine audit (Phase 1 + Phase 2)

Status legend: **CONFIRMED** = proven by code or a test that ran · **LIKELY** = derived from the code and Android's documented
behaviour, waiting for on-phone evidence · **UNVERIFIED** = from a third-party claim, not tested here.

No phone logs were available for this audit (the developer machine has no Android tools, by design). Everything marked
LIKELY must be confirmed with **SETUP → Speech test → Share diagnostics** on the owner's phone. That screen now records every
recognizer event with the error name, which service was used, and which on-device languages the phone has.

## 1. Existing implementation (v0.2.0)

| Part | Where | What it does |
|---|---|---|
| Command speech recognition | `voice/Voice.kt` `Listener` | Android `SpeechRecognizer`. Mode "best" (old default) = phone's default service (Google, **online**); mode "offline" = `createOnDeviceSpeechRecognizer` (Android 12+). Retries once on some errors. |
| One voice turn | `voice/VoiceSession.kt` | listen → choose best of 5 alternatives → parse → speak reply |
| Wake word | `wake/WakeWord.kt`, `wake/FridayService.kt` | Vosk small Indian-English model, grammar `["hey friday","friday","[unk]"]`, `AudioRecord` 16 kHz mono, `VOICE_RECOGNITION` source (inside Vosk's `SpeechService`), microphone foreground service + partial wake lock |
| Voice lock | `wake/WakeWord.kt` `Voiceprint` | Vosk x-vector of the wake phrase vs. an average of 3 enrolled vectors (cosine) |
| Lock screen | `wake/WakeActivity.kt` | full-screen-intent notification opens a `showWhenLocked` activity, which runs a normal `SpeechRecognizer` turn |
| Understanding | `nlu/*` | normalizer (Tanglish + Tamil script → canonical tokens) + rule parser + strict JSON validator |
| Speech output | `voice/Voice.kt` `Speaker` | Android system TTS; Tamil voice only if the phone has one installed |

Audio details: the command recognizer records its own audio inside the recognition service (Friday cannot set the sample
rate or channel). The wake word records 16 kHz, mono, PCM-16 through Vosk. Before this audit **no audio focus** was
requested, so music/YouTube kept playing into the microphone during a command.

## 2. Root cause of error 11 (`ERROR_SERVER_DISCONNECTED`)

Android sends 11 when the connection to the recognition **service process** is lost (the service crashed, was killed, or
unbound). It exists only on Android 12+ and is the typical failure of the **on-device** recognizer.

- v0.1.0 used `createOnDeviceSpeechRecognizer` for *every* turn on Android 12+, with no fallback. **CONFIRMED** (git history).
- On phones without Google's on-device speech component or without the language pack (Tamil `ta-IN` is not offered as an
  on-device pack on many phones), that service fails to serve the request and the connection drops → error 11. **LIKELY**.
- In v0.2.0 error 11 still appears in "Offline only" mode; the code then retried with the online Google service, which the spec
  now forbids.

Evidence to collect: the diagnostics screen prints "On-device Tamil: INSTALLED / downloadable / NOT OFFERED" (Android 13+)
and the exact error sequence.

## 3. Root cause of error 5 (`ERROR_CLIENT`)

5 means "the client (Friday) used the recognizer in a wrong state". Three code paths in v0.2.0 produce it:

1. **Friday's own cancel was shown as an error. CONFIRMED in code, LIKELY the main cause.** Tapping the core while listening
   called `SpeechRecognizer.cancel()`; Google's service answers a cancel with `onError(5)` on many versions, and v0.2.0 spoke
   "Speech error (5)". *Fixed:* cancels are now marked, logged as "after our own cancel: ignored", and not spoken.
2. **Two recognizers at once. CONFIRMED in code.** The main screen and the lock-screen screen each owned a `Listener`; if both
   were alive, the second session hit a busy/disconnected service (5 or 8). *Fixed:* one `Listener` for the whole app
   (`FridayBrain.listener`); a new turn always destroys the previous recognizer first.
3. **Calls after the service died. LIKELY.** After error 11 the dead connection makes the next call fail with 5
   ("not connected"). v0.2.0 recreated the recognizer per turn, which limits but does not remove this.

The previous retry logic was bounded (one retry), not infinite. It is kept bounded, and every retry is now logged.

## 4. Other findings

| Finding | Status | Change in this milestone |
|---|---|---|
| Default mode used Google's online service, the spec forbids online speech | CONFIRMED | default is now "Offline only"; the online option stays visible as an explicit opt-in until an offline Tamil engine passes the test |
| No audio focus: music played into the mic | CONFIRMED | `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` with `USAGE_ASSISTANT` during a turn |
| Wake-word recorder and command recognizer could overlap | LIKELY (timing) | test recorder and main mic pause the wake service first; one app-wide recognizer |
| `EXTRA_SPEECH_INPUT_*_SILENCE_LENGTH` extras are ignored by most services | CONFIRMED (Android docs: "may be ignored") | kept; harmless |
| Error messages were spoken with raw numbers | CONFIRMED | diagnostics log shows names (e.g. `11 SERVER_DISCONNECTED`) |
| Realme/ColorOS battery manager kills background services | LIKELY (vendor behaviour) | guidance stays in Setup; to be tested in Phase 8 |

## 5. Model limitations of the current engines

- **Android/Google on-device recognizer**: language packs vary per phone; Tamil is often missing. It cannot be bundled or
  controlled by the app. With `ta-IN` it writes English app names in Tamil script ("யூடியூப்"), so Friday must map them back.
- **Google online recognizer**: best Tamil accuracy in practice but sends audio to Google, so it is not allowed by the spec.
- **Vosk small en-IN (wake word)**: English-only. Fine for "Hey Friday", useless for Tamil commands.

## 6. Understanding pipeline (text) — tested

The 10 spec commands are covered by `app/src/test/.../SpecCommandsTest.kt` in two forms each: Latin Tanglish (what an
English/Tanglish recognizer writes) and Tamil script (what a Tamil recognizer writes). Changes:

- English loan words in Tamil script go back to English: யூடியூப் → youtube, ஸ்பாட்டிஃபை → spotify, லேட்டஸ்ட் → latest, சாங்ஸ் → song.
- `YouTube-la` / `யூடியூப்ல` suffixes are split off; `ezhuppu`/எழுப்பு = wake me (alarm); `konjam`/கொஞ்சம் ignored.
- New `clarify` result: "enakku oru reminder set pannu" (no what/when) and "call my mother" (contacts not supported yet)
  make Friday **ask**, instead of guessing or failing silently.

These tests prove the text half only. Speech recognition accuracy needs real recordings → section 7.

<!-- PHASE2 -->
