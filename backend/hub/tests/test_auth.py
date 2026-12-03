"""Sign-in (plan item 12): the PIN with its lockout, passkeys, and that a
connection gets nothing before it signs in."""

import asyncio
import datetime as dt
import hashlib
import json

import asyncpg
from websockets.asyncio.client import connect

from conftest import TEST_ORIGIN, TEST_RP_ID
from hub.auth import android_origin
from softkey import SoftKey
from test_hub import recv, send, signed_in


async def ask(ws, msg):
    await ws.send(json.dumps(msg))
    return await recv(ws)


async def fresh(stack):
    ws = await connect(stack.url)
    ready = await recv(ws)
    assert ready["type"] == "ready"
    return ws, ready


async def db(stack, sql, *args):
    con = await asyncpg.connect(stack.dsn)
    try:
        return await con.fetch(sql, *args)
    finally:
        await con.close()


# ------------------------------------------------------------ before sign-in


async def test_ready_says_how_to_sign_in(stack):
    ws, ready = await fresh(stack)
    await ws.close()
    assert ready["auth"] == {"signed_in": False, "pin_set": True, "pin_locked_until": None,
                             "passkey": {"on": True, "count": 0}}


async def test_nothing_works_before_sign_in(stack):
    ws, _ = await fresh(stack)
    try:
        for msg in ({"type": "chat.send", "client_id": "a", "text": "hi", "mode": "fast"},
                    {"type": "chat.mode", "chat_id": None, "mode": "fast"},
                    {"type": "phone.reply", "reply_to": "x", "model": "fast", "text": "hi"},
                    {"type": "passkey.add.start"}):
            r = await ask(ws, msg)
            assert r["type"] == "error" and r["reason"] == "sign_in_first", r
        assert await ask(ws, {"type": "ping", "t": 3}) == {"type": "pong", "t": 3}
        assert not await db(stack, "SELECT 1 FROM messages")
    finally:
        await ws.close()


async def test_no_events_reach_a_connection_that_has_not_signed_in(stack):
    outsider, _ = await fresh(stack)
    try:
        async with signed_in(stack) as ws:
            await send(ws, "private", mode="fast")
            await recv(ws)
            await ws.send(json.dumps({"type": "chat.mode", "chat_id": None, "mode": "smart"}))
            await recv(ws)
        try:
            ev = await asyncio.wait_for(outsider.recv(), 0.5)
        except TimeoutError:
            ev = None
        # flint.state is the one thing it could see, and isn't sent to it either.
        assert ev is None, ev
    finally:
        await outsider.close()


# ------------------------------------------------------------ PIN


async def test_wrong_pin_counts_down_and_right_pin_resets(stack):
    ws, _ = await fresh(stack)
    try:
        r = await ask(ws, {"type": "auth.pin", "pin": "0000"})
        assert r == {"type": "auth.fail", "for": "auth.pin", "reason": "wrong_pin", "tries_left": 9}
        r = await ask(ws, {"type": "auth.pin", "pin": "0001"})
        assert r["tries_left"] == 8
        ok = await ask(ws, {"type": "auth.pin", "pin": stack.pin})
        assert ok["type"] == "auth.ok" and ok["method"] == "pin"
    finally:
        await ws.close()
    rows = await db(stack, "SELECT failed, locked_until FROM auth_pin")
    assert tuple(rows[0]) == (0, None)


async def test_ten_wrong_tries_lock_the_pin_for_15_minutes(stack):
    ws, _ = await fresh(stack)
    try:
        for n in range(9):
            r = await ask(ws, {"type": "auth.pin", "pin": "1234"})
            assert r["reason"] == "wrong_pin" and r["tries_left"] == 9 - n
        r = await ask(ws, {"type": "auth.pin", "pin": "1234"})
        assert r["reason"] == "locked" and r["tries_left"] == 0
        until = dt.datetime.fromisoformat(r["locked_until"])
        left = until - dt.datetime.now(dt.timezone.utc)
        assert dt.timedelta(minutes=14) < left <= dt.timedelta(minutes=15)
        # The right PIN doesn't help while it's locked.
        r = await ask(ws, {"type": "auth.pin", "pin": stack.pin})
        assert r["reason"] == "locked"
    finally:
        await ws.close()
    ws, ready = await fresh(stack)
    await ws.close()
    assert ready["auth"]["pin_locked_until"] == r["locked_until"]


async def test_after_the_lock_ends_there_are_ten_fresh_tries(stack):
    ws, _ = await fresh(stack)
    try:
        for _ in range(10):
            await ask(ws, {"type": "auth.pin", "pin": "1234"})
        await db(stack, "UPDATE auth_pin SET locked_until = now() - interval '1 second'")
        r = await ask(ws, {"type": "auth.pin", "pin": "1234"})
        assert r["reason"] == "wrong_pin" and r["tries_left"] == 9
        assert (await ask(ws, {"type": "auth.pin", "pin": stack.pin}))["type"] == "auth.ok"
    finally:
        await ws.close()


