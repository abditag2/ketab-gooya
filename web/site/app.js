"use strict";  // loaded as a module: our names must not take the place of the window's, such as open, which Google's button needs
// The pages of Ketab Gooya: the shelf, sending a book, waiting for it, listening to it. Keeps the reader's list of books,
// the place in each and the key in this browser only. The covers are drawn by window.js.

const $ = (id) => document.getElementById(id);
const api = window.SERVER + "/api";
const fa = (n) => Number(n).toLocaleString("fa-IR", { maximumFractionDigits: 0, useGrouping: false });
const audio = $("audio");
const WIDE = matchMedia("(min-width: 60rem)");  // the text stands beside the player

const memory = {
  get: (key, other) => { try { return JSON.parse(localStorage.getItem(key)) ?? other; } catch { return other; } },
  set: (key, value) => { try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* a private window: nothing is kept */ } },
};

const PROBLEMS = {
  code: "رمز درست نیست. یه بار دیگه امتحان کنید.",
  signin: "نشد وارد بشید. یه بار دیگه با گوگل امتحان کنید.",
  google: "الان به گوگل وصل نمی‌شیم. یه کم دیگه دوباره امتحان کنید.",
  size: "این کتاب خیلی بزرگه.",
  full: "الان جا نداریم. یکی دو ساعت دیگه بفرستید.",
  password: "این PDF رمز داره. نسخه‌ی بدون رمزش رو بفرستید.",
  broken: "این فایل باز نشد. شاید کامل دانلود نشده.",
  empty: "توی این کتاب نوشته‌ای پیدا نکردیم.",
  failed: "نتونستیم این کتاب رو بسازیم. تقصیر شما نیست.",
  off: "به دستمون نرسید. کتاب هنوز این‌جاست، دوباره بفرستید.",
};
const ORDER = ["اول", "دوم", "سوم", "چهارم", "پنجم", "ششم", "هفتم", "هشتم", "نهم", "دهم"];

let limit = 60;  // megabytes
let id = "";  // the open book
let book = null;  // what the server says about it
let timer = 0;

function span(seconds) {
  const m = Math.round(seconds / 60);
  if (m < 1) return "کمتر از یک دقیقه";
  if (m < 60) return `${fa(m)} دقیقه`;
  return `${fa(Math.floor(m / 60))} ساعت` + (m % 60 ? ` و ${fa(m % 60)} دقیقه` : "");
}

function clock(seconds) {
  const s = Math.max(0, Math.floor(seconds || 0));
  const two = (n) => fa(n).padStart(2, "۰");
  return (s >= 3600 ? `${fa(Math.floor(s / 3600))}:${two(Math.floor(s / 60) % 60)}` : fa(Math.floor(s / 60))) + ":" + two(s % 60);
}

/** When something that needs so many seconds is ready, as people say it. */
function hour(left) {
  if (left < 3600) return `حدود ${fa(Math.max(1, Math.round(left / 600)) * 10)} دقیقه‌ی دیگه`;
  const d = new Date(Date.now() + left * 1000 + 1.8e6);  // the nearest hour
  const h = d.getHours();
  const part = h < 1 ? "شب" : h < 5 ? "بامداد" : h < 12 ? "صبح" : h < 13 ? "ظهر" : h < 17 ? "بعدازظهر" : h < 20 ? "عصر" : "شب";
  const nights = Math.round((new Date(d).setHours(0, 0, 0, 0) - new Date().setHours(0, 0, 0, 0)) / 864e5);
  return `${h < 5 || !nights ? "" : nights === 1 ? "فردا " : `${fa(nights)} روز دیگه، `}حدود ساعت ${fa(h % 12 || 12)} ${part}`;
}

const daysLeft = (b) => (b.until && b.until * 1000 - Date.now() < 2 * 864e5 ? Math.max(1, Math.ceil((b.until * 1000 - Date.now()) / 864e5)) : 0);
const total = (chapters) => chapters.reduce((a, c) => a + c.seconds, 0);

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

function off(is) {
  for (const e of document.querySelectorAll(".off")) e.hidden = !is;
}

let toasting = 0;
function toast(words) {
  $("toast").textContent = words;
  clearTimeout(toasting);
  toasting = setTimeout(() => { $("toast").textContent = ""; }, 4000);
}

// ---- sheets that come up from below

function close(dialog) {
  if (dialog.open) dialog.close();
}
for (const dialog of document.querySelectorAll("dialog")) {
  dialog.querySelector(".close").addEventListener("click", () => close(dialog));
  dialog.addEventListener("click", (e) => {  // beside it
    const box = dialog.getBoundingClientRect();
    if (e.target === dialog && (e.clientX < box.left || e.clientX > box.right || e.clientY < box.top || e.clientY > box.bottom)) close(dialog);
  });
}

/** A list to choose from. Each choice: name, note, now (it is the present one), bad, main, href or act. */
function choose(title, choices, note = "") {
  $("sheet-title").textContent = title;
  $("sheet-note").textContent = note;
  $("choices").replaceChildren(...choices.map((c) => {
    const e = document.createElement(c.href ? "a" : "button");
    const name = document.createElement("span");
    name.textContent = c.name;
    e.append(name);
    if (c.note) {
      const b = document.createElement("small");
      b.textContent = c.note;
      e.append(b);
    }
    if (c.href) e.href = c.href; else e.type = "button";
    if (c.now) e.setAttribute("aria-current", "true");
    e.className = c.bad ? "danger" : c.main ? "main" : "";
    e.addEventListener("click", () => { close($("sheet")); c.act?.(); });
    return e;
  }));
  if (!$("sheet").open) $("sheet").showModal();
  $("choices").querySelector("[aria-current], .main")?.focus();
}

