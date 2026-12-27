# The models

Everything runs on the phone's processor with [ONNX Runtime](https://onnxruntime.ai) 1.32, except the clean-up network, which is plain Kotlin.
`scripts/models.txt` pins each file to one revision and SHA-256. Together: 218 MB.

| step | model | file | size | licence |
|---|---|---|---:|---|
| find text lines | PaddleOCR PP-OCRv5 mobile detector | `ocr_lines.onnx` | 4.8 MB | Apache-2.0 |
| read a line | Ketab OCR v10, 5.6 M parameters | `ocr_reader.onnx` | 23.3 MB | Apache-2.0 |
| read small English | PaddleOCR PP-OCRv5 English | `ocr_english.onnx` | 7.9 MB | Apache-2.0 |
| pair the halves of a couplet | Ketab OCR couplets | `ocr_couplets.onnx` | 7.7 MB | Apache-2.0 |
| **drop headers, numbers, notes** | **ours, 18,369 parameters** | `cleaner.bin` | 73 KB | Apache-2.0 |
| letters to sounds | Homo-GE2PE (T5 on bytes) | `g2p_encoder/decoder.onnx` | 33.8 MB | MIT |
| fast voices, English | tiny-ava v2, 8.2 M parameters | `ava.onnx` | 36.0 MB | CC BY 4.0 |
| natural voices | pocket-tts-farsi-v2, 110 M parameters | `pocket_*`, `voice_*` | 114 MB | **CC BY-NC 4.0** |

## 1. Reading the page (`ocr-core/`)

`PdfPages` draws each page at 200 dpi (long side at most 2200 pixels). The PDF's own text is never used: in Persian files it often has wrong
letters, reversed words and lost half-spaces.

- **Lines**: `x [1,3,H,W]` → probability map; its regions become boxes.
- **Reader**: `image [n,1,48,W]` (ink 1 on 0) and `widths` → `logprobs [n,W/4,182]`, read with CTC in visual order, then put into logical order (`Bidi`).
- **Couplets**: 59 facts per line and 10 per pair of lines → which line is the other half of a verse.
- `PrintedLines` finds free-standing printed lines, such as the one above footnotes, also when faint or tilted (image operations, no model).

ketab-ocr's page-layout model is not used: it is large for a phone, and ready-made layout models found only 39–60% of the lines to drop in our tests.

## 2. The clean-up network (`cleaner/`, `Cleaner.kt`)

Decides for every line: 0 text, 1 margin (header, footer, page number, stamp, advertisement) or 2 footnote.

**Input.** No picture and no wording: 32 facts about each line, computed in `cleaner/facts.py` and again in `Cleaner.kt`.

| facts | |
|---|---|
| place | height on the page, nearness to the top and bottom edge, first or last line, order from both ends |
| shape | height and width against the usual line, distance from the middle and both text edges, upright |
| surroundings | gaps above and below in line steps; whether there is a printed line, whether this one is under it and how far |
| content | starts with a note mark, share of digits, Latin and Persian letters, length, ends a sentence, looks like a web address, only a number |
| neighbours | on up to 6 pages before and after: the same text in this place (a few misread letters allowed), a number that counts on, any line at this height |
| notes | whether the last numbered lines count 1, 2, 3 and whether the text above refers to them |

**Network.** A page is a sequence of lines, from top to bottom:

    32 → linear 24, ReLU → 3 × [x + ReLU(conv 3 wide, dilation 1, 2, 4)] → linear 3 → softmax

6,123 parameters; three networks with different seeds are averaged. Each line sees 7 lines to each side. Afterwards `decide()` picks the likeliest
reading of the page **in which no text follows a footnote**.

**Data.** 540 pages from 26 books, with 12,999 lines marked by rules (`propose.py`) and then checked and corrected on pictures of the pages. For training they are
varied (other margins, misread letters, missing footnote lines) and printed with made-up headers, page numbers, advertisements and footnotes
(`made_up.py`): 5,602 pages, 132,538 lines. Only the facts are published, no text.

