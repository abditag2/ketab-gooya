# The iPhone app

`ios/` holds a first version of Ketab Gooya for iPhones and iPads (iOS 16 or newer). It is the Android app said again in
Swift: the same models, the same rules for cleaning text and cutting chapters, the same Persian words on the screen.
It was written without a Mac. Everything it claims below was shown by GitHub's Mac computers (`.github/workflows/ios.yml`);
**nobody has run it on a real iPhone yet.**

## What works, and what does not

Shown by the tests in CI (see *Tests*):

- Text and EPUB books become audio, chapter by chapter, with the voice رویا; a stop loses nothing and the work goes on from there.
- The pronunciation gives the same vowels and ezafes as the Android app for the sentences of `VoiceTest`.
- The sample story نامه‌ی ناخدا is there on first start and plays.
- Player with chapters, speed, sleep timer and the remembered place; the text along with the voice; word corrections;
  the guide; the story of the app; saving a book as audio files or as EPUB.

Built, but not tried by any test:

- The buttons of the lock screen and of headphones, and playing on while the screen is off.
- The page of sample books beyond its first look: downloading one needs the internet and a long wait.
- "Open in کتاب گویا" from other apps, the share sheet for saved files, iPads.

Different from Android, on purpose:

- **A book is made only while the app is open.** iOS suspends an app soon after it leaves the screen, and has nothing like
  Android's foreground service for hours of computing. So the app keeps the screen awake while it makes a book, saves
  every finished sentence, and goes on where it stopped when it is opened again. (While a book is *playing*, iOS keeps
  the app alive, and making goes on too.) There is no "only while charging" switch: the reader decides by plugging in.
- **Saving** goes through the share sheet (Files, AirDrop, other apps); iOS has no shared Music or Download folder.
- Books and audio are kept out of iCloud backups: the audio can be made again.

## Layout

| | |
|---|---|
| `ios/Core/` | Swift package `KetabCore`: everything without a screen. Tested with `swift test` on a Mac. |
| `ios/Core/Sources/KetabCore/Kit/` | Small tools: text helpers that count like Kotlin does, regular expressions, ZIP, ONNX Runtime. |
| `ios/Core/Sources/KetabCore/Voice/` | Text to phonemes to sound: the files of `app/.../voice/`, one to one. |
| `ios/Core/Sources/KetabCore/Book/` | Reading books, cleaning text, chapters, EPUB: the files of `app/.../book/`. |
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
of its iOS libraries and its Mac library (for `swift test`). Should the Swift package come back, `Package.swift` needs
one line changed and `COrt` can go.

**Microsoft's builds of ONNX Runtime 1.32 report to Microsoft.** Its `docs/Privacy.md` says that the official builds for
iOS, Android, macOS and Linux hold a telemetry client (1DS) that is on by default and sends events with a device
number to `mobile.events.data.microsoft.com`. That would break this app's promise. The same document names the
switch: the environment variable `ORT_DISABLE_TELEMETRY=1`, set before ONNX Runtime starts, after which "the uploader,
events, and persistent device identifier" are never created. `COrt/cort.c` sets it when the program is loaded and
again before the first use, and `testOnnxRuntimeTellsNobody` checks in the simulator that the folder where the
client keeps its device number never appears. (The Android app uses the same version of ONNX Runtime; see the note
in the pull request.)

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

Every push to the branch builds `KetabGooya-unsigned.ipa` (about 190 MB): open the run of the workflow **ios** under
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
is about 190 MB because the models are inside it. No Apple account exists for this project; nothing here is signed.

## Tests

`.github/workflows/ios.yml` runs on every push to `ios` (and on pull requests from other repositories that touch `ios/`),
on one of GitHub's Intel Macs: its arm64 Macs were too scarce in December 2026.

1. `ios/scripts/test.sh`: the tests of `ios/Core` in an iPhone simulator with the real models. They are the tests of
   `app/src/test` in Swift (`PhrasesTest`, `BookTextTest`, `EpubTextTest`, `SamplesTextTest`, `VoiceTest`), and tests of the
   library, the audio files and the maker, which makes a two-chapter book from a text file, stops it in the middle and
   lets it go on.
2. `ios/scripts/screens.sh`: the app in an iPhone simulator. A new reader's walk through every screen, and a text file
   that becomes a book and plays. The pictures are in the artifact `tests`.
3. `ios/scripts/unsigned_ipa.sh`: the app for iPhones, not signed, as an `.ipa`.