// ---- which page is open: its name is in the part after #, which browsers do not send

let begun = false;  // the first page was left with its button
let site = null;  // the site's number at Google; empty: the family code is enough; null: the server has not said yet
let what = null;  // the book to send: { file } or { sample }, one of the books in the maintainer's shared folder

const mine = () => memory.get("books", []);
const inside = () => site === "" || !!memory.get("key", "");  // may send

function show() {
  $("gone").textContent = "";
  const asked = /^#[\w-]{22}$/.test(location.hash) ? location.hash.slice(1) : "";
  if (asked !== id || !audio.getAttribute("src")) quiet();  // "go on" on the shelf has begun to play already
  clearTimeout(timer);
  id = asked;
  book = null;
  closeText();
  for (const d of document.querySelectorAll("dialog")) close(d);
  if (location.hash === "#new" && inside() && !what) return location.replace("#");
  const page = id ? "book" : location.hash === "#new" ? (inside() ? "new" : "signin")
    : !begun && !memory.get("key", "") && !memory.get("code", "") && !mine().length ? "landing" : "home";  // who has been here goes straight to the books
  window.landing(page === "landing");
  for (const p of ["home", "signin", "new", "book"]) $(p).hidden = p !== page;
  document.body.className = page;
  document.title = "کتاب گویا";
  if (page === "home") shelf();
  if (page === "signin") google();
  if (page === "new") form();
  if (page === "book") { blank(); look(); }
}

function arrive(page) {  // for those who listen to the page instead of seeing it
  scrollTo(0, 0);
  $(page).querySelector("[tabindex='-1']")?.focus({ preventScroll: true });
}
addEventListener("hashchange", () => { show(); arrive(document.body.className); });

// ---- the shelf

function stateOf(b) {
  const n = daysLeft(b);
  if (n) return `${fa(n)} روز دیگه پاک می‌شه`;
  return {
    waiting: "توی نوبت",
    making: b.ready ? `${fa(b.ready)} فصل آماده، بقیه تو راهه` : "داره ساخته می‌شه",
    done: memory.get("place-" + b.id, {}).done ? "تا آخر گوش کردید" : b.ready ? `آماده، ${span(b.seconds)}` : "فقط متن، فارسی نیست",
    failed: b.ready ? `${fa(b.ready)} فصل، بقیه ساخته نشد` : "ساخته نشد",
  }[b.state] || "";
}

function item(b) {
  const row = document.createElement("li");
  const link = document.createElement("a");
  link.href = "#" + b.id;
  link.innerHTML = `<i>${windowOf(b.title, b.state === "done" || !b.state ? 1 : b.state === "making" || b.ready ? b.progress : 0)}</i><b></b><span></span>`;
  link.querySelector("b").textContent = b.title;
  link.querySelector("span").textContent = stateOf(b);
  row.append(link);
  return row;
}

function shelf() {
  const books = mine();
  const place = (b) => memory.get("place-" + b.id, null);
  const last = books.filter((b) => place(b)?.when && !place(b).done && (b.state !== "failed" || b.ready)).sort((a, b) => place(b).when - place(a).when)[0];
  $("resume").hidden = !last;
  if (last) {
    const p = place(last);
    $("resume").innerHTML = `<i>${windowOf(last.title, last.state === "making" || last.state === "failed" ? last.progress : 1)}</i><span><small>ادامه‌ی کتاب</small><b></b><small></small></span><i class="round"></i>`;
    $("resume").querySelector("b").textContent = last.title;
    $("resume").querySelector("b + small").textContent = [p.name, p.left > 59 && `${span(p.left)} مونده`].filter(Boolean).join("، ");
    $("resume").onclick = () => {  // the sound begins inside this touch: a phone allows it only here
      quiet();
      id = last.id;
      load(p.chapter, again(p));
      play();
      location.hash = id;
    };
  }
  const fresh = document.createElement("li");
  fresh.innerHTML = books.length
    ? `<button type="button"><i>${EMPTY}</i><b>کتاب تازه</b><span>PDF، EPUB یا متن</span></button>`
    : `<button type="button" class="lone"><i>${EMPTY}</i><b>کتابتون رو این‌جا بذارید</b><span>PDF، EPUB یا متن. اسکن هم می‌شه.</span><em class="button">انتخاب کتاب</em></button>`;
  fresh.firstChild.addEventListener("click", () => $("file").click());
  $("shelf").className = books.length ? "" : "empty";
  $("shelf").replaceChildren(fresh, ...books.filter((b) => b !== last).map(item));
  $("here").hidden = !books.length;
  $("account").hidden = !site || !memory.get("key", "");
  ask_all();
}

function lost(gone) {
  const b = mine().find((x) => x.id === gone);
  forget(gone);
  if (b) $("gone").textContent = `مهلت «${b.title}» تموم شد و پاک شد.`;
}

function forget(gone) {
  memory.set("books", mine().filter((b) => b.id !== gone));
  for (const kind of ["place-", "marks-"]) localStorage.removeItem(kind + gone);
}

/** Keeps what the server said about a book, so that the shelf stands at once next time, even when the server is off. */
function note(which, s) {
  const books = mine();
  let b = books.find((x) => x.id === which);
  if (!b) books.unshift(b = { id: which });  // it came as a link
  Object.assign(b, { title: s.title, state: s.state, progress: s.progress, ready: s.chapters.length, seconds: total(s.chapters), until: s.until });
  memory.set("books", books);
}

