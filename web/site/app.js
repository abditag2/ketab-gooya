"use strict";  // loaded as a module: our open() must not take the place of window.open, which Google's button needs
// The page of Ketab Gooya: sends a book to the server, shows how far it is, and plays it. Keeps the reader's list of books,
// the place in each and the code in this browser only.

const $ = (id) => document.getElementById(id);
const api = window.SERVER + "/api";
const fa = (n) => Number(n).toLocaleString("fa-IR", { maximumFractionDigits: 0 });
const audio = $("audio");

const memory = {
  get: (key, other) => { try { return JSON.parse(localStorage.getItem(key)) ?? other; } catch { return other; } },
  set: (key, value) => { try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* a private window: nothing is kept */ } },
};

const PROBLEMS = {
  code: "رمز درست نیست.",
  signin: "ورود انجام نشد. دوباره با گوگل وارد شوید.",
  google: "الان به گوگل نمی‌رسیم. کمی بعد دوباره امتحان کنید.",
  size: "این کتاب خیلی بزرگ است.",
  full: "الان کتاب‌های زیادی در نوبت است. کمی بعد دوباره بفرستید.",
  password: "این PDF رمز دارد. اول رمزش را بردارید.",
  broken: "این فایل خراب است یا خوانده نمی‌شود.",
  empty: "در این کتاب متنی پیدا نشد.",
  failed: "این کتاب تبدیل نشد.",
  off: "به کامپیوتری که کتاب‌ها را می‌سازد نمی‌رسیم. کمی بعد دوباره امتحان کنید.",
};

let limit = 60;  // megabytes
let id = "";
let book = null;
let chapter = -1;
let timer = 0;

function span(seconds) {
  const m = Math.round(seconds / 60);
  if (m < 1) return "کمتر از یک دقیقه";
  if (m < 60) return `${fa(m)} دقیقه`;
  return `${fa(Math.floor(m / 60))} ساعت` + (m % 60 ? ` و ${fa(m % 60)} دقیقه` : "");
}

async function ask(path, options) {
  let answer;
  try {
    answer = await fetch(api + path, { cache: "no-store", ...options });
  } catch {
    throw new Error("off");
  }
  const facts = await answer.json().catch(() => ({}));
  if (!answer.ok) throw new Error(facts.error || "off");
  return facts;
}

// ---- signing in with Google, when the server asks for it

let site = null;  // the site's number at Google; empty: the family code is enough; null: the server has not said yet
let token = "";  // what Google gave, while the family code is asked
let loaded = false;

function door() {
  window.landing(!id && !memory.get("key", "") && !memory.get("code", ""));  // who has been here goes straight to the books
  const inside = site === "" || (site !== null && !!memory.get("key", ""));
  $("signin").hidden = !!id || inside || site === null;
  $("send").hidden = !!id || !inside;
  $("codebox").hidden = !!site;
  $("me").hidden = !site;
  $("email").textContent = memory.get("email", "");
  if ($("signin").hidden || loaded) return;
  loaded = true;
  const script = document.createElement("script");  // only somebody who signs in meets Google
  script.src = "https://accounts.google.com/gsi/client";
  script.onload = () => {
    window.google.accounts.id.initialize({ client_id: site, callback: (r) => { token = r.credential; enter(""); } });
    window.google.accounts.id.renderButton($("button"), { theme: "outline", size: "large", shape: "pill", locale: "fa" });
  };
  script.onerror = () => { loaded = false; $("refused").textContent = PROBLEMS.google; };
  document.head.append(script);
}

async function enter(code) {
  $("refused").textContent = "";
  try {
    const facts = await ask("/signin", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ token, code }) });
    memory.set("key", facts.key);
    memory.set("email", facts.email);
    token = "";
    $("first").hidden = true;
    $("button").hidden = false;
  } catch (e) {
    const known = e.message === "new" || e.message === "code";
    $("first").hidden = !known;
    $("button").hidden = known;
    if (e.message !== "new") $("refused").textContent = PROBLEMS[e.message] || PROBLEMS.off;
  }
  door();
}

function leave() {
  localStorage.removeItem("key");
  localStorage.removeItem("email");
  door();
}

$("first").addEventListener("submit", (event) => {
  event.preventDefault();
  enter($("firstcode").value.trim());
});
$("signout").addEventListener("click", () => {
  ask("/signin", { method: "DELETE", headers: { "X-Key": memory.get("key", "") } }).catch(() => {});
  leave();
});

// ---- sending

