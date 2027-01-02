# The models

Everything runs on the phone's processor with [ONNX Runtime](https://onnxruntime.ai) 1.32, except the clean-up network, which is plain Kotlin.
`scripts/models.txt` pins each file to one revision and SHA-256. Together: about 1.1 GB in the Android app, most of it the new voice. `gaps.onnx`, `reader.onnx`, `reader_tokens.txt`, `reader_words.txt` and the `big_*` files have no public
place yet, so they are not in that list: ask the maintainer.

| step | model | file | size | licence |
|---|---|---|---:|---|
| find text lines | PaddleOCR PP-OCRv5 mobile detector | `ocr_lines.onnx` | 4.8 MB | Apache-2.0 |
| read a line | Ketab OCR v11, 5.6 M parameters | `ocr_reader.onnx` | 23.3 MB | Apache-2.0 |
| read small English | PaddleOCR PP-OCRv5 English | `ocr_english.onnx` | 7.9 MB | Apache-2.0 |
| pair the halves of a couplet | Ketab OCR couplets | `ocr_couplets.onnx` | 7.7 MB | Apache-2.0 |
| **put the gaps between words right** | ours, 4.1 M parameters, taught on MIZAN (CC BY 4.0) and web stories | `gaps.onnx` | 4.8 MB | ours |
| **drop headers, numbers, notes** | **ours, 18,369 parameters** | `cleaner.bin` | 73 KB | Apache-2.0 |
| **vowels, ezafes, doubled letters** | **ours, 134 M parameters on FaBERT** | `reader.onnx`, `reader_tokens.txt` | 147 MB | ours; **[FaBERT](https://huggingface.co/sbunlp/fabert) names no licence**; [ParsVoice](https://huggingface.co/datasets/MohammadJRanjbar/ParsVoice), CC BY-NC 4.0 |
| **where a person would pause** | ours, 1.4 M parameters on top of `reader.onnx`, learned from 640 hours of audiobooks | `breath.onnx` | 5.7 MB | ours; [ParsVoice](https://huggingface.co/datasets/MohammadJRanjbar/ParsVoice), CC BY-NC 4.0 |
| letters to sounds (iPhone only) | Homo-GE2PE (T5 on bytes) | `g2p_encoder/decoder.onnx` | 33.8 MB | MIT |
| common words as they are usually said (iPhone only) | a table of 16,980 words, counted in HomoRich | `words.tsv` | 0.4 MB | CC0 |
| rare words, looked up while reading | 177,000 words with their vowels (`WordLists.kt`; made by ketab-voice, `lists_export.py`) | `reader_words.txt` | 4.3 MB, 1 packed | **Kaamel-Dict GPL**, Wiktionary and Wikipedia names CC BY-SA, own lists |
| words not to ask about | the 23,533 words that stand five times or more in the reader's lessons (`scripts/make_known_words.py`) | `known_words.txt` | 0.3 MB | words only |
| **the voice** | OmniVoice, 600 M parameters, taught on one Persian narrator | `big_*` | 540 MB (4 bits) | **CC BY-NC 4.0** |
| **the checker**, only with the voice above, may be left out | [AvaSanj](https://huggingface.co/Reza2kn/AvaSanj-v1), 316 M parameters, writes down the single sounds of Persian speech | `ear.onnx` | 241 MB (4 bits) | Apache-2.0 |
| the older voice, for phones with little memory | pocket-tts-farsi-v2, 110 M parameters | `pocket_*`, `voice_f.bin` | 114 MB | **CC BY-NC 4.0** |

## 1. Reading the page (`ocr-core/`)

`PdfPages` draws each page at 200 dpi (long side at most 2200 pixels). The PDF's own text is never used: in Persian files it often has wrong
letters, reversed words and lost half-spaces.

- **Lines**: `x [1,3,H,W]` → probability map; its regions become boxes.
- **Reader**: `image [n,1,48,W]` (ink 1 on 0) and `widths` → `logprobs [n,W/4,252]`, read with CTC in visual order, then put into logical order (`Bidi`).
- **Couplets**: 59 facts per line and 10 per pair of lines → which line is the other half of a verse.
- `PrintedLines` finds free-standing printed lines, such as the one above footnotes, also when faint or tilted (image operations, no model).

**The gaps between words (`Gaps.kt`, `gaps.onnx`).** Many older books leave hardly any room between the words. The page reader then gets every letter and loses the gaps (`درسال`, `آمدو`) or makes
half spaces of them (`یک‌طرف‌و`), and a glued word is read aloud as nonsense. This network sees the letters of a whole paragraph and the gaps as they were read, and says what belongs after each letter: nothing,
a half space, a space, or a lost *he* and a space (old books print `بشاه` for `به شاه`). It learned this from 1.3 million clean sentences of translated novels and web stories whose gaps were spoiled on purpose, in
every round anew, as old prints, web pages and bad files do. On 28 pages of seven real books, typed by eye:

| words wrong, % | page reader alone | with the gap network |
|---|---|---|
| three old prints with narrow gaps | 7.6, 13.1, 32.3 | **2.1, 1.4, 3.8** |
| a bad photocopy | 25.6 | 15.8 |
| an annotated edition with many notes and Latin | 17.5 | 10.7 |
| two modern prints | 0.1, 0.7 | 2.2, 0.7 (other spellings of the same words: `به‌گمانم`, `به گمانم`) |

In these pages and a whole novel, 35,000 words, it parted 420 glued words and spoiled 6 good ones (`شبدر` → `شب در`).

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

## 4. Vowels and ezafes (`Reader.kt`, `WordLists.kt`)

Persian does not write most short vowels, doubled letters, nor the ezafe that joins words. Our reader sees the whole paragraph, both as letters and as the word pieces of a Persian
language model ([FaBERT](https://huggingface.co/sbunlp/fabert), which has read blogs and so knows everyday speech), and gives every letter one of 24 signs: silent, said or said twice, and the vowel after it. So it can never add, drop or repeat a word.
It was trained in the private project ketab-voice: first on open Persian text whose readings were checked by several language models, and on millions of words of stories that four readers marked
together; then on 840 hours of audiobooks (ParsVoice), where the narrator's voice decides what the reader could not know: 640 hours first, then the 200 in which the reader itself was least sure. Where the two disagreed, and the other places of the same word agreed
with the narrator, the lesson has what was said, and such places count six times. In the file only the weights have 8 bits (`MatMulNBits`): the usual 8 bits for everything ruin FaBERT, 133 wrong words of 1,000 instead of 17.

**Rare words are looked up.** No model of this size learns 100,000 rare words by heart. `reader_words.txt` holds 177,000 words: how often the lessons have each, and its known readings.
A word from fewer than 5 lessons is read as the list has it; from fewer than 100, only if the reader held that reading for possible; else the reader decides. It always chooses among
several readings, and it decides the ezafe and the endings. Words that have lost the space between them (common in PDF books) are parted first, if both parts are well known, and so are numbers
in one piece (سیونهم). A word that stands 30 times or more in the lessons is only said in a form that they have. Before that, `TurnedLetters.kt` puts right what many PDF fonts turn round, ال for لا (حاال, الغر): 12 of 1,000 words in eight books taken out of their PDFs.

**One name, one sound.** The reader decides in every sentence anew, so a name that it does not know sounded so here and otherwise there: سنوبال in *Animal Farm* had five sounds. Now the first
time that a rare word stands three times in what was read of a book, up to three of its places decide together, and so it stays to the end (`OneSound.kt`; kept in `names.tsv` beside the book's text).
What the person answered or corrected goes before.

Measured on 154 passages of six modern novels that gave no lesson, as the app's own program reads them, against readings that two judges wrote without seeing the reader's: of 1,000 words
16.0 wrong on the four novels used for choosing (the reader before this one 14.9), 13.4 on the two novels that were kept aside (16.1): this test is too small to tell the two apart. One in twelve of these cannot be heard. The large test does: in 51 audiobooks that never gave a lesson, 152,000 words, this reader agrees with the narrator in 1,096 words where the one before did not, and the other way round in 197: 5.9 of 1,000 words better (stories 4.0, other books 8.0); 46 of the 51 books are better, one is worse. In a whole novel about 5 of 1,000 words are still wrong, most of them names and rare words.
What is left: rare words and foreign names (a third), ezafes (a third), and common words with two readings, such as دور.

**Where to pause (`Breath.kt`, `breath.onnx`).** The reader has understood the sentence, so its own network is asked where a person would pause: a small head on its vectors of
each word's end and the next word's beginning, the mark between them, and how many words ago the last mark was. Where the chance is a half or more and nothing is written, the voice
gets a comma; where it is under a tenth, the checker closes a pause that the voice makes. Never after an ezafe.
It learned from 5.6 million places in 1,809 audiobooks (ParsVoice, 640 hours, silences of 0.2 s and more). On 51 audiobooks that it never heard (263,131 places; their text has no marks):

| | pauses among the places it is surest of (average precision) | says "under 5 %": paused there | says "over 50 %": paused there |
|---|---|---|---|
| the table of neighbouring words that was here before | 0.23 | 11.1 % | |
| **the head** | **0.57** | **1.7 %** | **65 %** |

On the first pages of a printed novel, a language model that saw the text and the measured silences, but none of this, marked 16 pauses of the voice as being in a wrong place and 22 as missing: 15 of the 16 have a chance under 9 in 100, 11 of the 22 one of a half or more.

**On the iPhone** the older model still does this (`Pronouncer.swift`), and a table of neighbouring words says where to pause (`Breaths.swift`, `breaths.tsv`).

### The older model (`Pronouncer.swift`)

Persian does not write most short vowels, nor the ezafe that joins words. Homo-GE2PE reads the clause as UTF-8 bytes (id = byte + 3) and writes sounds one by one, choosing the
likeliest each time (2 layers, 6 heads; keys and values are kept between steps). A `1` after a vowel marks an ezafe. Its authors' packaging reports 3.2% wrong sounds and 85% ezafe F1 on
SentenceBench with a wider search (5 beams) than the app uses, so the app may do a little worse. The reader's own corrections are applied before this step.

A clause of a word or two makes the model stutter (نه → `ne na ne na ne na se`). More words than were written, some of them repeated, show it; the clause is then said inside
a sentence made around it. More words without repeats are right: یکنفر is `yek nafar`. Letters that stand alone get their names.

**The word table (`WordSounds.swift`, `words.tsv`).** The model guesses each word from its letters, and now and then gives a common word the wrong vowels (کنار as
`kenAre`). The table holds, for 16,980 words, how they are said in HomoRich, the public data the model itself learnt from (the usual way first, other ways after it), with a few
corrections of our own. What the model said stays if the table allows it; otherwise the usual way is said. Whether an ezafe follows a word is left to the model, since only it has seen
the sentence. Where the model wrote two words as one, the letters tell them apart.

We measured it on 120 sentences that were written for this test apart from the work on the table, kept sealed, and scored by a program that only gives totals, so that nothing could
be tuned to them:
of 1,329 words the model alone said 112 wrong (8.4 %), with the table 81 (6.1 %). On the sentences we had practised with, the gain had looked twice as large; the sealed number is the
honest one. Most of what is still wrong is an ezafe that is missing or one too many. A separate ezafe model (a small ALBERT tagger) in place of the model's own decision did not help.

## 5. The new voice (`BigVoice.kt`)

[OmniVoice](https://huggingface.co/k2-fsa/OmniVoice) (about 600 M parameters, **CC BY-NC 4.0**), taught on the recordings of one Persian narrator ([Mana-TTS](https://huggingface.co/datasets/MahtaFetrat/Mana-TTS), CC0)
to say exactly the vowels and ezafes that the reader found. The website and the Android app read with it. `Narrator.open` takes it when its files are there, otherwise the older voice of the next chapter.

1. `Marks.kt` writes what the reader found into the text: کتابِ, بَنّا, خانه‌یِ. There are no phonemes.
2. The length of the sound follows from the letters. It begins as silence, 25 frames a second with 8 layers of sounds each, and is filled in 8 rounds, the surest sounds first (`big_voice.onnx`).
3. `big_sound.onnx` turns the sounds into 24 kHz sound. What lies below any voice is taken away, silence is cut to 0.6 s at most.
4. A line under 2 seconds may come out as a rumble or as nothing. `Pitch.kt` listens for a voice at the narrator's height; if there is none it is said again, at last going on from a sentence of hers (`big_lead.txt`).
5. With `ear.onnx` beside it, the voice hears itself (`Ear.kt`). The network writes down the sounds of the sentence; a word is wrong when another vowel, a missing or an extra ezafe fits them clearly better
   than what should be said. Only that word is said again: its place (from the letters' places in what was heard, one frame more on each side) is emptied and filled in 2 rounds, with 3 seconds of the
   sentence in view on each side. At most twice; the take with the least wrong stays. A foreign word or a name that the reader got wrong is *not* caught: the checker only knows what the voice was told.
   It also hears where the voice stops in the middle of what belongs together (سیب ‖ زمینی): a fifth of a second or more after a word where fewer than one person in ten would pause (`breath.onnx`). That happens 5 to 10 times in
   1,000 words. Then only the joint is said again, the last sounds of the one word and the first of the next, in the time that they need; 95 of 100 such pauses go away.
6. Latin words stay in Latin letters. A sentence of nothing else is told as English: of 411 words in ten English sentences, each said three times, a recogniser (Whisper small) got 7 wrong, told as Persian 35.
   The checker knows Persian sounds only and leaves a sentence with Latin words alone.

Of 1,000 words of four novels, given the right vowels, the voice says 5.9 wrongly, with the checker 2.4; two people reading a magazine aloud: 4.9 (counted when this network and a second one both hear it, three takes; as this one also chooses, the 2.4 may be up to 1 too low).
A real listener (Gemini 4 Helium) hears it too: 17 faulty words of 638 instead of 23. A book takes 43 % longer with it. On the phone it works only where there are 6 GB of memory or more (`Maker.kt`): with it the app takes 1.5 GB at work and 1.8 GB at most, without it 1.2.

In 448 words of a novel and a story with 73 ezafes, heard by a speech recogniser that errs in about 2 words of 100: 13 words wrong with this voice, 34 with the older one (the mistakes of the reader are in both).
The files (905 MB, or 450 MB in 4 bits; the sound half 87 MB) have no public place yet: ask the maintainer.

**On the phone** it is the 4-bit form. It is slow there, so a book is made on the charger, at best overnight: on a laptop's 4 cores one second of speech takes 2.3 seconds, on a real phone it has not been measured yet.
- *Memory*: about 0.9 GB with the reader. The page-reading networks are closed as soon as the last page is read. A phone with less than 3.4 GB takes the older voice (`Models.roomy`); both are in the app.
- *Time*: Android ends a "data sync" service after six hours a day, so the work runs as "special use" (`AndroidManifest.xml`). Every 40 seconds of speech are kept; after a stop it goes on from there.
- *Heat*: between sentences a warm phone rests as long as it has worked, a hot one until it has cooled (`Power.rest`).

## 6. The older voice (`Voice.kt`)

رویا is [pocket-tts-farsi-v2](https://huggingface.co/mehdi-hf/pocket-tts-farsi-v2), a Persian training of [Kyutai's Pocket TTS](https://github.com/kyutai-labs/pocket-tts):
a language model whose "words" are 80 ms pieces of sound, each a list of 32 numbers.

1. The model first "hears" a short recording (`voice_f.bin`); what it remembers of it is kept, and gives the voice.
2. It gets a clause in phonemes: the words from one comma, or one breath, to the next. `Breath.kt` says where a person would take a breath though no comma is written
   (chapter 4). Only a clause of more than 80 tokens (about 15 seconds) is cut further by `Phrases.kt`, where a reader could breathe, such as before *va*,
   not after an ezafe or between *goft* and *ke*. Very short clauses are joined.
3. `pocket_flow.onnx` makes one piece after the other, each from all before it and a little noise, until it says that the clause is over.
4. `pocket_decoder.onnx` turns the pieces into 24 kHz sound, which is brought to one loudness and saved as AAC, 64 kbit/s, about 28 MB an hour.

5. `Silence.kt` cuts the silence around each phrase, and any over 0.2 s inside it. The app sets the pauses itself: 0.26 s after a comma or at a breath, about 0.5 s after a sentence and 1 s after a paragraph. The audiobooks
   of 1,312 narrators were measured for this: 0.5 to 0.9 s from one reading to the next, 0.63 in the middle.
6. A phrase that takes a third longer than its letters should is made again, up to three times, and the shortest is kept: then the voice has said something that is not in the text.

**The recording matters more than any setting**, because the voice copies everything in it. `voice_f.bin` is our own: the published voice says one calm sentence
(مادر از آن‌ها پرسید چه کسی حاضر است به جزیره برود.), and the
[encoder](https://huggingface.co/mrfakename/pocket-tts-farsi-v2-ONNX) (`voice_encoder.onnx`) turns that sound, with 80 ms of silence after it, into 45 rows of 1024 numbers. How we came to it:

- The published recording (`female_short`) has a second of silence at each end. The voice waited about 0.85 s before *every* phrase.
- With only its speech part the waits were gone, but in at least 4 of 98 sentences the voice said words of the recording ("خوب حالا …") in place of the book's. A phrase of the normal length can hide that, so step 6 does not find it.
- Six sentences of the voice's own were tried as the recording. On 40 sentences they had 6.0, 16.0, 6.2, 10.7, 14.6 and 7.1 % wrong letters (the old one 6.7 %): some leak their words far more. **Always measure a new recording.**

Measured by turning the speech back into text with a small recogniser ([Vosk](https://alphacephei.com/vosk/models) `small-fa-0.42`, which makes mistakes of its own):

| on 98 random sentences of 7 real books | wrong letters |
|---|---|
| the published recording, speech part only | 6.6 % |
| the app's recording | 4.2 % |

Then 63 other sentences of these books, said by the app itself: 5.8 % (names, dialect and a photographed chat among them), no stray words.

Less randomness did not help.

**Foreign words** are looked up in an English dictionary (or guessed by rules) and written in Persian sounds, as a Persian reader says them: *street* → `?estrit`. So one voice says
the whole sentence in one breath.

**Speed.** On a 2014 laptop with 4 threads a step takes 8 ms and its decoding 4 ms, for 80 ms of sound; with everything around it, about 4 × real time. Not yet measured on a real phone.
The weights are 4-bit numbers (`q4f16`).

Versions before 0.2 also had the fast tiny-ava voices. They sounded clearly worse and were dropped.

## Training the models that others made

We use these as they are. Their training code and data are with their authors:

| model | training |
|---|---|
| Ketab OCR reader | [github.com/iw4p/ketab-ocr](https://github.com/iw4p/ketab-ocr) (`train/`: fine-tuning), weights for it on [Hugging Face](https://huggingface.co/iw4p/ketab-ocr) |
| pocket-tts-farsi-v2 | [github.com/mallahyari/pocket-tts](https://github.com/mallahyari/pocket-tts) (`training/farsi/v2`) |
| Homo-GE2PE | [MahtaFetrat/Homo-GE2PE-Persian](https://huggingface.co/MahtaFetrat/Homo-GE2PE-Persian), data: [HomoRich-G2P-Persian](https://huggingface.co/datasets/MahtaFetrat/HomoRich-G2P-Persian) |

The ONNX files of the voice and of Homo-GE2PE are from [mrfakename](https://huggingface.co/mrfakename/pocket-tts-farsi-v2-ONNX).
