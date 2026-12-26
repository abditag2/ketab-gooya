# کتاب گویا (Ketab Gooya)

An Android app that turns Persian books (PDF, scans, EPUB, TXT) into audiobook files. Everything runs on the phone.

    scripts/fetch_models.sh      # once; 218 MB, checksums in scripts/models.txt
    ./gradlew :app:testDebugUnitTest :app:assembleDebug

How it works: PDF pages are rendered and read by ketab-ocr (`ocr-core`, a vendored Kotlin port), which also tells body
text from headers, page numbers and footnotes. `book/` cleans the text and cuts it into chapters and utterances.
`voice/` adds the unwritten vowels (Homo-GE2PE) and speaks: tiny-ava (fast) or pocket-tts-farsi-v2 (natural).

## Credits and licences

| part | licence |
|---|---|
| [ketab-ocr](https://github.com/iw4p/ketab-ocr) models | Apache-2.0 |
| [ketab-ocr-apps](https://github.com/saeid-h/ketab-ocr-apps) Kotlin port (`ocr-core`) | MIT and Apache-2.0, see `licenses/` |
| Voices مانا and پریسا and the English voice: Powered by [tiny-ava](https://huggingface.co/mehdi-hf/tiny-ava) (Mehdi Allahyari / OncillaAI) | CC BY 4.0; code Apache-2.0 |
| Voices رویا and کاوه: [pocket-tts-farsi-v2](https://huggingface.co/mehdi-hf/pocket-tts-farsi-v2) | **CC BY-NC 4.0: the app may not be sold while it includes them** |
| [Homo-GE2PE](https://huggingface.co/mehdi-hf/Homo-GE2PE-Persian-HF) | MIT |
| Vazirmatn font | OFL 1.1 |
