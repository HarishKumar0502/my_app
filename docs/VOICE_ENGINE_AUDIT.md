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

## 7. Phase 2: offline Tamil + English + Tanglish recognition — candidates

Research date 2026-12-06. Numbers are **published/self-reported** (UNVERIFIED here) until the on-phone test runs.
Important: **no open model found was trained on Tamil–English code-switched speech.** Tamil-only models output Tamil script
only (the IndicConformer Tamil export has just 257 Tamil tokens), so "YouTube" comes out as "யூடியூப்". Friday therefore
maps English loan words back after recognition (section 6) instead of trusting the recognizer to keep them.

| Candidate | Licence | Size on phone | Tamil accuracy (published) | Code-switch / English | Android path | Verdict |
|---|---|---|---|---|---|---|
| [lemuralabs/tamil-asr-qwen3](https://huggingface.co/lemuralabs/tamil-asr-qwen3) | Apache-2.0 | 1.7B params; GGUF Q4_K_M 1.11 GB + 0.36 GB projector | FLEURS-ta WER 25.3 / CER 8.0 (best published) | Tamil-only training (~1,475 h); card warns heavy code-mix degrades | Only experimental llama.cpp audio; no sherpa-onnx export of 1.7B; no phone speed published | **Not now**: too heavy and no proven Android route. Re-check later |
| AI4Bharat IndicConformer Tamil 120M ([sherpa-onnx int8](https://huggingface.co/csndhanasekar/sherpa-onnx-indicconformer-ta-int8)) | MIT | 131 MB | FLEURS-ta (100 sent.) WER 33.5 / CER 16.7 | Tamil-only; English words in Tamil script | sherpa-onnx NeMo CTC, offline | **Benchmark #1** (best size/accuracy) |
| IndicConformer 600M multilingual ([Tamil sherpa export](https://huggingface.co/Docglasses-AI/indic-conformer-600m-sherpa-onnx-int8)) | MIT (original repo gated) | 659 MB | FLEURS-ta WER 25.5 / CER 9.3 | 22 Indic languages; English not stated | sherpa-onnx NeMo CTC; ~0.1× real time on Galaxy S25 (Hindi) | Step-up if 120M is not accurate enough |
| Whisper small (multilingual) | MIT | 358 MB (int8) | FLEURS-ta WER 35.2 (Whisper paper) | Trained with English; tends to transliterate/translate code-switch | sherpa-onnx Whisper; Tamil output truncation bug #4209 → Friday pads 2 s silence | **Benchmark #2** (only family that knows English) |
| vasista22/whisper-tamil-small | Apache-2.0 | ~181 MB ggml | self-reported FLEURS WER 9.1 (likely inflated by Whisper normalizer) | Tamil-only fine-tune | whisper.cpp ggml (community); no sherpa-onnx export checked | Candidate for next round (needs whisper.cpp) |
| Meta Omnilingual ASR 300M | Apache-2.0 | 349 MB (int8) | FLEURS-ta (100 sent.) WER 57.9 / CER 17.8 | 1,600 languages incl. Tamil + English | Official sherpa-onnx package | **Benchmark #3** (weak on paper, but multilingual) |
| Android on-device recognizer | phone vendor | 0 (system) | depends on phone; Tamil pack often missing | writes English names in Tamil script for ta-IN | `createOnDeviceSpeechRecognizer`, fed the same recording (Android 13+) | **Benchmark #4** (baseline) |
| Qwen3-ASR-0.6B | Apache-2.0 | 837 MB | Tamil not supported (1.7B: 153% WER) | — | sherpa-onnx | Rejected |
| MMS-1B-all | CC-BY-NC (no commercial use) | 1B | — | — | no sherpa export | Rejected (licence) |
| Vosk | Apache-2.0 | — | no Tamil model | — | — | Rejected |
| Google ML Kit speech | proprietary | — | ta-IN not offered | — | — | Rejected |
| Google online recognizer | proprietary, online | — | — | — | — | Rejected by spec (online) |

### Proposed architecture

```
mic (16 kHz mono, audio focus) ──> VAD/endpoint ──> offline ASR engine (chosen by the on-phone test)
      └─ one owner at a time (wake word / test recorder / command)          │
                                                                          raw text (Tamil script or Latin)
                                                                            │
           language-aware normalizer: Tamil-script loan words -> English (YouTube, Spotify, latest, song…),
           Tanglish spellings -> canonical tokens, Tamil suffixes split (யூடியூப்ல -> youtube + la)
                                                                            │
           intent parser + validator ──> confident? ── yes ──> action (confirmation for sensitive ones)
                                              └── no ──> clarify question ("Edhukku reminder, eppo?")
```

### Device compatibility and cost estimates (to be replaced by measurements)

| Engine | Download | RAM while loaded (estimate) | Speed on mid-range phone |
|---|---|---|---|
| IndicConformer 120M int8 | 131 MB | ~200–300 MB | UNVERIFIED (should be well under real time) |
| Whisper small int8 | 358 MB | ~500–700 MB | UNVERIFIED (expected 1–3 s for a 3 s command) |
| Omnilingual 300M int8 | 349 MB | ~400–500 MB | UNVERIFIED |
| IndicConformer 600M int8 | 659 MB | ~800 MB–1 GB | ~0.1× real time on Galaxy S25; slower on Realme |

The speech test logs real load time and memory growth (PSS) per engine; those numbers replace this table.

## 8. How to produce the evidence (owner's phone)

1. Install the APK from the latest green GitHub Actions run.
2. SETUP → Speech recognition → **Speech test & diagnostics**.
3. Download the three model engines (Wi-Fi; 838 MB in total).
4. Record the 10 commands in your own voice, tap **Run all engines**, then **Share report** (it also includes the
   diagnostics log for errors 5/11) and send it back. The results go into `docs/FRIDAY_VOICE_TEST_REPORT.md`, and the best
   engine becomes Friday's default.

