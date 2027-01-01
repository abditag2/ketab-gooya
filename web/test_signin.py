"""Tries signing in with Google, with a key of our own in Google's place: ./run.sh test_signin.py (a few seconds)."""
import datetime
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID
from google.auth import crypt, jwt

HERE = Path(__file__).resolve().parent
BASE = "http://127.0.0.1:8767/api"
SITE = "123-abc.apps.googleusercontent.com"


def ask(path, data=None, method=None, **headers):
    r = urllib.request.Request(BASE + path, data if data is None or isinstance(data, bytes) else json.dumps(data).encode(), {k.replace("_", "-"): v for k, v in headers.items()}, method=method)
    try:
        with urllib.request.urlopen(r) as a:
            return a.status, json.loads(a.read())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read())


def pair():
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "test")])
    now = datetime.datetime.now(datetime.timezone.utc)
    cert = x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key()).serial_number(1).not_valid_before(now - datetime.timedelta(1)).not_valid_after(
        now + datetime.timedelta(1)).sign(key, hashes.SHA256())
    pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.TraditionalOpenSSL, serialization.NoEncryption())
    return crypt.RSASigner.from_string(pem, "k"), cert.public_bytes(serialization.Encoding.PEM).decode()


with tempfile.TemporaryDirectory() as tmp:
    google, cert = pair()
    thief, _ = pair()
    data = Path(tmp, "data")
    data.mkdir()
    Path(tmp, "certs").write_text(json.dumps({"k": cert}))
    (data / "google_client_id.txt").write_text(SITE + "\n")
    (data / "people.txt").write_text("Friend@example.com\n")

    def token(signer=google, **other):
        now = int(time.time())
        return jwt.encode(signer, {"iss": "https://accounts.google.com", "aud": SITE, "sub": "1", "iat": now, "exp": now + 3600, "email": "friend@example.com", "email_verified": True, **other}).decode()

    def enter(t):
        return ask("/signin", {"token": t})

    server = subprocess.Popen([sys.executable, HERE / "server/server.py"], env={**os.environ, "DATA": str(data), "PORT": "8767", "GOOGLE_CERTS": Path(tmp, "certs").as_uri()}, stdout=subprocess.DEVNULL)
    try:
        while True:
            try:
                assert ask("/health")[1]["google"] == SITE
                break
            except OSError:
                time.sleep(0.2)
        old = int(time.time()) - 7200
        for bad in (token(thief), token(aud="another"), token(iss="https://evil.example"), token(email_verified=False), token(iat=old, exp=old + 3600), token(email="a\nb@c.d"), "x.y.z", ""):
            assert enter(bad)[0] == 401, bad
        assert ask("/signin", b"[]")[0] == 400 and ask("/signin", {"token": 1})[0] == 400

        assert ask("/may")[0] == 401 and ask("/may", X_Key="wrong")[0] == 401
        assert ask("/books", b"text", X_Key="wrong")[0] == 401 and ask("/samples/nothing", b"", X_Key="wrong")[0] == 401
        status, friend = enter(token())
        assert status == 201 and ask("/may", X_Key=friend["key"])[0] == 200

        new = token(email="New@Example.com")
        status, second = enter(new)
        assert status == 201 and second["email"] == "new@example.com" and "new@example.com" in (data / "people.txt").read_text(), "whoever signs in is in"
        assert ask("/signin", {"token": new, "code": ""})[0] == 201, "a page from before, which still sends a password"
        assert (data / "people.txt").read_text().count("new@") == 1

        people = data / "people.txt"
        for shut in ("-friend@example.com\nnew@example.com\n",
                     "friend@example.com\nnew@example.com\n-friend@example.com\n",
                     "- friend@example.com\nfriend@example.com\nnew@example.com",
                     "new@example.com\n \u2013\u200e Friend@Example.com\n"):
            people.write_text("friend@example.com\n")
            assert ask("/may", X_Key=friend["key"])[0] == 200
            people.write_text(shut)
            assert ask("/may", X_Key=friend["key"])[0] == 401 and enter(token()) == (403, {"error": "shut"}), f"a minus shuts out at once: {shut!r}"
            assert ask("/may", X_Key=second["key"])[0] == 200
        people.unlink()
        assert enter(new)[0] == 201 and people.read_text() == "new@example.com\n", "the first of all"
        people.write_text("-friend@example.com")
        assert enter(new)[0] == 201 and people.read_text() == "-friend@example.com\nnew@example.com\n", "somebody new gets a line of their own"
        keys = [enter(new)[1]["key"] for _ in range(11)]
        assert [ask("/may", X_Key=k)[0] for k in keys] == [401] + [200] * 10, "nobody can push the others out"
        second = {"key": keys[-1]}
        assert ask("/signin", method="DELETE", X_Key=second["key"])[0] == 200 and ask("/may", X_Key=second["key"])[0] == 401
        assert second["key"] not in (data / "sessions.json").read_text()
        print("all right")
    finally:
        server.terminate()
        server.wait()
