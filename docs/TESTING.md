# Testing

| what | command | needs | time |
|---|---|---|---|
| clean text, chapters, page breaks, the network against its training code | `scripts/test.sh` | JDK, Android SDK | under a minute |
| the voice, vowels and ezafes, corrections, foreign words | `scripts/test.sh '*VoiceTest*'` | the models | under a minute |
| the server and the labeller for words that readers send ([IMPROVE.md](IMPROVE.md)) | `python3 -m unittest discover improve` | Python | seconds |
| the network on marked real pages | `cd cleaner; python score.py` | Python | seconds |
| a whole book, from PDF to sound | `tests/phone/phone.py` | a phone or simulated phone, debug build | minutes |
| the iPhone app: the same text, page-reading and voice tests in Swift, and its screens | `ios/scripts/test.sh`, `ios/scripts/screens.sh` | a Mac ([IOS.md](IOS.md)) | minutes |

The first, third and fourth run for every pull request (`.github/workflows/test.yml`). The iPhone tests run for every push to the branch `ios` (`.github/workflows/ios.yml`).

## The test books

- **The sample book in the app** (`app/src/main/assets/sample/`) is the same story, already spoken. After a change of the voice, make it again: `pip install av numpy`, then `python scripts/make_sample_book.py "نامه‌ی ناخدا"`.
- **`tests/books/sample.pdf`** is a small novel written for this project, free to use. It has what goes wrong in real books: running headers, page numbers,
  footnotes under a line, a short first page, and sentences that run over the page. `sample.txt` is what a listener should hear. `make_sample.py` prints both.
- **28 real books and journals** are listed in `cleaner/books.csv` with links and checksums. They belong to their authors, so they are not in this repository:

      cd cleaner && python download.py soole gods parvaneh     # into work/pdf; without names, all of them

- **12 PDFs with made-up margins printed on real pages**, where the right answer is known: `python stamp.py`, `python read.py --stamped`, `python score_stamped.py`.

## A book on the phone

    ./gradlew :app:assembleDebug
    scripts/simulator.sh -no-window -no-audio &        # or a real phone with USB debugging
    python tests/phone/phone.py install
    python tests/phone/phone.py add tests/books/sample.pdf
    python tests/phone/phone.py wait sample
    python tests/phone/phone.py check sample tests/books/sample.txt     # 99% of the words, at most one paragraph off

Test books are kept apart from the reader's own. `phone.py` without arguments shows everything it can do.

> Does something sound wrong? Open **دیدن متن** in the player (or `phone.py text`). If the text is wrong too, the reading of the page is to blame; if it is right, the voice is.

> The simulated phone makes speech many times slower than the computer it runs on (about 0.3 × real time), because its processor lacks AVX2 and FMA.
> Use short books there, or `--minutes 30`, and never judge speed by it.

### A long night on the phone

Making a book with the large voice takes hours, so these are worth trying after a change in `Maker.kt`, `Power.kt` or the voice. Each needs a text of a few minutes only.

- **Heat.** `adb shell cmd thermalservice override-status 3`: the app ends its sentence and rests (`adb shell top -b -n 1 | grep ketabgooya` near 0 %). `override-status 0`: it goes on within a few minutes. At the end `adb shell cmd thermalservice reset`.
- **A small phone.** Start the simulator with `-memory 2560` and clear the app's data (`adb shell pm clear app.ketabgooya`): only the light voice (`pocket_*`) is unpacked, and it speaks.
- **Killed in the middle.** `adb root`, then `adb shell kill -9 PID` after the first 40 seconds of speech: the app comes back by itself, keeps what it had and goes on.
- **Memory while it works.** `adb shell dumpsys meminfo app.ketabgooya | grep "TOTAL PSS"`: about 0.9 GB with the large voice.

## Guide for coding agents: testing real books

The unit tests cannot tell whether a new book *sounds* right. This is how an agent (or a patient person) finds out. Report what you saw, not what you expect.

1. **Choose books the change could break**, at least three: a scan (`boof`), a typeset novel (`soole`, `nap`), one with footnotes (`femin`, `neghab`). For a claim about new books use some
   that are `unseen` in `books.csv`, or find one that is not in the list.
2. **Fetch and load a part.** `python download.py soole`, then `phone.py add work/pdf/soole.pdf --pages 1-18`, `phone.py wait soole --minutes 10`. Include the first pages: front matter is where most goes wrong.
3. **Read the whole text**: `phone.py text soole > work/soole.txt`. Beside it, look at pictures of the pages (`pypdfium2` draws them; `phone.py screenshot` shows the app). Check each page:
   - the first and last line: is a header, page number or footnote in the text? Is a line of the author's missing?
   - the page break: is a sentence cut in two, or are two paragraphs glued together?
   - headings, mottos, dialogue with dashes, letters and verses inside the story;
   - the start: does it begin where a narrator would, and is a short first page still there?
4. **Count, do not feel.** Write down junk lines left and text lines lost, out of how many. *Lost text is the worse fault.*
5. **Listen or measure.** `phone.py audio soole out/` copies the sound. If you cannot hear, check that it is not silent and that its length fits (about 14 letters a second), and say that nobody has listened.
6. **Use the app like a reader** with `phone.py see`, `tap` and `screenshot`: play, change speed, leave and come back, close the app during the making (`adb shell am force-stop app.ketabgooya`), open it: the
   place must be kept and the making go on within seconds.
7. **When you find a fault**, find its step first: the lines as read are in `text/pages/*.json`, the result in `text/chapters.json`. Fix the cause in the step that made it, add the smallest case to
   `BookTextTest` or `CleanTextTest`, and run the other books again. Never change `sample.txt` or a label only to make a test pass.
8. **Clean up**: `phone.py remove NAME`. Never commit a book, its pages or its text.

### Before a release, by hand on a real phone

A whole long book overnight · the lock screen and headphones · a phone call during playing · the sleep timer running out · saving, then opening the file in another player · a phone with little free space.
