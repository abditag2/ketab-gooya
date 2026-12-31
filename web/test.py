"""Tries the whole server with the sample book: ./run.sh test.py (about 3 minutes)."""
import array
import io
import json
import math
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent

import av

BASE = "http://127.0.0.1:8766/api"


def ask(path, code=None, data=None, method=None, headers={}):
    r = urllib.request.Request(BASE + path, data, {**headers, **({"X-Code": code} if code else {})}, method=method)
    try:
        with urllib.request.urlopen(r) as a:
            return a.status, a.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def wait(id):
    while (s := json.loads(ask("/books/" + id)[1]))["state"] in ("waiting", "making"):
        time.sleep(2)
    return s


def epub(path):
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("META-INF/container.xml", '<container><rootfiles><rootfile full-path="b.opf"/></rootfiles></container>')
        z.writestr("b.opf", '<package><manifest><item id="a" href="a.xhtml"/></manifest><spine><itemref idref="a"/></spine></package>')
        z.writestr("a.xhtml", "<html><body><h1>فصل اول</h1><p>باران از سر شب می‌بارید و کوچه‌های بندر خالی بود.</p></body></html>")
    return Path(path).read_bytes()


with tempfile.TemporaryDirectory() as tmp:
    data = Path(tmp, "data")
    log = open(Path(tmp, "log"), "w+")
    server = subprocess.Popen([sys.executable, HERE / "server/server.py"], env={**os.environ, "DATA": str(data), "PORT": "8766"}, stdout=log, stderr=log)
    try:
        while True:
            try:
                ask("/health")
                break
            except OSError:
                time.sleep(0.3)
        code = (data / "codes.txt").read_text().strip()
        book = (HERE.parent / "tests/books/sample.pdf").read_bytes()

        assert ask("/books", "wrong", book)[0] == 403
        assert ask("/books", None, book)[0] == 403
        assert ask("/may", "wrong")[0] == 403 and ask("/may", code)[0] == 200
        assert ask("/books")[0] == 404, "books must not be listed"
        ids = [json.loads(ask("/books", code, b, headers={"X-Title": "secret-title"})[1])["id"] for b in (epub(Path(tmp, "b.epub")), b"%PDF-1.4 broken", b" \n ", book)]
        said = [wait(i) for i in ids]
        assert [s["state"] for s in said] == ["done", "failed", "failed", "done"], said
        assert [s.get("error") for s in said] == [None, "broken", "empty", None], said
        assert [c["title"] for c in said[3]["chapters"]] == ["فصل اول", "فصل دوم", "فصل سوم", "فصل چهارم"]
        # the text as EPUB, all of it together, a book that is not Persian, and a file that was made before
        assert [s.get("text") for s in said] == [True, None, None, True]
        text = zipfile.ZipFile(io.BytesIO(ask(f"/books/{ids[3]}/book.epub")[1]))
        assert text.testzip() is None and "secret-title" in text.read("book/book.opf").decode() and "chapter-4.xhtml" in str(text.namelist())
        bundle = zipfile.ZipFile(io.BytesIO(ask(f"/books/{ids[3]}/book.zip")[1]))
        assert bundle.testzip() is None and [n.split("/")[1] for n in bundle.namelist()] == ["01 - فصل اول.mp3", "02 - فصل دوم.mp3", "03 - فصل سوم.mp3", "04 - فصل چهارم.mp3", "secret-title.epub"]
        english = json.loads(ask("/books", code, ("It was a bright cold day in April, and the clocks were striking thirteen. " * 60).encode(), headers={"X-Title": "1984"})[1])["id"]
        s = wait(english)
        assert (s["state"], s["chapters"], s["text"], s["foreign"]) == ("done", [], True, True) and ask(f"/books/{english}/book.epub")[0] == 200 and ask(f"/books/{english}/book.zip")[0] == 409, s
        again = json.loads(ask("/books", code, book, headers={"X-Title": "another"})[1])["id"]
        s = json.loads(ask("/books/" + again)[1])
        assert s["until"] is None, "books stay until their sender deletes them"
        assert s["state"] == "done" and s["title"] == "another" and s["chapters"] == said[3]["chapters"], s
        assert ask(f"/books/{again}/0002.mp3") == ask(f"/books/{ids[3]}/0002.mp3")
        text = zipfile.ZipFile(io.BytesIO(ask(f"/books/{again}/book.epub")[1]))
        assert text.testzip() is None and not any(b"secret-title" in text.read(n) for n in text.namelist()), "the first sender's title is their own"
        assert ask("/books/" + again, method="DELETE")[0] == 200 and ask(f"/books/{ids[3]}/0002.mp3")[0] == 200
        assert ask("/samples/nothing", "wrong", b"")[0] == 403

        # only its sender can stop, rename and delete a book, and has a day to take it back
        key = {"X-Own": "k" * 22}
        mine = json.loads(ask("/books", code, book + b"\n", headers={"X-Title": "mine", **key})[1])["id"]
        assert json.loads(ask("/may", code, headers=key)[1])["id"] == mine and "id" not in json.loads(ask("/may", code, headers={"X-Own": "x" * 22})[1])
        while json.loads(ask("/books/" + mine)[1])["state"] != "making":
            time.sleep(0.2)
        said_of = ask("/books/" + mine)[1].decode()
        assert '"keyed": true' in said_of and "kkkk" not in said_of, "the key is told to nobody"
        assert [ask(f"/books/{mine}{x}", method=m, data=b"" if m == "POST" else None)[0] for x, m in (("", "DELETE"), ("?now", "DELETE"), ("/title", "POST"), ("/back", "POST"))] == [403] * 4
        os.environ["DATA"] = str(data)
        sys.path.insert(0, str(HERE / "server"))
        import server as inner
        for _ in range(300):
            inner.sweep()
        assert ask("/books/" + mine)[0] == 200, "the clean-up must leave a book that is being made"
        until = json.loads(ask("/books/" + mine, method="DELETE", headers=key)[1])["until"]
        assert 86000 < until - time.time() <= 86400 and ask("/books/" + mine)[0] == 404
        following = json.loads(ask("/books", code, epub(Path(tmp, "c.epub")) + b"\0", headers={"X-Title": "c"})[1])["id"]
        assert wait(following)["state"] == "done", "the next book must not wait for a deleted one"
        assert ask(f"/books/{mine}/back", data=b"", headers=key)[0] == 200 and ask(f"/books/{mine}/title", data=b"", headers={**key, "X-Title": "renamed"})[0] == 200
        s = wait(mine)
        assert s["state"] == "done" and s["title"] == "renamed" and len(s["chapters"]) == 4, s
        assert "renamed" in zipfile.ZipFile(io.BytesIO(ask(f"/books/{mine}/book.epub")[1])).read("book/book.opf").decode()
        assert ask("/books/" + mine, method="DELETE", headers=key)[0] == 200 and ask(f"/books/{mine}/0000.mp3")[0] == 404 and (data / "books" / mine).exists()
        assert ask(f"/books/{mine}?now", method="DELETE", headers=key)[0] == 200 and not (data / "books" / mine).exists()
        assert not any(p.name in ("book", "text") for i in ids for p in (data / "books" / i).iterdir()), "the book must be gone"

        mp3 = Path(tmp, "all.mp3")
        mp3.write_bytes(ask(f"/books/{ids[3]}/book.mp3")[1])
        sound = array.array("h")
        with av.open(str(mp3)) as f:
            numbers = av.AudioResampler(format="s16", layout="mono", rate=24000)
            for x in f.decode(audio=0):
                for y in numbers.resample(x):
                    sound.frombytes(bytes(y.planes[0])[: y.samples * 2])
        seconds, loud = len(sound) / 24000, math.sqrt(sum(x * x for x in sound) / len(sound)) / 32768
        assert abs(seconds - sum(c["seconds"] for c in said[3]["chapters"])) < 1 and 250 < seconds < 400 and loud > 0.03, (seconds, loud)
        assert ask(f"/books/{ids[3]}/0000.mp3", headers={"Range": "bytes=100-199"}) == (206, mp3.read_bytes()[100:200])

        # the text beside the sound, and a word that a listener marks
        lines = json.loads(ask(f"/books/{ids[3]}/0001.json")[1])
        assert len(lines) > 3 and lines[0]["at"] < 1 and all(a["at"] < b["at"] for a, b in zip(lines, lines[1:])) and "said" not in lines[0], lines[:2]
        mark = {"chapter": 1, "line": 2, "word": 1, "kind": "wrong", "right": " بَنّا  "}
        send = lambda m, id=ids[3]: ask(f"/books/{id}/marks", data=json.dumps(m).encode())[0]
        assert send(mark) == 201 and send(mark, "x" * 22) == 404
        assert [send({**mark, **bad}) for bad in ({"line": 9999}, {"word": -1}, {"kind": "x"}, {"right": 5}, {"chapter": "../1"})] == [400] * 5
        (kept,) = map(json.loads, (data / "marked.jsonl").read_text().splitlines())
        assert kept["sentence"] == lines[2]["text"] and kept["word"] == lines[2]["text"].split()[1] and kept["right"] == "بَنّا" and kept["said"], kept
        assert set(kept) == {"word", "at", "sentence", "said", "kind", "right"}, "nothing that tells which book, who or when"

        assert ask(f"/books/{ids[3]}?now", method="DELETE")[0] == 200
        assert ask("/books/" + ids[3])[0] == 404 and not (data / "books" / ids[3]).exists()
        log.seek(0)
        words = log.read()
        assert "secret-title" not in words and ids[0] not in words and "فصل" not in words, "the log tells too much"
        print(f"all right: {seconds:.0f} seconds of speech")
    finally:
        server.terminate()
        server.wait()