$("send").addEventListener("submit", async (event) => {
  event.preventDefault();
  const file = $("file").files[0];
  const text = $("text").value.trim();
  const say = (word) => { $("problem").textContent = word; };
  if (!file && !text) return say("یک فایل انتخاب کنید یا متنی بگذارید.");
  const what = file || new Blob([text], { type: "text/plain" });
  if (what.size > limit << 20) return say(PROBLEMS.size);
  if (what.size === 0) return say(PROBLEMS.broken);
  const title = file ? file.name.replace(/\.[^.]+$/, "") : text.split("\n")[0].slice(0, 60);
  const code = $("code").value.trim().toLowerCase();
  $("go").disabled = true;
  say("در حال فرستادن… این صفحه را نبندید.");
  try {
    const who = site ? { "X-Key": memory.get("key", "") } : { "X-Code": encodeURIComponent(code) };
    await ask("/may", { headers: who });
    const { id: made } = await ask("/books", { method: "POST", body: what, headers: { ...who, "X-Title": encodeURIComponent(title), "Content-Type": "application/octet-stream" } });
    memory.set("code", code);
    memory.set("books", [{ id: made, title }, ...memory.get("books", [])]);
    $("send").reset();
    $("code").value = code;
    say("");
    location.hash = made;
  } catch (e) {
    say(PROBLEMS[e.message] || PROBLEMS.off);
    if (e.message === "signin") leave();
  } finally {
    $("go").disabled = false;
  }
});

// ---- one book: its address is in the part after #, which browsers do not send

function show() {
  clearTimeout(timer);
  audio.pause();
  audio.removeAttribute("src");
  book = null;
  chapter = -1;
  id = /^#[\w-]{22}$/.test(location.hash) ? location.hash.slice(1) : "";
  $("book").hidden = !id;
  door();
  $("player").hidden = true;
  $("chapters").replaceChildren();
  for (const part of ["title", "state", "until"]) $(part).textContent = "";
  list();
  if (id) look();
}

function forget(gone) {
  memory.set("books", memory.get("books", []).filter((b) => b.id !== gone));
  localStorage.removeItem("place-" + gone);
}

async function look() {
  const asked = id;
  try {
    const facts = await ask("/books/" + asked);
    if (asked !== id) return;
    book = facts;
    $("off").hidden = true;
  } catch (e) {
    if (asked !== id) return;
    if (e.message === "gone") {
      forget(asked);
      list();
      $("title").textContent = "این کتاب دیگر این‌جا نیست";
      $("state").textContent = "زمانش تمام شده یا پاک شده است.";
      $("bar").hidden = $("player").hidden = $("delete").hidden = true;
      return;
    }
    $("off").hidden = false;
    timer = setTimeout(look, 15000);
    return;
  }
  draw();
  if (book.state === "waiting" || book.state === "making") timer = setTimeout(look, 4000);
}

function draw() {
  const s = book;
  $("title").textContent = s.title;
  $("delete").hidden = false;
  const busy = s.state === "waiting" || s.state === "making";
  $("bar").hidden = !busy;
  $("bar").value = s.progress;
  const ready = s.chapters.length ? " هر فصلی که آماده شده را می‌توانید بشنوید." : " می‌توانید این صفحه را ببندید و بعد برگردید.";
  $("state").textContent = {
    waiting: s.ahead ? `در نوبت است. ${fa(s.ahead)} کتاب جلوتر است.` : "به‌زودی شروع می‌شود.",
    making: `در حال ساختن: ${fa(s.progress * 100)}٪` + (s.left ? `، حدود ${span(s.left)} مانده.` : ".") + ready,
    done: `آماده است: ${span(s.chapters.reduce((a, c) => a + c.seconds, 0))}.`,
    failed: PROBLEMS[s.error] || PROBLEMS.failed,
  }[s.state];
  $("until").textContent = s.until && s.state === "done" ? `تا ${new Date(s.until * 1000).toLocaleDateString("fa-IR", { day: "numeric", month: "long" })} این‌جا می‌ماند. اگر می‌خواهید بماند، MP3 را بگیرید.` : "";
  $("player").hidden = !s.chapters.length;
  $("save").parentElement.hidden = s.state !== "done";
  $("save").href = `${api}/books/${id}/book.mp3?save`;
  for (let i = $("chapters").children.length; i < s.chapters.length; i++) {
    const button = document.createElement("button");
    const name = document.createElement("span");
    const long = document.createElement("span");
    button.type = "button";
    name.textContent = s.chapters[i].title;
    long.textContent = span(s.chapters[i].seconds);
    button.append(name, long);
    button.addEventListener("click", () => { open(i, 0); audio.play(); });
    const row = document.createElement("li");
    row.append(button);
    $("chapters").append(row);
  }
  if (chapter < 0 && s.chapters.length) {
    const place = memory.get("place-" + id, { chapter: 0, at: 0 });
    open(Math.min(place.chapter, s.chapters.length - 1), place.at);
  } else if (audio.ended && chapter + 1 < s.chapters.length) next();  // it had to wait for this chapter
}

// ---- the text beside the sound, and words that were read wrongly

let lines = [];  // of this chapter: when it begins, and its element
let picked = null;