async function ask_all() {  // one after another; only those that can still change
  clearTimeout(timer);
  let changed = false;
  for (const b of mine()) {
    if ((b.state === "done" || b.state === "failed") && !(b.until * 1000 < Date.now())) continue;
    try {
      const s = await ask("/books/" + b.id);
      changed ||= s.state !== b.state || s.progress !== b.progress || s.chapters.length !== b.ready;
      note(b.id, s);
      off(false);
    } catch (e) {
      if (e.message === "gone") { lost(b.id); changed = true; } else { off(true); break; }
    }
  }
  if (document.body.className !== "home") return;
  if (changed) return shelf();
  if (mine().some((b) => b.state === "waiting" || b.state === "making" || !b.state)) timer = setTimeout(() => (document.hidden ? 0 : ask_all()), 20000);
}

$("account").addEventListener("click", () => choose("حساب من", [{ name: "خروج از حساب", act: () => {
  ask("/signin", { method: "DELETE", headers: { "X-Key": memory.get("key", "") } }).catch(() => {});
  leave();
  begun = true;
  show();
} }], memory.get("email", "")));

// ---- signing in with Google, when the server asks for it

let token = "";  // what Google gave, while the family code is asked
let loaded = false;

function google() {
  if (loaded || !site) return;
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
    show();  // the book that was chosen before is still here
  } catch (e) {
    const known = e.message === "new" || e.message === "code";
    $("first").hidden = !known;
    $("button").hidden = known;
    if (e.message !== "new") $("refused").textContent = e.message === "off" ? "الان نشد. یه کم دیگه دوباره امتحان کنید." : PROBLEMS[e.message] || PROBLEMS.signin;
  }
}

function leave() {
  localStorage.removeItem("key");
  localStorage.removeItem("email");
}

$("first").addEventListener("submit", (event) => {
  event.preventDefault();
  enter($("firstcode").value.trim());
});

// ---- sending

$("begin").addEventListener("click", () => {
  begun = true;
  if (site && !inside()) location.hash = "new"; else show();
  scrollTo(0, 0);
});

$("other").addEventListener("click", () => $("file").click());
$("file").addEventListener("change", () => {
  const file = $("file").files[0];
  $("file").value = "";  // the same file may be chosen again
  if (file) take(file);
});
addEventListener("dragover", (e) => e.preventDefault());
addEventListener("drop", (e) => {
  e.preventDefault();
  if (e.dataTransfer.files[0] && ["home", "new"].includes(document.body.className)) take(e.dataTransfer.files[0]);
});

let instead = "";  // a book that could not be made, and goes when another is sent
function take(file) {
  if (request) return toast("کتاب قبلی هنوز داره فرستاده می‌شه.");
  const kind = file.name.split(".").pop().toLowerCase();
  const no = /^docx?$/.test(kind) ? "این فایل Word هست. اول PDFش کنید، بعد بفرستید."
    : !["pdf", "epub", "txt"].includes(kind) ? "این نوع فایل رو نمی‌تونیم بخونیم. PDF، EPUB یا متن بفرستید."
    : file.size > limit << 20 ? `این کتاب از ${fa(limit)} مگابایت بزرگ‌تره.`
    : !file.size ? PROBLEMS.broken : "";
  if (no) return choose("این فایل نمی‌شه", [{ name: "یه فایل دیگه", main: true, act: () => $("file").click() }], no);
  what = { file };
  $("name").value = file.name.replace(/\.[^.]+$/, "").replace(/_/g, " ").trim();
  $("problem").textContent = "";
  if (location.hash === "#new") form(); else location.hash = "new";
}

$("samples").addEventListener("click", async () => {
  if (request) return toast("کتاب قبلی هنوز داره فرستاده می‌شه.");
  try {
    const { books, page } = await ask("/samples");
    choose("کتاب‌های نمونه", [
      ...books.map((b) => ({ name: b.title, act: () => { what = { sample: b.id }; $("name").value = b.title; $("problem").textContent = ""; location.hash = "new"; } })),
      { name: "دیدن پوشه توی گوگل درایو", href: page },
    ], "یکی رو انتخاب کنید تا براتون بخونیمش.");
  } catch (e) {
    toast(e.message === "google" ? "الان به کتاب‌های نمونه نمی‌رسیم. یه کم دیگه امتحان کنید." : "نشد. یه کم دیگه دوباره امتحان کنید.");
  }
});

function form() {
  $("codebox").hidden = site !== "";
  const mb = what.file?.size / 1048576;
  $("size").textContent = what.sample ? "از کتاب‌های نمونه" : `${what.file.name.split(".").pop().toUpperCase().replace("TXT", "متن")}، ${mb < 1 ? "کمتر از یک" : fa(mb)} مگابایت`;
  $("cover").innerHTML = windowOf($("name").value, 0);
}
$("name").addEventListener("change", form);

let request = null;  // while a book is sent; "asked" until it really goes
function upload(body, headers) {  // fetch cannot say how much has gone
  return new Promise((done, fail) => {
    const r = request = new XMLHttpRequest();
    r.open("POST", api + "/books");
    for (const [k, v] of Object.entries(headers)) r.setRequestHeader(k, v);
    r.upload.onprogress = (e) => {
      if (!e.lengthComputable) return;
      $("sent").value = e.loaded / e.total;
      $("howmuch").textContent = `${fa(e.loaded / e.total * 100)}٪ فرستاده شد. این صفحه رو باز نگه دارید.`;
    };
    r.onload = () => {
      let facts = {};
      try { facts = JSON.parse(r.responseText); } catch { /* not from our server */ }
      if (r.status === 201 || r.status === 200) done(facts); else fail(new Error(facts.error || "off"));
    };
    r.onerror = () => fail(new Error("off"));
    r.onabort = () => fail(new Error("stopped"));
    r.send(body);
  });
}
$("stop").addEventListener("click", () => { if (request === "asked") request = "stopped"; else request?.abort(); });
addEventListener("beforeunload", (e) => { if (request) e.preventDefault(); });

