# Offline models for a 4 GB RAM phone

On a 4 GB phone, Android and other apps already use 2 to 2.5 GB, so MyLife AI should keep its total
model memory near **1 GB**. Models are **never bundled in the APK**. The app downloads or imports them
in milestone 2. All numbers below are approximate and must be confirmed with the on-device benchmark.
Check each license on the source page before shipping: licenses can change.

| Job | Default for 4 GB | Better (6 GB+) | File size | RAM in use | License | Source |
|---|---|---|---|---|---|---|
| Wake word "Hey MyLife" | sherpa-onnx KWS zipformer (gigaspeech, ~3M params), custom keyword via keywords file | same | ~15 MB | ~30 MB | Apache-2.0 | github.com/k2-fsa/sherpa-onnx (releases: kws-models) |
| Speech to text | whisper.cpp `ggml-base` multilingual, q5_1 | `ggml-small` q5_1 | ~60 MB / ~190 MB | ~200 MB / ~500 MB | MIT (code and OpenAI weights) | huggingface.co/ggerganov/whisper.cpp |
| Understanding (fallback only) | Qwen2.5-0.5B-Instruct GGUF Q4_K_M | Qwen2.5-1.5B-Instruct GGUF Q4_K_M | ~400 MB / ~1 GB | ~600 MB / ~1.3 GB | Apache-2.0 | huggingface.co/Qwen |
| Speech output | Android system TTS (English-India voice for Tanglish; Tamil voice if installed) | sherpa-onnx VITS/Piper voice | 0 (built into phone) | small | phone vendor | Phone settings, Text-to-speech |

## Why this mix fits 4 GB
- Most commands never touch the LLM: the rule-based Tanglish parser handles them in under a millisecond.
  The LLM loads only when the parser says "unknown", then unloads after idle time.
- whisper `base` is the largest Whisper model that stays fast on mid-range phones. **Its Tamil accuracy is limited**;
  `small` is clearly better for Tamil but needs about 500 MB. Users will be able to choose.
- Qwen2.5 0.5B/1.5B handle mixed Tamil-English text acceptably for intent JSON when output is forced with a llama.cpp grammar.
  Qwen2.5-3B is **not** Apache-2.0 (Qwen research license) and is too large for 4 GB anyway.

## Tamil voice output: not yet verified
Google's "Speech Services" offers a downloadable offline Tamil voice on many phones, but it is the phone's engine, not ours.
Some open Tamil TTS models (e.g., Meta MMS) are **CC-BY-NC (non-commercial)**. This still needs testing on real phones
before the README can claim a working Tamil voice (milestone 4 checklist).

## What ships today (2026-12-12)
- Local AI default: `litert-community/Qwen2.5-0.5B-Instruct` q8 `.task` (522 MB), MediaPipe LLM Inference, public, no token.
- Lightest option: `litert-community/Qwen3-0.6B-int4` `qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm`
  (347 MB, 4-bit, Apache-2.0). Does NOT load in MediaPipe (phone-tested), so it needs the LiteRT-LM SDK. See IMPLEMENTATION_REPORT.md section 6.

