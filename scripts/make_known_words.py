"""The words that the vowel reader knows well: app/src/main/assets/known_words.txt, only words, one a line.

    python scripts/make_known_words.py LESSONS.pt...     the lists of lessons of ketab-voice: (text, signs, where from)

A word is in the list when it stands in the lessons five times or more. The app asks its reader only about words that are not in it
(RareWords.kt), so words with several readings (مرد، گل، کرم), which are common, are never asked."""
import collections, re, sys
from pathlib import Path
import torch

LEAST = 5
FOLD = str.maketrans("يىكۀةإ", "ییکهها")  # as in RareWords.kt
count = collections.Counter()
for file in sys.argv[1:]:
    lessons = torch.load(file, weights_only=False)
    for text, *_ in lessons["train_set"] if isinstance(lessons, dict) else lessons:
        count.update(re.sub("[^\u0621-\u063a\u0641-\u064a\u067e-\u06cc]", "", w).translate(FOLD) for w in text.split())
words = sorted(w for w, n in count.items() if n >= LEAST and w)
(Path(__file__).parent.parent / "app/src/main/assets/known_words.txt").write_text("\n".join(words) + "\n")
print(len(words), "words")