$("send").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (site === null) { $("problem").textContent = PROBLEMS.off; hello(); return; }
  const body = what.file;
  if (body?.size > limit << 20) { $("problem").textContent = PROBLEMS.size; return; }
  const title = $("name").value.trim() || what.file?.name.replace(/\.[^.]+$/, "") || "کتاب";
  const code = $("code").value.trim().toLowerCase();
  const who = site ? { "X-Key": memory.get("key", "") } : { "X-Code": encodeURIComponent(code) };
  $("problem").textContent = $("howmuch").textContent = "";
  $("sent").value = 0;
  $("go").hidden = true;
  $("going").hidden = false;
  let awake = null;
  const sent = what;
  request = "asked";
  try {
    awake = await navigator.wakeLock?.request("screen").catch(() => null);
    await ask("/may", { headers: who });
    if (request === "stopped") throw new Error("stopped");
    if (what.sample) $("howmuch").textContent = "داریم کتاب رو از گوگل درایو میاریم…";
    const about = { ...who, "X-Title": encodeURIComponent(title), "Content-Type": "application/octet-stream" };
    const { id: made } = what.sample ? await ask("/samples/" + what.sample, { method: "POST", headers: about }) : await upload(body, about);
    if (!site) memory.set("code", code);
    memory.set("books", [{ id: made, title, state: "waiting", progress: 0, ready: 0, seconds: 0 }, ...mine()]);
    if (instead) forget(instead);
    instead = "";
    if (what === sent) what = null;
    request = null;
    if (location.hash !== "#new") { toast("کتاب رسید."); if (document.body.className === "home") shelf(); }
    else location.replace("#" + made);  // Back goes to the shelf, not to this form
  } catch (e) {
    if (e.message === "signin") { leave(); show(); }
    else if (e.message !== "stopped") $("problem").textContent = PROBLEMS[e.message] || PROBLEMS.off;
  } finally {
    request = null;
    awake?.release();
    $("go").hidden = false;
    $("going").hidden = true;
  }
});

// ---- one book, while it is made

function blank() {
  $("making").hidden = $("player").hidden = true;
  $("more").hidden = true;
  $("window").replaceChildren();
}

async function look() {
  clearTimeout(timer);
  const asked = id;
  try {
    const facts = await ask("/books/" + asked);
    if (asked !== id) return;
    book = facts;
    note(asked, facts);
    off(false);
  } catch (e) {
    if (asked !== id) return;
    if (e.message === "gone") {
      quiet();
      forget(asked);
      book = null;
      waiting("این کتاب دیگه این‌جا نیست", 0, "یا مهلتش تموم شده یا پاکش کردن.");
      return;
    }
    off(true);
    timer = setTimeout(look, 15000);
    return;
  }
  draw();
  if (book.state !== "waiting" && book.state !== "making") return;
  if (document.hidden && audio.paused && !(caught && Date.now() - caught < 300000)) return;  // nobody looks or listens; it asks again on return
  timer = setTimeout(look, !book.chapters.length ? 4000 : caught ? 10000 : 30000);
}
document.addEventListener("visibilitychange", () => {
  if (document.hidden) return;
  hello();
  if (id && (!book || book.state === "waiting" || book.state === "making")) look();
  if (document.body.className === "home") ask_all();
});

/** The page of a book that cannot be heard yet: its window, and what is going on. */
function waiting(title, light, state, when = "", rest = "", button = null) {
  $("player").hidden = true;
  $("making").hidden = false;
  const drawn = $("window").querySelector(".light");
  if (drawn && $("window").title === title) drawn.style.transform = `translateY(${448 * (1 - light)}px)`;
  else { $("window").innerHTML = windowOf(title, light); $("window").title = title; }
  $("making-title").textContent = title;
  if ($("state").textContent !== state) $("state").textContent = state;
  $("when").textContent = when;
  $("leave").textContent = rest;
  $("again").hidden = !button;
  $("epub").hidden = true;
  $("keep").hidden = $("secret").hidden = !rest;
  $("more").hidden = !book;
  if (button) { $("again").textContent = button[0]; $("again").onclick = button[1]; }
}

