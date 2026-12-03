"""Sign-in to the hub (plan item 12), on top of Tailscale.

Two ways in, both checked here:

- A passkey unlocked by fingerprint, on devices with a reader (the phone).
  The app makes it with Android's Credential Manager; the hub checks it with
  py_webauthn. The relying party is the desktop's tailnet name, and Google
  only lets the app use it when https://<that name>/.well-known/assetlinks.json
  names the app (assetlinks.py, published alone through Tailscale Funnel).
- A 4-digit PIN, on devices without one (the desktop). After 10 wrong tries
  the PIN is locked for 15 minutes (decided Dec 1 2026). A right PIN resets
  the count. Only one PIN exists: the hub has one person, Riley.

The first PIN is set from the app (Riley's pick, Dec 2 2026): while no PIN
exists, the first app that connects over the tailnet may set one, and is
signed in by it. Once a PIN exists, that door is shut.

A sign-in lasts until the app closes (Riley's pick, Dec 2 2026): with
"auth.ok" the hub gives the app a resume token, which the app keeps in
memory only, never on disk. A reconnect (Wi-Fi to mobile data, a dropped
socket) sends it back with "auth.resume" and is signed in without asking.
When the app closes the token is gone, so opening the app asks again. The hub
keeps only a hash of each token, and forgets one that hasn't been used for
24 hours (Riley's pick, Dec 2 2026), so a token from an app that was killed
without signing out doesn't live on.
"""

import asyncio
import datetime as dt
import hashlib
import hmac
import json
import secrets

from webauthn import (
    generate_authentication_options,
    generate_registration_options,
    options_to_json,
    verify_authentication_response,
    verify_registration_response,
)
from webauthn.helpers import base64url_to_bytes, bytes_to_base64url
from webauthn.helpers.exceptions import WebAuthnException
from webauthn.helpers.structs import (
    AuthenticatorSelectionCriteria,
    PublicKeyCredentialDescriptor,
    ResidentKeyRequirement,
    UserVerificationRequirement,
)

PIN_LENGTH = 4
PIN_TRIES = 10
LOCK = dt.timedelta(minutes=15)
CHALLENGE_SECONDS = 300
RESUME_IDLE = dt.timedelta(hours=24)
RP_NAME = "Cassini"


def utcnow():
    return dt.datetime.now(dt.timezone.utc)


def valid_pin(pin):
    return isinstance(pin, str) and len(pin) == PIN_LENGTH and pin.isascii() and pin.isdigit()


def _hash_pin(pin, salt):
    # scrypt makes each guess slow if the database ever leaks. With 10,000
    # possible PINs that only buys time; the lockout is what stops guessing
    # through the hub.
    return hashlib.scrypt(pin.encode(), salt=salt, n=2**15, r=8, p=1, dklen=32, maxmem=2**26)


def android_origin(cert_sha256):
    """The WebAuthn origin an Android app signs with: its signing key's hash.

    `cert_sha256` is the SHA-256 of the app's signing certificate, as hex,
    with or without colons (keytool and Gradle's signingReport print it with).
    """
    raw = bytes.fromhex(cert_sha256.replace(":", "").strip())
    if len(raw) != 32:
        raise ValueError(f"not a SHA-256 fingerprint: {cert_sha256!r}")
    return "android:apk-key-hash:" + bytes_to_base64url(raw)


class Fail(Exception):
    """A sign-in that didn't work. `reason` is for the app; `fields` too."""

    def __init__(self, reason, **fields):
        super().__init__(reason)
        self.reason = reason
        self.fields = fields


