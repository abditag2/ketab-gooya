# The iPhone app

`ios/` holds a first version of Ketab Gooya for iPhones and iPads (iOS 16 or newer). It is the Android app said again in
Swift: the same models, the same rules for cleaning text and cutting chapters, the same Persian words on the screen.
It was written without a Mac. Everything it claims below was shown by GitHub's Mac computers (`.github/workflows/ios.yml`);
**nobody has run it on a real iPhone yet.**

## What works, and what does not

Shown by the tests in CI, in an iPhone simulator (see *Tests*):

- Text and EPUB books become audio, chapter by chapter, with the voice رویا; a stop loses nothing and the work goes on from there.
- PDF books are read from pictures of their pages, never from text hidden in the file: of the 815 words of the sample
  book `tests/books/sample.pdf` all 815 are read right, in 29 paragraphs where the book has 28. One of its pages
  goes through the maker and is spoken. The clean-up network gives the answers it gave in training (`CleanTextTest`).
- The pronunciation gives the same vowels and ezafes as the Android app for the sentences of `VoiceTest`, and the
  breaths and the table of common words answer the Android app's own test files the same way.
- In the app itself: the sample story نامه‌ی ناخدا is there on first start and plays and pauses; a text file and a
  one-page PDF handed to the app become books that play; the text goes along with the voice; chapters, speed and sleep timer can be chosen;
  a word correction can be typed in; the guide, the settings and the story of the app open; light and dark colours.
- A book's audio is saved as one file for each chapter or as one file for the book (in the package's tests, not through the screen).

Built, but not tried by any test:

- Everything on a real iPhone: how fast the voice and the page reading are there, how much memory they take, how
  warm the phone gets. (In the simulator on GitHub's Intel Macs 9 seconds of speech took 20 to 45 seconds and a page
  52 seconds; on its Apple-silicon Mac, in a debug build, a page took 9 seconds. None of this says much about an iPhone.
  The page reading is plain Swift loops where Android has OpenCV, and nobody has made it fast yet.)
