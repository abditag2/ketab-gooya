"use strict";  // loaded as a module: our names must not take the place of the window's, such as open, which Google's button needs
// The pages of Ketab Gooya: the shelf, sending a book, waiting for it, listening to it. Keeps the reader's list of books,
// the place in each and the key in this browser only. The covers are drawn by window.js.

const $ = (id) => document.getElementById(id);
const api = window.SERVER + "/api";
const fa = (n) => Number(n).toLocaleString("fa-IR", { maximumFractionDigits: 0, useGrouping: false });
const audio = $("audio");
const WIDE = matchMedia("(min-width: 60rem)");  // the text stands beside the player

const kept = {};  // what the browser would not keep, as in a private window: it is known until the page is closed
const memory = {
  get: (key, other) => { try { return key in kept ? kept[key] : JSON.parse(localStorage.getItem(key)) ?? other; } catch { return other; } },
  set: (key, value) => { try { localStorage.setItem(key, JSON.stringify(value)); delete kept[key]; return true; } catch { kept[key] = value; return false; } },
  drop: (key) => { delete kept[key]; try { localStorage.removeItem(key); } catch { /* nothing was kept */ } },
};

const PROBLEMS = {
  code: "رمز درست نیست. یه بار دیگه امتحان کنید.",
  signin: "نشد وارد بشید. یه بار دیگه با گوگل امتحان کنید.",
  google: "الان به گوگل وصل نمی‌شیم. یه کم دیگه دوباره امتحان کنید.",
  size: "این کتاب خیلی بزرگه.",
  full: "الان جا نداریم. فردا دوباره بفرستید.",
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
  let facts = {};
  try {
    answer = await fetch(api + path, { cache: "no-store", signal: AbortSignal.timeout?.(path.startsWith("/samples/") ? 600000 : 20000), ...options });
    facts = await answer.json();
  } catch {
    if (!answer || answer.ok) throw new Error("off");
  }
  if (!answer.ok) throw new Error(facts.error || "off");
  return facts;
}

function off(is) {
  for (const e of document.querySelectorAll(".off")) {
    e.hidden = !is;
    e.textContent = navigator.onLine === false ? "اینترنتتون قطعه. وصل که بشید، خودش ادامه می‌ده." : "الان به کامپیوترمون وصل نمی‌شیم. یه کم دیگه خودش دوباره امتحان می‌کنه.";
  }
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

/** A list to choose from. Each choice: name, note, now (it is the present one), bad, sure (the last question before something is gone), main, href or act. */
function choose(title, choices, note = "") {
  const born = performance.now();
  $("sheet-name").hidden = true;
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
    e.className = c.sure ? "danger sure" : c.bad ? "danger" : c.main ? "main" : "";
    e.addEventListener("click", (event) => {
      if (performance.now() - born < 500) { event.preventDefault(); return; }  // the second tap of a finger that meant the button below this sheet
      close($("sheet"));
      c.act?.();
    });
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
const entry = (which) => mine().find((b) => b.id === which);
const change = (which, facts) => memory.set("books", mine().map((b) => (b.id === which ? { ...b, ...facts } : b)));
const own = (b) => !!b.own || b.keyed === false;  // sent from here; or from before books had keys
const key22 = () => btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(16)))).replace(/\+/g, "-").replace(/\//g, "_").slice(0, 22);
let deleted = "";  // a deleted book that Back led to: the shelf asks whether to take it back
const inside = () => site === "" || !!memory.get("key", "");  // may send

function show() {
  if (location.hash.startsWith("#my=")) {
    bring(location.hash.slice(4));
    begun = true;
    history.replaceState(null, "", "#");  // it holds keys: out of the address bar
  }
  const asked = /^#[\w-]{22}$/.test(location.hash) ? location.hash.slice(1) : "";
  const old = entry(asked);
  if (old?.trashed && own(old)) {
    deleted = asked;
    return location.replace("#");
  }
  if (old?.trashed) change(asked, { trashed: undefined });
  $("gone").replaceChildren();
  if (location.hash !== "#new") instead = "";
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
  if (page === "home") {
    everyone = true;
    shelf();
    if (deleted) trashed(entry(deleted));
    deleted = "";
  }
  if (page === "signin") {
    const inside = /; wv\)|Telegram|WhatsApp|Instagram|FBAN|FBAV/.test(navigator.userAgent);  // Google does not sign in inside another program
    $("inapp").hidden = !inside;
    $("inside").hidden = inside;
    google();
  }
  if (page === "new") form();
  if (page === "book") { blank(); look(); known(); }
}

function arrive(page) {  // for those who listen to the page instead of seeing it
  scrollTo(0, 0);
  $(page).querySelector("[tabindex='-1']")?.focus({ preventScroll: true });
}
addEventListener("hashchange", () => { show(); arrive(document.body.className); });

// ---- the shelf

const hoursLeft = (b) => Math.max(1, Math.ceil((b.trashed * 1000 - Date.now()) / 36e5));
const remains = (b) => b.left && b.left - (Date.now() - b.asked) / 1000;  // seconds until it is ready, as far as we know

function stateOf(b) {
  if (b.trashed) return `${own(b) ? "پاک شد." : "برداشته شد."} تا ${fa(hoursLeft(b))} ساعت دیگه می‌شه برش گردوند.`;
  const n = daysLeft(b);
  if (n) return `${fa(n)} روز دیگه پاک می‌شه`;
  const p = memory.get("place-" + b.id, {});
  const more = b.state === "done" && p.heard > 0 ? b.seconds - p.heard : 0;
  const when = remains(b) > 0 ? hour(remains(b)) : "";
  return {
    waiting: b.ahead ? `توی نوبت، ${fa(b.ahead)} کتاب جلوتره` : "توی نوبت",
    making: b.ready ? `${fa(b.ready)} فصل آماده، بقیه ${when || "تو راهه"}` : when ? `${when} آماده می‌شه` : "داره ساخته می‌شه",
    done: p.done ? "تا آخر گوش کردید" : more > 59 ? `${span(more)} مونده` : b.ready ? `آماده، ${span(b.seconds)}` : "فقط متن، فارسی نیست",
    failed: b.ready ? `${fa(b.ready)} فصل، بقیه ساخته نشد` : "ساخته نشد",
  }[b.state] || "";
}