async def test_guesses_from_many_devices_at_once_still_stop_at_ten(stack):
    conns = [(await fresh(stack))[0] for _ in range(4)]
    try:
        async def guess(ws, pin):
            await ws.send(json.dumps({"type": "auth.pin", "pin": pin}))
            return await recv(ws)

        results = []
        for batch in range(4):
            results += await asyncio.gather(*(guess(ws, f"{batch}{i}99") for i, ws in
                                              enumerate(conns)))
        wrong = sorted(r["tries_left"] for r in results if r["reason"] == "wrong_pin")
        locked = [r for r in results if r["reason"] == "locked"]
        assert wrong == list(range(1, 10)) and len(locked) == 7, results
    finally:
        for ws in conns:
            await ws.close()


async def test_a_malformed_pin_is_not_counted(stack):
    ws, _ = await fresh(stack)
    try:
        for pin in ("123", "12345", "abcd", 1234, None, "１２３４"):
            r = await ask(ws, {"type": "auth.pin", "pin": pin})
            assert r["reason"] == "bad_pin", r
    finally:
        await ws.close()
    rows = await db(stack, "SELECT failed FROM auth_pin")
    assert rows[0]["failed"] == 0


async def test_no_pin_set_yet(stack):
    await db(stack, "DELETE FROM auth_pin")
    ws, ready = await fresh(stack)
    try:
        assert ready["auth"]["pin_set"] is False
        r = await ask(ws, {"type": "auth.pin", "pin": "1234"})
        assert r["reason"] == "no_pin"
    finally:
        await ws.close()


async def test_the_first_app_sets_the_pin_and_is_signed_in(stack):
    await db(stack, "DELETE FROM auth_pin")
    ws, _ = await fresh(stack)
    try:
        assert (await ask(ws, {"type": "auth.pin.first", "pin": "12"}))["reason"] == "bad_pin"
        r = await ask(ws, {"type": "auth.pin.first", "pin": "2468"})
        assert r["type"] == "auth.ok" and r["method"] == "pin"
        await send(ws, "hi", mode="fast")
        assert (await recv(ws))["type"] == "chat.ack"
    finally:
        await ws.close()
    ws, ready = await fresh(stack)
    try:
        assert ready["auth"]["pin_set"] is True
        # Once set, nobody can set it again this way, signed in or not.
        r = await ask(ws, {"type": "auth.pin.first", "pin": "1357"})
        assert r["reason"] == "pin_set"
        assert (await ask(ws, {"type": "auth.pin", "pin": "1357"}))["reason"] == "wrong_pin"
        assert (await ask(ws, {"type": "auth.pin", "pin": "2468"}))["type"] == "auth.ok"
        assert (await ask(ws, {"type": "auth.pin.first", "pin": "1357"}))["reason"] == "pin_set"
    finally:
        await ws.close()


async def test_two_apps_setting_the_first_pin_at_once_one_wins(stack):
    await db(stack, "DELETE FROM auth_pin")
    a, _ = await fresh(stack)
    b, _ = await fresh(stack)
    try:
        await a.send(json.dumps({"type": "auth.pin.first", "pin": "1111"}))
        await b.send(json.dumps({"type": "auth.pin.first", "pin": "2222"}))
        ra, rb = await recv(a), await recv(b)
    finally:
        await a.close()
        await b.close()
    assert sorted([ra["type"], rb["type"]]) == ["auth.fail", "auth.ok"]
    assert (ra.get("reason") or rb.get("reason")) == "pin_set"


async def test_the_pin_is_stored_hashed_and_tries_are_logged_without_it(stack):
    ws, _ = await fresh(stack)
    await ask(ws, {"type": "auth.pin", "pin": "9999"})
    await ask(ws, {"type": "auth.pin", "pin": stack.pin})
    await ws.close()
    row = (await db(stack, "SELECT hash, salt FROM auth_pin"))[0]
    assert stack.pin.encode() not in row["hash"] and len(row["hash"]) == 32
    events = await db(stack, "SELECT method, ok, reason FROM auth_events ORDER BY id")
    assert [tuple(e) for e in events] == [("pin", False, "wrong"), ("pin", True, None)]


# ------------------------------------------------------------ passkeys


async def add_passkey(stack, key, name="Fold 7"):
    async with signed_in(stack) as ws:
        r = await ask(ws, {"type": "passkey.add.start"})
        assert r["type"] == "passkey.add.options", r
        opts = r["options"]
        assert opts["rp"] == {"id": TEST_RP_ID, "name": "Cassini"}
        assert opts["authenticatorSelection"]["userVerification"] == "required"
        assert opts["authenticatorSelection"]["residentKey"] == "required"
        return await ask(ws, {"type": "passkey.add.finish", "name": name,
                              "credential": key.create(opts)})


