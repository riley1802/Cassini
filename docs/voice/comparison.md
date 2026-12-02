# Jarvis voice: local TTS comparison (Dec 1, 2026)

Pick: **Kokoro-82M, British male voice "George" (bm_george), speed 0.95**, run by sherpa-onnx on the CPU. No graphics card memory used.

| Model | Size | License | Speed | Naturalness number | Jarvis fit | Could I sample it here? |
|---|---|---|---|---|---|---|
| Kokoro-82M | 82M params, 384 MB files | Apache 2.0 | 12.0 s of speech in 3.2 s on 4 cloud CPU cores (measured here); first sentence in 0.62 s | TTS Arena 1478 ±22 (1) | 4 built-in British male voices; George and Fable graded C, Lewis D+, Daniel D (2) | Yes, the 3 clips |
| Qwen3-TTS (0.6B / 1.7B) | 1.7B VoiceDesign file 3.8 GB (3) | Apache 2.0 | 0.2x real time on Apple M4 (1); needs a GPU | none published | Builds a voice from a written description | No, its download host is blocked from my workspace |
| Chatterbox Turbo | 350M | MIT | 1.1x real time on Apple M4 GPU (1) | TTS Arena 1481 ±19 (1) | No British voice; copies a sample voice | No |
| Pocket TTS (Kyutai) | 100M | CC BY 4.0 | about 6x real time on Apple M4 CPU, 2 cores; about 200 ms to first audio (1) | none published | No British voice; copies a sample voice | No |
| Piper | small per-voice files | GPL-3.0 engine | 33.5x real time on Apple M4 (1) | none published | Has en_GB male voices; older design | Not tried |

Sources:
1. yaps.ai, "Best Local TTS Models in 2026", updated Oct 10, 2026. Arena numbers there are from TTS Arena; Kokoro's entry is marked retired.
2. Kokoro's own voice table, VOICES.md in hexgrad/Kokoro-82M (grades reflect training data quality and amount).
3. File listing of Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign on Hugging Face.

## How the clips were made
- Text: "Good evening, Riley. The desktop deployed cleanly four minutes ago, and every check came back green. I've taken the liberty of queuing tonight's episode. Shall I dim the lights?"
- Engine: nixpkgs 26.05 python3Packages.sherpa-onnx 1.12.38 with the sherpa-onnx kokoro-multi-lang-v1_0 model, speaker 26 (bm_george), British lexicon. This is the same route it would take on Nix.
- 1 off: voice only. 2 light: faint chorus shimmer, short metallic room, small presence lift. 3 stronger: adds a slightly detuned double voice, flanger and a longer metallic room. All levelled to -16 LUFS.
- Check: Whisper base.en transcribed all three clips word for word. I can't listen to audio myself, so how they sound is Riley's call.

## What "put it on Nix" would be
- CPU only, zero VRAM on both GPUs.
- Model fetched from the sherpa-onnx GitHub release (fixed hash).
- A small OpenAI-compatible /v1/audio/speech service in nix-forge wrapping sherpa-onnx, with the effect as a setting (off / light / stronger).

## Desktop run, Dec 1 2026 (run 2026-12-01b, same script for both)

Neither model ran on the GTX 1660 SUPER: d1 (llama-server) holds 3070 MiB
there, leaving 2606 MiB free. gpu-vram-guard refused Qwen3-TTS (needs
5500 + 512 MiB) and Chatterbox Turbo (2400 + 512 MiB). Both ran on the CPU
(20 threads, float32). Chatterbox used the Qwen clip as its voice reference.

| Clip | Engine | Time to first sentence ("Good evening, Riley.") | Whole script | Audio length | Slower than real time |
|---|---|---|---|---|---|
| 4-qwen3-tts.mp3 | Qwen3-TTS 1.7B VoiceDesign, CPU | 26.9 s | 370.0 s | 12.4 s | 29.8x |
| 5-chatterbox-turbo.mp3 | Chatterbox Turbo, CPU | 31.1 s | 218.2 s | 11.0 s | 19.9x |

The same Qwen CPU job took 238.9 s (19.3x) in the first run 25 minutes
earlier, so CPU timings moved by about 50% between runs.

Nemotron Speech heard both clips as the script word for word (Qwen's
"queuing" came back as the homophone "cueing").

## Desktop GPU run, Dec 1 2026 (GTX 1660 SUPER, run 2026-12-01d)

d1-2B removed first; the 1660 then had 5676 MiB free (only a 68 MiB llama-server on it). Same script, one model at a time. Chatterbox clones the Qwen clip from this run, so clips 6 and 7 are the same voice.

| Clip | Engine | First sentence | Whole script | Audio | vs real time | VRAM peak |
|---|---|---|---|---|---|---|
| 6-qwen3-tts-gpu.mp3 | Qwen3-TTS 1.7B VoiceDesign, fp16 | 2.36 s | 18.14 s | 10.96 s | 1.66x slower | 4534 MiB |
| 7-chatterbox-turbo-gpu.mp3 | Chatterbox Turbo, fp32 | 0.59 s | 2.90 s | 10.16 s | 3.5x faster | 3360 MiB |

Nemotron Speech heard both word for word ("queuing" both times). Run c (Qwen stopped at 5110 MiB, 10 MiB over a 5100 cap) gave Chatterbox 0.70 s / 3.42 s for 11.44 s with the CPU Qwen clip as its voice.
