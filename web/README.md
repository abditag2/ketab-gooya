# The website: a book in, an audiobook out, for family and friends

A friend opens a page, gives a book (PDF, also scanned, EPUB or text), and listens in the browser as soon as the first
chapter is ready, or takes the whole book: a ZIP file with an MP3 for every chapter and the text as EPUB, or either alone. The work is done by **the app's own code and models**, on a computer you choose.

| folder | |
|---|---|
| `site/` | the page: plain HTML and JavaScript, nothing to build. `landing.js` is the first page for somebody new; `window.js` draws the covers, windows of old Iranian houses whose light shows how much of the book is ready; `voice.mp3` is our own sentence in the older voice. Vercel can give it out, and so does the server itself |
| `server/` | the web server in Python: queue, progress, sound, deleting. `people.py`: who may send books. `pages.py` draws PDF pages. `samples.py`: the books of the shared Google Drive folder, the same as in the app |
| `maker/` | compiles `app/…/book`, `app/…/voice` and `ocr-core` for a computer, with small stand-ins for what they use of Android |
| `run.sh` | starts it all; `./run.sh test.py` tries it all with the sample book, in about 3 minutes |

## Putting it online for nothing

Your own computer makes the books. No card is asked for in what follows, so nothing can be billed.

**1. The server.** On a Linux computer with Java 17 and Python 3.10 or newer, 2 GB of free memory and some disk:

    web/run.sh                                                    # the first time it fetches 182 MB of models
    systemd-run --user --unit=ketab-gooya --collect "$PWD/web/run.sh"    # instead: in the background, until the computer restarts
    systemctl --user stop ketab-gooya                             # and this stops it

Try it on that computer at http://127.0.0.1:8765. The family code is in `web/data/codes.txt`, made by chance. Write a line for each person if you like: a line
taken out shuts that person out.

