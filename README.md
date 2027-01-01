# کتاب گویا · Ketab Gooya

**An Android app that turns Persian books into audiobooks, entirely on the phone.** Open a PDF (scans too), EPUB or text file, and
listen as soon as the first chapter is ready. No account, no cost, and no internet except to fetch the sample books. Nothing leaves the phone unless you allow it.

<div dir="rtl">

کتاب گویا کتاب‌های فارسی را به کتاب صوتی تبدیل می‌کند. فایل PDF (حتی اسکن‌شده)، EPUB یا متنی را باز کنید و همین که فصل اول آماده شد گوش بدهید. همه چیز روی خود گوشی انجام می‌شود: بدون ثبت‌نام و رایگان. اینترنت فقط برای گرفتن کتاب‌های نمونه لازم است و بی‌اجازه‌ی شما هیچ چیز از گوشی بیرون نمی‌رود.

</div>

| Library | Playing | Chapters |
|:---:|:---:|:---:|
| <img src="screenshots/1-library.png" width="240" alt="The list of books, with the one being listened to on top"> | <img src="screenshots/2-playing.png" width="240" alt="A book playing: cover, big play button, back and forward"> | <img src="screenshots/3-chapters.png" width="240" alt="The chapters of a book and their lengths"> |
| **For new users** | **Fixing a word** | **The app tells its story** |
| <img src="screenshots/4-first.png" width="240" alt="The first page: three steps, buttons for a book of your own and for sample books, and a story to listen to"> | <img src="screenshots/5-words.png" width="240" alt="Writing how a word should be said"> | <img src="screenshots/6-story.png" width="240" alt="A page in Persian that explains how the app reads a book"> |

## Install

Download the APK from [the latest release](../../releases/latest) to an Android phone (Android 10 or newer, 64-bit ARM, about 0.9 GB) and open it.
Android asks once whether to allow installing from your browser or file manager.

## What it does

- **Reads the printed page**, not the PDF's hidden text, which is often broken in Persian files.
- **Leaves out what should not be heard**: headers, footers, page numbers, footnotes, imprint pages, lists of sources.
- **Joins sentences and paragraphs** that run over a page.
- **The text along with the voice**: see what was read from the page, follow it, and touch a sentence to hear it.
- **A copy to read**: any book can be saved as an EPUB file with its clean text, for the reading app of your choice.
- **One natural voice**, رویا, which also says foreign words the way a Persian reader does. It all happens on the phone, and it takes long: leave the phone on the charger overnight. The app says how long it will still take.
- **Sample books**: a list from a shared Google Drive folder. A touch downloads a book and starts making it.
- **A simple player**: chapters, speed, sleep timer, lock-screen buttons, and it remembers the place in every book.
- **Saves the audio** as one file or a file for each chapter. A word that sounds wrong can be corrected.
- **Asks about rare names**, if you like: while a book is being made, its page asks how a few of its names are said. The answer holds for the rest of that book.

It is made for **novels and books of plain text**. Magazines, tables, formulas and poetry in columns are not its strength.

## How well it works

Lines that should not be read aloud, on 12 or 24 marked pages of each book:

| | removed | text lost by mistake |
|---|---|---|
| 7 books never seen in training (3 novels) | 118 of 120 | 0 of 1,637 lines |
| all 9 novels (6 of them were used in training) | 354 of 355 | 0 of 3,455 lines |

**Limits:** tried on a simulated phone only, not on a real one, and on parts of books, not on a whole long one. In a document of
only a few pages a header may be read aloud, since the app knows headers by their coming back. Some words get a wrong vowel.

## How it works

```mermaid
flowchart LR
  A[PDF page] --> B[Read the lines<br>ketab-ocr] --> C[Drop headers, numbers, notes<br>small network] --> D[Join paragraphs,<br>cut chapters] --> E[Add the unwritten vowels<br>our reader, on FaBERT] --> F[Speak<br>OmniVoice] --> G[.m4a]
```

- [docs/MODELS.md](docs/MODELS.md): every model, its size, inputs, licence and training
- [docs/TESTING.md](docs/TESTING.md): all tests, the test books, and a guide for coding agents
- [docs/IMPROVE.md](docs/IMPROVE.md): the questions about rare words, and the permission to send them, which is not in use yet
- [cleaner/README.md](cleaner/README.md): data and training of the clean-up network

## Build

You need JDK 17 and the Android SDK 36.

    scripts/fetch_models.sh          # once; 182 MB, checked against scripts/models.txt; for the reader_* files see docs/MODELS.md
    scripts/test.sh                  # quick tests
    ./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/

| folder | |
|---|---|
| `app/` | the Android app: `book/` (clean text), `voice/`, `ui/`, the player and the maker |
| `ocr-core/` | the page reader, a Kotlin port of ketab-ocr |
| `ios/` | a first version for iPhones, in Swift: [docs/IOS.md](docs/IOS.md) |
| `cleaner/` | data, training and scoring of the clean-up network |
| `improve/` | for later: takes in the words that readers allow the app to send, and makes lessons of them |
| `web/` | a website for family and friends that makes books on a computer of yours: [web/README.md](web/README.md) |
| `tests/` | the sample book and the phone test tool (unit tests are in `app/src/test`) |
| `docs/`, `scripts/`, `screenshots/`, `licenses/` | |

[CONTRIBUTING.md](CONTRIBUTING.md) says how to help and how releases are made.

## Licence and credits

The code is under the [Apache License 2.0](LICENSE), like ketab-ocr. It stands on the work of others ([NOTICE](NOTICE)):

| part | licence |
|---|---|
| [ketab-ocr](https://github.com/iw4p/ketab-ocr), and its Kotlin port [ketab-ocr-apps](https://github.com/saeid-h/ketab-ocr-apps) | Apache-2.0; MIT and Apache-2.0 |
| Text preparation and English dictionary: [tiny-ava](https://github.com/mallahyari/tiny-ava) (Mehdi Allahyari) | Apache-2.0 |
| The voice: [OmniVoice](https://huggingface.co/k2-fsa/OmniVoice), taught on [Mana-TTS](https://huggingface.co/datasets/MahtaFetrat/Mana-TTS) (CC0) | **CC BY-NC 4.0: the app may not be sold while it holds this voice** |
| The older voice, for phones with little memory and the iPhone: [pocket-tts-farsi-v2](https://huggingface.co/mehdi-hf/pocket-tts-farsi-v2) | **CC BY-NC 4.0** |
| The reader of vowels and ezafes: ours, on [FaBERT](https://huggingface.co/sbunlp/fabert) | **none named: its authors must be asked before a release** |
| Rare words: [Kaamel-Dict](https://huggingface.co/datasets/MahtaFetrat/KaamelDict); Wiktionary and names of the Persian Wikipedia | **GPL**; CC BY-SA |
| [Homo-GE2PE](https://huggingface.co/MahtaFetrat/Homo-GE2PE-Persian), on the iPhone | MIT |
| [Vazirmatn](https://github.com/rastikerdar/vazirmatn) | OFL 1.1 |

Please only make audiobooks of books you have the right to use.
