# Friday voice test report

Rule: nothing is marked complete without evidence. **PASS** = test ran and passed · **PENDING** = needs the owner's phone.

## Milestone 1 (Phase 1 + 2), 2026-12-06

### Automated (GitHub Actions, JVM unit tests) — evidence: run 47658549093, `testDebugUnitTest` green

| Test | Result |
|---|---|
| 10 spec commands, Latin Tanglish text → correct intent (`SpecCommandsTest`) | PASS 10/10 |
| Same commands as Tamil-script text (what a Tamil recognizer writes), 8 commands with Tamil variants | PASS 8/8 |
| English app names in Tamil script map back (யூடியூப் ஸ்பாட்டிஃபை வாட்ஸ்அப் இன்ஸ்டாகிராம் → youtube spotify whatsapp instagram) | PASS |
| "enakku oru reminder set pannu" asks a question instead of guessing | PASS |
| "call my mother" explains contacts are not supported yet and asks for a number | PASS |
| Earlier parser, validator and controller tests | PASS |

These prove the **text understanding** half only.

### On the phone — PENDING

| Area | Status |
|---|---|
| Root cause of error 11 / error 5 confirmed with the diagnostics log | PENDING (share diagnostics from the Speech test screen) |
| ASR comparison: IndicConformer Tamil 120M, Whisper small, Omnilingual 300M, Android on-device | PENDING (record the 10 commands, Run all engines, Share report) |
| Tamil / English / Tanglish recognition results | PENDING |
| CPU / RAM (load time, PSS growth per engine) | PENDING (logged automatically during the run) |
| Speaker verification, wake word false activations, TTS voices, battery, lock screen | Not started (Phases 3–8) |