**Training.** 1,500 steps of AdamW, batches of 64 pages, one-cycle learning rate up to 0.006, weight decay 0.02, dropout 0.1, label smoothing 0.02, and class weight 2 for
text, because losing the author's words is worse than reading a header. About two minutes without a graphics card.

**Scores** (`python score.py`):

| books | margins and notes removed | text lost |
|---|---:|---:|
| trained on | 953 / 971 | 3 / 6,884 |
| first held back, later trained on | 379 / 389 | 2 / 2,892 |
| **never trained on** | **118 / 120** | **0 / 1,637** |
| made-up margins printed on real pages (12 PDFs; `score_stamped.py`) | 429 / 429 | 2 / 2,196 |

The never-seen books are few, so expect some spread. The labels started as the output of rules, so rules cannot be compared fairly on them. A header needs to
come back on nearby pages to be sure: in documents of a few pages one can slip through.

## 3. From lines to speech units (`book/`, no model)

`BookRules` finds headings; `Paragraphs` decides whether a page's first line goes on from the page before (does the last line end a sentence, does it reach the edge);
`FrontMatter` skips covers and imprints; `Chapters` cuts files of at most half an hour and leaves out captions and source lists; `SpeechText` makes units of at most 160 letters.

## 4. Letters to sounds (`Pronouncer.kt`)

Persian does not write most short vowels, nor the ezafe that joins words. Homo-GE2PE reads the clause as UTF-8 bytes (id = byte + 3) and writes sounds one by one, choosing the
likeliest each time (2 layers, 6 heads; keys and values are kept between steps). A `1` after a vowel marks an ezafe. Its authors' packaging reports 3.2% wrong sounds and 85% ezafe F1 on
SentenceBench with a wider search (5 beams) than the app uses, so the app may do a little worse. The reader's own corrections are applied before this step.

## 5. Voices

| | مانا, پریسا (tiny-ava v2) | رویا, کاوه (pocket-tts-farsi-v2) |
|---|---|---|
| how | the whole clause at once: sounds, stress, voice, speed → 24 kHz samples | a language model over sound, 80 ms a step, then a decoder; the voice is a recording it "heard" first |
| speed on a laptop, 3 threads | 26–29 × real time | 4.7 × real time |
| English words | a third tiny-ava voice, with a dictionary and rules | the same |

The language model is stored in 4-bit numbers (`q4f16`). It holds about 17 tokens at a time, so clauses are cut, never after an ezafe. All voices are brought to one loudness; sound is saved as AAC, 64 kbit/s,
about 28 MB an hour. Phones are slower than a laptop; speeds on a real phone are not measured yet.

## Training the models that others made

We use these as they are. Their training code and data are with their authors:

| model | training |
|---|---|
| Ketab OCR reader | [github.com/iw4p/ketab-ocr](https://github.com/iw4p/ketab-ocr) (`train/`: fine-tuning), weights for it on [Hugging Face](https://huggingface.co/iw4p/ketab-ocr) |
| pocket-tts-farsi-v2 | [github.com/mallahyari/pocket-tts](https://github.com/mallahyari/pocket-tts) (`training/farsi/v2`) |
| tiny-ava | [github.com/mallahyari/tiny-ava](https://github.com/mallahyari/tiny-ava), [model card](https://huggingface.co/mehdi-hf/tiny-ava) |
| Homo-GE2PE | [MahtaFetrat/Homo-GE2PE-Persian](https://huggingface.co/MahtaFetrat/Homo-GE2PE-Persian), data: [HomoRich-G2P-Persian](https://huggingface.co/datasets/MahtaFetrat/HomoRich-G2P-Persian) |

The ONNX files of the last voice pair and of Homo-GE2PE are from [mrfakename](https://huggingface.co/mrfakename/pocket-tts-farsi-v2-ONNX).