const lightOf = (b) => (b.trashed ? 0 : b.state === "done" || !b.state ? 1 : b.state === "making" || b.ready ? b.progress : 0);

function item(b, words = stateOf(b), light = lightOf(b), href = "#" + b.id) {
  const row = document.createElement("li");
  const link = document.createElement("a");
  link.href = href;
  link.innerHTML = `<i>${windowOf(b.title, light)}</i><b></b><span></span>`;
  link.querySelector("i").style.cssText = `--glass: ${glassOf(b.title)}; --lit: ${b.state === "done" && !b.ready ? 0 : light}`;
  link.querySelector("b").textContent = b.title;
  link.querySelector("span").textContent = words;
  row.className = b.trashed ? "gone" : b.state === "failed" && !b.ready ? "failed" : b.state === "done" && !b.ready ? "textonly" : daysLeft(b) ? "soon" : "";
  if (b.trashed) link.addEventListener("click", (e) => { e.preventDefault(); trashed(b); });
  const dots = document.createElement("button");
  dots.type = "button";
  dots.className = "dots";
  dots.setAttribute("aria-label", `کارهای «${b.title}»`);
  dots.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="5" cy="12" r="2"/><circle cx="12" cy="12" r="2"/><circle cx="19" cy="12" r="2"/></svg>';
  dots.addEventListener("click", () => {
    const e = entry(b.id) || b;  // the server may have said more since this was drawn
    if (e.trashed) trashed(e); else more(e);
  });
  row.append(link, dots);
  return row;
}

let way = null;  // the book that is being sent: { title, share, sample, bad }
const wayWords = () => (way.bad ? "نرسید. بزنید تا دوباره بفرستیم." : way.sample ? "داریم از گوگل درایو میاریمش…" : `داره فرستاده می‌شه، ${fa(way.share * 100)}٪. صفحه رو نبندید.`);

function onItsWay() {
  const row = item({ title: way.title, state: way.bad ? "failed" : "waiting" }, wayWords(), way.share, "#new");
  row.id = "way";
  if (way.bad) row.lastChild.replaceWith(Object.assign(row.lastChild.cloneNode(true), { onclick: () => choose(way.title, [{ name: "برش دار", act: () => { way = what = null; shelf(); } }]) }));
  else row.lastChild.remove();
  return row;
}

function shelf(asking = true) {
  for (const b of mine()) if (b.trashed * 1000 < Date.now()) forget(b.id);
  const books = mine();
  const place = (b) => memory.get("place-" + b.id, null);
  const last = books.filter((b) => !b.trashed && place(b)?.when && !place(b).done && (b.state !== "failed" || b.ready)).sort((a, b) => place(b).when - place(a).when)[0];
  $("resume").hidden = !last;
  if (last) {
    const p = place(last);
    $("resume").innerHTML = `<i>${windowOf(last.title, last.state === "making" || last.state === "failed" ? last.progress : 1)}</i><span><small>ادامه‌ی کتاب</small><b></b><small></small></span><i class="round"></i>`;
    $("resume").querySelector("b").textContent = last.title;
    $("resume").querySelector("b + small").textContent = [p.name, last.state === "done" && last.seconds - p.heard > 59 ? `${span(last.seconds - p.heard)} از کتاب مونده` : p.left > 59 && `${span(p.left)} مونده`].filter(Boolean).join("، ");
    $("resume").onclick = () => {  // the sound begins inside this touch: a phone allows it only here
      quiet();
      id = last.id;
      load(p.chapter, again(p));
      play();
      location.hash = id;
    };
  }
  const fresh = document.createElement("li");
  fresh.innerHTML = books.length || way
    ? `<button type="button"><i>${EMPTY}</i><b>کتاب تازه</b><span>PDF، EPUB یا متن</span></button>`
    : `<button type="button" class="lone"><i>${EMPTY}</i><b>کتابتون رو این‌جا بذارید</b><span>PDF، EPUB یا متن. اسکن هم می‌شه.</span><em class="button">انتخاب کتاب</em></button>`;
  fresh.firstChild.addEventListener("click", () => $("file").click());
  $("shelf").className = books.length || way ? "" : "empty";
  $("shelf").replaceChildren(fresh, ...(way ? [onItsWay()] : []), ...books.filter((b) => b !== last).map((b) => item(b)));
  $("here").hidden = !books.length;
  $("before").hidden = !!books.length || !!way;
  $("account").hidden = !site || !memory.get("key", "");
  if (asking) ask_all();
}

/** My own book is closed, but its day is not over: deleted in another tab, or the answer to the deletion was lost. It stays, to be taken back. */
function held(gone) {
  const b = entry(gone);
  if (b?.own && !b.trashed && !(b.until && b.until * 1000 < Date.now())) change(gone, { trashed: Date.now() / 1000 + 86400 });
  return entry(gone)?.trashed * 1000 > Date.now();
}

function lost(gone) {
  if (held(gone)) return;
  const b = entry(gone);
  forget(gone);
  if (!b) return;
  const p = document.createElement("p");
  p.textContent = b.until && b.until * 1000 < Date.now() ? `مهلت «${b.title}» تموم شد و پاک شد.` : own(b) ? `«${b.title}» پاک شده.` : `«${b.title}» رو کسی که فرستاده بودش پاک کرده.`;
  $("gone").append(p);
}

function forget(gone) {
  memory.set("books", mine().filter((b) => b.id !== gone));
  for (const kind of ["place-", "marks-"]) memory.drop(kind + gone);
}

/** Keeps what the server said about a book, so that the shelf stands at once next time, even when the server is off. */
function note(which, s) {
  const books = mine();
  let b = books.find((x) => x.id === which);
  if (!b) books.unshift(b = { id: which });  // it came as a link
  Object.assign(b, { title: s.title, state: s.state, progress: s.progress, ready: s.chapters.length, seconds: total(s.chapters), until: s.until,
    left: s.left, before: s.before, ahead: s.ahead, keyed: s.keyed, text: s.text, asked: Date.now() });
  memory.set("books", books);
}

