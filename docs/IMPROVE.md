# "How is this said?" and learning from the answers

Persian leaves most vowels out, and no dictionary knows the names in a novel. The reader of the book often does.

## 1. The questions (in use, all on the phone)

- **Which words.** When the text of a book is there, `RareWords.kt` counts its words and leaves out those the app knows well (`known_words.txt`) and their usual endings. A word must come at least twice.
  The most frequent 30 are read by the vowel reader in a few of their sentences, at the lowest priority and for a minute at most; the making of the book does not wait. The odds are averaged over the
  places, and the words are ranked by *times in the book × how unsure*. At most 15 are kept. Common words with several readings (مرد، گل، کرم) are in the list of known words, so they are never asked.
- **How they are asked.** A line in the page of the book while it is being made; no window that jumps up, no notification. One word at a time, in its sentence, with the likeliest readings, a field to
  write it, and "I don't know". The line can be sent away for this book, and the questions switched off in the settings.
- **What an answer does.** It becomes a `Saying`, the letters with their signs, beside the reader's own corrections, for this book only. The vowels inside the word are fixed; the ezafe is still decided in every sentence.
  It is heard from the next sentence that is made; finished chapters stay as they are. A correction from the settings goes before it.
- **The button that says a reading** uses the voice that is making a book at that moment, between two of its sentences. When none is loaded there is no button. A word alone is not always said cleanly.
- A rare word that nobody answered is not left to each sentence either: a few of its places decide together how it is said in the whole book (`OneSound.kt`, see [MODELS.md](MODELS.md)).

## 2. Sending them (built, not in use)

There is no server. (On the day there is one, `ACCESS_NETWORK_STATE` must come back in `AndroidManifest.xml`, and `scripts/release.sh` must allow it.) `IMPROVE_URL` is empty, and while it is, the question for permission, the switch and the page "what is sent" do not appear, and nothing can go out.

| | |
|---|---|
| **permission** | asked once, after three answers; "no", or walking away, is final until the switch in the settings is touched. The default is no. |
| **sent for a word** | the word, one sentence with it (at most 210 letters), the readings offered, the one chosen or written (or none), version of the app and of the models |
| **never sent** | the name of the book, its author or file (as details; the app cannot know every name that stands in a sentence); anything that tells who or where the reader is or which phone it is; more of the text |
| **left out** | sentences with five digits or more in a row, an e-mail or web address, or the name of the book |
| **how** | at most 15 words of a book, shuffled, at most 5 at a time, only while charging, on a network that is not metered, some hours later. If it fails, later again; nobody is told. |
| **to see** | everything that waits (each can be deleted) and everything that was sent, letter by letter, with its date |
| **switching off** | deletes what waits. What was sent cannot be called back: nothing in it says whose it was. |

Two things to know before it is used. The server sees the internet address of whoever sends, as every server does; ours does not write it down, and the web server in front of it must not either.
And a sentence of a book belongs to its author: keep the collection private, and publish at most what was learned from it.

**The server**: `python3 improve/server.py --db words.db`. It takes only what looks exactly like the above, limits how often one address may send (from a number in memory that changes every hour), and keeps no address, time or order.
It listens on this computer only and needs a web server with a certificate in front of it.

**Lessons**: `improve/label.py` asks Claude (`claude-opus-5-6`) how each word is said, without telling what was offered or chosen. Where the two differ it asks once more with both readings, in alphabetical order.
If neither is right there is no lesson. What the person said is kept beside the label and never is the label by itself. Sentences about sex are dropped, with everything the person said. Each lesson has only the signs of its one word; all others are 255, "unknown".
It costs money: one or two short questions a word. The API keeps what it is sent for 30 days with this model.

    pip install anthropic
    ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
    python3 improve/label.py words.db lessons.jsonl --most 100

## 3. To switch it on

1. Choose where the server runs and who may read its data, and how long the data is kept.
2. Put it behind https, with the log of that path off.
3. Build with `-PimproveUrl=https://…/words`.
4. Say in the README and in the release that the app now asks.

## Trying it

    python3 improve/server.py --db /tmp/words.db &
    ./gradlew :app:assembleDebug -PimproveUrl=http://localhost:8899/words
    adb reverse tcp:8899 tcp:8899

An address on this computer works in debug builds only.
