# Friday: offline-first assistant, implementation report (milestone 2)

Date: 2026-12-12 · Branch: `friday-offline-assistant`

Rule: nothing is marked complete without evidence. **PASS** = ran and passed · **BUILT, NOT RUN** = code compiles but
was not run on a phone · **PENDING** = needs CI or the owner's phone.

## 0. Facts that shaped this work

- **Friday is Kotlin + Jetpack Compose + Room, not Flutter.** The brief said Flutter, but it also said "do not rebuild".
  So the existing native app was improved, not ported.
- **OpenUltron** (github.com/codeWithNitish01/OpenUltron) is a Windows Python/Tauri app. Its default "brain" is cloud models
  (NVIDIA / OpenRouter keys). Only its Ollama fallback (`qwen3.5:2b`) runs without a key. What Friday borrows is the
  **design**: instant rule-based commands, a small quantized local model only as a fallback, an offline wake word, and
  confirmation before risky actions. Friday already had that shape. This milestone fixes the gaps around it.
- **The local AI needs no API key and no account.** The default model is
  `litert-community/Qwen2.5-0.5B-Instruct` (q8, 522 MB, Apache-2.0). It is downloaded from a public Hugging Face repo with
  no token (checked 2026-12-12: `gated: false`, HTTP 200 without login). It runs on the phone with MediaPipe LLM
  Inference, loads only when the rules do not understand, and unloads after 2 idle minutes.
- This laptop has no Android SDK and no phone attached (by design: all builds run on GitHub Actions). Device steps
  (7, RAM, battery, screen-off, airplane mode) are **PENDING**. No numbers are invented here.

## 1. Gap analysis (before this milestone)

| Requirement | Before | Now |
|---|---|---|
| Do not store conversations or AI answers | **Violated**: Room table `action_log` stored every command → reply and `"local AI answered: <text>"` on disk | Table dropped by migration 1→2. The log is in memory only (`SessionLog`), and AI answer text is never logged |
| Clear temporary context when the interaction ends | Chat and pending yes/no lived for the whole process | `FridayBrain.endSession()` runs when the lock-screen voice screen closes, after 3 idle minutes, and on erase. The controller forgets the pending action, follow-up context and recent turns |
| Explicit notes, retrieve by voice | Missing | `save_note` / `find_notes` / `list_notes`, a `notes` table, notes on the Tasks screen with delete |
| Command variants (Open YouTube / YouTube open pannunga / Friday …) | Worked for exact words | Same, plus fuzzy correction of misheard command words and fuzzy app-name matching against installed apps |
| Follow-up commands | Only yes/no | "adha delete pannu" (it = last task), "naalaiku?" after a task list, "thirumba pannu" (again), note question → next sentence is the note. The local AI gets the last 2 turns (memory only) |
| Never report success without verifying | "Task saved." without checking; torch/volume assumed success | Task and note are read back from the database. Volume compares before/after. Torch reports camera errors. Complete/delete are re-checked. App launch was already checked via `ActivityNotFoundException` |
| Call detection / answer | Missing | `CallMonitor`: ringing / in-call state, optional spoken announcement, "call edu" answers, "call cut pannu" declines. The wake word pauses during a call. "call note: …" saves a call note |
| Wake-word sensitivity | Present (voice-lock strictness slider) | Unchanged |
| Local model knows today's date (for "naalaiku") | No (prompt had no date) | Current date/time is in the prompt |
| Model-guessed notes | n/a | A note guessed by the local AI is confirmed first, so nothing the user did not clearly ask for is stored |

## 2. Existing features retained (unchanged code paths)

Rule parser for tasks, alarms, torch, volume, open app, settings, dialer, media and time. Strict JSON validator.
Confirmation flow. Room tasks with reminders re-armed after reboot. Vosk "Hey Friday" + voice lock + lock-screen voice
screen. Speech diagnostics and ASR test screen (sherpa-onnx engines). Model downloads. HUD UI. CI workflow.

## 3. Files

Modified: `AndroidManifest.xml`, `FridayBrain.kt`, `MainActivity.kt`, `assistant/AppActionExecutor.kt`,
`assistant/AssistantController.kt`, `data/Database.kt`, `data/TaskRepository.kt`, `llm/LocalLlm.kt`,
`nlu/AssistantIntent.kt`, `nlu/IntentValidator.kt`, `nlu/RuleBasedIntentParser.kt`, `nlu/TanglishNormalizer.kt`,
`phone/PhoneActions.kt`, `settings/FridaySettings.kt`, `ui/MainViewModel.kt`, `wake/FridayService.kt`, `wake/WakeActivity.kt`.

New: `nlu/Fuzzy.kt` (edit distance), `nlu/AppMatcher.kt` (installed-app matching), `data/NoteSearch.kt` (offline note
search), `data/SessionLog.kt` (memory-only log), `phone/CallMonitor.kt` (call state, answer, decline).

New tests: `nlu/FridaySpecVariantsTest.kt`, `nlu/NoteParsingTest.kt`, `data/NoteSearchTest.kt`,
`assistant/FollowUpAndSessionTest.kt`.

