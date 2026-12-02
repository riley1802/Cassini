# ASR + vision models for the NixOS desktop (research, Dec 1 2026)

Read-only research. Nothing installed, no repo changed.

## The three picks

1. **Granite Speech 5.0 2B + LFM3-VL-2B, both on llama.cpp** (my pick): one runtime, both in nixpkgs' llama.cpp, best GUI/screenshot score, about 6 GB of 12 GB VRAM.
2. **Fluid Speech Pro (parakeet.cpp) + LFM3-VL-2B**: most accurate and fastest ASR, lightest on VRAM, but parakeet.cpp isn't in nixpkgs, so you'd package it yourself.
3. **Granite Speech 5.0 2B + Qwen3.5-4B, both on llama.cpp**: stronger all-round vision (multi-turn, reasoning, Apache license), heaviest, about 7.5 GB.

## Your hardware, as the config shows it

- GTX 1660 SUPER, 6 GB (Turing). Today it runs Spark-X2.6-4B (modules/services/spark.nix, 32k ctx). Flash attention works on it.
- RTX 3050, 6 GB. Drives the Plasma desktop (KWin pinned to it, ~0.9 GiB used). lessons.md: Kokoro + LFM3-Omni + desktop OOM'd this card before, so keep its load small.
- Intel iGPU does Jellyfin transcodes (not 3050 NVENC). Immich ML runs on CPU, so it needs no VRAM.
- 32 GB RAM. Models load through mmap; each service needs a few GB of RAM at most.

## Combo 1: Granite Speech 5.0 2B + LFM3-VL-2B (llama.cpp for both)

| | ASR on 3050 | Vision on 1660 |
|---|---|---|
| Model | ibm-granite Granite Speech 5.0 2B, Q8_0 GGUF (1.96 GB) + mmproj f16 (1.16 GB) | LiquidAI LFM3-VL-2B, Q8_0 (1.85 GB) + mmproj F16 (379 MB) |
| VRAM (est.) | ~3.5 GB, so ~4.4 GB with the desktop | ~2.8 GB at 8k ctx |
| Quality | Open ASR Leaderboard v1.17.0 (Nov 26 2026): 6.68% avg WER, Apache 2.0 | GUI understanding 83.1 thinking / 81.5 no-think (vendor numbers), best in its class |
| Notes | EN FR DE ES PT JA; clips up to ~2 min each | 128K ctx, thinks by default, built for app screens; card says not for long multi-turn reasoning; LFM Open License (not Apache) |