function draw() {
  const s = book;
  const n = s.chapters.length;
  document.title = (n && s.state === "making" ? `${fa(n)} فصل آماده · ` : "") + s.title;
  if (s.state === "failed" && !n) {
    waiting(s.title, 0, PROBLEMS[s.error] || PROBLEMS.failed, "", "", [s.error && s.error !== "failed" ? "یه فایل دیگه" : "دوباره می‌فرستم", () => { instead = id; $("file").click(); }]);
    return;
  }
  $("epub").href = `${api}/books/${id}/book.epub`;
  if (!n && s.state === "done") {
    waiting(s.title, 1, "این کتاب فارسی نیست.", "فعلاً فقط کتاب‌های فارسی رو می‌خونیم. ولی متنش آماده‌ست و می‌تونید بگیریدش.", "");
    $("epub").hidden = false;
    return;
  }
  if (!n) {
    const at = s.state === "making" ? s.progress : 0;
    waiting(s.title, at, s.state === "waiting" ? (s.ahead ? `توی نوبته. ${fa(s.ahead)} کتاب جلوتره.` : "الان شروع می‌شه.")
      : s.pages && s.page < s.pages ? `صفحه‌ی ${fa(s.page)} از ${fa(s.pages)} رو خوندیم.` : "فصل اول داره ساخته می‌شه.",
      s.left ? `کل کتاب ${hour(s.left)} آماده می‌شه.` : "یه کتاب بلند حدود سه ساعت کار داره. فصل اول زودتر می‌رسه.",
      "می‌تونید صفحه رو ببندید و به کارتون برسید. ما ادامه می‌دیم.");
    return;
  }
  const first = $("player").hidden;
  $("making").hidden = true;
  $("player").hidden = $("more").hidden = false;
  $("title").textContent = s.title;
  if ($("glass").title !== s.title) { $("glass").innerHTML = windowOf(s.title, 1, true); $("glass").title = s.title; }
  $("get").hidden = s.state !== "done";
  const soon = s.state === "done" && daysLeft(s);
  $("soon").hidden = !soon;
  if (soon) $("soon").firstElementChild.textContent = `این کتاب ${fa(soon)} روز دیگه پاک می‌شه.`;
  $("soon").querySelector("a").href = `${api}/books/${id}/book.zip`;

  $("rest").textContent = s.state === "done" ? (s.foreign ? "بخش‌های غیرفارسی رو نخوندیم. توی EPUB هستن." : "") : s.state === "failed" ? `نتونستیم بقیه‌ی کتاب رو بسازیم. ${n > 1 ? `همین ${fa(n)} فصل` : "همین یه فصل"} رو داریم.` : `${fa(n)} فصل آماده‌ست. ${s.left ? `بقیه ${hour(s.left)} می‌رسه.` : "بقیه تو راهه."}`;
  if (chapter < 0) {
    const p = memory.get("place-" + id, { chapter: 0, at: 0 });
    load(Math.min(p.chapter, n - 1), p.chapter < n && !p.done ? again(p) : 0);
  }
  named();
  if (first) {
    if (!lines.length) text();
    if (WIDE.matches) $("reading").inert = false;
    if (document.activeElement === document.body) $("title").focus({ preventScroll: true });
  }
  if (caught && chapter + 1 < n) {  // it had to wait for this chapter
    const late = Date.now() - caught > 300000;  // hours later nobody wants a voice in the room
    next(!late);
    if (late) say("ادامه‌ش آماده‌ست.");
  } else if (caught && s.state !== "waiting" && s.state !== "making") {
    finished();
  }
}

$("keep").addEventListener("click", keep);
async function keep() {
  const url = location.origin + location.pathname + "#" + id;
  try {
    if (navigator.share) await navigator.share({ title: mine().find((b) => b.id === id)?.title, url });
    else { await navigator.clipboard.writeText(url); toast("لینک کپی شد."); }
  } catch (e) {
    if (e.name !== "AbortError") toast("نشد. لینک رو از بالای مرورگر بردارید.");
  }
}

$("get").addEventListener("click", () => $("more").click());
$("more").addEventListener("click", () => choose(book.title, [
  ...(book.state === "done" && book.chapters.length ? [
    { name: "دانلود همه‌چیز با هم (ZIP)", note: book.text ? "هر فصل یه MP3، به‌اضافه‌ی متن کتاب (EPUB)" : "هر فصل یه MP3", href: `${api}/books/${id}/book.zip` },
    { name: "فقط صدا، توی یه فایل (MP3)", note: `حدود ${fa(Math.max(1, total(book.chapters) * 6000 / 1048576))} مگابایت`, href: `${api}/books/${id}/book.mp3?save` },
  ] : []),
  ...(book.text ? [{ name: "فقط متن (EPUB)", note: "برای برنامه‌های کتاب‌خوان", href: `${api}/books/${id}/book.epub` }] : []),
  { name: "لینک کتاب رو نگه می‌دارم", note: "هر کی لینک رو داشته باشه می‌تونه کتاب رو گوش کنه یا پاک کنه.", act: keep },
  { name: "پاک کردن کتاب", bad: true, act: () => choose(`«${book.title}» پاک بشه؟`, [
    { name: "نه، بمونه", main: true },
    { name: "آره، پاک کن", bad: true, act: remove },
  ], "صدا و متنش همین الان پاک می‌شه و دیگه برنمی‌گرده." + (book.state === "done" ? "" : " ساختنش هم نصفه می‌مونه.")) },
], book.until && book.state === "done" ? `تا ${new Date(book.until * 1000).toLocaleDateString("fa-IR", { day: "numeric", month: "long" })} این‌جا می‌مونه.` : ""));

async function remove() {
  const gone = id;
  try {
    await ask("/books/" + gone, { method: "DELETE" });
  } catch (e) {
    if (e.message !== "gone") return toast("نشد. یه کم دیگه دوباره امتحان کنید.");
  }
  if (id === gone) { quiet(); location.hash = ""; }
  forget(gone);
  if (document.body.className === "home") shelf();
}

// ---- playing

let chapter = -1;
let lines = [];  // of this chapter: when it begins, its words, its element
let line = -1;
let caught = 0;  // since when it waits for the next chapter
let stopAt = 0;  // one sentence is heard again, for the sheet of wrong words
let words = "";  // in the window instead of the sentence
let startAt = 0;
let sleep = null;  // { left: seconds } or { chapter: true }
let tick = 0;

function quiet() {
  if (!audio.paused) place();
  was = false;
  audio.pause();
  audio.removeAttribute("src");
  audio.load();  // lets go of the sound, or a headset's button could start it again
  chapter = line = -1;
  lines = [];
  caught = stopAt = 0;
  sleep = null;
  words = "";
  $("open").classList.remove("open");
}

const again = (p) => Math.max(0, p.at - (Date.now() - (p.when || 0) > 3600000 ? 20 : 3));  // after a while one has lost the thread

