"""Who may send books: people who sign in with Google. Used by server.py when data/google_client_id.txt is there (../README.md).

people.txt has a line for each person who has signed in, an e-mail address. A minus before an address shuts that person out, at once. Google tells the
address and nothing else is asked; what is kept is the address, and for each browser a hash of the key that it holds, with the day when it ends.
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
EACH = 10  # of one person


class People:
    def __init__(self, data):
        self.client = data / "google_client_id.txt"
        self.people = data / "people.txt"
        self.file = data / "sessions.json"
        self.lock = threading.Lock()
        self.certs, self.until = None, 0

    def client_id(self):
        """None: nobody has set up Google, and whoever can open the page can send books."""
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

    def lines(self):
        try:
            return {meant(x) for x in self.people.read_text().splitlines()}
        except OSError:
            return set()

    def welcome(self, email):
        """Somebody new gets a line. False: this person is shut out."""
        with self.lock:
            lines = self.lines()
            if "-" + email in lines:
                return False
            if email not in lines:
                text = self.people.read_text() if lines else ""
                with open(self.people, "a") as f:
                    f.write(("" if not text or text.endswith("\n") else "\n") + email + "\n")  # an editor may leave the last line without its end
        return True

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
            for old in [k for k, v in s.items() if v[0] == email][: 1 - EACH]:
                del s[old]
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
        lines = self.lines()
        return s[0] if s and s[0] in lines and "-" + s[0] not in lines else None


def meant(line):
    """A line of people.txt without blanks and invisible marks, and with a plain minus for any dash: "- somebody@example.com" shuts out too."""
    return re.sub("^[\u2010-\u2015\u2212]", "-", "".join(c for c in line.lower() if c.isprintable() and not c.isspace()))


def hashed(key):
    return hashlib.sha256(key.encode()).hexdigest()
