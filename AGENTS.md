# For coding agents

Ketab Gooya turns Persian books into audiobooks on an Android phone. Readers are not technical: keep the app simple, and prefer small, plain solutions.

- Map of the code and build commands: `README.md`. Models: `docs/MODELS.md`. Tests: `docs/TESTING.md`, with a guide for real books.
- Quick check after any change: `scripts/test.sh`. After changes in `book/` or `ocr-core/`, also the sample book on a phone.
- `cleaner/facts.py` and `app/.../book/Cleaner.kt` compute the same facts. Change both, then `python app_test.py` and `scripts/test.sh`.
- The app goes online in two places only: `Samples.kt`, when the reader opens the sample books, and `Improve.kt`, which sends nothing unless the reader has switched it on, and cannot while its address is empty (as now). What it may send is in `docs/IMPROVE.md`: never a book's name, never anything about the reader or the phone. Do not widen it, and do not set the address, unless the maintainer asks. No books, page pictures, recognised text, models, APKs or signing keys in git.
- Kotlin: two spaces, no dependency without need. Words on the screen are Persian, short and friendly; comments and documents are plain English.
- There is no changelog file: a pull request's title says what changes for the reader, and the titles become the release notes. Never change a version. Releases are made only when the maintainer asks, from a commit they choose: `scripts/release.sh`.