function load(i, at) {
  chapter = i;
  line = -1;
  lines = [];
  stopAt = 0;
  audio.src = `${api}/books/${id}/${String(i).padStart(4, "0")}.mp3`;
  audio.defaultPlaybackRate = audio.playbackRate = memory.get("speed", 1);
  startAt = at;
  caught = 0;
  $("end").hidden = true;
  $("words").replaceChildren();
  $("read").hidden = $("wrong").hidden = true;  // until the text is here
  if (book) { named(); text(); }
}

function named() {
  const c = book.chapters[chapter];
  if (!c) return;
  $("chapter").textContent = c.title;
  $("parts").querySelector("b").textContent = `${fa(chapter + 1)} از ${fa(book.chapters.length)}${book.state === "done" ? "" : "…"}`;
  $("speed").querySelector("b").textContent = SPEEDS.find(([v]) => v === memory.get("speed", 1))?.[1] || "";
  $("sleep").querySelector("b").textContent = sleep ? (sleep.chapter ? "آخر فصل" : `${fa(Math.ceil(sleep.left / 60))} دقیقه`) : "خاموش";
  if ("mediaSession" in navigator) navigator.mediaSession.metadata = new MediaMetadata({ title: c.title, album: book.title });
  times();
}

function times() {
  const long = Number.isFinite(audio.duration) ? audio.duration : book?.chapters[chapter]?.seconds || 0;
  $("seek").max = Math.floor(long);
  if (!dragging) $("seek").value = audio.currentTime;
  const at = Number($("seek").value);
  $("seek").style.setProperty("--at", long ? at / long : 0);
  $("seek").setAttribute("aria-valuetext", `${span(at)} از ${span(long)}`);
  $("at").textContent = clock(at);
  $("long").textContent = clock(long);
}

const play = () => audio.play().catch((e) => { if (e.name === "NotAllowedError") say("برای گوش کردن، دکمه‌ی پخش رو بزنید."); });

function toggle() {
  if (audio.error) {
    const p = memory.get("place-" + id, null);
    load(chapter, p?.chapter === chapter ? p.at : 0);
  } else if (!audio.paused) return audio.pause();
  else if (audio.ended && !next()) load(chapter, 0);
  play();
}

function back() {
  const want = audio.currentTime - 10;
  if (want < 0 && chapter > 0 && audio.currentTime < 2) {
    const running = !audio.paused;
    const before = chapter - 1;
    load(before, Math.max(0, book.chapters[before].seconds - 10));
    if (running) play();
    return;
  }
  const start = lines.findLast((l) => l.at <= want)?.at ?? 0;  // of a sentence, not the middle of a word
  audio.currentTime = Math.max(0, want - start > 10 ? want : start);
}
const forward = () => { if (!(audio.duration > 0)) return; if (audio.currentTime + 30 < audio.duration) audio.currentTime += 30; else if (!next(!audio.paused)) audio.currentTime = audio.duration; };

function next(go = true) {
  if (!book || chapter + 1 >= book.chapters.length) return false;
  load(chapter + 1, 0);
  if (go) play();
  return true;
}

function place(done = false) {
  if (!id || chapter < 0 || audio.seeking || audio.readyState < 1) return;
  memory.set("place-" + id, { chapter, at: Math.floor(audio.currentTime), when: Date.now(), name: $("chapter").textContent, left: Math.round(audio.duration - audio.currentTime) || 0, done });
}

/** Words in the window; empty: the sentence that is read. */
function say(some) {
  words = some;
  $("line").textContent = some || lines[Math.max(0, line)]?.text || "";
  const n = $("line").textContent.length;
  $("line").className = n > 190 ? "tiny" : n > 95 ? "less" : "";
  $("aloud").textContent = some;
  if (some) $("open").classList.add("open");
}

function follow() {
  const now = lines.findLastIndex((l) => l.at <= audio.currentTime + 0.05);
  if (now === line) return;
  lines[line]?.element.classList.remove("now");
  line = now;
  lines[now]?.element.classList.add("now");
  if (!words) say("");
  if (following && !$("reading").inert) center(true);
}

audio.addEventListener("play", () => {
  tick = Date.now();
  caught = 0;
  $("open").classList.add("open");
  if (!stopAt) say("");
  $("seek").classList.add("tremble");
});
audio.addEventListener("playing", () => { if (words) say(""); });
$("seek").addEventListener("animationend", () => $("seek").classList.remove("tremble"));
for (const kind of ["play", "pause", "ended", "emptied"]) audio.addEventListener(kind, () => {
  for (const b of [$("play"), $("play2")]) {
    b.classList.toggle("on", !audio.paused);
    b.setAttribute("aria-label", audio.paused ? "پخش" : "مکث");
  }
});
audio.addEventListener("pause", () => { if (!$("mark").open) place(); });
audio.addEventListener("loadedmetadata", () => {
  if (startAt) audio.currentTime = startAt;
  startAt = 0;
  times();
});
audio.addEventListener("seeked", () => { follow(); times(); });
audio.addEventListener("timeupdate", () => {
  if (!audio.getAttribute("src")) return;
  follow();
  times();
  if (stopAt && audio.currentTime >= stopAt) { audio.pause(); stopAt = 0; }
  if (audio.paused) return;
  const passed = Math.min(5, (Date.now() - tick) / 1000);
  tick = Date.now();
  if (Math.floor(tick / 5000) !== Math.floor((tick - passed * 1000) / 5000) && !$("mark").open) place();
  if (sleep && !sleep.chapter && (sleep.left -= passed) <= 0) {
    sleep = null;
    audio.pause();
    say("تایمر پخش رو نگه داشت.");
  }
  if (sleep) $("sleep").querySelector("b").textContent = sleep.chapter ? "آخر فصل" : `${fa(Math.ceil(sleep.left / 60))} دقیقه`;
});
audio.addEventListener("error", () => { if (audio.getAttribute("src")) { audio.pause(); say("صدا قطع شد. جاتون رو نگه داشتیم."); } });
audio.addEventListener("ended", () => {
  if ($("mark").open) { stopAt = 0; return; }  // only its last sentence was heard again
  if (sleep?.chapter) {
    sleep = null;
    if (next(false)) { say("این فصل تموم شد. تایمر پخش رو نگه داشت."); return; }
  }
  if (next()) return;
  if (!book || book.state === "waiting" || book.state === "making") {
    caught = Date.now();
    say("تا این‌جا آماده بود. ادامه‌ش تو راهه.");
    look();
    return;
  }
  finished();
});
function finished() {
  caught = 0;
  place(true);
  say(book.state === "done" ? "کتاب تموم شد. کلمه‌ای غلط بود؟ توی متن روش بزنید." : "تا همین‌جا رو ساخته بودیم.");
  $("end").hidden = book.state !== "done";
}
addEventListener("pagehide", () => { if (!audio.paused) place(); });

