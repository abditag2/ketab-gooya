"""The web server of Ketab Gooya: takes a book, makes it into sound with the app's own code (../maker), and gives it back.

    python server.py            settings are environment variables, see below; ../run.sh sets them

Only the standard library, with PyAV for MP3 and pypdfium2 for the pages of a PDF (pages.py).

What it promises to readers, and where that is kept:
- a book is deleted when its audio is made or has failed (finish); the audio, and the text that is shown beside it, stay until
  the sender deletes them, or go after KEEP_DAYS if that is set (sweep);
- a sentence is kept longer only if a listener marks a word in it and presses the button that says so (mark): the word, the sentence and what the
  listener wrote, without the book's title or id and without the time;
- a book that its sender deletes is closed to everybody at once, and gone after BACK_HOURS, or at once if the sender says so (trash, remove);
- nothing is listed: a book is found only by its random id, which only its sender gets (new_book). A file that was made before is not made again (twin):
  its new sender gets a book of their own with the same sound, and is told nothing of the other;
- nothing about a book is written to a log: say() gets ids cut short, and numbers.
"""
import hashlib
import hmac
import json
import os
import re
import secrets
import shutil
import signal
import subprocess
import sys
import threading
import time
import urllib.parse
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import av

import samples
from people import People

HERE = Path(__file__).resolve().parent
SITE = HERE.parent / "site"
ASSETS = HERE.parent.parent / "app/src/main/assets"
MAKER = HERE.parent / "maker/build/install/maker/bin/maker"
DATA = Path(os.environ.get("DATA", HERE.parent / "data"))
PORT = int(os.environ.get("PORT", 8765))
HOST = os.environ.get("HOST", "127.0.0.1")  # only this computer: the tunnel runs on it
THREADS = os.environ.get("THREADS", str(min(4, os.cpu_count() or 2)))
KEEP_DAYS = float(os.environ.get("KEEP_DAYS", 0))  # 0: until its sender deletes it
MAX_MB = int(os.environ.get("MAX_MB", 60))
BACK_HOURS = 24  # so long a book that its sender deleted can be taken back
MAX_WAITING = 10
MIN_FREE_GB = 5
QUIET = 15 * 60  # seconds without a word from the maker: it hangs
LONGEST = 72 * 3600  # seconds for one book
MARKS = 300  # words that can be marked in one book
KINDS = ("extra", "missing", "wrong", "sound")  # an ezafe too many, one that is missing, wrong vowels, sounds bad

CODES = DATA / "codes.txt"  # a line for each code; read every time, so a line taken out is a person shut out
BOOKS = DATA / "books"
MARKED = DATA / "marked.jsonl"
people = People(DATA)
ID = re.compile(r"[A-Za-z0-9_-]{22}")
FILES = {"index.html": "text/html; charset=utf-8", "app.js": "text/javascript; charset=utf-8", "config.js": "text/javascript; charset=utf-8", "style.css": "text/css; charset=utf-8",
         "robots.txt": "text/plain", "icon.svg": "image/svg+xml", "vazirmatn.woff2": "font/woff2", "vazirmatn-bold.woff2": "font/woff2",
         "landing.js": "text/javascript; charset=utf-8", "window.js": "text/javascript; charset=utf-8", "voice.mp3": "audio/mpeg"}

lock = threading.RLock()  # for the states and the running maker
guesses = threading.Lock()  # one wrong code a second, for all together
wake = threading.Event()
running = None  # (id, process)


def say(*words):
    print(time.strftime("%Y-%m-%d %H:%M"), *words, flush=True)


# ---- a book is a folder with state.json, the file sent (until it is made), text/ (until then) and audio/

def folder(id):
    return BOOKS / id


def load(id):
    try:
        return json.loads((folder(id) / "state.json").read_text())
    except (OSError, ValueError):
        return None


def change(id, **facts):
    """Saves new facts of a book; None if it was deleted meanwhile."""
    with lock:
        state = load(id)
        if state is None:
            return None
        state.update(facts)
        save(id, state)
        return state


