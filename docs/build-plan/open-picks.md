# Open picks: choices Riley has NOT made

Every item here is **OPEN** (checked Dec 17 2026; the rest are closed in
[decisions.md](decisions.md)). Don't build anything that depends on one.
When you reach one, put it to Riley in your report: one question, the
options, and the facts behind each. A "lean" below is only what an earlier
helper suggested; it is not his decision.

When he answers, move the answer into `decisions.md` (with his
words and the date) and delete it here.

## 11. Profiles for other people
A parked idea (Dec 1): "This is just a concept. I don't actually know if I
want to do this." Don't build. The hub stays single-user.

## 16. How many changes at the end of the 21-day observation
The plan says at most two. Riley said two may be a little overwhelming and
that he may revisit it. Open until he has seen real results.

## 17. Passkeys on the Compose desktop apps
The Minty and Surface apps use a PIN only until this is decided. Open:
whether to add passkeys, and how.

## 18. DeskDive as a desktop-app tool (parked)
Riley's pick on Dec 17 2026: park it. Don't build it now.

lymvista/DeskDive is an open-source alternative to OpenAI's Skydive. It is
written in Rust, at v0.3.0, under MIT or Apache-2.0. It runs on Linux,
Windows and macOS but is mainly tested on X11. It works with any
OpenAI-compatible model and has a stdio MCP server, so a Cassini desktop
app could have used it as a tool.

Why parked: it lets a model drive the desktop, so anything on the screen
can carry a prompt injection. KDE Plasma on Wayland is less tested. The
project is only days old.

If it comes back, use lymvista/DeskDive only, not copycat repos with the
same name.