**2. A way in from outside**, with [Tailscale Funnel](https://tailscale.com/kb/1223/funnel) (free account; friends need none). Install Tailscale as its site says, then:

    sudo tailscale up --hostname=ketab      # opens a sign-in page. The name becomes public: do not use your own
    sudo tailscale funnel --bg 8765         # the first time it gives a link where Funnel is switched on; then it prints the address

The address looks like `https://ketab.something.ts.net` and stays the same. **It already is the whole website**: send it with a code to a friend.
`sudo tailscale funnel --bg 8765 off` closes it.

**3. Vercel, if you want it** (free Hobby account). It gives the page an address that also answers while your computer is off: it then says so, and offers the Android app.
On [vercel.com/new](https://vercel.com/new) choose this repository, set *Root Directory* to `web/site`, and add the environment variable `SERVER` with the address of step 2.
The books go straight from the reader to your computer, not through Vercel.

## Who can get in

- Sending a book needs the family code. The server lets everybody together try one wrong code a second, so guessing is hopeless. But a code can be passed on, and then
  whoever has it can use the computer's time.
- **Better: signing in with Google.** Then the code alone lets nobody in. A friend signs in, gives the family code the first time only, and stands in `web/data/people.txt` from then on, a line for each
  e-mail address. You can write lines yourself, and a line taken out shuts that person out at once. To switch it on, make a number for the site at Google (free, no card):
  1. On <https://console.cloud.google.com/auth/clients> make or choose a project, fill in the app's name and your address when asked (*Audience*: External), and press *Create client*, type *Web application*.
  2. Under *Authorized JavaScript origins* put the address of the site, such as `https://ketab.something.ts.net`, without a slash at the end.
  3. Put the *Client ID* (it ends in `.apps.googleusercontent.com`; the secret is not needed) into `web/data/google_client_id.txt`. No restart.

  The page then loads Google's button for those who are not signed in. Kept are the e-mail address and, for 90 days, a hash of each browser's key; not which books or marked words are whose.
  `./run.sh test_signin.py` tries all this without Google.
- A book has an address with 22 random letters. Who has it can listen, without the code. Nothing lists the books.
- Only the browser that sent a book can rename or delete it: it holds a key (`X-Own`) that is never in the address and that the server tells nobody. The link "to another device" at the foot of the shelf carries the addresses and the keys of all the reader's books; it is for the reader alone. Books from before there were keys can be deleted by whoever has their address.
- The page itself is open to anyone who knows its address, and asks search engines to stay away (`noindex`).
- Vercel's own password page costs $20 a month on a paid plan. Its free "Vercel Authentication" lets in only people with a Vercel account and access to the project.

## What happens to a book

It leaves the reader's device: the page says so before it is sent. The file is deleted when the sound is made or has failed. The sound, and the text that the page shows beside it,
stay until the sender deletes the book (or so many days as `KEEP_DAYS` says; an hour of sound takes 22 MB, and no book is taken when less than 5 GB is free). A deleted book closes for everybody at once, the sender can take it back for 24 hours, and then it is gone (or at once, if the sender says so).
The same file is not made twice while its sound is here and the voice is the same: whoever sends it again has it at once, as a book of their own. Neither is told of the other.
Only Persian is read aloud. Of a book in another language there is only the text. The title stays as long as the sound. The log holds four letters of the random address, the kind of file and the minutes.
The person whose computer it is could look at the files while they are there. Readers should only send books they have the right to use.

## Words that were read wrongly

Under the player is the text of the chapter; the sentence that is being said is lit. A listener who hears a mistake touches the word and says what was wrong: the vowels, an ezafe too many,
one missing, or a bad sound, and if they like how it should be. **Only then** is something kept for longer: one line in `data/marked.jsonl` with the word, its sentence, how the voice was told to say it,
and the answer. No title, no address of the book, no name, no time. The form says so above its button. At most 300 words a book.

    {"word": "بنا", "at": 3, "sentence": "…", "said": "…", "kind": "wrong", "right": "بَنّا"}

Nothing reads that file by itself yet. A person can be wrong too, so an answer has to be checked before it becomes a lesson or goes into a list ([docs/IMPROVE.md](../docs/IMPROVE.md) has the way for the app).
The sentences belong to the books' authors: keep the file private.

## How long it takes

With the new voice (`big_voice.onnx`, see [docs/MODELS.md](../docs/MODELS.md)) on the same laptop with 4 threads: **about 2 seconds for a second of speech**, with 1.6 GB of memory.
A book of 6 hours takes a night (calculated from 5 minutes). Without that file the older voice reads, six times as fast:

Measured on a 2014 laptop (i7-4870HQ) with 2 threads and other work running: an 11-page PDF with 5 minutes 7 seconds of speech took 99 seconds, about **0.32 seconds for a
second of speech**, with 1 GB of memory. A book of 8 hours would take **about 2.6 hours** (calculated, not tried), and 170 MB as MP3. Books are made one after another.

## Other places for the work (official pages read on 29 December 2026)

| place | what is free | fits? | card, and at the limit |
|---|---|---|---|
| **your own computer** and a tunnel | everything | yes; only while it is on | no card |
| Modal | $30 of computing a month, by our estimate around 100 books; no sleep to worry about | yes, needs a small adapter that is not written | **card needed**; a "Workspace budget" of $30 or less is described as a hard cap |
| Google Cloud Run jobs | 240,000 processor-seconds a month, around 12 books | yes, needs an adapter | billing account needed; **beyond that it bills** |
| Oracle Always Free | 2 Arm processors, 12 GB, all month (reported in the press; Oracle's page could not be opened) | probably: `run.sh` should run there, not tried | card needed for signing up |
| Hugging Face Spaces | 2 processors, 16 GB | creating a Docker Space now needs PRO, $9 a month | free accounts only get ZeroGPU: 5 minutes of GPU a day for a visitor, PyTorch only |
| Vercel functions | 4 processor-hours a month | **no**: at most 300 seconds at a time; a book needs about 5 processor-hours | stops for up to 30 days |
| Render | 0.1 processor, 512 MB | no: too small | sleeps after 15 minutes |
| Google Colab | | no: its rules forbid web services | |
| the reader's own browser | everything, and no book leaves the device | too slow today | no server at all |

**In the browser.** With onnxruntime-web 1.31.1 in Firefox on the same laptop, the voice alone needed 1.5 seconds for a second of speech with 4 threads and 4.0 with one (the
4-bit model; the half-precision one of the app 2.1 and 5.0), and a first visit would load about 190 MB. That is slower than listening, before the page reader is added. WebGPU, which
that Firefox does not have, may change this.