class Auth:
    def __init__(self, pool, rp_id="", app_certs=()):
        self.pool = pool
        self.rp_id = rp_id
        self.origins = [android_origin(c) for c in app_certs]
        self.passkeys_on = bool(rp_id and self.origins)

    # ------------------------------------------------------------ state

    async def state(self):
        """What the app needs on connect to show the right sign-in screen."""
        row = await self.pool.fetchrow(
            "SELECT (SELECT count(*) FROM auth_pin) AS pins,"
            " (SELECT locked_until FROM auth_pin WHERE id = 1) AS locked_until,"
            " (SELECT count(*) FROM passkeys) AS passkeys"
        )
        locked = row["locked_until"]
        if locked is not None and locked <= utcnow():
            locked = None
        return {
            "pin_set": row["pins"] > 0,
            "pin_locked_until": locked.isoformat() if locked else None,
            "passkey": {"on": self.passkeys_on, "count": row["passkeys"]},
        }

    async def _log(self, method, ok, reason=None):
        await self.pool.execute(
            "INSERT INTO auth_events (method, ok, reason) VALUES ($1, $2, $3)", method, ok, reason
        )

    # ------------------------------------------------------------ PIN

    async def set_pin(self, pin):
        if not valid_pin(pin):
            raise Fail("bad_pin", text=f"The PIN is {PIN_LENGTH} digits.")
        salt = secrets.token_bytes(16)
        digest = await asyncio.to_thread(_hash_pin, pin, salt)
        await self.pool.execute(
            "INSERT INTO auth_pin (id, hash, salt) VALUES (1, $1, $2)"
            " ON CONFLICT (id) DO UPDATE SET hash = $1, salt = $2, failed = 0,"
            " locked_until = NULL, changed_at = now()",
            digest,
            salt,
        )

    async def first_pin(self, pin):
        """Sets the PIN only if none exists yet; raises Fail("pin_set") if one does."""
        if not valid_pin(pin):
            raise Fail("bad_pin", text=f"The PIN is {PIN_LENGTH} digits.")
        salt = secrets.token_bytes(16)
        digest = await asyncio.to_thread(_hash_pin, pin, salt)
        # ON CONFLICT DO NOTHING: of two devices setting it at once, one wins.
        made = await self.pool.fetchval(
            "INSERT INTO auth_pin (id, hash, salt) VALUES (1, $1, $2)"
            " ON CONFLICT (id) DO NOTHING RETURNING id",
            digest,
            salt,
        )
        if made is None:
            await self._log("pin.first", False, "pin_set")
            raise Fail("pin_set", text="A PIN is already set. Sign in with it.")
        await self._log("pin.first", True)

    async def check_pin(self, pin):
        """Returns on a right PIN; raises Fail otherwise."""
        if not valid_pin(pin):
            # Not a guess at the PIN, so not counted.
            raise Fail("bad_pin", text=f"The PIN is {PIN_LENGTH} digits.")
        async with self.pool.acquire() as con, con.transaction():
            # The row lock makes two devices' guesses count one after the
            # other, so no burst of guesses slips past the 10.
            row = await con.fetchrow(
                "SELECT hash, salt, failed, locked_until FROM auth_pin WHERE id = 1 FOR UPDATE"
            )
            if row is None:
                raise Fail("no_pin", text="No PIN is set yet.")
            now = utcnow()
            failed = row["failed"]
            if row["locked_until"] is not None:
                if row["locked_until"] > now:
                    await self._log_con(con, "pin", False, "locked")
                    raise Fail("locked", locked_until=row["locked_until"].isoformat(),
                               tries_left=0)
                failed = 0  # the 15 minutes are over: a fresh 10 tries
            digest = await asyncio.to_thread(_hash_pin, pin, row["salt"])
            if hmac.compare_digest(digest, row["hash"]):
                await con.execute(
                    "UPDATE auth_pin SET failed = 0, locked_until = NULL WHERE id = 1"
                )
                await self._log_con(con, "pin", True)
                return
            failed += 1
            locked_until = now + LOCK if failed >= PIN_TRIES else None
            await con.execute(
                "UPDATE auth_pin SET failed = $1, locked_until = $2 WHERE id = 1",
                failed,
                locked_until,
            )
            await self._log_con(con, "pin", False, "locked_now" if locked_until else "wrong")
        if locked_until:
            raise Fail("locked", locked_until=locked_until.isoformat(), tries_left=0)
        raise Fail("wrong_pin", tries_left=PIN_TRIES - failed)

    @staticmethod
    async def _log_con(con, method, ok, reason=None):
        await con.execute(
            "INSERT INTO auth_events (method, ok, reason) VALUES ($1, $2, $3)", method, ok, reason
        )

    # ------------------------------------------------------------ resume

    async def new_session(self, method):
        """A fresh resume token for a connection that just signed in."""
        token = secrets.token_urlsafe(32)
        await self.pool.execute(
            "INSERT INTO auth_sessions (token_hash, method) VALUES ($1, $2)",
            hashlib.sha256(token.encode()).digest(),
            method,
        )
        return token

    async def resume(self, token):
        if not isinstance(token, str) or not token or len(token) > 200:
            raise Fail("resume_expired", text="Sign in again.")
        digest = hashlib.sha256(token.encode()).digest()
        await self.pool.execute(
            "DELETE FROM auth_sessions WHERE last_used_at < $1", utcnow() - RESUME_IDLE
        )
        row = await self.pool.fetchrow(
            "UPDATE auth_sessions SET last_used_at = now() WHERE token_hash = $1"
            " RETURNING method",
            digest,
        )
        if row is None:
            await self._log("resume", False, "expired")
            raise Fail("resume_expired", text="Sign in again.")
        return row["method"]

    async def touch(self, token):
        """A signed-in connection closed: its token's 24 hours start now."""
        await self.pool.execute(
            "UPDATE auth_sessions SET last_used_at = now() WHERE token_hash = $1",
            hashlib.sha256(token.encode()).digest(),
        )

    async def end_session(self, token):
        await self.pool.execute(
            "DELETE FROM auth_sessions WHERE token_hash = $1",
            hashlib.sha256(token.encode()).digest(),
        )

    # ------------------------------------------------------------ passkeys

    def _need_passkeys(self):
        if not self.passkeys_on:
            raise Fail("passkey_off", text="Passkeys aren't set up on the hub yet.")

    async def _user_handle(self):
        handle = await self.pool.fetchval("SELECT handle FROM auth_user WHERE id = 1")
        if handle is None:
            await self.pool.execute(
                "INSERT INTO auth_user (id, handle) VALUES (1, $1) ON CONFLICT (id) DO NOTHING",
                secrets.token_bytes(32),
            )
            handle = await self.pool.fetchval("SELECT handle FROM auth_user WHERE id = 1")
        return handle

    async def _credential_ids(self):
        return [r["credential_id"] for r in
                await self.pool.fetch("SELECT credential_id FROM passkeys ORDER BY created_at")]

    async def add_options(self):
        """Options for making a new passkey. Returns (options for the app, challenge)."""
        self._need_passkeys()
        opts = generate_registration_options(
            rp_id=self.rp_id,
            rp_name=RP_NAME,
            user_name="riley",
            user_display_name="Riley",
            user_id=await self._user_handle(),
            timeout=CHALLENGE_SECONDS * 1000,
            authenticator_selection=AuthenticatorSelectionCriteria(
                resident_key=ResidentKeyRequirement.REQUIRED,
                user_verification=UserVerificationRequirement.REQUIRED,
            ),
            exclude_credentials=[PublicKeyCredentialDescriptor(id=c)
                                 for c in await self._credential_ids()],
        )
        return json.loads(options_to_json(opts)), opts.challenge

    async def add_finish(self, credential, challenge, name):
        self._need_passkeys()
        try:
            v = verify_registration_response(
                credential=credential,
                expected_challenge=challenge,
                expected_rp_id=self.rp_id,
                expected_origin=self.origins,
                require_user_verification=True,
            )
        except (WebAuthnException, ValueError, KeyError, TypeError) as e:
            await self._log("passkey.add", False, type(e).__name__)
            raise Fail("passkey_failed", text="That passkey couldn't be checked.") from e
        name = (name if isinstance(name, str) else "").strip()[:80] or "Passkey"
        await self.pool.execute(
            "INSERT INTO passkeys (credential_id, public_key, sign_count, name, backed_up)"
            " VALUES ($1, $2, $3, $4, $5)",
            v.credential_id,
            v.credential_public_key,
            v.sign_count,
            name,
            v.credential_backed_up,
        )
        await self._log("passkey.add", True)
        return {"id": bytes_to_base64url(v.credential_id), "name": name}

    async def sign_in_options(self):
        self._need_passkeys()
        ids = await self._credential_ids()
        if not ids:
            raise Fail("no_passkeys", text="No passkey is set up yet. Sign in with the PIN first.")
        opts = generate_authentication_options(
            rp_id=self.rp_id,
            timeout=CHALLENGE_SECONDS * 1000,
            allow_credentials=[PublicKeyCredentialDescriptor(id=c) for c in ids],
            user_verification=UserVerificationRequirement.REQUIRED,
        )
        return json.loads(options_to_json(opts)), opts.challenge

    async def sign_in_finish(self, credential, challenge):
        self._need_passkeys()
        try:
            cred_id = base64url_to_bytes(credential["rawId"])
        except (KeyError, TypeError, ValueError) as e:
            await self._log("passkey", False, "malformed")
            raise Fail("passkey_failed", text="That passkey couldn't be checked.") from e
        row = await self.pool.fetchrow(
            "SELECT public_key, sign_count FROM passkeys WHERE credential_id = $1", cred_id
        )
        if row is None:
            await self._log("passkey", False, "unknown")
            raise Fail("passkey_failed", text="The hub doesn't know that passkey.")
        try:
            v = verify_authentication_response(
                credential=credential,
                expected_challenge=challenge,
                expected_rp_id=self.rp_id,
                expected_origin=self.origins,
                credential_public_key=row["public_key"],
                credential_current_sign_count=row["sign_count"],
                require_user_verification=True,
            )
        except (WebAuthnException, ValueError, KeyError, TypeError) as e:
            await self._log("passkey", False, type(e).__name__)
            raise Fail("passkey_failed", text="That passkey couldn't be checked.") from e
        await self.pool.execute(
            "UPDATE passkeys SET sign_count = $2, last_used_at = now() WHERE credential_id = $1",
            cred_id,
            v.new_sign_count,
        )
        await self._log("passkey", True)


class Challenge:
    """One passkey challenge, held by one connection, used once."""

    def __init__(self, purpose, value):
        self.purpose = purpose
        self.value = value
        self.expires = utcnow() + dt.timedelta(seconds=CHALLENGE_SECONDS)

    def take(self, purpose):
        if self.purpose != purpose or utcnow() > self.expires:
            return None
        return self.value