def save(id, state):
    part = folder(id) / "state.part"
    part.write_text(json.dumps(state, ensure_ascii=False))
    part.replace(folder(id) / "state.json")


def everything():
    books = [(p.name, load(p.name)) for p in BOOKS.iterdir() if ID.fullmatch(p.name)]
    return sorted(((i, s) for i, s in books if s), key=lambda b: b[1]["sent"])


def waiting():
    line = [(i, s) for i, s in everything() if s["state"] in ("waiting", "making") and "trashed" not in s]
    return [i for i, s in sorted(line, key=lambda b: b[1]["state"] != "making")]  # one that was taken back is older than the one being made


def full():
    return len(waiting()) >= MAX_WAITING or shutil.disk_usage(DATA).free < MIN_FREE_GB << 30


def left(s):
    p = s["progress"]
    return round(s["worked"] * (1 - p) / p) if p > 0.03 and s["state"] == "making" else None


def new_book(source, title, own=""):
    with open(source, "rb") as f:
        head = f.read(1024)
        f.seek(0)
        file = hashlib.file_digest(f, "sha256").hexdigest()
    kind = "pdf" if b"%PDF-" in head else "epub" if head[:4] == b"PK\x03\x04" else "txt"
    id = secrets.token_urlsafe(16)
    folder(id).mkdir()
    source.replace(folder(id) / "book")
    save(id, {"state": "waiting", "title": title, "kind": kind, "file": file, "sent": time.time(), "progress": 0, "worked": 0, "chapters": []} | ({"own": own} if own else {}))
    twin(id)
    wake.set()
    return id


def maker_id():
    """Changes with the program and its models, so that sound of an older voice is not given again."""
    h = hashlib.sha256()
    for f in sorted(MAKER.parent.parent.glob("lib/maker*.jar")):
        h.update(f.read_bytes())
    for f in sorted((ASSETS / "models").glob("*")):
        h.update(f"{f.name} {f.stat().st_size}".encode())
    return h.hexdigest()


MADE_BY = maker_id()


def twin(id):
    """The same file was made before and is still here: this book gets that sound (one copy on the disk), and is done."""
    with lock:
        me = load(id)
        for other, s in everything():
            if me and me.get("file") and other != id and s["state"] == "done" and s.get("file") == me["file"] and s.get("by") == MADE_BY and s.get("text"):
                try:
                    (folder(id) / "audio").mkdir(exist_ok=True)
                    for f in (folder(other) / "audio").iterdir():
                        (folder(id) / "audio" / f.name).unlink(missing_ok=True)
                        os.link(f, folder(id) / "audio" / f.name)
                    rename(folder(other) / "book.epub", folder(id) / "book.epub", me["title"] if s["kind"] != "epub" else None)
                except (OSError, zipfile.BadZipFile):
                    return False
                finish(id, state="done", progress=1, by=MADE_BY, **{k: s[k] for k in ("chapters", "text", "foreign", "page", "pages") if k in s})
                say(id[:4], "was made before")
                return True
    return False


def rename(source, to, title):
    """Copies an EPUB file of ours with another title: the first may tell something about who gave it. None: the reader's own file, as it is."""
    if title is None:
        return shutil.copyfile(source, to)
    title = "".join(c for c in title if c.isprintable()).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;").encode()
    with zipfile.ZipFile(source) as i, zipfile.ZipFile(to, "w", zipfile.ZIP_DEFLATED) as o:
        for f in i.infolist():
            data = i.read(f)
            for name, before, after in (("book.opf", b"<dc:title>", b"</dc:title>"), ("toc.ncx", b"<docTitle><text>", b"</text>"), ("nav.xhtml", b"<title>", b"</title>")):
                if f.filename.endswith("/" + name):
                    a = data.index(before) + len(before)
                    data = data[:a] + title + data[data.index(after, a):]
            o.writestr(f, data)


def stop(process):
    """The maker and the helpers it started."""
    if process.poll() is None:
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass


def delete(id):
    """For good."""
    with lock:
        if running and running[0] == id:
            stop(running[1])
            running[1].wait(10)
        shutil.rmtree(folder(id), ignore_errors=True)
        if folder(id).exists():
            shutil.rmtree(folder(id))