async def passkey_sign_in(stack, key, **kw):
    ws, ready = await fresh(stack)
    r = await ask(ws, {"type": "auth.passkey.start"})
    assert r["type"] == "auth.passkey.options", r
    assert r["options"]["userVerification"] == "required"
    done = await ask(ws, {"type": "auth.passkey.finish", "credential": key.get(r["options"], **kw)})
    return ws, done


async def test_add_a_passkey_then_sign_in_with_it(stack):
    key = SoftKey(TEST_ORIGIN, TEST_RP_ID)
    added = await add_passkey(stack, key)
    assert added["type"] == "passkey.added" and added["name"] == "Fold 7"
    ws, done = await passkey_sign_in(stack, key)
    try:
        assert done["type"] == "auth.ok" and done["method"] == "passkey"
        await send(ws, "hi", mode="fast")
        assert (await recv(ws))["type"] == "chat.ack"
    finally:
        await ws.close()
    rows = await db(stack, "SELECT sign_count, last_used_at FROM passkeys")
    assert rows[0]["sign_count"] == 1 and rows[0]["last_used_at"] is not None
    ws, ready = await fresh(stack)
    await ws.close()
    assert ready["auth"]["passkey"] == {"on": True, "count": 1}


async def test_a_passkey_from_another_app_is_refused(stack):
    # Signed with a different key, so its origin isn't the app's.
    other = android_origin(hashlib.sha256(b"someone else's app").hexdigest())
    key = SoftKey(other, TEST_RP_ID)
    r = await add_passkey(stack, key)
    assert r["type"] == "auth.fail" and r["reason"] == "passkey_failed"
    assert not await db(stack, "SELECT 1 FROM passkeys")

    key = SoftKey(TEST_ORIGIN, TEST_RP_ID)
    await add_passkey(stack, key)
    ws, done = await passkey_sign_in(stack, key, origin=other)
    await ws.close()
    assert done["reason"] == "passkey_failed"


async def test_a_passkey_without_the_fingerprint_is_refused(stack):
    key = SoftKey(TEST_ORIGIN, TEST_RP_ID)
    async with signed_in(stack) as ws:
        opts = (await ask(ws, {"type": "passkey.add.start"}))["options"]
        r = await ask(ws, {"type": "passkey.add.finish",
                           "credential": key.create(opts, user_verified=False)})
    assert r["reason"] == "passkey_failed"

    await add_passkey(stack, key)
    ws, done = await passkey_sign_in(stack, key, user_verified=False)
    await ws.close()
    assert done["reason"] == "passkey_failed"


async def test_a_forged_or_replayed_passkey_answer_is_refused(stack):
    key = SoftKey(TEST_ORIGIN, TEST_RP_ID)
    await add_passkey(stack, key)

    # Signed by a different private key under the same credential id.
    forger = SoftKey(TEST_ORIGIN, TEST_RP_ID)
    forger.cred_id, forger.user_handle = key.cred_id, key.user_handle
    ws, done = await passkey_sign_in(stack, forger)
    await ws.close()
    assert done["reason"] == "passkey_failed"

    # A good answer, sent twice: the challenge works once.
    ws, _ = await fresh(stack)
    try:
        opts = (await ask(ws, {"type": "auth.passkey.start"}))["options"]
        cred = key.get(opts)
        assert (await ask(ws, {"type": "auth.passkey.finish", "credential": cred}))["type"] == \
            "auth.ok"
        again = await ask(ws, {"type": "auth.passkey.finish", "credential": cred})
        assert again["reason"] == "passkey_failed"
    finally:
        await ws.close()

    # An answer to a challenge the hub never gave.
    ws, _ = await fresh(stack)
    try:
        opts = (await ask(ws, {"type": "auth.passkey.start"}))["options"]
        cred = key.get(opts, challenge="bm90LXRoZS1odWJzLWNoYWxsZW5nZQ")
        r = await ask(ws, {"type": "auth.passkey.finish", "credential": cred})
        assert r["reason"] == "passkey_failed"
        # A finish with no start before it.
        r = await ask(ws, {"type": "auth.passkey.finish", "credential": key.get(opts)})
        assert r["reason"] == "passkey_failed"
        r = await ask(ws, {"type": "auth.passkey.finish", "credential": "junk"})
        assert r["reason"] == "passkey_failed"
    finally:
        await ws.close()


async def test_passkey_sign_in_before_any_passkey_exists(stack):
    ws, _ = await fresh(stack)
    r = await ask(ws, {"type": "auth.passkey.start"})
    await ws.close()
    assert r["reason"] == "no_passkeys"