let everyone = true;  // finished books too: once, when the shelf opens
let round = 0;
async function ask_all() {  // one after another
  clearTimeout(timer);
  const me = ++round;
  let changed = false;
  let cutoff = false;
  for (const b of mine()) {
    if (b.trashed || !everyone && (b.state === "done" || b.state === "failed") && !(b.until * 1000 < Date.now())) continue;
    try {
      const s = await ask("/books/" + b.id);
      if (me !== round) return;
      const before = stateOf(b);
      note(b.id, s);
      changed ||= s.title !== b.title || s.progress !== b.progress || stateOf(entry(b.id)) !== before;
      off(false);
    } catch (e) {
      if (me !== round) return;
      if (e.message === "gone") { lost(b.id); changed = true; } else { off(true); cutoff = true; break; }
    }
  }
  everyone &&= cutoff;
  if (document.body.className !== "home") return;
  if (changed) shelf(false);
  if (cutoff || mine().some((b) => !b.trashed && (b.state === "waiting" || b.state === "making" || !b.state))) timer = setTimeout(() => (document.hidden ? 0 : ask_all()), 20000);
}

// ---- what can be done with a book: the same sheet on the shelf and inside it. b is an entry of this browser's list

function more(b) {
  const begun = b.state === "waiting" || b.state === "making";
  const unheard = begun && !b.ready;
  choose(b.title, [
    ...(!begun && b.ready ? [
      { name: "فقط صدا، توی یه فایل", note: `MP3، حدود ${fa(Math.max(1, b.seconds * 6000 / 1048576))} مگابایت`, act: () => download(b, "book.mp3?save") },
      { name: "همه‌چیز با هم", note: b.text ? "هر فصل جدا، با متن کتاب (ZIP)" : "هر فصل جدا (ZIP)", act: () => download(b, "book.zip") },
    ] : []),
    ...(b.text ? [{ name: "فقط متن، برای خوندن", note: "EPUB، برای برنامه‌های کتاب‌خوان", act: () => download(b, "book.epub") }] : []),
    ...(b.state === "failed" && !b.ready ? [] : [{ name: "فرستادن لینک برای دیگران", note: `هر کی لینک رو داشته باشه می‌تونه گوش کنه.${b.own ? " فقط شما می‌تونید پاکش کنید." : ""}`, act: () => keep(b) }]),
    ...(own(b) ? [{ name: "عوض کردن اسم", act: () => rename(b) }] : []),
    { name: "اندازه‌ی حروف", act: letters },
    own(b) ? { name: unheard ? "نمی‌خوام، نسازش" : "پاک کردن کتاب", bad: true, act: () => (unheard ? cancel(b) : sure(b)) }
      : { name: "از فهرستم بردار", note: "فقط از این‌جا می‌ره. برای بقیه می‌مونه.", act: () => remove(b) },
  ], b.until && b.state === "done" ? `تا ${new Date(b.until * 1000).toLocaleDateString("fa-IR", { day: "numeric", month: "long" })} این‌جا می‌مونه.` : "");
}

function sure(b) {
  if (b.state === "failed" && !b.ready) return remove(b, true);
  const hours = b.until ? Math.min(24, Math.max(1, Math.floor((b.until * 1000 - Date.now()) / 36e5))) : 24;
  choose(`«${b.title}» پاک بشه؟`, [{ name: "آره، پاک کن", bad: true, sure: true, act: () => remove(b) }, { name: "نه، بمونه", main: true }],
    `همین الان برای همه بسته می‌شه. تا ${fa(hours)} ساعت می‌تونید برش گردونید، بعدش صدا و متنش برای همیشه پاک می‌شه.${b.state === "making" ? " ساختنش هم نصفه می‌مونه." : ""}`);
}

const cancel = (b) => choose(`ساختن «${b.title}» رو ول کنیم؟`, [{ name: "آره، نسازش", bad: true, sure: true, act: () => remove(b) }, { name: "نه، ادامه بده", main: true }],
  "از نوبت درمیاد. تا ۲۴ ساعت می‌تونید برش گردونید، بعدش فایلش هم پاک می‌شه.");

/** Mine: closed for everybody, and its sender has a day to take it back. Somebody else's: only off this list, the same way. ever: at once and for good. */
async function remove(b, ever) {
  let until = Date.now() / 1000 + 86400;
  if (own(b)) {
    try {
      until = (await ask(`/books/${b.id}${ever ? "?now" : ""}`, { method: "DELETE", headers: { "X-Own": b.own || "" } })).until;
    } catch (e) {
      if (e.message !== "gone") return toast("نشد. یه کم دیگه دوباره امتحان کنید.");
      until = null;
    }
  }
  if (ever || !until) forget(b.id); else change(b.id, { trashed: until });
  const short = b.state === "failed" && !b.ready;
  toast(short || !own(b) ? ever ? "برداشته شد." : `«${b.title}» برداشته شد.` : ever ? "برای همیشه پاک شد." : `«${b.title}» پاک شد.`);
  if (id === b.id) { quiet(); location.hash = ""; } else if (document.body.className === "home") shelf();
}

function trashed(b) {
  if (b) choose(b.title, [
    { name: "برش گردون", main: true, act: () => take_back(b) },
    { name: own(b) ? "همین حالا برای همیشه پاکش کن" : "همین حالا از این‌جا ببرش", bad: true, act: () => remove(b, true) },
  ], stateOf(b));
}

async function take_back(b) {
  if (own(b)) {
    try {
      await ask(`/books/${b.id}/back`, { method: "POST", headers: { "X-Own": b.own || "" } });
    } catch (e) {
      if (e.message !== "gone") return toast("نشد. یه کم دیگه دوباره امتحان کنید.");
      forget(b.id);
      shelf();
      return toast("دیگه نمی‌شه برش گردوند.");
    }
  }
  change(b.id, { trashed: undefined, ...(b.state === "making" ? { state: "waiting" } : {}) });
  toast("برگشت سر جاش.");
  shelf();
}

