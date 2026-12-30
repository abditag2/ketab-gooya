"""python3 -m unittest discover improve      No packages, no network but this computer, and no Claude: a stand-in answers."""
import copy, http.client, json, os, sys, tempfile, threading, unittest
from pathlib import Path
from types import SimpleNamespace as N

sys.path.insert(0, os.path.dirname(__file__))
import label, server

ITEM = {
    "word": "ژوزه", "sentence": "ژوزه از پله‌ها بالا رفت.", "choice": 1, "written": None, "app": "0.5.0", "model": 3,
    "readings": [{"text": "ژُزِه", "letters": "ژوزه", "signs": [8, 5, 8, 3]}, {"text": "ژوزِه", "letters": "ژوزه", "signs": [8, 6, 8, 3]}],
}


def changed(**x):
    return {**copy.deepcopy(ITEM), **x}


class Server(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.db = os.path.join(self.dir.name, "words.db")
        self.s = server.serve(0, self.db)
        threading.Thread(target=self.s.serve_forever, daemon=True).start()

    def tearDown(self):
        self.s.shutdown(), self.s.server_close(), self.dir.cleanup()

    def post(self, body, path="/words", method="POST"):
        c = http.client.HTTPConnection("127.0.0.1", self.s.server_port, timeout=5)
        c.request(method, path, body if isinstance(body, (bytes, type(None))) else json.dumps(body).encode())
        return c.getresponse().status

    def test_takes_what_the_app_sends(self):
        own = changed(choice=None, written={"text": "خوزِه", "letters": "خوزه", "signs": [255, 255, 11, 3]}, sentence="ژوزه خندید.")
        self.assertEqual(self.post([ITEM, own]), 204)
        self.assertEqual(self.post([ITEM]), 204)  # once more, for the phone did not hear the answer
        kept = server.Store(self.db).all()
        self.assertCountEqual(kept, [ITEM, own])
        self.assertNotIn(b"127.0.0.1", Path(self.db).read_bytes())

    def test_refuses_the_rest(self):
        for bad in (
            {}, [], [ITEM] * 11, [changed(title="x")], [changed(choice=2)], [changed(choice=True)], [changed(sentence="ژوزه " * 60)], [changed(word="joze")],
            [changed(sentence="ژوزه: ۰۹۱۲ ۳۴۵ ۶۷")], [changed(sentence="ژوزه a@b.org")], [changed(sentence="ژوزه example.com")], [changed(app="0.5 on my phone")],
            [changed(readings=[])], [changed(written=ITEM["readings"][0])], [changed(readings=[{**ITEM["readings"][0], "signs": [1]}], choice=0)], b"not json", b"[" * 9000,
        ):
            self.assertEqual(self.post(bad), 400, bad)
        self.assertEqual(self.post(b"x" * 40_000), 413)
        self.assertEqual(self.post([ITEM], "/other"), 404)
        self.assertEqual(self.post(None, method="GET"), 501)
        self.assertEqual(server.Store(self.db).all(), [])

    def test_limits_without_keeping_addresses(self):
        now = [0]
        r = server.Rate(most=2, window=60, clock=lambda: now[0])
        self.assertEqual([r.allows("192.0.2.1") for _ in range(3)] + [r.allows("192.0.2.2")], [True, True, False, True])
        self.assertNotIn("192.0.2.1", repr(vars(r)))
        now[0] = 61
        self.assertTrue(r.allows("192.0.2.1"))


class Claude:
    """Answers in turn, and remembers what it was asked."""

    def __init__(self, *answers):
        self.answers, self.asked, self.messages = list(answers), [], self

    def create(self, **q):
        self.asked.append(q)
        a = self.answers.pop(0)
        return N(stop_reason="refusal", content=[]) if a is None else N(stop_reason="end_turn", content=[N(type="thinking"), N(type="text", text=json.dumps(a))])


class Label(unittest.TestCase):
    def test_letters_and_sounds(self):
        for w, p, signs in (
            ("ژوزه", "Zuze", [8, 6, 8, 3]), ("بنا", "bannA", [10, 16, 1]), ("خواهر", "xAhar", [8, 0, 1, 10, 8]), ("سیاه", "siyAh", [8, 12, 1, 8]), ("کتاب", "ketAb", [11, 8, 1, 8]),
            ("شهره", "Sohre", [13, 8, 11, 0]),
        ):
            got = label.align(w, p)
            self.assertEqual(label.sounds(w, got), p, (w, got))
        self.assertIsNone(label.align("کتاب", "daftar"))
        self.assertEqual(label.alike("siyAh"), label.alike("siAh"))
        self.assertNotEqual(label.alike("Zuze"), label.alike("Zoze"))

    def test_the_first_question_is_blind(self):
        c = Claude({"sounds": "Zuze", "sexual": False})
        x = label.label(c, ITEM)
        self.assertEqual(len(c.asked), 1)
        said = json.dumps(c.asked[0], ensure_ascii=False)
        for secret in ("ژُزِه", "ژوزِه", "Zoze", "Zuze"):
            self.assertNotIn(secret, said)
        self.assertEqual(c.asked[0]["model"], "claude-opus-5-6")
        self.assertEqual(x["signs"][:4], [8, 6, 8, 255])  # the last letter also tells of the ezafe
        self.assertEqual(set(x["signs"][4:]), {255})
        self.assertEqual(len(x["signs"]), len(x["text"]))
        self.assertEqual(x["person"]["signs"], [8, 6, 8, 3])

    def test_a_difference_is_settled_by_a_second_question(self):
        c = Claude({"sounds": "Zoze", "sexual": False}, {"right": "second"})
        x = label.label(c, ITEM)
        self.assertIn("first: Zoze\nsecond: Zuze", c.asked[1]["messages"][0]["content"])
        self.assertNotRegex(c.asked[1]["messages"][0]["content"], "person|reader|app")
        self.assertEqual((x["said"], x["blind"]), ("Zuze", "Zoze"))
        self.assertEqual(label.label(Claude({"sounds": "Zoze", "sexual": False}, {"right": "first"}), ITEM)["said"], "Zoze")  # never the person alone
        x = label.label(Claude({"sounds": "Zoze", "sexual": False}, {"right": "neither"}), ITEM)
        self.assertEqual((x["signs"], x["why"]), (None, "not settled"))

    def test_without_a_choice_the_first_reading_is_compared(self):
        c = Claude({"sounds": "Zoze", "sexual": False})
        x = label.label(c, changed(choice=None))
        self.assertEqual((len(c.asked), x["said"], x["person"]), (1, "Zoze", None))

    def test_what_is_left_out(self):
        self.assertEqual(label.label(Claude({"sounds": "Zuze", "sexual": True}), ITEM), {"word": "ژوزه", "text": ITEM["sentence"], "why": "sexual"})
        self.assertIsNone(label.label(Claude(None), ITEM))

    def test_words_are_asked_once(self):
        with tempfile.TemporaryDirectory() as d:
            server.Store(d + "/w.db").add([ITEM])
            label.main(Claude({"sounds": "Zuze", "sexual": False}), d + "/w.db", d + "/l.jsonl", 9)
            label.main(Claude(), d + "/w.db", d + "/l.jsonl", 9)
            self.assertEqual(Path(d, "l.jsonl").read_text().count("\n"), 1)


if __name__ == "__main__":
    unittest.main()