def trash(id):
    """Nobody can open it any more; its sender can take it back until the time that is returned. Then sweep() deletes it."""
    with lock:
        s = load(id)
        if s["state"] == "failed" and not s["chapters"]:
            return delete(id)
        s = change(id, trashed=time.time(), **({"state": "waiting"} if s["state"] == "making" else {}))
        if running and running[0] == id:
            stop(running[1])
        return ends(s)


def ends(s):
    """When a book goes for good."""
    return min([s[k] + long for k, long in (("finished", KEEP_DAYS * 86400), ("trashed", BACK_HOURS * 3600)) if k in s and long], default=None)


def retitle(id):
    """The title in the text file follows the title of the book. A reader's own EPUB stays as it is."""
    with lock:
        s = load(id)
        epub, part = folder(id) / "book.epub", folder(id) / "epub.part"
        if s and s["kind"] != "epub" and epub.exists():
            rename(epub, part, s["title"])
            part.replace(epub)


def finish(id, **facts):
    """The book and its text go now; the audio stays until sweep()."""
    d = folder(id)
    (d / "book").unlink(missing_ok=True)
    shutil.rmtree(d / "text", ignore_errors=True)
    for f in [*d.glob("audio/*.wav"), *d.glob("audio/*.part")]:
        f.unlink()
    change(id, finished=time.time(), **facts)


def sweep():
    for id, s in everything():
        end = ends(s)
        if end and end < time.time():
            delete(id)
    for d in BOOKS.iterdir():  # what a deletion could not remove
        if load(d.name) is None and d.stat().st_mtime < time.time() - 3600:
            shutil.rmtree(d, ignore_errors=True)


def sweeping():  # not in work(): a book takes hours, and the others must go in time
    while True:
        try:
            sweep()
        except Exception as e:
            say("trouble:", type(e).__name__)
        time.sleep(300)


# ---- making

def mp3(wav, out):
    """48 kbit/s, mono: about 21 MB an hour. No header in front, so that the chapters can be put one after another."""
    part = out.with_suffix(".mp3part")
    with av.open(str(wav)) as i, av.open(str(part), "w", format="mp3", options={"write_xing": "0", "id3v2_version": "0"}) as o:
        stream = o.add_stream("libmp3lame", rate=24000, layout="mono", bit_rate=48000)
        for frame in i.decode(audio=0):
            o.mux(stream.encode(frame))
        o.mux(stream.encode(None))
    part.replace(out)


def make(id):
    global running
    if twin(id):
        return
    d = folder(id)
    with lock:
        state = load(id)
        if state is None or "trashed" in state:
            return
        state = change(id, state="making")
        process = subprocess.Popen(
            [str(MAKER), state["kind"], str(d / "book"), str(d), str(ASSETS), THREADS],
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, encoding="utf-8", preexec_fn=lambda: os.nice(10), start_new_session=True,
            env={**os.environ, "PYTHON": sys.executable, "TITLE": state["title"], "PAGES": str(HERE / "pages.py"), "ORT_DISABLE_TELEMETRY": "1", "JAVA_OPTS": "-Xmx1500m -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8"},
        )
        running = (id, process)
    say(id[:4], "started,", state["kind"])
    start = time.time()
    heard = [start]
    ended = threading.Event()

    def watch():
        while not ended.wait(30):
            if time.time() - heard[0] > QUIET or time.time() - start > LONGEST:
                stop(process)

    threading.Thread(target=watch, daemon=True).start()
    done, error, saved = False, "", 0
    try:
        for line in process.stdout:
            heard[0] = time.time()
            try:
                fact = json.loads(line)
            except ValueError:
                continue
            worked = round(state["worked"] + time.time() - start)
            if "chapter" in fact:
                name = "%04d" % fact["chapter"]
                wav = d / "audio" / (name + ".wav")
                mp3(wav, wav.with_suffix(".mp3"))
                wav.unlink()
                with lock:
                    now = load(id)
                    if now is None:
                        break
                    change(id, chapters=now["chapters"][: fact["chapter"]] + [{"title": fact["title"], "seconds": round(fact["seconds"], 1)}], worked=worked)
            elif "progress" in fact and time.time() - saved > 2:
                saved = time.time()
                change(id, progress=round(fact["progress"], 4), worked=worked, page=fact.get("page", 0), pages=fact.get("pages", 0))
            elif "text" in fact:  # book.epub is there
                now = change(id, text=True, foreign=fact["foreign"])
                if now and now["title"] != state["title"]:
                    retitle(id)
            elif "error" in fact:
                error = fact["error"]
                say(id[:4], "the maker stopped:", fact["error"], fact["type"])
            done = done or "done" in fact
    except OSError:  # deleted while it was being made
        pass
    finally:
        stop(process)
        process.wait()
        ended.set()
        with lock:
            running = None
    if (load(id) or {}).get("state") != "making":
        return say(id[:4], "was stopped by its sender")
    if not done and not error:
        say(id[:4], "the maker ended without a word, with code", process.returncode, "- is Java there, and is maker/ built?")
    minutes = round((time.time() - start) / 60, 1)
    finish(id, **({"state": "done", "progress": 1, "by": MADE_BY} if done else {"state": "failed", "error": error or "failed"}))
    say(id[:4], "is made" if done else "failed", "after", minutes, "minutes")


