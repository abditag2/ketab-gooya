"""Makes lessons for the vowel reader out of the words that server.py took in (docs/IMPROVE.md).

    pip install anthropic; ant auth login     # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
    python3 label.py words.db lessons.jsonl [--most 100]      costs money; words that are in lessons.jsonl already are not asked again

Claude reads each word in its sentence without seeing what the app offered or what the person chose. Only where it differs from them it is asked
once more, now with both readings, in the order of the alphabet and without saying whose is whose. The person's answer is kept beside the label and
never is the label by itself: people press the wrong button, and somebody may do so on purpose.

A lesson is a line {text, signs, word, ...}: a sign for every character of the sentence as in the app's Reader.kt, 255 where nothing is known, which is
everywhere but in the one word.
"""
import argparse, json, re
from concurrent.futures import ThreadPoolExecutor
from functools import lru_cache
from pathlib import Path

MODEL = "claude-opus-5-6"
UNKNOWN = 255
VOWELS = ["", "A", "a", "e", "i", "o", "u", "ye"]
SOUNDS = dict(x.split(":") for x in "ا:? آ:? أ:? إ:? ء:? ئ:? ؤ:? ع:? ب:b پ:p ت:t ط:t ث:s س:s ص:s ج:j چ:C ح:h ه:h خ:x د:d ذ:z ز:z ض:z ظ:z ر:r ژ:Z ش:S غ:q ق:q ف:f ک:k گ:g ل:l م:m ن:n و:v ی:y".split())
SILENT = set("اآأإءئؤعوهی")  # letters that may stand for a vowel, or for nothing
OWN = {"ا": "Aaeo", "آ": "A", "أ": "aA", "إ": "e", "و": "ou", "ی": "iAe", "ه": "ea", "ع": "Aaeiou", "ء": "Aaeiou", "ئ": "Aaeiou", "ؤ": "Aaeiou"}
FOLD = str.maketrans("يىكۀة", "ییکهه")

SYSTEM = """You are an expert reader of Persian who records audiobooks in standard Tehrani Persian.
You are given a sentence from a book and one word of it. Write how that word is said in this sentence.

Write the sounds with these letters only: A (آ), a (short a), e, i, o, u; b p t s j C (چ) h x (خ) d z r Z (ژ) S (ش) f q (ق غ) k g l m n v y; ? for a spoken hamze or eyn inside a word. A doubled consonant is written twice (bannA).
Leave the ezafe out, and any ending that follows the word after a half space. An i or y between vowels is written y (siyAh).
Examples: کتاب ketAb, خواهر xAhar, معلم mo?allem, خانه xAne, بنّا bannA, شهره Sohre.
Set "sexual" to true if the sentence is sexual, else false."""
READ = {"type": "object", "properties": {"sounds": {"type": "string"}, "sexual": {"type": "boolean"}}, "required": ["sounds", "sexual"], "additionalProperties": False}
PICK = {"type": "object", "properties": {"right": {"type": "string", "enum": ["first", "second", "neither"]}}, "required": ["right"], "additionalProperties": False}


def letters(word):
    return "".join(c for c in word.translate(FOLD) if c in SOUNDS)