async def test_passkeys_off_until_the_app_key_is_set(stack):
    stack.hub.auth.passkeys_on = False
    ws, ready = await fresh(stack)
    try:
        assert ready["auth"]["passkey"]["on"] is False
        r = await ask(ws, {"type": "auth.passkey.start"})
        assert r["reason"] == "passkey_off"
        assert (await ask(ws, {"type": "auth.pin", "pin": stack.pin}))["type"] == "auth.ok"
        r = await ask(ws, {"type": "passkey.add.start"})
        assert r["reason"] == "passkey_off"
    finally:
        await ws.close()


def test_android_origin_is_the_base64url_signing_key_hash():
    hexed = "AB:" * 31 + "CD"
    assert android_origin(hexed) == android_origin(hexed.replace(":", "").lower())
    assert android_origin(hexed) == "android:apk-key-hash:" + \
        "q6urq6urq6urq6urq6urq6urq6urq6urq6urq6urq80"


# ------------------------------------------------------------ until the app closes


async def pin_sign_in(stack):
    ws, _ = await fresh(stack)
    ok = await ask(ws, {"type": "auth.pin", "pin": stack.pin})
    assert ok["type"] == "auth.ok" and ok["resumed"] is False and len(ok["resume_token"]) >= 40
    return ws, ok["resume_token"]


async def test_a_reconnect_resumes_without_asking_again(stack):
    ws, token = await pin_sign_in(stack)
    await ws.close()  # e.g. Wi-Fi to mobile data
    ws, _ = await fresh(stack)
    try:
        ok = await ask(ws, {"type": "auth.resume", "token": token})
        assert ok == {"type": "auth.ok", "method": "pin", "resumed": True, "resume_token": token}
        await send(ws, "hi", mode="fast")
        assert (await recv(ws))["type"] == "chat.ack"
    finally:
        await ws.close()
    # Only a hash is stored.
    rows = await db(stack, "SELECT token_hash FROM auth_sessions")
    assert len(rows) == 1 and token.encode() not in rows[0]["token_hash"]


async def test_a_made_up_token_does_not_resume(stack):
    ws, _ = await fresh(stack)
    try:
        for token in ("nope", "", None, 5, "x" * 500):
            r = await ask(ws, {"type": "auth.resume", "token": token})
            assert r["reason"] == "resume_expired", r
        r = await ask(ws, {"type": "chat.send", "client_id": "a", "text": "hi"})
        assert r["reason"] == "sign_in_first"
    finally:
        await ws.close()


async def test_a_token_unused_for_24_hours_is_forgotten(stack):
    ws, token = await pin_sign_in(stack)
    await ws.close()
    await asyncio.sleep(0.2)  # the close updates last_used_at
    await db(stack, "UPDATE auth_sessions SET last_used_at = now() - interval '24 hours 1 minute'")
    ws, _ = await fresh(stack)
    try:
        r = await ask(ws, {"type": "auth.resume", "token": token})
        assert r["reason"] == "resume_expired"
    finally:
        await ws.close()
    assert not await db(stack, "SELECT 1 FROM auth_sessions")


async def test_a_token_unused_for_23_hours_still_resumes(stack):
    ws, token = await pin_sign_in(stack)
    await ws.close()
    await asyncio.sleep(0.2)
    await db(stack, "UPDATE auth_sessions SET last_used_at = now() - interval '23 hours 59 minutes'")
    ws, _ = await fresh(stack)
    try:
        assert (await ask(ws, {"type": "auth.resume", "token": token}))["type"] == "auth.ok"
    finally:
        await ws.close()


async def test_closing_the_connection_restarts_the_24_hours(stack):
    ws, token = await pin_sign_in(stack)
    await db(stack, "UPDATE auth_sessions SET last_used_at = now() - interval '23 hours'")
    await ws.close()
    await asyncio.sleep(0.2)
    rows = await db(stack, "SELECT now() - last_used_at < interval '1 minute' AS fresh"
                           " FROM auth_sessions")
    assert rows[0]["fresh"] is True


async def test_sign_out_ends_the_token(stack):
    ws, token = await pin_sign_in(stack)
    try:
        assert await ask(ws, {"type": "auth.signout"}) == {"type": "auth.signed_out"}
        r = await ask(ws, {"type": "chat.send", "client_id": "a", "text": "hi"})
        assert r["reason"] == "sign_in_first"
    finally:
        await ws.close()
    ws, _ = await fresh(stack)
    try:
        r = await ask(ws, {"type": "auth.resume", "token": token})
        assert r["reason"] == "resume_expired"
    finally:
        await ws.close()


async def test_each_sign_in_gets_its_own_token(stack):
    a, ta = await pin_sign_in(stack)
    b, tb = await pin_sign_in(stack)
    await a.close()
    await b.close()
    assert ta != tb
    assert len(await db(stack, "SELECT 1 FROM auth_sessions")) == 2
