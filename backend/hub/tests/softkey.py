"""A software passkey for the tests: does what Android's Credential Manager
does for the app, with an EC P-256 key held in memory.

It answers the hub's options with the same JSON shapes the app passes on
(WebAuthn's RegistrationResponseJSON / AuthenticationResponseJSON), signed
under an Android app origin, so py_webauthn checks it exactly as it will
check the phone's."""

import base64
import hashlib
import json
import os
import struct

import cbor2
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec


def b64u(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def unb64u(text):
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


class SoftKey:
    def __init__(self, origin, rp_id):
        self.origin = origin
        self.rp_id = rp_id
        self.key = ec.generate_private_key(ec.SECP256R1())
        self.cred_id = os.urandom(32)
        self.count = 0
        self.user_handle = None

    def _cose_key(self):
        nums = self.key.public_key().public_numbers()
        return cbor2.dumps({1: 2, 3: -7, -1: 1, -2: nums.x.to_bytes(32, "big"),
                            -3: nums.y.to_bytes(32, "big")})

    def _client_data(self, kind, challenge, origin=None):
        return json.dumps({"type": kind, "challenge": challenge,
                           "origin": origin or self.origin,
                           "androidPackageName": "dev.riley.cassini"}).encode()

    def create(self, options, *, origin=None, rp_id=None, user_verified=True):
        """A new credential for the hub's passkey.add.options."""
        assert options["rp"]["id"] == self.rp_id
        self.user_handle = options["user"]["id"]
        flags = 0x41 | (0x04 if user_verified else 0)  # UP, AT, maybe UV
        auth_data = (hashlib.sha256((rp_id or self.rp_id).encode()).digest()
                     + bytes([flags]) + struct.pack(">I", self.count)
                     + bytes(16) + struct.pack(">H", len(self.cred_id)) + self.cred_id
                     + self._cose_key())
        att = cbor2.dumps({"fmt": "none", "attStmt": {}, "authData": auth_data})
        cd = self._client_data("webauthn.create", options["challenge"], origin)
        return {
            "id": b64u(self.cred_id),
            "rawId": b64u(self.cred_id),
            "type": "public-key",
            "response": {"clientDataJSON": b64u(cd), "attestationObject": b64u(att),
                         "transports": ["internal", "hybrid"]},
            "clientExtensionResults": {},
            "authenticatorAttachment": "platform",
        }

    def get(self, options, *, origin=None, user_verified=True, challenge=None):
        """An assertion for the hub's auth.passkey.options."""
        assert options["rpId"] == self.rp_id
        allowed = [c["id"] for c in options.get("allowCredentials", [])]
        assert not allowed or b64u(self.cred_id) in allowed
        self.count += 1
        flags = 0x01 | (0x04 if user_verified else 0)
        auth_data = (hashlib.sha256(self.rp_id.encode()).digest()
                     + bytes([flags]) + struct.pack(">I", self.count))
        cd = self._client_data("webauthn.get", challenge or options["challenge"], origin)
        sig = self.key.sign(auth_data + hashlib.sha256(cd).digest(), ec.ECDSA(hashes.SHA256()))
        return {
            "id": b64u(self.cred_id),
            "rawId": b64u(self.cred_id),
            "type": "public-key",
            "response": {"clientDataJSON": b64u(cd), "authenticatorData": b64u(auth_data),
                         "signature": b64u(sig), "userHandle": self.user_handle},
            "clientExtensionResults": {},
            "authenticatorAttachment": "platform",
        }
