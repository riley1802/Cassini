# Cassini hub WebSocket protocol (section 1)

One WebSocket per app, `wss://nixos.taile9f484.ts.net:8443/v1/ws`, over
the tailnet only (Tailscale Serve; nothing outside the tailnet reaches it).
Every frame is one JSON object with a `type`. Ids are UUID strings.

## On connect

The hub sends `ready` straight away, from state it already holds:

```json
{"type": "ready", "hub": "ok", "flint": "asleep", "auto_phone_model": "fast",
 "auth": {"signed_in": false, "pin_set": true, "pin_locked_until": null,
          "passkey": {"on": true, "count": 1}},
 "server_ms": 0.4}
```

Then the app signs in. Until it has, the hub answers only `ping` and the
`auth.*` messages below; anything else gets `error` with
`"reason": "sign_in_first"`, and no events (chat, Flint's state) are sent
to that connection.

A sign-in lasts until the app closes. `auth.ok` carries a `resume_token`:
keep it in memory only (never on disk, so closing the app ends it), and on
a reconnect send `auth.resume` with it before anything else. If it comes
back `resume_expired`, show the sign-in screen. The hub forgets a token
that hasn't been used for 24 hours. Send `auth.signout` to end it early.

## Signing in

| app sends | fields | hub answers |
|---|---|---|
| `auth.pin.first` | `pin` (4 digits) | only while no PIN exists (`pin_set: false`): sets it and signs in, `auth.ok`. Once a PIN exists: `auth.fail` `pin_set` |
| `auth.pin` | `pin` | `auth.ok`, or `auth.fail` |
| `auth.resume` | `token` | `auth.ok` with `resumed: true` and the same token, or `auth.fail` `resume_expired` |
| `auth.signout` | | `auth.signed_out`; the token stops working |
| `auth.passkey.start` | | `auth.passkey.options` with `options`: pass it as `requestJson` to Credential Manager's `GetPublicKeyCredentialOption` |
| `auth.passkey.finish` | `credential`: the JSON object Credential Manager returned (`PublicKeyCredential.authenticationResponseJson`, parsed) | `auth.ok`, or `auth.fail` |

Adding a passkey (signed in only, usually right after the PIN on the phone):

| app sends | fields | hub answers |
|---|---|---|
| `passkey.add.start` | | `passkey.add.options` with `options`: pass it as `requestJson` to `CreatePublicKeyCredentialRequest` |
| `passkey.add.finish` | `credential` (`registrationResponseJson`, parsed), optional `name` (e.g. "Fold 7") | `passkey.added` with `id`, `name`; or `auth.fail` |

Each `*.start` gives one challenge, good for 5 minutes and one `*.finish`.

`auth.ok`: `{"type": "auth.ok", "method": "pin" | "passkey", "resumed": false, "resume_token": "..."}`.

`auth.fail`: `{"type": "auth.fail", "for": <the message type>, "reason": ...}`
with, by reason:

| reason | extra fields | meaning |
|---|---|---|
| `wrong_pin` | `tries_left` | wrong PIN; after 10 in a row the PIN locks |
| `locked` | `locked_until` (ISO time), `tries_left: 0` | 10 wrong tries: locked for 15 minutes, even for the right PIN. Then 10 fresh tries |
| `bad_pin` | `text` | not 4 digits; not counted as a try |
| `no_pin` | `text` | no PIN set yet: use `auth.pin.first` |
| `pin_set` | `text` | `auth.pin.first` after a PIN exists |
| `passkey_off` | `text` | the hub has no app signing key set yet; use the PIN |
| `no_passkeys` | `text` | no passkey added yet; sign in with the PIN and add one |
| `resume_expired` | `text` | the resume token is unknown, signed out, or unused for 24 hours: sign in again |
| `passkey_failed` | `text` | the passkey answer didn't check out (wrong app signature, no fingerprint, unknown key, old challenge) |

Passkeys need the app signed with one fixed key whose SHA-256 fingerprint
the hub knows (`passkey.appCertSha256` in jarvis-hub.nix); the relying party
is `nixos.taile9f484.ts.net`, and Google checks it against
`https://nixos.taile9f484.ts.net/.well-known/assetlinks.json`.

`flint` is one of `ready`, `asleep`, `loading`, `busy`, `unreachable`,
`not_configured`, `unknown`. It changes later as `flint.state` events.

## App to hub

| type | fields | meaning |
|---|---|---|
| `chat.send` | `client_id` (the app's own id for this message, for resends), `text`, optional `chat_id` (omit for a new chat), optional `mode` | one of Riley's messages |
| `chat.mode` | `chat_id`, `mode` | the per-chat switch |
| `phone.reply` | `reply_to` (the hub's id of Riley's message), `model` (`fast`/`smart`), `text` | the phone model's answer |
| `ping` | optional `t` | answered with `pong` and the same `t` (also before sign-in) |

`mode` is `auto`, `fast`, `smart` or `flint`. A new chat starts on `auto`.
A `chat.send` with a `mode` also sets the chat's switch; without one, the
chat's own switch is used.

Resending a `chat.send` with the same `client_id` (after a dropped
connection) is safe: the hub answers the same `chat.ack` with
`"duplicate": true` and does nothing again.

## Hub to app

| type | fields | meaning |
|---|---|---|
| `chat.ack` | `client_id`, `chat_id`, `message_id`, `route` (`phone`/`flint`), `model` (`fast`/`smart`/null), `route_by` (`router`/`riley`) | stored, and where it goes. `route: phone` means: answer it on the phone with `model`, then send `phone.reply` |
| `chat.message` | as `chat.ack` plus `text` | another device sent a message |
| `flint.stage` | `message_id`, `stage`, (`position` when queued) | see below |
| `chat.delta` | `message_id`, `text` | the next piece of Flint's answer |
| `chat.reply` | `chat_id`, `reply_to`, `message_id`, `author` (`flint`/`phone-fast`/`phone-smart`), `text` | a finished answer, to every connected device |
| `chat.mode` | `chat_id`, `mode` | a chat's switch changed |
| `flint.state` | `state` | Flint's state changed |
| `chat.error` | `text`, and `client_id` or `message_id`, `chat_id` | something went wrong; `text` is written to be shown to Riley as is |
| `error` | `for`, `client_id`, `text`, (`reason: sign_in_first` before sign-in) | the app sent something the hub can't take |

## Flint's stages

In order, each one only when the hub saw it happen:

| stage | seen when | show |
|---|---|---|
| `queued` | another job is using Flint (`position` 1 is "you're next") | Queued, you're next |
| `starting` | the hub is asking Minty for Flint | Starting |
| `server_up` | llama-server on Minty answered | Server up |
| `loading` | llama-server said the model was asleep or still loading | Loading model |
| `ready` | the first piece of the answer arrived | Ready |
| `thinking` | Flint is reasoning (the reasoning text isn't sent) | Thinking |
| `writing` | Flint is writing; `chat.delta` follows | (the text itself) |

When Flint is already loaded, `loading` is skipped. If Minty doesn't
answer within 30 s, `chat.error` says so.
