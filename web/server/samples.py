"""The sample books: the PDF, EPUB and TXT files in the public Google Drive folder that the app shows too (Samples.kt), read without an account."""
import html
import re
import threading
import time
import urllib.request

FOLDER = "14qjCr4aXt2-qN3AIsE5lmtGQnmuPVrkU"
PAGE = "https://drive.google.com/drive/folders/" + FOLDER
FRESH = 600  # seconds that a list is good for
lock = threading.Lock()
listed = (0, [])


def parse(page):
    """[{id, title}]; ValueError when it is another kind of page."""
    if "flip-entries" not in page:
        raise ValueError("not the page of a folder")
    books = []
    for e in page.split('id="entry-')[1:]:
        id, name = e.split('"')[0], re.search(r'flip-entry-title">([^<]*)<', e)
        name = html.unescape(name[1]).strip() if name else ""
        if re.fullmatch(r"[\w-]+", id) and re.search(r"\.(pdf|epub|txt)$", name, re.I):
            books.append({"id": id, "title": re.sub(r"[_\-\s]+", " ", name.rsplit(".", 1)[0]).strip()[:120] or "کتاب"})
    return books


def books():
    """OSError when Google cannot be reached and nothing is known from before."""
    global listed
    with lock:
        if time.time() - listed[0] > FRESH:
            try:
                with urllib.request.urlopen("https://drive.google.com/embeddedfolderview?id=" + FOLDER, timeout=15) as r:
                    listed = time.time(), parse(r.read(4 << 20).decode())
            except (OSError, ValueError):
                if not listed[1]:
                    raise OSError("no list")
        return listed[1]


def fetch(id, to, most):
    """Copies a book of the folder to a file; OSError when it does not come, ValueError when it is larger than most bytes."""
    with urllib.request.urlopen(f"https://drive.usercontent.google.com/download?id={id}&export=download&confirm=t", timeout=30) as r, open(to, "wb") as f:
        if r.headers.get_content_type() == "text/html":
            raise OSError("a page came in place of the book")
        got = 0
        while data := r.read(1 << 16):
            got += len(data)
            if got > most:
                raise ValueError("too large")
            f.write(data)
        if int(r.headers.get("Content-Length") or got) != got:
            raise OSError("only a part came")
