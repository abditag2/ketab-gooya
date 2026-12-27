# Changelog

The form follows [Keep a Changelog](https://keepachangelog.com), the numbers [Semantic Versioning](https://semver.org).

## [0.2.1] - 2026-12-26

Found by listening in on random pages of seven real novels:

- The voice has a new sample to imitate, in a calmer tone, and no longer slips words of the old one into the book.
- Words that old books print together (یکنفر, درعین) no longer cost the last word of the sentence.
- A footnote number between two words no longer glues them together; خونة تو is read as خونه‌ی تو.

## [0.2.0] - 2026-12-26

- One natural voice, رویا. The fast voices مانا and پریسا and the voice کاوه are gone, and with them the choice of voice.
- Speech without the long waits before every phrase, and without stray words that are not in the book (see `docs/MODELS.md`, part 5).
- Very short clauses, like نه، are no longer stuttered, and single letters are said by name.
- "See the text" (دیدن متن): the chapter as the voice got it, with the sentence being read marked. A touch on a sentence goes there.
- Foreign words are said by the same voice, in the same breath.
- "Make again" in a book's menu, for after correcting words. Corrections now also work for words in Latin letters.
- While a book is made, the app says why that takes time.
- About: who made the app, and a story in Persian of how it reads a book.

## [0.1.0] - 2026-12-26

First release.

- Turns Persian PDF (also scans), EPUB and TXT books into audiobooks, all on the phone.
- Clean text: a 73 KB network takes out headers, footers, page numbers and footnotes; sentences that run over a page are joined.
- Four voices: مانا and پریسا (fast), رویا and کاوه (more natural, slower, non-commercial).
- A player with chapters, speed, sleep timer and lock-screen buttons, which remembers the place in every book.
- Listening starts when the first chapter is ready. Books can be saved as one file or a file for each chapter.
- Words that sound wrong can be corrected.

Known limits: when a page ends exactly at a full stop, the pause may be that of a new paragraph; in a document of a few pages a header may be read aloud; not yet tried on a real phone or on a whole long book; meant for novels and plain text, not for magazines, tables or formulas.
