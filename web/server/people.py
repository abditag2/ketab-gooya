"""Who may send books: people who sign in with Google. Used by server.py when data/google_client_id.txt is there (../README.md).

people.txt has a line for each person, an e-mail address. Somebody new gets in by giving the family code once, at the first sign-in; then the line
is written. A line taken out is a person shut out, at once. Google tells the address and nothing else is asked; what is kept is the address, and for
each browser a hash of the key that it holds, with the day when it ends.
"""
import hashlib
import json
import os
import re
import secrets
import threading
import time
import urllib.request

from google.auth import exceptions, jwt

CERTS = os.environ.get("GOOGLE_CERTS", "https://www.googleapis.com/oauth2/v1/certs")  # another address only in test.py
ISSUERS = ("accounts.google.com", "https://accounts.google.com")
DAYS = 90
MOST = 500  # browsers that are signed in


class People:
    def __init__(self, data):
        self.client = data / "google_client_id.txt"
        self.people = data / "people.txt"
        self.file = data / "sessions.json"
        self.lock = threading.Lock()
        self.certs, self.until = None, 0

    def client_id(self):
        """None: nobody has set up Google, and the family code alone lets in."""
        try:
            return self.client.read_text().strip() or None
        except OSError:
            return None

    def keys(self):
        """Google's public keys, asked for once an hour at most."""
        with self.lock:
            if self.certs is None or time.time() > self.until:
                with urllib.request.urlopen(CERTS, timeout=10) as a:
                    self.certs = json.load(a)
                self.until = time.time() + 3600
            return self.certs

    def address(self, token):
        """The e-mail address in what Google gave the page, or None if it is not from Google, not for this site, or too old."""
        try:
            facts = jwt.decode(token, certs=self.keys(), audience=self.client_id())
        except (ValueError, exceptions.GoogleAuthError):
            return None
        email = facts.get("email")
        if facts.get("iss") not in ISSUERS or facts.get("email_verified") is not True or not isinstance(email, str) or not re.fullmatch(r"[^\s@]+@[^\s@]+", email):
            return None
        return email.lower()

    def known(self, email):
        try:
            return email in {x.strip().lower() for x in self.people.read_text().splitlines()}
        except OSError:
            return False

    def add(self, email):
        with self.lock, open(self.people, "a") as f:
            f.write(email + "\n")

    def sessions(self):
        try:
            return {k: v for k, v in json.loads(self.file.read_text()).items() if v[1] > time.time()}
        except (OSError, ValueError):
            return {}

    def save(self, sessions):
        part = self.file.with_suffix(".part")
        part.write_text(json.dumps(sessions))
        part.replace(self.file)

    def begin(self, email):
        key = secrets.token_urlsafe(32)
        with self.lock:
            s = self.sessions()
            s[hashed(key)] = [email, time.time() + DAYS * 86400]
            self.save(dict(list(s.items())[-MOST:]))
        return key

    def end(self, key):
        with self.lock:
            s = self.sessions()
            if s.pop(hashed(key), None):
                self.save(s)

    def who(self, key):
        with self.lock:
            s = self.sessions().get(hashed(key))
        return s[0] if s and self.known(s[0]) else None


def hashed(key):
    return hashlib.sha256(key.encode()).hexdigest()