for (const b of [$("play"), $("play2")]) b.addEventListener("click", toggle);
for (const b of [$("back"), $("back2")]) b.addEventListener("click", back);
for (const b of [$("forward"), $("forward2")]) b.addEventListener("click", forward);
$("over").addEventListener("click", () => { load(0, 0); play(); });
if ("mediaSession" in navigator) for (const [name, act] of [["play", toggle], ["pause", () => audio.pause()], ["seekbackward", back], ["seekforward", forward], ["seekto", (d) => { audio.currentTime = d.seekTime; }]]) {
  try { navigator.mediaSession.setActionHandler(name, act); } catch { /* not known here */ }
}

let dragging = false;
$("seek").addEventListener("input", () => {
  dragging = true;
  times();
  const l = lines.findLast((x) => x.at <= Number($("seek").value));
  if (l) $("line").textContent = l.text;
});
$("seek").addEventListener("change", () => {
  dragging = false;
  audio.currentTime = Number($("seek").value);
  lines[line]?.element.classList.remove("now");
  line = -1;
});

addEventListener("keydown", (e) => {
  if (!book || $("player").hidden || e.ctrlKey || e.altKey || e.metaKey || document.querySelector("dialog[open]") || e.target.closest("a, button, input, textarea")) return;
  const act = { " ": toggle, ArrowLeft: back, ArrowRight: forward }[e.key];
  if (act) { e.preventDefault(); act(); }
});

const SPEEDS = [[0.8, "آرام"], [1, "معمولی"], [1.2, "یه کم تند"], [1.5, "تند"], [2, "خیلی تند"]];
$("speed").addEventListener("click", () => choose("سرعت", SPEEDS.map(([v, name]) => ({ name, now: v === memory.get("speed", 1), act: () => {
  memory.set("speed", v);
  audio.defaultPlaybackRate = audio.playbackRate = v;
  named();
} }))));
$("sleep").addEventListener("click", () => choose("تایمر خواب", [
  { name: "خاموش", now: !sleep, act: () => { sleep = null; named(); } },
  ...[15, 30, 60].map((m) => ({ name: `${fa(m)} دقیقه`, act: () => { sleep = { left: m * 60 }; named(); } })),
  { name: "آخر این فصل", now: !!sleep?.chapter, act: () => { sleep = { chapter: true }; named(); } },
], "پخش سر وقت خودش می‌ایسته و جاتون می‌مونه."));
$("parts").addEventListener("click", () => choose("فصل‌ها", book.chapters.map((c, i) => ({ name: c.title, note: span(c.seconds), now: i === chapter, act: () => { load(i, 0); play(); } })),
  book.state === "done" ? "" : "فصل‌های بعدی کم‌کم اضافه می‌شن."));

// ---- the text, and words that were read wrongly

async function text() {
  const [asked, i] = [id, chapter];
  let sentences;
  try { sentences = await ask(`/books/${id}/${String(i).padStart(4, "0")}.json`); } catch { sentences = []; }  // a book from before there was a text
  if (asked !== id || i !== chapter || lines.length) return;
  const sent = new Set(memory.get("marks-" + id, []));
  $("words").replaceChildren();
  let paragraph = null;
  let last = -1;
  sentences.forEach((s, k) => {
    if (s.paragraph !== last) {
      paragraph = document.createElement("p");
      $("words").append(paragraph);
      last = s.paragraph;
    }
    const element = document.createElement("span");
    element.textContent = s.text;
    element.dataset.line = k;
    if (sent.has(`${i}-${k}`)) element.classList.add("sent");
    paragraph.append(element, " ");
    lines.push({ at: s.at, text: s.text, element });
  });
  $("read").hidden = $("wrong").hidden = !sentences.length;
  line = -1;
  if (!sentences.length) say(words); else follow();
  if (line < 0) say(words);
}