New permissions: `READ_PHONE_STATE`, `ANSWER_PHONE_CALLS`. Both are asked for only from SETUP → Calls.

## 4. Android limits (blocked or partly supported)

| Feature | What Android allows | Friday does |
|---|---|---|
| Talking to the caller / hearing the call | Third-party apps get **no access** to cellular call audio. Only the system dialer or a default-dialer `InCallService` can, and even that gets no downlink audio | Nothing. No "AI answers your calls" |
| Answer / decline | `TelecomManager.acceptRingingCall()` / `endCall()` with `ANSWER_PHONE_CALLS` (both deprecated in API 29, still work for non-dialer apps per docs; must be confirmed on the phone) | Only when the user says so, and only after checking the call state really changed |
| Caller name or number | Needs `READ_CALL_LOG` | Not requested; announcement says "Call varudhu" only |
| Speakerphone during a cellular call | Not reliably controllable by a third-party app on Android 12+ | Not implemented |
| Wake word during a call | Android gives the mic to the call (others record silence) | Wake word pauses in a call and resumes after |
| Opening apps over the lock screen | Not allowed | Asks for fingerprint/PIN first (existing) |
| Wake word after reboot (Android 14+) | Microphone service cannot start at boot | Open Friday once (existing) |
| Screen-off listening | Works only as a foreground service with a notification. Some OEMs kill it unless battery is "No restrictions" | Existing guidance in SETUP |

## 5. Build and test results

### Automated (this laptop, Kotlin 2.2.21 compiler + JUnit 4.13.2, JDK 25): PASS

`67 tests, 0 failures`. That is the earlier 39 plus 28 new:
- the four "open YouTube" variants from the brief, plus "hey friday youtube thora", all give `open_app youtube`
- misheard words: "yutube", "flashlite", "volum", "tommorow" are understood. "hair cut" and names are not rewritten
- answer / decline call phrases. "call 98…" still opens the dialer. "hair cut remind pannu" is still a task
- notes: save (with colon, with "nu note pannu", English "take a note", Tamil script), call notes, list, search,
  "note pannu" with no text asks what to note, "remind" stays a task, validator allowlist
- note search ranks by matched words and tolerates small spelling differences
- follow-ups: it = last added or only listed task, "it" with no context asks, "naalaiku?" after a list,
  "thirumba pannu", note question → next sentence, cancel
- session: reset forgets pending, last task, last action and turns. Memory is bounded to 3 turns. AI answer text never
  reaches the log. A model-guessed note needs confirmation

### Compile check against real Android libraries (android-34 `android.jar`, Room 2.6.1, MediaPipe 0.10.24, androidx.core): PASS for changed non-UI code

`nlu/*`, `assistant/*`, `data/*`, `phone/*` (incl. `CallMonitor`), `llm/LocalLlm.kt`, `settings/*` and
`FridayBrain.kt` compile with no errors. The Compose screens (`MainActivity`, `MainViewModel`), `FridayService` and
`WakeActivity` need the full Gradle build: **PENDING (CI)**.

### PENDING: CI and phone

| # | Test from the brief | Status |
|---|---|---|
| 1–2 | Hey Friday activation, pronunciations | PENDING (phone) |
| 3 | Tamil and Tanglish commands (text half) | PASS (unit tests). Speech half PENDING (phone) |
| 4 | App launching by voice | Matching logic PASS (unit tests). Launch PENDING (phone) |
| 5 | Alarm and reminder creation | Parsing PASS. Real alarm/reminder PENDING (phone) |
| 6 | Note creation and retrieval | Parsing/search/flow PASS. Room migration 1→2 on an existing install PENDING (phone) |
| 7 | Follow-up commands | PASS (unit tests) |
| 8 | Screen-off wake word | PENDING (phone) |
| 9 | Airplane mode | PENDING (phone). By design no core feature uses the network: rules, Room, Vosk, MediaPipe and on-device speech are local. The Google online recognizer is an explicit opt-in |
| 10 | Memory and battery | PENDING (phone). Speech test screen logs PSS per engine. LLM measurement still needs a benchmark run |
| 11 | Conversation data not stored | Code: no table, no file, no prefs hold chat/commands/AI text (PASS by inspection + tests). On-phone check: PENDING |
| 12 | Permissions and call limits | Documented above. Answer/decline PENDING (phone) |

## 6. Smaller model option ("quantize more"), next step, not done

`litert-community/Qwen3-0.6B-int4`: `qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm`, **347 MB** (4-bit). It is
smaller than the current 522 MB q8 model and a newer model family, Apache-2.0 and not gated. It needs the **LiteRT-LM**
runtime (`com.google.ai.edge.litertlm:litertlm-android`), not MediaPipe. Every LiteRT-LM release needs Kotlin ≥ 2.2
(the project is on 2.0.21), ships arm64 only, and pulls in litert 2.4 + coroutines 1.11. That is a toolchain upgrade
that can only be verified in CI, so it was left out of this milestone on purpose.
