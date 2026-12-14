#!/usr/bin/env python3
"""Local JWT test fixture (not part of the repository). Keys stay in /tmp/b4.

  mk.py jwks                         write www/jwks.json (public key only, kid test-1)
  mk.py token SUB APPSPACE [aud] [iss] [exp_offset_s] [alg]
  mk.py badkey SUB APPSPACE          token signed by an unknown key (kid test-1)
"""
import json
import os
import sys
import time

import jwt
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from jwt.algorithms import RSAAlgorithm

D = "/tmp/b4"
KEY = f"{D}/private.pem"
WWW = f"{D}/www"
ISS = "https://idp.local.test/"
AUD = "simplemultitenancy-api"


def load_key():
    if not os.path.exists(KEY):
        k = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        with open(KEY, "wb") as f:
            f.write(k.private_bytes(serialization.Encoding.PEM,
                                    serialization.PrivateFormat.PKCS8,
                                    serialization.NoEncryption()))
    with open(KEY, "rb") as f:
        return serialization.load_pem_private_key(f.read(), None)


def write_jwks():
    pub = load_key().public_key()
    jwk = json.loads(RSAAlgorithm.to_jwk(pub))
    jwk.update(kid="test-1", use="sig", alg="RS256")
    os.makedirs(WWW, exist_ok=True)
    with open(f"{WWW}/jwks.json", "w") as f:
        json.dump({"keys": [jwk]}, f)


def claims(sub, appspace, aud=AUD, iss=ISS, exp_offset=900):
    now = int(time.time())
    return {"sub": sub, "appspace_id": appspace, "aud": aud, "iss": iss,
            "iat": now, "nbf": now - 5, "exp": now + exp_offset}


def main(argv):
    cmd = argv[1]
    if cmd == "jwks":
        write_jwks()
        return
    if cmd == "token":
        sub, appspace = argv[2], argv[3]
        aud = argv[4] if len(argv) > 4 and argv[4] else AUD
        iss = argv[5] if len(argv) > 5 and argv[5] else ISS
        exp_offset = int(argv[6]) if len(argv) > 6 and argv[6] else 900
        alg = argv[7] if len(argv) > 7 else "RS256"
        body = claims(sub, appspace, aud, iss, exp_offset)
        if alg == "none":
            print(jwt.encode(body, None, algorithm="none"))
        else:
            print(jwt.encode(body, load_key(), algorithm="RS256", headers={"kid": "test-1"}))
        return
    if cmd == "badkey":
        other = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        print(jwt.encode(claims(argv[2], argv[3]), other, algorithm="RS256", headers={"kid": "test-1"}))
        return
    raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