let following = true;
let moved = 0;  // when we scrolled ourselves
function center(gently) {
  const e = lines[line]?.element;
  if (!e) return;
  const r = e.getBoundingClientRect();
  if (gently && r.top > innerHeight * .12 && r.bottom < innerHeight * .65) return;
  const box = $("reading");
  moved = Date.now();
  box.scrollTo({ top: box.scrollTop + r.top - innerHeight * .3, behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" });
}
for (const kind of ["wheel", "touchmove"]) $("reading").addEventListener(kind, () => { if (!audio.paused) { following = false; $("follow").hidden = false; } }, { passive: true });
$("follow").addEventListener("click", () => { following = true; $("follow").hidden = true; center(false); });

function openText() {
  document.body.classList.add("reading");
  $("reading").inert = false;
  $("stage").inert = true;
  following = true;
  $("follow").hidden = true;
  history.pushState({ text: true }, "");  // Back closes it
  center(false);
  $("shut").focus();
}
function closeText() {
  $("stage").inert = false;
  if (document.body.classList.contains("reading")) { document.body.classList.remove("reading"); $("read").focus(); }
  $("reading").inert = !WIDE.matches;
}
WIDE.addEventListener("change", closeText);
addEventListener("popstate", () => { if (!history.state?.text) closeText(); });
$("read").addEventListener("click", openText);
$("open").addEventListener("click", () => { if (!$("open").classList.contains("open")) toggle(); else if (!WIDE.matches && lines.length) openText(); });
$("shut").addEventListener("click", () => {
  if (!document.body.classList.contains("reading")) return;  // touched twice
  closeText();
  history.back();
});
function sized(step) {
  const size = Math.min(4, Math.max(0, memory.get("size", 1) + step));
  if (step) memory.set("size", size);
  $("words").style.fontSize = [1.1, 1.25, 1.4, 1.6, 1.9][size] + "rem";
}
$("smaller").addEventListener("click", () => sized(-1));
$("larger").addEventListener("click", () => sized(1));

$("words").addEventListener("click", (e) => {
  const element = e.target.closest("[data-line]");
  if (!element || String(getSelection())) return;
  const c = document.caretPositionFromPoint?.(e.clientX, e.clientY);
  const r = c ? null : document.caretRangeFromPoint?.(e.clientX, e.clientY);
  const at = (c?.offsetNode ?? r?.startContainer)?.parentNode === element ? c?.offset ?? r.startOffset : -1;
  const k = Number(element.dataset.line);
  mark([k], k, at < 0 ? -1 : Math.max(0, element.textContent.slice(0, at + 1).trimStart().split(/\s+/).filter(Boolean).length - 1));
});
$("wrong").addEventListener("click", () => mark(line > 0 ? [line - 1, line] : [Math.max(0, line)], -1, -1));

let picked = null;  // { chapter, line, word, name }
let was = false;  // it was playing
let stood = 0;  // at this second

/** The sheet for a wrong word: the sentences to choose it from, and perhaps the word already. */
function mark(which, l, word) {
  if (!lines[which[0]]) return;
  was = !audio.paused;
  stood = audio.currentTime;
  audio.pause();
  picked = null;
  $("mark").querySelector("form").reset();
  $("kinds").disabled = true;
  $("unsent").textContent = "";
  $("which-word").replaceChildren(...which.map((k) => {
    const p = document.createElement("p");
    lines[k].text.split(/\s+/).filter(Boolean).forEach((w, i) => {
      const b = document.createElement("button");
      b.type = "button";
      b.textContent = w;
      b.setAttribute("aria-pressed", "false");
      b.addEventListener("click", () => pick(b, k, i));
      p.append(b, " ");
      if (k === l && i === word) pick(b, k, i);
    });
    return p;
  }));
  $("hear").onclick = () => {
    const k = picked?.line ?? which[0];
    stopAt = lines[(picked ? k : which.at(-1)) + 1]?.at || Infinity;
    audio.currentTime = lines[k].at;
    play();
  };
  $("from").onclick = () => {
    stood = lines[picked?.line ?? which[0]].at;
    was = true;
    close($("mark"));
  };
  $("mark").showModal();
}

function pick(button, l, word) {
  for (const b of $("which-word").querySelectorAll("button")) b.setAttribute("aria-pressed", b === button);
  const w = button.textContent.replace(/^[«(]+|[.،؛:!؟…»)]+$/g, "");
  picked = { chapter, line: l, word };
  $("kinds").disabled = false;
  const plain = /[^اهوی]$/.test(w);  // after these letters it is not simply written below the word
  $("extra").textContent = plain ? `«${w}\u0650» خوند، باید «${w}» می‌خوند` : "یه «ـِ» اضافه خوند، مثل «کتابِ» به جای «کتاب»";
  $("missing").textContent = plain ? `«${w}» خوند، باید «${w}\u0650» می‌خوند` : "«ـِ» رو نخوند، مثل «کتاب» به جای «کتابِ»";
}

$("mark").addEventListener("close", () => {
  stopAt = 0;
  if (chapter < 0) return;
  if (audio.currentTime !== stood) audio.currentTime = stood;
  if (was) play(); else audio.pause();
});
$("mark").querySelector("form").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!picked) { $("unsent").textContent = "اول روی کلمه‌ی غلط بزنید."; return; }
  const { chapter: c, line: l, word } = picked;
  $("markit").disabled = true;
  $("unsent").textContent = "";
  try {
    await ask(`/books/${id}/marks`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({
      chapter: c, line: l, word, kind: new FormData(event.target).get("kind"), right: $("right").value }) });
    memory.set("marks-" + id, [...memory.get("marks-" + id, []), `${c}-${l}`]);
    if (c === chapter) lines[l]?.element.classList.add("sent");
    close($("mark"));
    toast("ممنون، به دستمون رسید.");
  } catch {
    $("unsent").textContent = "نرسید. یه کم دیگه دوباره بفرستید.";
  } finally {
    $("markit").disabled = false;
  }
});

// ---- the beginning

$("code").value = memory.get("code", "");
sized(0);
show();
async function hello() {
  if (site !== null) return;
  try {
    const h = await ask("/health");
    if (site !== null) return;
    limit = h.maxMb;
    site = h.google || "";
    for (const e of document.querySelectorAll(".keep")) e.textContent = fa(h.keepDays);
    off(false);
    if (!id) show();
  } catch {
    off(true);
    setTimeout(hello, 15000);
  }
}
hello();