/** Asks first, or a book that is gone would lead to a white page with an error. */
async function download(b, file) {
  try {
    note(b.id, await ask("/books/" + b.id));
  } catch (e) {
    if (e.message !== "gone") return toast("الان وصل نمی‌شیم. یه کم دیگه دوباره بزنید.");
    if (id === b.id) return missing(b.id);
    lost(b.id);
    return shelf();
  }
  const link = document.createElement("a");
  link.href = `${api}/books/${b.id}/${file}`;
  link.download = "";
  link.click();
  toast("دانلود شروع شد.");
}

async function give(url, title, said) {
  try {
    if (navigator.share) await navigator.share({ title, url });
    else { await navigator.clipboard.writeText(url); toast(said); }
  } catch (e) {
    if (e.name !== "AbortError") choose("این لینک رو بردارید", [{ name: "باشه", main: true }], url);
  }
}
const here = () => location.origin + location.pathname;
const keep = (b) => give(`${here()}#${b.id}`, b.title, "لینک کپی شد. حالا توی پیامتون بچسبونید.");

function rename(b) {
  choose("عوض کردن اسم", [{ name: "همین خوبه", main: true, act: async () => {
    const title = $("sheet-name").value.trim();
    if (!title || title === b.title) return;
    try {
      const facts = await ask(`/books/${b.id}/title`, { method: "POST", headers: { "X-Own": b.own || "", "X-Title": encodeURIComponent(title) } });
      change(b.id, facts);
      if (id === b.id && book) { book.title = facts.title; draw(); } else shelf();
      toast("اسمش عوض شد.");
    } catch {
      toast("نشد. یه کم دیگه دوباره امتحان کنید.");
    }
  } }]);
  $("sheet-name").hidden = false;
  $("sheet-name").value = b.title;
  $("sheet-name").select();
}
$("sheet-name").addEventListener("keydown", (e) => { if (e.key === "Enter") $("choices").querySelector(".main").click(); });

function sizes() {
  document.documentElement.style.fontSize = memory.get("letters", "");
}
const letters = () => choose("اندازه‌ی حروف", [["معمولی", ""], ["درشت", "115%"], ["خیلی درشت", "130%"]].map(([name, v]) => ({ name, now: v === memory.get("letters", ""), act: () => {
  memory.set("letters", v);
  sizes();
} })));
$("letters").addEventListener("click", letters);

// ---- the list on another device: a link with the ids, the keys and the places. What is after # is not sent to the server

$("carry").addEventListener("click", () => choose("بردن کتاب‌ها به یه دستگاه دیگه", [{ name: "فرستادن لینک", main: true, act: () => {
  const books = mine().filter((b) => !b.trashed && (b.state !== "failed" || b.ready)).map((b) => {
    const p = memory.get("place-" + b.id, { chapter: 0, at: 0 });
    return [b.id, b.own || "", p.chapter, p.at];
  });
  give(`${here()}#my=${btoa(JSON.stringify(books)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=/g, "")}`, "کتاب‌های من", "لینک کپی شد. حالا برای خودتون بفرستیدش.");
} }], "این لینک رو فقط برای خودتون بفرستید و اون‌جا بازش کنید. هر کی داشته باشدش، می‌تونه کتاب‌هاتون رو گوش کنه و پاک کنه."));

async function bring(sent) {
  let books = [];
  try { books = JSON.parse(atob(sent.replace(/-/g, "+").replace(/_/g, "/"))); } catch { /* cut short on its way */ }
  const right = (b) => Array.isArray(b) && /^[\w-]{22}$/.test(b[0]) && /^([\w-]{22})?$/.test(b[1]) && Number.isInteger(b[2]) && b[2] >= 0 && b[3] >= 0;
  if (!Array.isArray(books) || !books.length || books.length > 300 || !books.every(right)) return toast("این لینک کامل نیست. یه بار دیگه بفرستیدش.");
  let n = 0;
  for (const [which, key, c, at] of books.reverse()) {
    try {
      const s = await ask("/books/" + which);
      if (!entry(which)) n++;
      note(which, s);
      change(which, { trashed: undefined, ...(key ? { own: key } : {}) });
      if ((c || at) && !memory.get("place-" + which, null) && s.chapters[c]) memory.set("place-" + which, { chapter: c, at, when: Date.now(), name: s.chapters[c].title,
        left: Math.round(s.chapters[c].seconds - at), heard: Math.round(total(s.chapters.slice(0, c)) + at), done: false });
    } catch (e) {
      if (e.message !== "gone") { shelf(); return toast("الان وصل نمی‌شیم. لینک رو یه کم دیگه دوباره باز کنید."); }
    }
  }
  if (document.body.className === "home") shelf(false);
  toast(n ? `${fa(n)} کتاب اضافه شد.` : "کتاب‌ها از قبل این‌جا بودن.");
}

function bye() {
  ask("/signin", { method: "DELETE", headers: { "X-Key": memory.get("key", "") } }).catch(() => {});
  leave();
  begun = true;
  show();
}
$("account").addEventListener("click", () => choose("حساب من", [
  { name: "خروج از حساب", note: "کتاب‌ها توی همین مرورگر می‌مونن.", act: bye },
  ...(mine().length ? [{ name: "خروج و خالی کردن فهرست", note: "کتاب‌ها پاک نمی‌شن، ولی بدون لینکشون دیگه پیداشون نمی‌کنید.", act: () => choose("فهرست خالی بشه؟", [
    { name: "آره، خالی کن", bad: true, sure: true, act: () => { for (const b of mine()) forget(b.id); bye(); } },
    { name: "نه، بمونه", main: true },
  ]) }] : []),
], memory.get("email", "")));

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
  memory.drop("key");
  memory.drop("email");
}

$("first").addEventListener("submit", (event) => {
  event.preventDefault();
  enter($("firstcode").value.trim());
});