def sounds(word, signs):
    """How the letters of a word are said with these signs; None if a sign is unknown."""
    return None if UNKNOWN in signs else "".join(SOUNDS[c] * (s // 8) + VOWELS[s % 8] for c, s in zip(letters(word), signs))


def alike(p):
    """What nobody would call a different reading is written one way."""
    p = re.sub(r"^\?|\?$", "", p)
    p = re.sub(r"iy(?=[Aaeiou])|(?<=[^Aaeiou])y(?=[Aaeou])", "i", p.replace("ow", "o").replace("ei", "ey"))
    return re.sub(r"\?(?=[^Aaeiou])", "", p)


def align(word, p):
    """The sign of each letter of the word said as p, or None if they do not fit."""
    w = letters(word)

    @lru_cache(None)
    def go(i, j):
        if i == len(w):
            return (0, ()) if j == len(p) else None
        best = None
        for times in (0, 1, 2) if w[i] in SILENT else (1, 2):
            said = SOUNDS[w[i]] * times
            if not p.startswith(said, j):
                continue
            for v in ["", *VOWELS[1:7]]:
                k = j + len(said)
                if not p.startswith(v, k) or not (rest := go(i + 1, k + len(v))):
                    continue
                stolen = v in tuple("Aiuo") and w[i + 1 : i + 2] in tuple("اآوی")  # the vowel letter that follows has it
                cost = 3 * (times == 0 and v != "" and v not in OWN.get(w[i], "")) + (times == 0 and v == "") + 2 * (times > 0 and stolen) + rest[0]
                if best is None or cost < best[0]:
                    best = cost, (times * 8 + VOWELS.index(v), *rest[1])
        return best

    r = go(0, 0)
    return r and list(r[1])


def ask(client, prompt, schema):
    """The answer, or None when there is none to use: a refusal, or an answer that was cut short."""
    r = client.messages.create(
        model=MODEL, max_tokens=16000, system=SYSTEM, messages=[{"role": "user", "content": prompt}],
        output_config={"effort": "medium", "format": {"type": "json_schema", "schema": schema}},
    )
    if r.stop_reason != "end_turn":
        return None
    try:
        return json.loads([b.text for b in r.content if b.type == "text"][-1])
    except (ValueError, IndexError):
        return None


def lesson(item, signs):
    """The sentence with the signs of the one word. The sign of its last letter stays open, for it also tells of the ezafe, about which nobody was asked."""
    text, word = item["sentence"], item["word"]
    for m in re.finditer(r"[^\s\u200c.,،؛:!?؟…«»()\-]+", text):
        at = [i for i in range(*m.span()) if text[i].translate(FOLD) in SOUNDS]
        if letters(m[0]) == word:
            out = [UNKNOWN] * len(text)
            for i, s in zip(at, signs):
                out[i] = s
            if word[-1] != "و":
                out[at[-1]] = UNKNOWN
            return out
    return None


def label(client, item):
    """One line for the file: a lesson, or why there is none. None if Claude gave no answer; the word is asked again the next time."""
    out = {"word": item["word"], "text": item["sentence"], "person": None, "signs": None}
    chosen = item["written"] or (item["readings"][item["choice"]] if item["choice"] is not None else None)
    out["person"] = chosen and {"signs": chosen["signs"], "letters": chosen["letters"], "own": item["written"] is not None}
    where = f"Sentence: {item['sentence']}\nWord: {item['word']}"
    blind = ask(client, where, READ)
    if not blind:
        return None
    if blind["sexual"]:
        return {"word": item["word"], "text": item["sentence"], "why": "sexual"}
    ours, other = blind["sounds"].strip(), chosen or item["readings"][0]
    theirs = sounds(other["letters"], other["signs"])
    out["blind"], out["asked"] = ours, theirs
    right = ours
    if theirs and alike(ours) != alike(theirs):
        both = sorted((ours, theirs))
        pick = ask(client, f"{where}\nTwo readings were given:\nfirst: {both[0]}\nsecond: {both[1]}\nWhich one is right in this sentence? If both are wrong, answer neither.", PICK)
        if not pick or pick["right"] == "neither":
            return {**out, "why": "not settled"}
        right = both[pick["right"] == "second"]
    signs = align(item["word"], right)
    signs = signs and lesson(item, signs)
    return {**out, "said": right, "signs": signs, **({} if signs else {"why": "does not fit the letters"})}


def main(client, db, path, most):
    from server import Store

    path = Path(path)
    done = {(x["word"], x["text"]) for x in map(json.loads, path.read_text().splitlines())} if path.exists() else set()
    new = [x for x in Store(db).all() if (x["word"], x["sentence"]) not in done][:most]
    n = 0
    with path.open("a") as f, ThreadPoolExecutor(4) as pool:
        for x in filter(None, pool.map(lambda i: label(client, i), new)):
            f.write(json.dumps(x, ensure_ascii=False) + "\n")
            f.flush()
            n += bool(x.get("signs"))
    print(f"{len(new)} words asked, {n} lessons -> {path}")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("db"), p.add_argument("out"), p.add_argument("--most", type=int, default=100)
    a = p.parse_args()
    import anthropic

    main(anthropic.Anthropic(), a.db, a.out, a.most)