- Serving: nixpkgs llama-cpp is build 12359, newer than LFM3-VL's minimum (b11960) and Granite's GGUF (b11669). Build it with cudaSupport. OpenAI API: /v1/chat/completions with image_url or input_audio; /v1/audio/transcriptions was merged into llama.cpp in April 2026 (PR #21863).
- Nix: the nixpkgs services.llama-cpp module runs only one instance, so two units of your own in the spark.nix style (one per GPU, pinned by UUID) are the clean way.
- If the 3050 feels tight: Granite Q4_K_M (1.14 GB) saves ~0.8 GB; its WER at Q4 isn't published.

## Combo 2: Fluid Speech Pro + LFM3-VL-2B

- ASR: Fluid Speech Pro (Nov 2026, Parakeet TDT 0.6B v3 base): 6.06% WER, RTFx 3,690 on the leaderboard, 25 European languages, CC-BY-4.0. GGUF q8_0 941 MB for parakeet.cpp; ONNX for sherpa-onnx.
- Runtime: parakeet.cpp (mudler) v0.5.0 (Aug 2026), CUDA build flag, Turing (sm_75) supported, parakeet-server gives OpenAI /v1/audio/transcriptions. Limits: WAV uploads only, one request at a time, one model. Not in nixpkgs: you'd write a derivation. sherpa-onnx (1.13.8 in nixpkgs, cudaSupport flag) is the packaged alternative, but its OpenAI-style server wasn't checked.
- VRAM (est.): ~1.5 GB on the 3050, so the most headroom of the three.
- Vision as in combo 1.

## Combo 3: Granite Speech 5.0 2B + Qwen3.5-4B

- Vision: Qwen3.5-4B (Mar 2026, Apache 2.0). Q4_K_M 2.74 GB + mmproj Q8_0 367 MB (ggml-org). GUI 81.1, average 73.4 vs LFM3-VL-2B's 71.4; doc/OCR 84.3. Better at multi-turn and reasoning about what to do next.
- VRAM (est.): ~3.8 to 4.2 GB on the 1660 at 8k ctx; fits with ~1.5 GB spare. Optional MTP drafter (436 MB) for speed.
- ASR as in combo 1.

## Ruled out

- Whisper large-v3-turbo (whisper.cpp 1.9.5 in nixpkgs): 8.75% WER, clearly behind.
- Qwen3-ASR / Rumble-2-Flash: good numbers but served through vLLM/transformers, not llama.cpp.
- Gemma 4 E2B/E4B, MiniCPM-V 4.7: weak on GUI tasks.
- Qwen3-VL-2B/4B: replaced by Qwen3.5.
- Ollama: you prefer llama.cpp.

## Couldn't verify

- Speed on the 1660 and 3050: no published numbers for these cards. Leaderboard speeds are on datacenter GPUs. My estimate: ASR well faster than real time; vision a few seconds per screenshot for the 2B, slower for the 4B.
- VRAM figures are file sizes plus my estimate for context and CUDA overhead, not measurements.
- Vision scores are LiquidAI's own table.
- One page (am-i-openai-compatible) still lists llama.cpp audio transcription as missing; the merged PR says otherwise.

## Things that clash with the current config

- Spark-X2.6-4B uses the 1660 today. You said the desktop only gets ASR + vision. Whether Spark goes, or vision shares the 1660 with it, is your call. Spark at 32k ctx plus a vision model won't both fit.
- Your pinned llama.cpp fork (XHToken, for Spark's drafter) is too old for LFM3-VL. The new services would use nixpkgs' llama-cpp as a second package.
- The plan file wasn't updated in this research.

## Sources

- Open ASR Leaderboard v1.17.0 (Hugging Face, Nov 26 2026)
- huggingface.co/LiquidAI/LFM3-VL-2B and its GGUF repo
- huggingface.co/ibm-granite Granite Speech 5.0 2B GGUF card
- Fluid Speech Pro model card and GGUF repo
- unsloth and ggml-org Qwen3.5-4B GGUF repos
- github.com/mudler/parakeet.cpp README; localai.io parakeet.cpp blog (Jun 5 2026)
- llama.cpp PR #21863 (merged)
- nixpkgs unstable (channel tarball, read Dec 1 2026): llama-cpp 1.1.0 / build 12359, whisper-cpp 1.9.5, sherpa-onnx 1.13.8, wyoming-faster-whisper 3.9.1, services.llama-cpp (single instance)
- nix-forge: spark.nix, immich.nix, jellyfin.nix, plasma.nix, nvidia.nix, packages/llama-cpp.nix, lessons.md

## Head to head: Granite Speech 5.0 2B vs Fluid Speech Pro (added Dec 1 2026, 3 AM)

Bottom line: Fluid Speech Pro makes about 9% fewer errors overall (6.06 vs 6.68 avg WER), roughly one fewer wrong word in every 160. It wins on 6 of 7 public sets; Granite wins on meetings (AMI). The version you'd actually run (parakeet.cpp GGUF, greedy, no extra block) isn't the one on the leaderboard (NeMo, 4-beam, clean mode on SPGISpeech), so the real gap on your desktop is likely smaller.

| | Fluid Speech Pro | Granite Speech 5.0 2B | Source |
|---|--:|--:|---|
| Leaderboard avg WER (7 public + 2 private) | 6.06 | 6.68 | Open ASR Leaderboard v1.17.0 (Nov 26 2026), as quoted in the Fluid card; Granite's own card points to the same board |
| Public-set avg | 5.43 | 6.05 | Fluid card table |
| AMI (meetings, casual) | 7.55 | **6.96** | Fluid card table |
| Earnings-22 | **5.42** | 6.22 | Fluid card table |
| GigaSpeech (podcasts, YouTube) | **7.51** | 8.14 | Fluid card table |
| SPGISpeech | **2.31** (clean mode) | 3.36 | Fluid card table |
| URGENT 2024 (noisy) | **9.83** | 10.22 | Fluid card table |
| Voice Arena Monsoon (Indian English, conversational) | **3.71** | 3.94 | Fluid card table |
| VoxPopuli | **1.70** | 3.52 | Fluid card table |
| LibriSpeech clean / other | not published (base Parakeet v3: 1.93 / 3.59) | not published | Parakeet v3 card; leaderboard dropped LibriSpeech Nov 2 2026 |
| Speed, leaderboard (A100, batch up to 64) | RTFx 3,690 | RTFx 548 | leaderboard; hardware from the leaderboard paper v4 |
| Speed on a 3050 | not published | not published | none found |
| Model files | 941 MB (q8_0 GGUF) | 1.96 GB Q8_0 + 1.16 GB mmproj = 3.1 GB | GGUF repos |
| Punctuation + caps | yes, no published score | yes; Cap-F1 90.2 to 97.0 on English sets, PER 9 to 24 | model cards |
| Languages | 25 European | EN FR DE ES PT JA | model cards |
| Extras | clean mode (drops ums), but not in the GGUF | keyword biasing up to 2,000 terms; translation | model cards |
| License | CC-BY-4.0 | Apache 2.0 | model cards |

Notes:
- Per-dataset numbers for both come from Fluid's own card. Fluid says they are the leaderboard's; I couldn't open the leaderboard's data files to check them (they're private), and Granite's card shows its numbers only as an image.
- The private accented/conversational sets (AU, CA, IN, GB, US, Nigerian, Egyptian) feed the average but no per-model breakdown was readable.
- Fluid's own check of the GGUF: q8_0 3.47 WER vs 3.53 for the full model (greedy) on 400 clips; it says noisy audio may come out a little worse without the extra block. Vendor claim.
- Granite: IBM recommends Q8_0; lower quants lose accuracy on audio over about a minute. Clips should be up to ~2 min. Vendor claim.
- Granite's Oct 21 blog quotes 5.06% average, but that was the board before Nov 2 (different sets), so it isn't comparable.
- Speed on the 3050, my estimate only: both run well faster than real time for one person talking. Granite writes text token by token through a 1B language model, so expect a few seconds per minute of audio; Fluid should be several times faster.

## Fresh speech-to-text comparison (added Dec 1 2026, ~4 AM; replaces the head to head above for his decision)

Uses he named: transcribing recordings, and talking to an assistant. One 6 GB card. Speech only; vision comes after.

| | 1. Fluid Speech Pro | 2. Nemotron Speech Streaming EN 0.6B | 3. Granite Speech 5.0 2B |
|---|---|---|---|
| Maker, license | FluidVoice Labs, CC-BY-4.0 | NVIDIA, NVIDIA Open Model License | IBM, Apache 2.0 |
| Size | 0.63B; GGUF q8_0 941 MB | 0.6B; official q8_0 GGUF | Q8_0 1.96 GB + audio part 1.16 GB |
| Open ASR board average WER (v1.17, Nov 26 2026) | 6.06 (public sets 5.43) | not on current board | 6.68 (public sets 6.05) |
| Meetings (AMI) | 7.55 | 11.73 at 1.12 s chunks; 14.71 at 0.16 s | 6.96 |
| Earnings calls | 5.42 | 12.52 at 1.12 s chunks | 6.22 |
| GigaSpeech (podcasts, YouTube) | 7.51 | 9.66 at 1.12 s chunks | 8.14 |
| Live use | Not streaming. Transcribes after you stop (voice detection cuts at pauses) | True streaming, words as you talk; chunk sizes 80 ms to 1.12 s | Not streaming. Segments up to about 2 minutes |
| Speed | RTFx 3,690 (A100, board); 165x real time on M5 Max (vendor) | 67x real time, 2.3 ms per 160 ms chunk on RTX 4090 (NeMo-Speech.cpp README) | RTFx 548 (A100, board) |
| Extras | Punctuation and capitals; 25 languages | Punctuation and capitals; English only | Punctuation and capitals; keyword biasing up to 2,000 terms; 6 languages |
| Runtime | parakeet.cpp v0.5.0 (Aug 1 2026), MIT. OpenAI-style /v1/audio/transcriptions, WAV only, one request at a time; VAD for long files; page lists Linux CUDA builds for Turing and newer | NeMo-Speech.cpp, Apache-2.0. Server with OpenAI-compatible routes plus realtime WebSocket; live mic mode; Silero VAD | llama.cpp llama-server, /v1/audio/transcriptions |
| In nixpkgs? | No (needs a custom package) | No (needs a custom build) | Yes (llama-cpp 1.1.0 with CUDA override) |
| GPU | Either card (Turing+) | Model card lists Ampere, not Turing, so the 3050 | Either card |

Notes
- Nemotron's numbers are from its own card, measured on the older board sets without punctuation. They are not directly comparable to the v1.17 numbers for the other two.
- Fluid's board numbers use 4-beam decoding in NeMo. The GGUF uses greedy decoding; the vendor's check showed 3.47 vs 3.53 average WER for full vs GGUF.
- Granite needs Q8_0; IBM says lower quants lose accuracy on audio over about 1 minute.
- Nothing here (parakeet.cpp, NeMo-Speech.cpp, transcribe.cpp) is in nixpkgs unstable as of Dec 1 2026. Checked: local-ai 2.28.0, sherpa-onnx 1.13.8, whisper-cpp 1.9.5 are; transcribe-cpp, nemo-speech-cpp, parakeet-cpp, audio-cpp are absent.

Not verified
- Speed or VRAM on the GTX 1660 SUPER or RTX 3050. No published numbers for either card.
- Long-form per-model numbers on the board (results data is private).
- How long Fluid takes to answer after you stop talking (end-of-speech delay).

Sources
- Open ASR Leaderboard v1.17.0: huggingface.co/spaces/hf-audio/open_asr_leaderboard
- Fluid Speech Pro and its GGUF cards on Hugging Face (FluidVoice-Labs)
- nvidia/nemotron-speech-streaming-en-0.6b model card
- ibm-granite/granite-speech-5.0-2b model card
- github.com/NVIDIA/NeMo-Speech.cpp, github.com/mudler/parakeet.cpp, github.com/handy-computer/transcribe.cpp READMEs
- nixpkgs unstable channel, evaluated Dec 1 2026

## Nemotron Streaming: file sizes, memory and quantization (added Dec 1 2026, ~4:20 AM)

Answer: it fits easily. Use Q8_0 on the RTX 3050. Smaller quants save 130 to 255 MB and were never tested in streaming mode, so they buy almost nothing and risk accuracy.

### Files (Hugging Face listings, Dec 1 2026)
| File | Size | Runtime |
|---|--:|---|
| nvidia official .nemo | 2.47 GB | NeMo (Python) |
| nvidia official model.safetensors | 2.47 GB | Transformers 5.13+ |
| nvidia official q8_0.gguf | 700 MB | NeMo-Speech.cpp |
| handy-computer F32 | 2.47 GB | transcribe.cpp |
| handy-computer F16 | 1.24 GB | transcribe.cpp |
| handy-computer Q8_0 | 730 MB | transcribe.cpp |
| handy-computer Q6_K | 600 MB | transcribe.cpp |
| handy-computer Q5_K_M | 539 MB | transcribe.cpp |
| handy-computer Q4_K_M | 475 MB | transcribe.cpp |

### Accuracy by quant (transcribe.cpp, LibriSpeech test-clean, 2,620 clips, greedy)
| Quant | Offline WER | Streaming WER (1.12 s chunk) |
|---|--:|--:|
| F32 | 2.31% | not measured |
| F16 | 2.31% | 2.29% |
| Q8_0 | 2.31% | 2.31% |
| Q6_K | 2.29% | not measured |
| Q5_K_M | 2.34% | not measured |
| Q4_K_M | 2.38% | not measured |
transcribe.cpp also says Q8_0 is "statistically indistinguishable from F32 at every R" on a 512-clip subset (difference 0.02 points or less). NVIDIA's own number at the same 1.12 s setting is 2.32%.

### Chunk size matters more than quant (NVIDIA card, no punctuation)
| Chunk | Average | AMI (meetings) | LibriSpeech clean |
|---|--:|--:|--:|
| 1.12 s | 6.93 | 11.73 | 2.32 |
| 0.56 s | 7.07 | 11.88 | 2.46 |
| 0.16 s | 7.67 | 14.71 | 2.56 |
| 0.08 s | 8.43 | 18.29 | 2.80 |

### Speed (NeMo-Speech.cpp BENCHMARK.md, Q8_0, cache-aware streaming)
| Hardware | Chunk | Compute per chunk (avg, p99) | Real time |
|---|---|---|--:|
| RTX 4090 | 1.12 s | 3.4, 4.6 ms | 238x |
| RTX 4090 | 160 ms | 2.3, 2.8 ms | 67x |
| DGX Spark GB10 | 1.12 s | 6.6, 8.6 ms | 120x |
| i7-11700K CPU | 1.12 s | 42.7, 56.4 ms | 19x |
| i7-11700K CPU | 160 ms | 27.0, 28.9 ms | 5.6x |
So even CPU-only keeps up with live speech with room to spare. No 3050 or 1660 numbers exist.

### Memory
- No page gives VRAM or RAM for this model (NVIDIA card, NeMo-Speech.cpp, transcribe.cpp, parakeet.cpp all checked).
- My estimate, not measured: about 1 to 1.5 GB of VRAM at Q8_0 (730 MB weights, plus the CUDA runtime, plus a small streaming cache: 24 layers of 70 frames of left context). Measure with nvidia-smi once it runs.
- Closest RAM figure: parakeet.cpp says Parakeet TDT 0.6B v3 at f32 on CPU peaked at 2,582 MB. Different model and precision.

### GPU support
- NVIDIA card's supported list: Ampere, Blackwell, Hopper, Volta. Turing is not listed. That list is for NeMo and Riva.
- NeMo-Speech.cpp build docs: CUDA 12 and 13; default build needs CUDA 12.8+; set CMAKE_CUDA_ARCHITECTURES for other GPUs. No minimum stated.
- parakeet.cpp: "Release binaries for Turing (sm_75) and newer." It runs Nemotron 3.5 streaming and the realtime EOU model, but does not name Nemotron Speech Streaming EN.
- So: the 3050 (Ampere) is the supported card. The 1660 is unconfirmed.

### Same quant check for the other two
- Fluid Speech Pro: vendor ships only q8_0 (941 MB) and f32 (2.51 GB). Vendor check on 400 clips: f32 3.44, q8_0 3.47, full NeMo model 3.53. A community Q4_K (403 MB, cstr, for CrispASR) changed 3 to 4 words on a mixed German/English clip; no WER table.
- Granite Speech 5.0 2B: IBM publishes Q2_K to bf16 (769 MB to 3.68 GB, plus 1.16 GB audio part). IBM says use Q8_0; lower quants lose accuracy on audio over about 1 minute. No per-quant WER table.

Sources: huggingface.co/nvidia/nemotron-speech-streaming-en-0.6b; huggingface.co/handy-computer/nemotron-speech-streaming-en-0.6b-gguf; github.com/handy-computer/transcribe.cpp docs/models/nemotron-speech-streaming-en-0.6b.md; github.com/NVIDIA/NeMo-Speech.cpp (README, BENCHMARK.md, docs/build.md); github.com/mudler/parakeet.cpp; huggingface.co/FluidVoice-Labs/fluid-speech-pro-gguf; huggingface.co/cstr/fluid-speech-pro-GGUF; huggingface.co/ibm-granite/granite-speech-5.0-2b-GGUF.

## LFM3-Omni-2B as a third transcriber and vision model (added Dec 1 2026, ~4:35 AM)

Answer: on Liquid AI's own numbers it lands between the two: Fluid Speech Pro 6.06, LFM3-Omni-2B 6.36, Nemotron Streaming 6.93 average English WER. So it is a reasonable third vote but not the most accurate model on the system. No meetings (AMI) number is published for it.

| | Avg English WER | Meetings (AMI) | Who measured |
|---|--:|--:|---|
| Fluid Speech Pro | 6.06 | 7.55 | Open ASR Leaderboard v1.17.0 (Nov 26 2026), quoted on Fluid's card |
| LFM3-Omni-2B | 6.36 | not published | Liquid AI, "ESB / Open ASR benchmark suite" average, model card |
| Nemotron Streaming (1.12 s) | 6.93 | 11.73 | NVIDIA model card |
| (LFM3-Audio-2B, same family) | 6.23 | not published | Liquid AI card |

- Each number was measured by a different party on slightly different set lists, so the gaps are rough. I found no independent ASR test of LFM3-Omni and no leaderboard entry I could read.
- No WER published for the GGUF quants; the card numbers are from the full BF16 model.
- It is a generative model (writes text with an LLM), unlike the other two, which are CTC/RNNT/TDT transducers.
- Verified from the card: text, image, video and audio in; text and 24 kHz speech out; ASR system prompt "Perform ASR in <language>."; 2.17B params; 32K context; LFM Open License v1.0.

### Files (LiquidAI/LFM3-Omni-2B-GGUF; the mmproj holds the vision and audio encoders)
| File | Size |
|---|--:|
| Q4_K_M model | 1.10 GB |
| Q8_0 model | 1.85 GB |
| BF16 model | 3.47 GB |
| mmproj Q4_K_M | 0.29 GB |
| mmproj Q8_0 | 0.51 GB |
| mmproj BF16 | 0.95 GB |

### VRAM fit (estimate, not measured)
- 3050 budget: about 4.5 GB usable, Nemotron capped at 1.75 GB, leaves about 2.75 GB.
- Q8_0 + mmproj Q8_0: 2.35 GB weights plus KV cache and compute buffers, likely 3 GB or more. Does not fit next to Nemotron.
- Q4_K_M + mmproj Q8_0 (the pairing the GGUF card's own TTS example uses): 1.61 GB weights, likely about 2 to 2.4 GB with a small context. Fits only tightly; images can take up to 2,048 tokens each, which grows the buffers.
- The GTX 1660 SUPER (6 GB) is the roomier home once Spark is retired; llama.cpp supports Turing.

### llama.cpp version
- Needs llama.cpp b11960 (v0.8.0) or newer (GGUF card).
- His desktop runs packages/llama-cpp.nix: XHToken fork, version "0.7.0-dev". Too old.
- nixpkgs 26.05 the desktop uses (locked 6713828): llama-cpp version "9190" (build b9190). Too old.
- nixpkgs-unstable (locked 31ecbac): llama-cpp "0.7.0". Too old.
- So it needs a newer llama.cpp packaged in Nix-forge.

Sources: huggingface.co/LiquidAI/LFM3-Omni-2B (model card, Audio table and evaluation details); huggingface.co/LiquidAI/LFM3-Omni-2B-GGUF (README and file list); huggingface.co/LiquidAI/LFM3-Audio-2B; flake inputs at their locked revisions.