- A whole PDF book through the maker in the simulator, and a stop in the middle of a PDF: the whole sample book
  (pages, then a chapter's voice, then more pages) was made once, by `swift test` on the Apple-silicon Mac (run 52214114398).
- Pages with poems, with Latin lines, on dark or uneven paper, or with watermarks: the code for them is there, the
  sample book has none.
- The buttons of the lock screen and of headphones, playing on while the screen is off, a phone call in the middle.
- Sample books: the page opens and shows the list from Google Drive; no download was ever tried.
- Picking a file with the system's file picker, "Open in کتاب گویا" from other apps, the share sheet for saved
  files, the EPUB copy from the menu, renaming, deleting and making a book again from the menu, iPads, VoiceOver.
- The sleep timer running out, and the place being remembered after the app is closed.

Different from Android, on purpose:

- **A book is made only while the app is open.** iOS suspends an app soon after it leaves the screen, and has nothing like
  Android's foreground service for hours of computing. So the app keeps the screen awake while it makes a book, saves
  every finished sentence, and goes on where it stopped when it is opened again. (While a book is *playing*, iOS keeps
  the app alive, and making goes on too.) There is no "only while charging" switch: the reader decides by plugging in.
- **Saving** goes through the share sheet (Files, AirDrop, other apps); iOS has no shared Music or Download folder.
- Books and audio are kept out of iCloud backups: the audio can be made again.
- **PDF pages** are drawn by iOS itself (CoreGraphics) where Android uses pdfium, and the picture operations are
  written out in Swift where Android uses OpenCV, so a pixel may differ in its last bit. The models that read pages
  and the voice are never in memory together: one is let go before the other is loaded. The parts of `ocr-core` that
  find pictures and tables on a page are not there: no pictures of a book are kept.

## Layout

| | |
|---|---|
| `ios/Core/` | Swift package `KetabCore`: everything without a screen, with its tests. |
| `ios/Core/Sources/KetabCore/Kit/` | Small tools: text helpers that count like Kotlin does, regular expressions, ZIP, ONNX Runtime. |
| `ios/Core/Sources/KetabCore/Voice/` | Text to phonemes to sound: the files of `app/.../voice/`, one to one. |
| `ios/Core/Sources/KetabCore/Book/` | Reading books, cleaning text, chapters, EPUB: the files of `app/.../book/`. |
| `ios/Core/Sources/KetabCore/Ocr/` | Reading the picture of a page: the files of `ocr-core/`, with the picture operations that OpenCV does there (`Image.swift`). |
| `ios/Core/Sources/KetabCore/App/` | Library, maker, audio files, sample books (`Samples.swift`: the only place that goes online). |
| `ios/Core/Sources/COrt/` | A few lines of C between Swift and ONNX Runtime's C API. |
| `ios/App/` | The SwiftUI app: screens, player, theme. |
| `ios/UITests/` | Walks through the app in a simulator and takes a picture of every screen. |
| `ios/project.yml` | The Xcode project is made from this by [XcodeGen](https://github.com/yonaskolb/XcodeGen); it is not in git. |
| `ios/scripts/` | `setup.sh` fetches models and ONNX Runtime, `test.sh` and `screens.sh` run the tests, `unsigned_ipa.sh` builds the IPA. |

Models, fonts, the sample story, the English dictionary and the app's own story are not copied: the project takes them
from where the Android app keeps them (`app/src/main/assets`, `app/src/main/res`).

Kotlin strings count UTF-16 units and Swift strings count whole letters with their marks, which changes what "the last
character" of a Persian word is (a half-space joins the letter before it). `Kit/Text.swift` therefore gives Swift the
Kotlin functions under their Kotlin names, on Unicode scalars; the regular expressions are the same ICU ones on both.

### ONNX Runtime

The Swift package and the download server that ONNX Runtime's documents name for iOS were both gone in December 2026
(`github.com/microsoft/onnxruntime-swift-package-manager` answers 404; `download.onnxruntime.ai` has a wrong certificate).
`ios/scripts/fetch_onnxruntime.sh` therefore takes Microsoft's own NuGet package `Microsoft.ML.OnnxRuntime` **1.32.0**,
the version the Android app uses, checks it against the SHA-512 that nuget.org publishes, and makes an `.xcframework`
of its iOS libraries and its Mac library (for `swift test`; the package has none for Intel Macs). Should the Swift package come back, `Package.swift` needs
one line changed and `COrt` can go.

**Microsoft's builds of ONNX Runtime 1.32 report to Microsoft.** Its `docs/Privacy.md` says that the official builds for
iOS, Android, macOS and Linux hold a telemetry client (1DS) that is on by default and sends events with a device
number to `mobile.events.data.microsoft.com`. That would break this app's promise. The same document names the
switch: the environment variable `ORT_DISABLE_TELEMETRY=1`, set before ONNX Runtime starts, after which "the uploader,
events, and persistent device identifier" are never created. `COrt/cort.c` sets it when the program is loaded and
again before the first use, and also asks ONNX Runtime's own `DisableTelemetryEvents`. `testOnnxRuntimeTellsNobody`
checks that the switch is set once a model has run and that the folder where the client keeps its device number is
not there. Nobody has watched the network of a real iPhone; that would be the proof. (The Android app uses the same
version of ONNX Runtime and has no such switch yet: see the note in the pull request.)

## Build it, with a Mac

    brew install xcodegen
    ios/scripts/setup.sh                 # models (182 MB) and ONNX Runtime (184 MB), once
    cd ios && xcodegen generate && open KetabGooya.xcodeproj

In Xcode: target KetabGooya → Signing & Capabilities → choose your team (a free Apple ID gives a "Personal Team"),
change the bundle identifier to one of your own if Xcode says `app.ketabgooya` is taken, connect the iPhone and run.
On the phone, iOS asks to turn on Developer Mode (Settings → Privacy & Security) and to trust the developer.

Tests:

    ios/scripts/test.sh                  # text, books, voice, in a simulator; needs the models
    cd ios/Core && swift test            # the same without a simulator, on a Mac with Apple silicon
    ios/scripts/screens.sh               # the screens in a simulator; pictures in ios/build/screens

## Without a Mac: the IPA from CI

Every push to the branch builds `KetabGooya-unsigned.ipa` (about 180 MB): open the run of the workflow **ios** under
*Actions* and download the artifact `KetabGooya-unsigned-ipa`, or

    gh run download <run id> -n KetabGooya-unsigned-ipa

**iOS does not install an unsigned app.** The file has to be signed with somebody's Apple ID first. Programs that do
this and install the result over a cable exist for Windows and macOS, for example
[Sideloadly](https://sideloadly.io/) and [AltStore Classic](https://faq.altstore.io/); they are not Apple's, and they
ask for an Apple ID and its password (use a separate Apple ID if that worries you). This project has not tried them.

With a free Apple ID, Apple's rules are the same whichever tool signs
([Apple: about your developer account](https://developer.apple.com/help/account/basics/about-your-developer-account)):

- the app **stops opening after 7 days** and has to be signed and installed again (the books stay if it is installed over the old one);
- at most 3 such apps on a device, and 3 devices;
- Developer Mode has to be on ([Apple](https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device)).

## What a paid developer account would change

The Apple Developer Program costs 99 USD a year ([Apple](https://developer.apple.com/programs/whats-included/)). With it:

- an app signed for one's own devices works for a year, not a week;
- **TestFlight**: up to 10,000 people install the app from a link, with no cable and no computer
  ([Apple](https://developer.apple.com/testflight/)); Apple reviews the first build;
- the App Store.

Two things to settle before either: the voice's licence is **CC BY-NC 4.0** (non-commercial; see `NOTICE`), and the app
is about 180 MB because the models are inside it. No Apple account exists for this project; nothing here is signed.

## Tests

`.github/workflows/ios.yml` runs on every push to `ios` (and on pull requests from other repositories that touch `ios/`),
on three of GitHub's Intel Macs side by side: its arm64 Macs were too scarce in December 2026 (jobs waited a quarter of
an hour and were dropped). The models and ONNX Runtime are fetched once and kept in the workflow's cache.

1. `ios/scripts/test.sh`: the tests of `ios/Core` in an iPhone simulator with the real models. They are the tests of
   `app/src/test` in Swift (`PhrasesTest`, `BreathsTest`, `WordSoundsTest`, `BookTextTest`, `CleanTextTest`,
   `EpubTextTest`, `SamplesTextTest`, `VoiceTest`), with the Android app's test files; the sample PDF book read from
   its pages and compared with `tests/books/sample.txt`; the picture operations; and tests of the library, the audio
   files and the maker, which makes a two-chapter book from a text file, stops it in the middle, lets it go on and
   saves it, and makes a book from one PDF page. About 22 minutes, 11 of them for the eleven pages of the sample book.
2. `ios/scripts/screens.sh`: the app in an iPhone simulator. A new reader's walk through every screen; a text file
   and a PDF page that become books and play; and the main screens again in dark colours. The pictures are in the artifact
   `screens`. Somebody should look at them after a change to a screen: the test only checks that things are there.
3. `ios/scripts/unsigned_ipa.sh`: the app for iPhones, not signed, as an `.ipa` (artifact `KetabGooya-unsigned-ipa`).

What the simulator cannot show is listed at the top under *Built, but not tried by any test*.