$("copy").addEventListener("click", () => give(here(), "کتاب گویا", "آدرس کپی شد."));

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
  if (!e.dataTransfer.files[0] || !["home", "new"].includes(document.body.className)) return;
  if (e.dataTransfer.files.length > 1) toast("یکی‌یکی بفرستید. اولی رو برداشتیم.");
  take(e.dataTransfer.files[0]);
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
  const name = cleaned(file.name);
  offer({ file, key: `${file.name}/${file.size}`, name }, /[\u0600-\u06ff]/.test(name) ? name : "");
}

const cleaned = (name) => name.replace(/\.[^.]+$/, "").replace(/\s*\(\d+\)$/, "").replace(/_/g, " ").replace(/(\S)-+(?=\S)/g, "$1 ").trim();

/** The form for a book: { file or sample, key: how we know it again, name }. */
function offer(book, title, really) {
  const same = really ? null : mine().find((b) => b.file === book.key && b.state !== "failed");
  if (same) {
    return choose("این کتاب رو قبلاً فرستادید", [
      same.trashed ? { name: "برش گردون", main: true, act: () => take_back(same) } : { name: "همون رو باز کن", main: true, act: () => { location.hash = same.id; } },
      { name: "نه، دوباره بفرست", act: () => offer(book, title, true) },
    ], stateOf(same));
  }
  way = null;
  what = { ...book, own: key22() };
  $("name").value = title;
  $("problem").textContent = $("codebad").textContent = "";
  if (location.hash === "#new") form(); else location.hash = "new";
}

