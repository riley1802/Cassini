# Job 6: vision and the document flow

Needs jobs 2 and 5 merged (tool registry; knowledge-base index).

## Goal

Cassini can look at pictures Riley sends, and it reads documents (PDFs,
scans, receipts) exactly, keeping the text so it never has to read the same
document twice.

## Decided (Riley, Dec 17 2026)

- What vision is for (1:52 PM, "All of them"): phone screenshots (when text
  isn't enough, or when asked), photos he sends (what's this, labels,
  receipts, whiteboards), image search later (EmbeddingGemma 2 index), and
  video (clips, screen recordings). **This job: pictures only.** Video and
  image search come later.
- Which model reads a picture (2:41 PM, "1 but prefer 2", confirmed 2:42 PM):
  - Qwen4 reads images when Qwen4 or no model is loaded.
  - Qwen3.6 reads images only when Qwen3.6 is already loaded.
  - If Flint is loaded, swap to Qwen4.
- Thinking (2:43 PM, "Cassini decides"): off by default. Cassini turns it on
  for receipts, documents and numbers it has to get right.
- OCR model (2:46 PM): **MiniCPM-OCR 1.0** (OpenBMB, 1.3B, Apache 2.0,
  official GGUF, llama.cpp/Ollama/vLLM). Full pages go through its layout
  step (PaddleX layout detector) first.
- When OCR runs (2:48 PM, pick 3): PDFs and scans always go through OCR. For
  photos, Cassini decides between OCR and vision.
- What happens to the text (2:49 PM, pick 2): it's saved as markdown in the
  knowledge-base folder (job 5), next to the original file, and indexed by
  Harrier so `search_knowledge` finds it.
- Expiry (2:50 PM, pick 3): documents are kept forever (trusted from the
  start). Pages where OCR wasn't confident are flagged, so Cassini
  double-checks before using a number from them.
- Loading (2:51 PM, pick 2): the OCR model loads on demand on a desktop GPU
  and unloads after it's been idle, like PolyStrata. Which GPU gets checked
  at build time (NeMo speech-to-text also lives on the desktop GPUs).
- Ways in (2:52 PM, pick 3): chat attachments, a watched drop folder on the
  desktop, and email attachments. Email is job 7, which calls this flow.

## Measured (Dec 17, Minty, PolyStrata)

Test card: receipt, tiny serial number, bar chart, shape counts, tilted
sign. 11 questions, 2 repeats each.

| Model | Thinking | Cold | Hot | Score |
|---|---|---|---|---|
| Qwen3.6 | off | 31.6 s | 1.5 s | 10/11 |
| Qwen3.6 | on | 54.3 s | 28.2 s | 10 cold / 11 hot |
| Qwen4 | off | 32.6 s | 2.5 s | 11 in 3 of 4 runs |
| Qwen4 | on | 37.3 s | 7.9 s | 10/11 |

Only the 9 px serial number differed between runs. Hot runs reused a cached
image. A new image takes about 2 s to read on the CPU vision reader.

## Where the code is

- Tool loop and registry: `backend/hub/hub/flint.py`, `tools.py`.
- Models: PolyStrata on Minty (`/v1/chat/completions`, OpenAI-style
  `image_url` content). Vision is turned on per model in PolyStrata's own
  settings files on Minty. Those aren't in this repo or in Nix-forge. Qwen4
  and Qwen3.6 both have it as of Dec 17.
- App: the chat screen's attachment flow (file picker exists, PRs 25 to 29).
- Knowledge-base index: job 5.
- The OCR service and the drop folder are desktop services, so they go in
  Nix-forge.

## Steps

1. **Pictures to the model.** The app sends an attached image to the hub. The
   hub picks the model by the rules above and sends the image as `image_url`
   content. Check: pytest for the model choice in every loaded-model case;
   one real run with the test card, pasted in the PR.
2. **Thinking switch.** The hub sends `reasoning_effort` and
   `chat_template_kwargs.enable_thinking` per request, as Cassini decides.
   Check: pytest that a receipt-type request turns thinking on.
3. **OCR service.** A Nix-forge PR: MiniCPM-OCR 1.0 GGUF on llama.cpp with
   the layout step, loading on demand on one desktop GPU and unloading when
   idle, with a guide section. Check: run a sample PDF and paste the output,
   VRAM peak, load time and pages per second.
4. **`read_document` tool.** It takes a file and returns markdown text, with
   a per-page confidence. PDFs and scans always go through it; for photos,
   Cassini chooses it or vision. Check: pytest with a fake OCR service.
5. **Keep it.** Save the markdown next to the original in the knowledge-base
   folder (status trusted, no expiry), flag pages below the confidence
   cut-off, and index it with job 5's indexer. Check: pytest that a flagged
   page carries the flag into the index, and that `search_knowledge` shows
   it.
6. **Drop folder.** Watch a desktop folder. A new file runs through
   `read_document` and gets saved. Check: drop a file in a pytest temp folder.

## Tests

Hub pytest as in `../rules.md`. The OCR service and vision are checked by
real runs, pasted in the PR.

## Not in this job

- Video, and image search (EmbeddingGemma 2).
- Email attachments (job 7 calls `read_document`).

## Open questions (ask Riley, don't pick)

- Which desktop GPU, and the idle time before the OCR model unloads.
- The drop folder's path.
- The confidence cut-off for flagging a page (decide from real results on
  his documents).
