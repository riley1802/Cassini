# Job 7: email

Needs jobs 2, 5 and 6 merged (tools; knowledge-base index and re-ranker;
`read_document`).

## Goal

Cassini reads all of Riley's mail from a local copy on the desktop. It
searches it by keyword and by meaning, tells him only about mail that
matters, OCRs the attachments that matter, and writes reply drafts when he
asks. Cassini never sends mail.

## Decided (Riley, Dec 17 2026)

- Ask (2:52 PM): "let build out email as well, at least plan".
- How the hub reaches the accounts (2:57 PM, pick 1): a local copy. A sync
  tool (mbsync) pulls every account into folders on the desktop, and the hub
  reads and indexes those files. Riley has Gmail and Outlook accounts.
- Cassini's own address (3:01 PM, pick 3): later. It needs a domain, which
  Riley doesn't have yet. Not in this job.
- What Cassini can do (3:04 PM, pick 2): read, plus write reply drafts into
  the account's Drafts folder (mbsync syncs Drafts back). Riley sends them
  himself. No sending.
- How much mail (3:05 PM, pick 1): all mail ever, from all accounts, copied
  and fully meaning-indexed. The first indexing runs in the background,
  newest first.
- Sync speed (3:06 PM, pick 1): instant, through a listener (goimapnotify,
  IMAP IDLE) per account, plus a 15-minute timer as backup.
- Telling Riley (3:06 PM, pick 2): a Cassini app notification only for what
  matters: school deadlines, bills due, replies he's waiting on, and mail
  from people he's marked. No daily digest.
- Who decides what matters (3:07 PM, pick 1): rules first. Sender lists and
  keywords sort most mail on the desktop, with no model. Unclear mail goes to
  a Minty model in batches every 15 minutes, skipped while he's gaming on
  Minty.
- Drafts (3:08 PM, pick 1): only when Riley asks.
- Attachments (2:54 PM, pick 3): filtered. Receipts, invoices, school
  documents and anything sent to him directly go through job 6's
  `read_document`. Bulk mail, signature logos and tiny images are skipped.
  He can ask Cassini to save any other attachment.
- Email search is its own tool, not merged into `search_history` (Dec 17,
  11:30 AM).

## Where the code is

- Tools: `backend/hub/hub/tools.py` (job 2). Index and re-ranker: job 5.
  `read_document`: job 6.
- Notifications: the Cassini app is where all of Cassini's prompts and alerts
  go (Riley, Dec 9: no ntfy).
- mbsync, goimapnotify, the mail folders and the account credentials are
  desktop setup, so they go in Nix-forge. Credentials are agenix secrets
  there, never in this repo (see `../rules.md`).
- The "is Riley gaming" check already exists on Minty (any Steam game
  process). Reuse the same signal.

## Steps

1. **Sign-in check (no code).** Confirm against current docs how each
   provider allows IMAP: Gmail app password or OAuth, and Outlook.com (no
   password sign-in, needs an OAuth helper). Write the findings into the PR
   and stop for Riley if a choice comes up.
2. **Sync (Nix-forge PR).** mbsync per account into local Maildir folders, a
   goimapnotify listener per account, a 15-minute timer, and a guide
   section. Riley's only manual step is the secret paste (command first, then
   copy, then paste). Check: first sync log with message counts per account,
   disk used, and an IDLE test (send a test mail, see it land).
3. **Store and keyword search.** The hub reads the Maildir (header, body
   text, attachment names) into Postgres with a keyword index. Check: pytest
   on a small sample Maildir.
4. **Meaning index.** Chunks of each message go into job 5's Harrier index
   as a separate source (`email`), newest first, in the background, and new
   mail as it lands. Check: pytest with a fake embedder. On the desktop,
   paste the indexing rate and the projected time for the full backlog.
5. **`search_email` and `read_email` tools.** Keyword + meaning, re-ranked,
   newest first on ties. Each hit has account, sender, date and subject.
   Check: pytest with fakes.
6. **`draft_reply` tool.** Only when Riley asks. Writes the draft into that
   account's Drafts folder, then mbsync pushes it up. The reply says which
   account it's in. Check: pytest that a draft file lands in the right
   folder with the right headers. One real run, with the draft visible in
   Riley's mail app.
7. **Triage.** Rules first (sender lists, keywords, "replies he's waiting
   on", marked people), then unclear mail batched every 15 minutes to a Minty
   model, skipped while gaming. A match sends a Cassini app notification.
   Check: pytest for the rules and for the gaming skip.
8. **Attachments.** A filter picks which attachments go to `read_document`,
   and a `save_attachment` tool covers any other one on request. Check:
   pytest for the filter (a logo is skipped, a PDF invoice is kept).

## Tests

Hub pytest as in `../rules.md`. Sync, sign-in and the full index are checked
by real runs, pasted in the PR.

## Not in this job

- Sending mail, and Cassini's own address.
- A daily digest.
- Marking mail read, moving or deleting mail.

## Open questions (ask Riley, don't pick)

- The Outlook sign-in helper, once step 1 shows the options.
- Which Minty model handles the unclear batch.
- How Riley marks people (in the app, or a list Cassini keeps).
- How Cassini knows which replies he's waiting on: mail he sent with a
  question, or only threads he flags.
- Where the mail folders live, once step 2 shows the mail size.