$("samples").addEventListener("click", async () => {
  if (request) return toast("کتاب قبلی هنوز داره فرستاده می‌شه.");
  try {
    const { books, page } = await ask("/samples");
    choose("کتاب‌های نمونه", [
      ...books.map((b) => ({ name: b.title, act: () => offer({ sample: b.id, key: b.id, name: b.title }, b.title) })),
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
  $("cover").innerHTML = windowOf($("name").value || what.name, 0);
}
$("name").addEventListener("change", form);

let forgetful = false;  // this browser did not keep the new book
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
      way.share = e.loaded / e.total;
      if (!$("way")) return;  // its place on the shelf
      $("way").querySelector("span").textContent = wayWords();
      $("way").querySelector(".light").style.transform = `translateY(${448 * (1 - way.share)}px)`;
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
  if (request) return;
  if (site === null) { $("problem").textContent = PROBLEMS.off; hello(); return; }
  const body = what.file;
  if (body?.size > limit << 20) { $("problem").textContent = PROBLEMS.size; return; }
  const title = $("name").value.trim() || what.name || "کتاب";
  const code = $("code").value.trim().toLowerCase();
  const who = site ? { "X-Key": memory.get("key", "") } : { "X-Code": encodeURIComponent(code) };
  $("codebad").textContent = site === "" && !code ? "اول رمز خانوادگی رو بنویسید. اگه ندارید، از صاحب سایت بپرسید." : "";
  $("code").setAttribute("aria-invalid", !!$("codebad").textContent);
  if ($("codebad").textContent) return $("code").focus();
  $("problem").textContent = $("howmuch").textContent = "";
  $("sent").value = 0;
  $("go").hidden = true;
  $("going").hidden = false;
  let awake = null;
  const sent = what;
  const old = instead;
  request = "asked";
  way = { title, share: 0, sample: sent.sample };
  try {
    awake = await navigator.wakeLock?.request("screen").catch(() => null);
    const { id: arrived } = await ask("/may", { headers: { ...who, "X-Own": sent.own } });  // it had come before, only our answer had not
    if (request === "stopped") throw new Error("stopped");
    if (sent.sample) $("howmuch").textContent = "داریم کتاب رو از گوگل درایو میاریم…";
    const about = { ...who, "X-Own": sent.own, "X-Title": encodeURIComponent(title), "Content-Type": "application/octet-stream" };
    const made = arrived || (sent.sample ? await ask("/samples/" + sent.sample, { method: "POST", headers: about }) : await upload(body, about)).id;
    if (request === "stopped") {
      ask(`/books/${made}?now`, { method: "DELETE", headers: { "X-Own": sent.own } }).catch(() => {});
      throw new Error("stopped");
    }
    if (!site) memory.set("code", code);
    forgetful = !memory.set("books", [{ id: made, title, state: "waiting", progress: 0, ready: 0, seconds: 0, own: sent.own, file: sent.key, sample: sent.sample }, ...mine()]);
    if (old) forget(old);
    if (what === sent) what = null;
    request = way = null;
    if (location.hash !== "#new") { toast("کتاب رسید."); if (document.body.className === "home") shelf(); }
    else location.replace("#" + made);  // Back goes to the shelf, not to this form
  } catch (e) {
    if (e.message === "stopped") ask("/may", { headers: { ...who, "X-Own": sent.own } })  // it may have arrived whole just before
      .then((s) => s.id && ask(`/books/${s.id}?now`, { method: "DELETE", headers: { "X-Own": sent.own } })).catch(() => {});
    if (e.message === "stopped" || e.message === "signin") way = null; else way.bad = true;
    request = null;
    if (e.message === "signin") { leave(); show(); }
    else if (e.message === "code") { $("codebad").textContent = PROBLEMS.code; $("code").setAttribute("aria-invalid", "true"); }
    else if (e.message !== "stopped") $("problem").textContent = PROBLEMS[e.message] || PROBLEMS.off;
    if (document.body.className === "home") shelf(false);
    if (way && document.body.className !== "new") toast("کتاب به دستمون نرسید.");
  } finally {
    request = null;
    awake?.release();
    $("go").hidden = false;
    $("going").hidden = true;
  }
});

// ---- one book, while it is made

/** What this browser knows of the book stands at once; the server's answer comes after it. */
function known() {
  const asked = id;
  const b = entry(id);
  const early = (after, act) => setTimeout(() => { if (asked === id && !book && !lostNow) act(); }, after);
  early(b?.ready ? 300 : 0, () => waiting(b?.title || "", b ? lightOf(b) : 0, ""));
  early(1500, () => waiting(b?.title || "", b ? lightOf(b) : 0, navigator.onLine === false ? "" : "داریم کتاب رو میاریم…"));
}

let lostNow = false;  // the page says that the book is gone
function missing(gone) {
  if (held(gone)) {
    quiet();
    location.hash = "";
    return;
  }
  const b = entry(gone);
  quiet();
  forget(gone);
  book = null;
  lostNow = true;
  waiting(b?.title || "", 0, "", "پاکش کردن، یا لینکش کامل نیست. اگه لازمش دارید، از کسی که لینک رو داده بخواید دوباره بفرستدش.", "",
    ["برو به کتاب‌ها", () => { location.hash = ""; }], "این کتاب دیگه این‌جا نیست");
}

let phase = "";  // of the open book, to tell those who do not see the page when it changes
function tell(now, words) {
  if (phase && phase !== now && words) $("told").textContent = words;
  phase = now;
}

function blank() {
  lostNow = false;
  phase = "";
  $("making").hidden = $("player").hidden = true;
  $("more").hidden = true;
  $("window").replaceChildren();
}

async function look() {
  clearTimeout(timer);
  const asked = id;
  try {
    const facts = await ask("/books/" + asked);
    if (asked !== id || lostNow) return;
    book = facts;
    note(asked, facts);
    off(false);
  } catch (e) {
    if (asked !== id) return;
    if (e.message === "gone") return missing(asked);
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
function waiting(title, light, state, when = "", rest = "", button = null, heading = title) {
  $("player").hidden = true;
  $("making").hidden = false;
  const drawn = $("window").querySelector(".light");
  if (drawn && $("window").title === title) drawn.style.transform = `translateY(${448 * (1 - light)}px)`;
  else { $("window").innerHTML = title ? windowOf(title, light) : NOTHING; $("window").title = title; }
  $("making-title").textContent = heading;
  if ($("state").textContent !== state) $("state").textContent = state;
  $("when").textContent = when;
  $("leave").textContent = rest;
  $("again").hidden = !button;
  $("epub").hidden = true;
  $("keep").hidden = $("secret").hidden = !rest;
  $("more").hidden = !book;
  $("cancel").hidden = $("drop").hidden = true;
  $("get").hidden = true;
  if (button) { $("again").textContent = button[0]; $("again").onclick = button[1]; }
}

function draw() {
  const s = book;
  const n = s.chapters.length;
  document.title = (n && s.state === "making" ? `${fa(n)} فصل آماده · ` : "") + s.title;
  if (s.state === "failed" && !n) {
    const b = entry(id);
    waiting(s.title, 0, PROBLEMS[s.error] || PROBLEMS.failed, "", "", [s.error && s.error !== "failed" && !b?.sample ? "یه فایل دیگه" : "دوباره می‌فرستم", () => {
      instead = id;
      if (b?.sample) offer({ sample: b.sample, key: b.sample, name: s.title }, s.title); else $("file").click();
    }]);
    $("drop").hidden = false;
    tell("failed", "ساخته نشد.");
    return;
  }
  if (!n && s.state === "done") {
    waiting(s.title, 1, "این کتاب فارسی نیست.", "فعلاً فقط کتاب‌های فارسی رو می‌خونیم. ولی متنش آماده‌ست و می‌تونید بگیریدش.", "");
    $("epub").hidden = false;
    return;
  }
  if (!n) {
    const at = s.state === "making" ? s.progress : 0;
    waiting(s.title, at, s.state === "waiting" ? (s.ahead ? `توی نوبته. ${fa(s.ahead)} کتاب جلوتره.` : "الان شروع می‌شه.")
      : s.pages && s.page < s.pages ? `صفحه‌ی ${fa(s.page)} از ${fa(s.pages)} رو خوندیم.` : "فصل اول داره ساخته می‌شه.",
      s.left ? `کل کتاب ${hour(s.left)} آماده می‌شه.` : s.before ? `نوبتش ${hour(s.before)} می‌رسه.` : "یه کتاب بلند یه شب تا صبح کار داره. فصل اول زودتر می‌رسه.",
      forgetful ? "این مرورگر کتاب رو یادش نمی‌مونه. لینکش رو همین الان نگه دارید." : "می‌تونید صفحه رو ببندید و به کارتون برسید. ما ادامه می‌دیم.");
    $("cancel").hidden = !own(entry(id) || {});
    $("secret").textContent = `هر کی لینک رو داشته باشه می‌تونه گوش کنه.${entry(id)?.own ? " فقط شما می‌تونید پاکش کنید." : ""}`;
    tell(s.state, s.state === "making" ? "نوبت کتابتون شد." : "");
    return;
  }
  const first = $("player").hidden;
  tell("ready", "فصل اول آماده‌ست.");
  $("making").hidden = true;
  $("player").hidden = $("more").hidden = false;
  $("title").textContent = s.title;
  if ($("glass").title !== s.title) { $("glass").innerHTML = windowOf(s.title, 1, true); $("glass").title = s.title; }
  const ended = s.state === "done" || s.state === "failed";
  $("get").hidden = !ended;
  $("get").textContent = s.state === "failed" ? `دانلود همین ${n > 1 ? `${fa(n)} فصل` : "یه فصل"}` : "دانلود کتاب";
  const soon = ended && daysLeft(s);
  $("soon").hidden = !soon;
  if (soon) $("soon").firstElementChild.textContent = `این کتاب ${fa(soon)} روز دیگه پاک می‌شه.`;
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

const open = () => entry(id) || { id, title: book.title, state: book.state, ready: book.chapters.length, seconds: total(book.chapters), text: book.text, until: book.until };
$("keep").addEventListener("click", () => keep(open()));
$("get").addEventListener("click", () => more(open()));
$("more").addEventListener("click", () => more(open()));
$("epub").addEventListener("click", () => download(open(), "book.epub"));
$("soon").querySelector("button").addEventListener("click", () => download(open(), "book.zip"));
$("cancel").addEventListener("click", () => cancel(open()));
$("drop").addEventListener("click", () => remove(open(), true));

// ---- playing

let chapter = -1;
let lines = [];  // of this chapter: when it begins, its words, its element
let line = -1;
let caught = 0;  // since when it waits for the next chapter
let stopAt = 0;  // one sentence is heard again, for the sheet of wrong words
let words = "";  // in the window instead of the sentence
let startAt = 0;
let sleep = null;  // { left: seconds, chosen: minutes } or { chapter: true }
let tick = 0;
let run = 0;  // seconds heard since this chapter was opened
let ahead = null;  // the next chapter, fetched while this one is read: { id, chapter, url, lines }
let now = null;  // the same, when it is the one that plays
let broken = null;  // the sound was cut: { chapter, at, since, playing, tries }
let mending = 0;
let stuck = 0;

function quiet() {
  if (!audio.paused) place();
  was = false;
  audio.pause();
  audio.removeAttribute("src");
  audio.load();  // lets go of the sound, or a headset's button could start it again
  chapter = line = -1;
  lines = [];
  caught = stopAt = 0;
  sleep = broken = null;
  clearTimeout(mending);
  clearTimeout(stuck);
  for (const x of [ahead, now]) if (x?.url) URL.revokeObjectURL(x.url);
  ahead = now = null;
  words = "";
  $("return").hidden = true;
  $("rest").hidden = false;
  $("open").classList.remove("open");
  labelled();
}

const again = (p) => Math.max(0, p.at - (Date.now() - (p.when || 0) > 3600000 ? 20 : 3));  // after a while one has lost the thread

function load(i, at) {
  chapter = i;
  line = -1;
  lines = [];
  stopAt = run = 0;
  if (broken && broken.chapter !== i) broken = null;  // the reader chose another one
  if (now?.url && now.chapter !== i) { URL.revokeObjectURL(now.url); now = null; }
  if (ahead?.url && ahead.id === id && ahead.chapter === i) { now = ahead; ahead = null; }
  else if (ahead) { if (ahead.url) URL.revokeObjectURL(ahead.url); ahead = null; }
  audio.src = now?.url || `${api}/books/${id}/${String(i).padStart(4, "0")}.mp3`;
  audio.defaultPlaybackRate = audio.playbackRate = memory.get("speed", 1);
  startAt = at;
  caught = 0;
  $("end").hidden = true;
  $("words").replaceChildren();
  $("read").hidden = $("wrong").hidden = true;  // until the text is here
  if (book) { named(); text(); }
}

/** The next chapter comes early, so that a tunnel on the way does not stop the voice. */
async function fetch_ahead() {
  const me = ahead = { id, chapter: chapter + 1 };
  const from = `${api}/books/${id}/${String(me.chapter).padStart(4, "0")}`;
  try {
    const [sound, text] = await Promise.all([fetch(from + ".mp3"), fetch(from + ".json", { cache: "no-store" })]);
    if (!sound.ok) throw new Error();
    const blob = await sound.blob();
    me.lines = text.ok ? await text.json() : null;
    if (ahead === me) me.url = URL.createObjectURL(blob);
  } catch {
    if (ahead === me) { ahead = null; run = 0; }  // again after a while
  }
}

function cut() {
  clearTimeout(stuck);
  if (!audio.getAttribute("src")) return;
  broken ||= { chapter, at: audio.currentTime || startAt, since: Date.now(), playing: !audio.paused, tries: 0 };
  const b = broken;
  audio.pause();
  clearTimeout(mending);
  mending = setTimeout(mend, b.tries ? 2000 : 0);
}

async function mend() {
  const b = broken;
  if (!b) return;
  clearTimeout(mending);
  try {
    const facts = await ask("/books/" + id);
    if (b !== broken) return;
    book = facts;
    off(false);
  } catch (e) {
    if (b !== broken) return;
    if (e.message === "gone") return missing(id);
    say("ارتباط قطع شد. وصل که بشه، از همین‌جا ادامه می‌دیم.");
    mending = setTimeout(mend, 5000);
    return;
  }
  if (b.tries++ >= 3) {
    broken = null;
    return say("صدا قطع شد. جاتون رو نگه داشتیم.");
  }
  load(b.chapter, b.at);
  if (b.playing && Date.now() - b.since < 300000) return play();
  if (b.playing) say("دوباره وصل شدیم. دکمه‌ی پخش رو بزنید.");  // later nobody wants a voice in the room
  b.playing = false;  // it is over when the sound is there
}
addEventListener("online", () => {
  if (broken) mend();
  hello();
  if (document.body.className === "home") ask_all(); else if (id) look();
});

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
  if (broken || audio.error) {
    broken = { chapter, at: audio.currentTime || startAt, ...broken, since: Date.now(), playing: true, tries: 0 };
    clearTimeout(mending);
    load(broken.chapter, broken.at);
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
  memory.set("place-" + id, { chapter, at: Math.floor(audio.currentTime), when: Date.now(), name: $("chapter").textContent, left: Math.round(audio.duration - audio.currentTime) || 0,
    heard: book ? Math.round(total(book.chapters.slice(0, chapter)) + audio.currentTime) : memory.get("place-" + id, {}).heard, done });
}

/** Words in the window; empty: the sentence that is read. */
function say(some) {
  words = some;
  $("line").textContent = some || lines[Math.max(0, line)]?.text || "";
  const n = $("line").textContent.length;
  $("line").className = n > 190 ? "tiny" : n > 95 ? "less" : "";
  $("aloud").textContent = some;
  if (some) $("open").classList.add("open");
  labelled();
}

const labelled = () => $("open").setAttribute("aria-label", !$("open").classList.contains("open") ? "پخش" : WIDE.matches ? "جمله‌ای که داره خونده می‌شه" : "باز کردن متن کتاب");

/** After a jump: one touch leads back to where the reader was. */
let returning = 0;
function jumped(c, at) {
  const where = c === chapter ? clock(at) : `${book.chapters[c].title}، ${clock(at)}`;
  $("return").textContent = `برگرد به ${where}`;
  $("return").hidden = false;
  $("rest").hidden = true;
  const done = () => { $("return").hidden = true; $("rest").hidden = false; };
  $("return").onclick = () => {
    done();
    if (c === chapter) audio.currentTime = at; else load(c, at);
    play();
  };
  clearTimeout(returning);
  returning = setTimeout(done, 30000);
}

function go(to) {
  if (Math.abs(to - audio.currentTime) > 60) jumped(chapter, audio.currentTime);
  if (broken) broken.at = to;
  audio.currentTime = to;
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
  memory.set("playing", me);
  $("open").classList.add("open");
  if (!stopAt) say("");
  $("seek").classList.add("tremble");
});
audio.addEventListener("playing", () => {
  clearTimeout(stuck);
  broken = null;
  if (words) say("");
});
audio.addEventListener("waiting", () => { clearTimeout(stuck); stuck = setTimeout(cut, 20000); });
for (const kind of ["pause", "emptied"]) audio.addEventListener(kind, () => clearTimeout(stuck));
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
  if (broken && !broken.playing) broken = null;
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
  run += passed;
  if (run > 30 && !ahead && book && chapter + 1 < book.chapters.length && !navigator.connection?.saveData) fetch_ahead();
  if (Math.floor(tick / 5000) !== Math.floor((tick - passed * 1000) / 5000) && !$("mark").open) place();
  if (sleep && !sleep.chapter && (sleep.left -= passed) <= 0) {
    sleep = null;
    audio.pause();
    say("تایمر پخش رو نگه داشت.");
  }
  if (sleep) $("sleep").querySelector("b").textContent = sleep.chapter ? "آخر فصل" : `${fa(Math.ceil(sleep.left / 60))} دقیقه`;
});
audio.addEventListener("error", cut);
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
  go(Number($("seek").value));
  lines[line]?.element.classList.remove("now");
  line = -1;
});

