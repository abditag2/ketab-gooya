# Changelog

The form follows [Keep a Changelog](https://keepachangelog.com), the numbers [Semantic Versioning](https://semver.org).

## [Unreleased]

- A first version for iPhones in `ios/` (Swift): text and EPUB books, the same voice, player and screens; PDF books are not read there yet. It was built and tested by GitHub's Macs only, never on a real iPhone: see `docs/IOS.md`.
- The voice says a clause in one go and takes a breath where a narrator would, also where no comma is written (before و, که, تا …). Pauses at commas are a little longer, as narrators make them (see `docs/MODELS.md`, part 5).
- Common words get their usual vowels: a table of 17,000 words corrects the pronunciation model. In a test on 120 unseen sentences, wrong words fell from 8.4 % to 6.1 % (see `docs/MODELS.md`, part 4).
- No ezafe where a narrator says none: «را» is no longer read "rā-ye", «دوست و همراه» no longer "dust-e va", and «بدون» has one ezafe, not two. The places were counted in eight hours of narrated recordings.
- Sample books (چند کتاب نمونه): a list from a shared Google Drive folder; a touch downloads a book and starts making it. The app may now use the internet, for this only.
- "A copy to read (EPUB)" (نسخه‌ی خواندنی) in a book's menu: the clean text as an EPUB file in Download/کتاب گویا, for any reading app. If the book was not read to its end yet, that is done first and the audio goes on after it.
- EPUB books: the first technical lines of each chapter's file (`<?xml …`) are no longer read aloud.
- One natural voice, رویا, in a calm tone. The fast voices مانا and پریسا and the voice کاوه are gone, and with them the choice of voice.
- Speech without the long waits before every phrase, and with far fewer words that are not in the book (see `docs/MODELS.md`, part 5).
- Very short clauses, like نه، are no longer stuttered, and single letters are said by name.
- "See the text" (دیدن متن): the chapter as the voice got it, with the sentence being read marked. A touch on a sentence goes there.
- Foreign words are said by the same voice, in the same breath.
- "Make again" in a book's menu, for after correcting words. Corrections now also work for words in Latin letters.
- A footnote number between two words no longer glues them together; خونة تو is read as خونه‌ی تو.
- While a book is made, the app says why that takes time.
- For new users: a welcome page the first three times the app is opened, a help button on the first page, and the three steps on it until there is a book.
- A sample book, نامه‌ی ناخدا, ready to be played. Who deletes it does not get it again.
- A book heard to its end is now shown as finished (تمام شد), and playing it again starts at the beginning.
- The button that adds a book has a name for screen readers.
- Sentences are no longer broken in the middle in books that have no space after a full stop (`نداری.تو هنوز`), and an ellipsis is a short breath.
- An indented quotation is one paragraph, no longer one for each line.
- Page headers under a website's stamp are recognised, and an ornament beside them no longer stops a sentence that goes on over the page.
- `۶۶۸ هـق` is read as هجری قمری.
- In novels that mark speakers with signs (`_سلام`, `+سلام`), each speaker gets a paragraph.
- About: who made the app, and a story in Persian of how it reads a book.
- Books are made while the phone is plugged in, and wait for the charger otherwise. On battery the app asks first, and a setting turns this off.
- A chapter whose making was stopped goes on where it was, rather than from its start.

## [0.1.0] - 2026-12-26

First release.

- Turns Persian PDF (also scans), EPUB and TXT books into audiobooks, all on the phone.
- Clean text: a 73 KB network takes out headers, footers, page numbers and footnotes; sentences that run over a page are joined.
- Four voices: مانا and پریسا (fast), رویا and کاوه (more natural, slower, non-commercial).
- A player with chapters, speed, sleep timer and lock-screen buttons, which remembers the place in every book.
- Listening starts when the first chapter is ready. Books can be saved as one file or a file for each chapter.
- Words that sound wrong can be corrected.

Known limits: when a page ends exactly at a full stop, the pause may be that of a new paragraph; in a document of a few pages a header may be read aloud; not yet tried on a real phone or on a whole long book; meant for novels and plain text, not for magazines, tables or formulas.
