# The clean-up network

Finds the lines of a scanned or printed page that should not be read aloud: running headers and footers, page numbers,
stamps, advertisements and footnotes. It sees no picture and no wording, only 32 facts about each line (`facts.py`):
where it stands, the gaps around it, whether it lies under the printed footnote line, whether it starts with a number
that the text above refers to, and whether the neighbouring pages have the same text, or the next number, in the same
place. Three networks of about 6,000 numbers each vote. The app runs them in plain Kotlin (`Cleaner.kt`).

## Files

| file | what it does |
|---|---|
| `books.csv` | the books, where they come from, their checksums, which pages (12 from each first page on, counted from 0) and how they were used |
| `labels/` | for each page: the height of each line and its class (0 text, 1 margin, 2 footnote, -1 not scored); marked by rules, then checked and corrected on the page pictures |
| `data/` | `real.npz`: the facts of the marked pages; `examples.npz`: the training examples. Numbers only |
| `facts.py`, `net.py` | the facts and the network |
| `train.py`, `score.py` | training and scoring; both work from `data/` alone |
| `download.py`, `read.py`, `propose.py` | fetch the books, read their pages, propose labels and draw them |
| `made_up.py`, `examples.py` | made-up headers, page numbers, advertisements and footnotes; makes `data/` from pages and labels |
| `stamp.py`, `score_stamped.py` | a test: made-up margins printed onto real PDF pages |
| `printed_lines.py` | finds printed lines on a page, as the app does |
| `app_test.py` | writes the answers that the app's test compares with |

## Use

    pip install -r requirements.txt
    python score.py                    # how good the app's network is
    python train.py                    # train it again and put it into the app (about 2 minutes)
    python train.py --without zanan    # train without a book and score on it

With a new book, from the start (`scripts/fetch_models.sh` must have run). Add its line to `books.csv`, then:

    python download.py NAME            # work/pdf
    python read.py NAME                # work/pages: the lines, about a second a page
    python propose.py NAME             # labels/ and work/sheets/NAME-*.png: look, correct the labels, run again
    python examples.py                 # data/; needs every book: python download.py, python read.py with all names
    python train.py && python score.py && python app_test.py

`work/` is not in the repository: it holds the text of the books.

The app is meant for novels and other books of plain text. `kind` in `books.csv` says which books are *novels*, other plain *books*, or *other*
print (journals, pamphlets), which only help the network see more kinds of footnotes and headers.

`set` in `books.csv`: *train* books were trained on; *tuned* books were first kept apart, showed what was missing, and
were then trained on too; *unseen* books were never trained on; *stamp* books only lend their pages to `stamp.py`. Only the unseen say how well a new book will do.

The books belong to their authors and publishers. This folder holds links, line heights and numbers, no text and no pages.