addEventListener("keydown", (e) => {
  if (!book || $("player").hidden || e.ctrlKey || e.altKey || e.metaKey || document.querySelector("dialog[open]")) return;
  const on = e.target.closest("a, button, input, textarea");
  if (on && (e.key === " " || !$("player").contains(on))) return;
  const act = { " ": toggle, ArrowLeft: back, ArrowRight: forward }[e.key];
  if (act) { e.preventDefault(); act(); }
});

const SPEEDS = [[0.8, "آرام"], [1, "معمولی"], [1.2, "یه کم تند"], [1.5, "تند"], [2, "خیلی تند"]];
$("speed").addEventListener("click", () => choose("سرعت", SPEEDS.map(([v, name]) => ({ name, note: v.toLocaleString("fa-IR") + " برابر", now: v === memory.get("speed", 1), act: () => {
  memory.set("speed", v);
  audio.defaultPlaybackRate = audio.playbackRate = v;
  named();
} }))));
$("sleep").addEventListener("click", () => choose("تایمر خواب", [
  ...(sleep?.left ? [{ name: "۱۵ دقیقه بیشتر", act: () => { sleep = { left: (sleep?.left || 0) + 900 }; named(); } }] : []),
  { name: "خاموش", now: !sleep, act: () => { sleep = null; named(); } },
  ...[15, 30, 60].map((m) => ({ name: `${fa(m)} دقیقه`, now: sleep?.chosen === m, act: () => { sleep = { left: m * 60, chosen: m }; named(); } })),
  { name: "آخر این فصل", now: !!sleep?.chapter, act: () => { sleep = { chapter: true }; named(); } },
], sleep?.left ? `${fa(Math.ceil(sleep.left / 60))} دقیقه‌ی دیگه می‌ایسته.` : "پخش سر وقت خودش می‌ایسته و جاتون می‌مونه."));
$("parts").addEventListener("click", () => choose("فصل‌ها", book.chapters.map((c, i) => ({ name: c.title, note: span(c.seconds), now: i === chapter, act: () => {
  if (i === chapter) return;
  const [c, at] = [chapter, audio.currentTime];
  load(i, 0);
  play();
  jumped(c, at);
} })),
  book.state === "done" ? "" : "فصل‌های بعدی کم‌کم اضافه می‌شن."));

