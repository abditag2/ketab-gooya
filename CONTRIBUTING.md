# Contributing

Thank you! The app is for people who are not technical, so new buttons need a very good reason, and simple code beats clever code.

## Setting up

You need JDK 17, the Android SDK (platform and build tools 36) and Python 3.10+ for the training folder.

    scripts/fetch_models.sh          # once, 182 MB, checked against scripts/models.txt
    ./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/

## Before a pull request

1. `scripts/test.sh` passes (about a minute, no models needed), and `scripts/test.sh '*VoiceTest*'` if you touched `voice/`.
2. `tests/phone/phone.py` still reads the sample book right, if you touched `book/` or `ocr-core/`. See [docs/TESTING.md](docs/TESTING.md).
3. If you touched what the clean-up network sees, change `cleaner/facts.py` **and** `Cleaner.kt`, train again and write down the scores.
4. Give the pull request a title that a reader of the app understands: the titles become the release notes. Leave the version alone.

Never add books, pages or recognised text of books that are not free: link to them in `cleaner/books.csv`. Bug reports about a
book help most with its name, the page, and what was said wrongly. A voice or model needs a licence that lets others share it.

## Making a release

Merging and releasing are separate. Pull requests never change a version number and never make a release. When `main` is worth giving to readers, pick a commit:

    export KETAB_KEY=/path/to/ketab-gooya.properties
    scripts/release.sh --try 0.2.0 3f2a91c     # build and check only
    scripts/release.sh 0.2.0 3f2a91c           # the same, then a draft release on GitHub

The script takes only a commit of `main` whose checks passed. It tests and signs exactly that commit in a clean copy; the notes are the titles of the
pull requests merged since the last release. The files are in `build/release/0.2.0/`. (No bundle for Google Play: with the models inside it would be far over the size Play takes.) Go through [docs/TESTING.md](docs/TESTING.md) with that APK, then press *Publish* on the draft: that makes the tag.
The APK is called `ketab-gooya.apk` in every release, so that the website's button always gives the newest one.
What each version brought is on the [releases page](../../releases); there is no changelog file.

The key file has two lines, `storeFile=` and `password=`. It is **not** in the repository. Without the same key, phones refuse the update, so keep a safe copy of it.