async function text(i) {
  lines = [];
  $("words").replaceChildren();
  closeMark();
  const asked = id;
  let sentences;
  try { sentences = await ask(`/books/${id}/${String(i).padStart(4, "0")}.json`); } catch { sentences = []; }  // a book from before there was a text
  if (asked !== id || i !== chapter) return;
  $("reading").hidden = !sentences.length;
  let paragraph = null;
  let last = -1;
  sentences.forEach((s, line) => {
    if (s.paragraph !== last) {
      paragraph = document.createElement("p");
      $("words").append(paragraph);
      last = s.paragraph;
    }
    const sentence = document.createElement("span");
    s.text.split(/\s+/).filter(Boolean).forEach((w, word) => {
      const b = document.createElement("button");
      b.type = "button";
      b.textContent = w;
      b.addEventListener("click", () => openMark({ chapter: i, line, word, at: s.at }, b));
      sentence.append(b, " ");
    });
    paragraph.append(sentence);
    lines.push({ at: s.at, sentence });
  });
  follow();
}

function follow() {
  const now = lines.findLastIndex((l) => l.at <= audio.currentTime + 0.05);
  lines.forEach((l, k) => l.sentence.classList.toggle("now", k === now));
}

function openMark(place, button) {
  closeMark();
  picked = { place, button };
  button.classList.add("picked");
  $("marked").textContent = button.textContent.replace(/^[«(]+|[.،؛:!؟…»)]+$/g, "");
  button.closest("p").after($("mark"));
  $("mark").hidden = false;
  $("mark").scrollIntoView({ block: "nearest" });
}

function closeMark() {
  if (picked) picked.button.classList.remove("picked");
  picked = null;
  $("mark").reset();
  $("mark").hidden = true;
  $("thanks").textContent = "";
  $("until").before($("mark"));  // out of the text, which is about to change
}

$("mark").addEventListener("submit", async (event) => {
  event.preventDefault();
  const { place, button } = picked;
  $("markit").disabled = true;
  try {
    await ask(`/books/${id}/marks`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({
      chapter: place.chapter, line: place.line, word: place.word, kind: new FormData($("mark")).get("kind"), right: $("right").value }) });
    button.classList.add("sent");
    closeMark();
  } catch {
    $("thanks").textContent = "نرسید. کمی بعد دوباره بفرستید.";
  } finally {
    $("markit").disabled = false;
  }
});
$("unmark").addEventListener("click", closeMark);
$("hear").addEventListener("click", () => { audio.currentTime = picked.place.at; audio.play(); });

// ---- playing

function open(i, at) {
  chapter = i;
  audio.src = `${api}/books/${id}/${String(i).padStart(4, "0")}.mp3`;
  audio.addEventListener("loadedmetadata", () => {
    audio.currentTime = at;
    audio.playbackRate = Number($("speed").value);
  }, { once: true });
  $("now").textContent = book.chapters[i].title;
  text(i);
  [...$("chapters").children].forEach((row, k) => row.firstChild.setAttribute("aria-current", k === i));
  if ("mediaSession" in navigator) navigator.mediaSession.metadata = new MediaMetadata({ title: book.chapters[i].title, album: book.title });
}

function next() {
  if (book && chapter + 1 < book.chapters.length) {
    open(chapter + 1, 0);
    audio.play();
  }
}

audio.addEventListener("ended", next);
audio.addEventListener("timeupdate", () => { if (id && chapter >= 0 && audio.currentTime > 0) memory.set("place-" + id, { chapter, at: Math.floor(audio.currentTime) }); });
audio.addEventListener("timeupdate", follow);
$("speed").addEventListener("change", () => { audio.playbackRate = Number($("speed").value); });

$("back").addEventListener("click", () => { location.hash = ""; });
$("delete").addEventListener("click", async () => {
  if (!confirm("کتاب و صدایش برای همیشه پاک شود؟")) return;
  try {
    await ask("/books/" + id, { method: "DELETE" });
  } catch (e) {
    if (e.message !== "gone") { $("state").textContent = PROBLEMS.off; return; }
  }
  forget(id);
  location.hash = "";
});

function list() {
  const books = memory.get("books", []).filter((b) => b.id !== id);
  $("mine").hidden = !books.length;
  $("books").replaceChildren(...books.map((b) => {
    const row = document.createElement("li");
    const button = document.createElement("button");
    button.type = "button";
    button.textContent = b.title;
    button.addEventListener("click", () => { location.hash = b.id; scrollTo(0, 0); });
    row.append(button);
    return row;
  }));
}

addEventListener("hashchange", show);
$("code").value = memory.get("code", "");
show();
ask("/health").then((h) => {
  limit = h.maxMb;
  site = h.google || "";
  door();
  for (const e of document.querySelectorAll(".keep")) e.textContent = fa(h.keepDays);
}).catch(() => { $("off").hidden = false; });
