# Contributing

Thank you! The app is for people who are not technical, so new buttons need a very good reason, and simple code beats clever code.

## Setting up

You need JDK 17, the Android SDK (platform and build tools 36) and Python 3.10+ for the training folder.

    scripts/fetch_models.sh          # once, 218 MB, checked against scripts/models.txt
    ./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/

## Before a pull request

1. `scripts/test.sh` passes (about a minute, no models needed), and `scripts/test.sh '*VoiceTest*'` if you touched `voice/`.
2. `tests/phone/phone.py` still reads the sample book right, if you touched `book/` or `ocr-core/`. See [docs/TESTING.md](docs/TESTING.md).
3. If you touched what the clean-up network sees, change `cleaner/facts.py` **and** `Cleaner.kt`, train again and write down the scores.
4. Add a line to `CHANGELOG.md`.

Never add books, pages or recognised text of books that are not free: link to them in `cleaner/books.csv`. Bug reports about a
book help most with its name, the page, and what was said wrongly. A voice or model needs a licence that lets others share it.

## Making a release

1. Set `versionName` and raise `versionCode` in `app/build.gradle.kts`, and date the entry in `CHANGELOG.md`.
2. Go through [docs/TESTING.md](docs/TESTING.md), then build with the signing key, which is **not** in the repository:

       KETAB_KEY=/path/to/ketab-gooya.properties ./gradlew :app:assembleRelease

   The file has two lines, `storeFile=` and `password=`. Without the same key, phones refuse the update, so keep a safe copy of it.
3. Tag `vX.Y.Z` and make a GitHub release with the arm64 APK and its SHA-256. (APKs are too big for git itself.)