def work():
    for id, s in everything():  # what a stop of the server left: made on from its last chapter
        if s["state"] == "making":
            change(id, state="waiting")
    while True:
        wake.clear()
        try:
            next = waiting()
            if next:
                make(next[0])
                continue
        except Exception as e:
            say("trouble:", type(e).__name__)
            time.sleep(10)
        wake.wait(600)


# ---- the web

class Refusal(Exception):
    def __init__(self, status, word):
        self.status, self.word = status, word


class Count:
    """A file that only counts. Like the net it cannot go back, so a ZIP file comes out as long here as there."""
    n = 0

    def write(self, data):
        self.n += len(data)
        return len(data)

    def flush(self):
        pass


class Pour(Count):
    def __init__(self, to):
        self.to = to

    def write(self, data):
        self.to.write(data)
        return len(data)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version, sys_version = "ketab", ""
    timeout = 60

    def log_message(self, *_):
        pass  # addresses hold the ids

    def handle_one(self, action):
        try:
            action()
        except Refusal as r:
            self.close_connection = True  # what was sent may not have been read
            self.json({"error": r.word}, r.status)
        except (ConnectionError, TimeoutError):
            self.close_connection = True

    def do_GET(self):
        self.handle_one(self.get)

    do_HEAD = do_GET

    def do_POST(self):
        self.handle_one(self.post)

    def do_DELETE(self):
        self.handle_one(self.remove)

    def do_OPTIONS(self):
        self.head(204, {"Content-Length": "0", "Access-Control-Allow-Methods": "GET, POST, DELETE", "Access-Control-Allow-Headers": "X-Code, X-Key, X-Own, X-Title, Content-Type", "Access-Control-Max-Age": "86400"})

    def head(self, status, headers):
        self.send_response(status)
        # Any page may ask: there are no cookies, only the code or key and the ids, and a strange page has none.
        for k, v in {"Access-Control-Allow-Origin": "*", "X-Robots-Tag": "noindex, nofollow", "Referrer-Policy": "strict-origin-when-cross-origin", "X-Content-Type-Options": "nosniff", "Cache-Control": "no-store", **headers}.items():
            self.send_header(k, v)
        self.end_headers()

    def body(self, data, kind, status=200, save=""):
        self.head(status, {"Content-Type": kind, "Content-Length": str(len(data))} | (self.as_file(save) if save else {}))
        if self.command != "HEAD":
            self.wfile.write(data)

    def as_file(self, name):
        return {"Content-Disposition": "attachment; filename=\"book" + name[name.rfind("."):] + "\"; filename*=UTF-8''" + urllib.parse.quote(name, safe="")}

    def json(self, facts, status=200):
        self.body(json.dumps(facts, ensure_ascii=False).encode(), "application/json; charset=utf-8", status)

    def path_parts(self):
        return urllib.parse.urlsplit(self.path).path.strip("/").split("/")

    def book(self, id, trashed=False):
        state = load(id) if ID.fullmatch(id) else None
        if state is None or not trashed and "trashed" in state:
            raise Refusal(404, "gone")
        return state

    def own(self, id, trashed=False):
        """The book, for its sender only: the browser that sent it holds the key. Books from before there were keys have none."""
        state = self.book(id, trashed)
        if not hmac.compare_digest(self.headers.get("X-Own", "").encode(), state.get("own", "").encode()) and state.get("own"):
            raise Refusal(403, "own")
        return state

    def title(self):
        return " ".join(urllib.parse.unquote(self.headers.get("X-Title", "")).split())[:120] or "کتاب"

    def get(self):
        match self.path_parts():
            case ["api", "health"]:
                self.json({"ok": True, "waiting": len(waiting()), "keepDays": KEEP_DAYS, "maxMb": MAX_MB, "google": people.client_id()})
            case ["api", "samples"]:
                try:
                    self.json({"books": samples.books(), "page": samples.PAGE})
                except OSError:
                    raise Refusal(503, "google")
            case ["api", "may"]:  # asked before a big file is sent: a browser does not hear a refusal while it sends
                self.check()
                own = self.headers.get("X-Own", "")
                here = [i for i, s in everything() if own and s.get("own") == own and "trashed" not in s]  # it had arrived, only our answer had not
                if not here and full():
                    raise Refusal(503, "full")
                self.json({"ok": True} | ({"id": here[0]} if here else {}))
            case ["api", "books", id]:
                s = self.book(id)
                line = waiting()
                ahead = line.index(id) if id in line else 0
                self.json({k: s[k] for k in ("state", "title", "progress", "chapters", "error", "page", "pages", "text", "foreign") if k in s} | {
                    "ahead": ahead,
                    "before": left(load(line[0]) or s) if ahead == 1 else None,  # seconds until its turn
                    "left": left(s),
                    "keyed": "own" in s,  # only its sender can delete it
                    "until": ends(s),
                })
            case ["api", "books", id, "book.mp3"]:
                s = self.book(id)
                if s["state"] not in ("done", "failed") or not s["chapters"]:
                    raise Refusal(409, "not ready")
                self.audio([folder(id) / "audio" / ("%04d.mp3" % i) for i in range(len(s["chapters"]))], s["title"])
            case ["api", "books", id, "book.zip"]:
                self.bundle(id, self.book(id))
            case ["api", "books", id, "book.epub"]:
                title = self.book(id)["title"]
                try:
                    data = (folder(id) / "book.epub").read_bytes()
                except OSError:
                    raise Refusal(409, "not ready")
                self.body(data, "application/epub+zip", save=title + ".epub")
            case ["api", "books", id, name] if re.fullmatch(r"\d{4}\.json", name):
                self.book(id)
                self.json([{k: s[k] for k in ("at", "paragraph", "text")} for s in self.sentences(id, name)])
            case ["api", "books", id, name] if re.fullmatch(r"\d{4}\.mp3", name):
                self.audio([folder(id) / "audio" / name], self.book(id)["title"])
            case [name] if (name or "index.html") in FILES:
                name = name or "index.html"
                self.body((SITE / name).read_bytes(), FILES[name])
            case _:
                raise Refusal(404, "nothing here")

    def bundle(self, id, s):
        """Every chapter as its own MP3 file and the text as EPUB, together."""
        if s["state"] not in ("done", "failed") or not s["chapters"]:
            raise Refusal(409, "not ready")
        name = lambda t: re.sub(r'[\\/:*?"<>|\x00-\x1f]', " ", t).strip(" .")[:60] or "کتاب"
        top = name(s["title"])
        files = [(folder(id) / "audio" / ("%04d.mp3" % i), f"{i + 1:02} - {name(c['title'])}.mp3") for i, c in enumerate(s["chapters"])]
        files += [(p, top + ".epub") for p in [folder(id) / "book.epub"] if p.exists()]

        def write(to):
            with zipfile.ZipFile(to, "w") as z:  # stored: sound does not get smaller
                for path, n in files:
                    z.write(path, f"{top}/{n}")

        size = Count()
        try:
            write(size)
        except OSError:
            raise Refusal(404, "gone")
        self.head(200, {"Content-Type": "application/zip", "Content-Length": str(size.n)} | self.as_file(s["title"] + ".zip"))
        if self.command != "HEAD":
            write(Pour(self.wfile))

    def audio(self, files, title):
        """The files as one, or the part of it that the player asks for."""
        try:
            sizes = [f.stat().st_size for f in files]
        except OSError:
            raise Refusal(404, "gone")
        total = sum(sizes)
        start, end, status = 0, total - 1, 200
        headers = {"Content-Type": "audio/mpeg", "Accept-Ranges": "bytes"}
        m = re.fullmatch(r"bytes=(\d*)-(\d*)", self.headers.get("Range", ""))
        if m and any(m.groups()):
            a, b = m.groups()
            start, end = (int(a), min(int(b or end), end)) if a else (max(0, total - int(b)), end)
            if start > end:
                return self.head(416, {"Content-Range": f"bytes */{total}", "Content-Length": "0"})
            status = 206
            headers["Content-Range"] = f"bytes {start}-{end}/{total}"
        if self.path.endswith("?save"):
            headers |= self.as_file(title + ".mp3")
        self.head(status, headers | {"Content-Length": str(end - start + 1)})
        if self.command == "HEAD":
            return
        for f, size in zip(files, sizes):
            if start < size and end >= 0:
                with open(f, "rb") as i:
                    i.seek(max(start, 0))
                    left = min(end, size - 1) - max(start, 0) + 1
                    while left > 0 and (data := i.read(min(left, 1 << 16))):
                        self.wfile.write(data)
                        left -= len(data)
            start -= size
            end -= size

    def check(self):
        """May this person send a book?"""
        if not people.client_id():
            self.check_code(urllib.parse.unquote(self.headers.get("X-Code", "")))
        elif not people.who(self.headers.get("X-Key", "")):
            raise Refusal(401, "signin")

    def sign_in(self):
        size = int(self.headers.get("Content-Length") or 0)
        if not 0 < size <= 8000 or not people.client_id():
            raise Refusal(400, "failed")
        try:
            sent = json.loads(self.rfile.read(size))
            token, code = sent["token"], sent["code"]
            if not (isinstance(token, str) and isinstance(code, str)):
                raise ValueError
        except (ValueError, KeyError, TypeError, RecursionError):
            raise Refusal(400, "failed")
        try:
            email = people.address(token)
        except OSError:  # Google cannot be reached
            raise Refusal(503, "google")
        if not email:
            raise Refusal(401, "signin")
        if not people.known(email):
            if not code:
                raise Refusal(403, "new")
            self.check_code(code)
            people.add(email)
        self.json({"key": people.begin(email), "email": email}, 201)

    def check_code(self, sent):
        sent = sent.strip().lower().encode()
        codes = [c.strip().encode() for c in CODES.read_text().splitlines() if c.strip()]
        if not any([hmac.compare_digest(sent, c) for c in codes]):
            with guesses:
                time.sleep(1)
            raise Refusal(403, "code")

    def sentences(self, id, name):
        try:
            return json.loads((folder(id) / "audio" / name).read_text())
        except (OSError, ValueError):
            raise Refusal(404, "gone")

    def mark(self, id):
        """A word that a listener found wrong. The page sends only its place; the sentence is taken from the book here, so nothing else can get in."""
        self.book(id)
        size = int(self.headers.get("Content-Length") or 0)
        if not 0 < size <= 2000:
            raise Refusal(413, "size")
        try:
            m = json.loads(self.rfile.read(size))
            chapter, line, word, kind, right = (m[k] for k in ("chapter", "line", "word", "kind", "right"))
            if not (all(type(x) is int and 0 <= x < 100_000 for x in (chapter, line, word)) and kind in KINDS and isinstance(right, str)):
                raise ValueError
            s = self.sentences(id, "%04d.json" % chapter)[line]
            fact = {"word": s["text"].split()[word], "at": word, "sentence": s["text"], "said": s["said"], "kind": kind, "right": " ".join(right.split())[:60]}
        except (ValueError, KeyError, IndexError, TypeError, RecursionError):
            raise Refusal(400, "failed")
        with lock:
            n = (load(id) or {}).get("marks", 0)
            if n >= MARKS:
                raise Refusal(429, "full")
            change(id, marks=n + 1)
            with open(MARKED, "a") as f:
                f.write(json.dumps(fact, ensure_ascii=False) + "\n")
        self.json({"ok": True}, 201)

    def post(self):
        match self.path_parts():
            case ["api", "books", id, "marks"]:
                return self.mark(id)
            case ["api", "books", id, "back"]:
                with lock:
                    s = self.own(id, trashed=True)
                    s.pop("trashed", None)
                    save(id, s)
                wake.set()
                return self.json({"ok": True})
            case ["api", "books", id, "title"]:
                self.own(id)
                change(id, title=self.title())
                retitle(id)
                return self.json({"title": self.title()})
            case ["api", "signin"]:
                return self.sign_in()
            case ["api", "books"]:
                sample = None
            case ["api", "samples", sample]:
                pass
            case _:
                raise Refusal(404, "nothing here")
        self.check()
        size = int(self.headers.get("Content-Length") or 0)
        if sample is None and not 0 < size <= MAX_MB << 20:
            raise Refusal(413, "size")
        if sample is not None and size:
            raise Refusal(400, "failed")
        if full():
            raise Refusal(503, "full")
        own = self.headers.get("X-Own", "")
        part = DATA / ("upload-" + secrets.token_hex(8))
        try:
            if sample is not None:
                try:
                    if sample not in [b["id"] for b in samples.books()]:
                        raise Refusal(404, "gone")
                    samples.fetch(sample, part, MAX_MB << 20)
                except ValueError:
                    raise Refusal(413, "size")
                except OSError:
                    raise Refusal(503, "google")
            with open(part, "ab") as f:
                while size > 0:
                    data = self.rfile.read(min(size, 1 << 16))
                    if not data:
                        raise ConnectionError
                    f.write(data)
                    size -= len(data)
            id = new_book(part, self.title(), own if ID.fullmatch(own) else "")
        finally:
            part.unlink(missing_ok=True)
        self.json({"id": id}, 201)

    def remove(self):
        match self.path_parts():
            case ["api", "books", id]:
                self.own(id, trashed=True)
                try:
                    until = delete(id) if urllib.parse.urlsplit(self.path).query == "now" else trash(id)
                except (OSError, subprocess.TimeoutExpired):
                    raise Refusal(500, "failed")
                self.json({"ok": True, "until": until})
            case ["api", "signin"]:
                people.end(self.headers.get("X-Key", ""))
                self.json({"ok": True})
            case _:
                raise Refusal(404, "nothing here")


def main():
    BOOKS.mkdir(parents=True, exist_ok=True)
    DATA.chmod(0o700)  # the books are for nobody else on this computer either
    for f in DATA.glob("upload-*"):
        f.unlink()
    if not CODES.exists() or not CODES.read_text().strip():
        letters = "abcdefghjkmnpqrstuvwxyz23456789"
        CODES.write_text("-".join("".join(secrets.choice(letters) for _ in range(4)) for _ in range(2)) + "\n")
    threading.Thread(target=work, daemon=True).start()
    threading.Thread(target=sweeping, daemon=True).start()
    server = ThreadingHTTPServer((HOST, PORT), Handler)
    say(f"ready on http://{HOST}:{PORT}  Family codes are in {CODES}")
    signal.signal(signal.SIGTERM, signal.default_int_handler)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        say("stopped; a book that is being made goes on at the next start")
    finally:
        if running:
            stop(running[1])


if __name__ == "__main__":
    main()