// ---- the text, and words that were read wrongly

async function text() {
  const [asked, i] = [id, chapter];
  let sentences;
  try { sentences = now?.lines || await ask(`/books/${id}/${String(i).padStart(4, "0")}.json`); } catch { sentences = []; }  // a book from before there was a text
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
  const word = at < 0 ? -1 : Math.max(0, element.textContent.slice(0, at + 1).trimStart().split(/\s+/).filter(Boolean).length - 1);
  const start = element.textContent.trim().split(/\s+/);
  choose(start.slice(0, 6).join(" ") + (start.length > 6 ? "…" : ""), [
    { name: "از این‌جا بخون", main: true, act: () => { if (lines[k]?.element === element) { go(lines[k].at); play(); } } },
    { name: "یه کلمه رو غلط خوند", act: () => { if (lines[k]?.element === element) mark([k], k, word); } },
  ]);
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
  $("kinds").disabled = $("markit").disabled = true;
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
  $("kinds").disabled = $("markit").disabled = false;
  if (!$("kinds").querySelector(":checked")) $("kinds").querySelector("input").checked = true;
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
    $("markit").disabled = !picked;
  }
});

// ---- the same site in another tab

const me = key22();
addEventListener("storage", (e) => {
  if (e.key === "books" && document.body.className === "home" && !document.querySelector("dialog[open]")) shelf(false);
  if (e.key === "playing" && e.newValue && JSON.parse(e.newValue) !== me) audio.pause();  // one voice at a time
});

// ---- the beginning

$("code").value = memory.get("code", "");
sized(0);
sizes();
show();
async function hello() {
  if (site !== null) return;
  try {
    const h = await ask("/health");
    if (site !== null) return;
    limit = h.maxMb;
    site = h.google || "";
    if (h.keepDays) for (const e of document.querySelectorAll(".keep")) e.textContent = `صدا و متنش هم ${fa(h.keepDays)} روز بعد پاک می‌شن.`;
    off(false);
    if (document.body.className === "home") shelf(); else if (!id) show();
  } catch {
    off(true);
    setTimeout(hello, 15000);
  }
}
hello();
