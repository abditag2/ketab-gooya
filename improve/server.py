"""Takes in the words that readers of the app let it send (docs/IMPROVE.md). Python alone, no packages.

    python3 server.py [--port 8899] [--db words.db]

It answers POST /words with a JSON list of at most 10 items, and nothing else. What does not look exactly like what the app sends is refused. It
writes down no address, no time and no order: rows get numbers by chance, so that nobody can tell which came together. It speaks plain HTTP on this
computer only; in front of it stands a web server with a certificate, whose own log must be off for this path.
"""
import argparse, hashlib, json, re, secrets, sqlite3, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ITEMS, BYTES = 10, 32_000
RATE, WINDOW = 30, 3600  # posts from one address in an hour
MARKS = "\u064b-\u0652\u0670"
WORD = re.compile(f"[\u0621-\u063a\u0641-\u064a\u0671-\u06d3{MARKS}\u200c]{{1,80}}")
NUMBER = re.compile(r"(\d[\s\W_]*){5}")
ADDRESS = re.compile(r"@|www|https?:|[\w-]\.[a-z]{2,}", re.I)
FIELDS = {"word", "sentence", "readings", "choice", "written", "app", "model"}


def whole(x, low, high):
    return type(x) is int and low <= x <= high


def reading(x):
    return (
        isinstance(x, dict) and set(x) == {"text", "letters", "signs"} and all(isinstance(x[k], str) and WORD.fullmatch(x[k]) for k in ("text", "letters"))
        and isinstance(x["signs"], list) and len(x["signs"]) == len(x["letters"]) and all(whole(s, 0, 23) or whole(s, 255, 255) for s in x["signs"])
    )


def good(x):
    """Is this an item as the app makes them, with nothing in it that tells who somebody is?"""
    return (
        isinstance(x, dict) and set(x) == FIELDS and isinstance(x["word"], str) and WORD.fullmatch(x["word"]) is not None and len(x["word"]) <= 20
        and isinstance(x["sentence"], str) and 0 < len(x["sentence"]) <= 210 and not re.search(r"[\x00-\x1f<>]", x["sentence"])
        and not NUMBER.search(x["sentence"]) and not ADDRESS.search(x["sentence"])
        and isinstance(x["readings"], list) and 1 <= len(x["readings"]) <= 4 and all(reading(r) and r["letters"] == x["word"] for r in x["readings"])
        and (x["choice"] is None or whole(x["choice"], 0, len(x["readings"]) - 1)) and (x["written"] is None or reading(x["written"]))
        and not (x["choice"] is not None and x["written"] is not None)
        and isinstance(x["app"], str) and re.fullmatch(r"[\w.]{1,20}", x["app"]) is not None and whole(x["model"], 1, 9999)
    )


class Store:
    def __init__(self, path):
        self.lock, self.db = threading.Lock(), sqlite3.connect(path, check_same_thread=False)
        self.db.execute("pragma secure_delete = on")
        self.db.execute("create table if not exists words (id integer primary key, item text not null unique)")

    def add(self, items):
        with self.lock, self.db:
            for x in items:  # the same item twice: the phone did not hear that it had arrived
                self.db.execute("insert or ignore into words values (?, ?)", (secrets.randbits(62), json.dumps(x, ensure_ascii=False, sort_keys=True)))

    def all(self):
        with self.lock:
            return [json.loads(x) for (x,) in self.db.execute("select item from words order by id")]


class Rate:
    """Counts the posts of an address without keeping it: only a hash with a key that lives in memory and is thrown away every hour."""

    def __init__(self, most=RATE, window=WINDOW, clock=time.monotonic):
        self.most, self.window, self.clock, self.lock = most, window, clock, threading.Lock()
        self.until = -1.0

    def allows(self, address):
        with self.lock:
            if self.clock() >= self.until:
                self.key, self.seen, self.until = secrets.token_bytes(16), {}, self.clock() + self.window
            k = hashlib.blake2b(address.encode(), key=self.key, digest_size=8).digest()
            self.seen[k] = self.seen.get(k, 0) + 1
            return self.seen[k] <= self.most


def handler(store, rate):
    class Handler(BaseHTTPRequestHandler):
        timeout, server_version, sys_version = 15, "words", ""

        def do_POST(self):
            size = self.headers.get("Content-Length", "")
            if self.path != "/words":
                return self.answer(404)
            if not rate.allows(self.headers.get("X-Forwarded-For", self.client_address[0]).split(",")[-1].strip()):
                return self.answer(429)
            if not size.isdecimal() or int(size) > BYTES:
                return self.answer(413)
            try:
                items = json.loads(self.rfile.read(int(size)))
            except (ValueError, RecursionError):
                return self.answer(400)
            if not isinstance(items, list) or not 1 <= len(items) <= ITEMS or not all(map(good, items)):
                return self.answer(400)
            store.add(items)
            self.answer(204)

        def answer(self, code):
            self.send_response(code)
            self.send_header("Content-Length", "0")
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True

        def log_message(self, *_):
            pass  # it would write down addresses and times

    return Handler


def serve(port, path):
    return ThreadingHTTPServer(("127.0.0.1", port), handler(Store(path), Rate()))


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--port", type=int, default=8899)
    p.add_argument("--db", default="words.db")
    a = p.parse_args()
    print(f"http://localhost:{a.port}/words -> {a.db}")
    serve(a.port, a.db).serve_forever()
