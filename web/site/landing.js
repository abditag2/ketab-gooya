"use strict";
// The first page, for somebody who is new here. The lines of a book page are strings: the pointer plucks them, and when our voice reads the
// sentence between them, they tremble around the word that is said. The voice also finds the vowels that Persian books leave out.
{
  const get = (id) => document.getElementById(id);
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;

  // the word as it is printed, as it is said, and when it begins in voice.mp3
  const WORDS = [["باران", "باران", .1], ["از", "اَز", .52], ["سر", "سَرِ", .71], ["شب", "شَب", .92], ["می‌بارید", "می‌بارید", 1.19], ["و", "وَ", 1.63],
    ["کوچه‌های", "کوچه‌هایِ", 1.76], ["بندر", "بَندَر", 2.22], ["خالی", "خالی", 2.58], ["بود.", "بود.", 2.92]];
  const END = 3.25;
  const LOUD = "000798857763124311155433336611444145545312620132345456623654346521156545315775101110";  // 25 numbers a second

  const words = WORDS.map(([printed, said]) => {
    const box = document.createElement("span");
    const over = document.createElement("b");
    const under = document.createElement("i");
    over.textContent = printed;
    under.textContent = said;  // the same letters lie under the printed ones, so only the marks are seen
    box.setAttribute("aria-hidden", "true");
    box.append(under, over);
    get("sentence").append(box, " ");
    return box;
  });

  // ---- strings

  const STEP = 5;  // pixels from point to point
  const COLORS = ["#f3ead62e", "#f8dcaa80", "#fcc978b3", "#ffbe5ed9", "#ffb648", "#ffb648d9", "#ffb64866"];  // at rest ... trembling; in a lit arch; in its reflection
  const canvas = get("strings");
  const paint = canvas.getContext("2d");
  let strings = [];
  let width = 0;
  let height = 0;
  let places = [];  // of the words, on the canvas

  function random(seed) {  // the same page every time
    return () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
  }

  // Is this point in the arch? Units: an eighth of its span; x from its middle, y up from where the curve begins. Four centres, as set out with a compass.
  const inside = (x, y) => {
    x = Math.abs(x);
    if (x > 4) return false;
    if (y <= 0) return true;
    return x > 3.6 || (y < 1.2 && x > 2) ? Math.hypot(x - 2, y) <= 2 : Math.hypot(x + 2, y + 3) <= 7;
  };

  function lay() {
    const box = canvas.getBoundingClientRect();
    if (!box.width || !box.height) return;
    const sharp = Math.min(devicePixelRatio || 1, 2);
    width = box.width;
    height = box.height;
    canvas.width = Math.round(width * sharp);
    canvas.height = Math.round(height * sharp);
    paint.setTransform(sharp, 0, 0, sharp, 0, 0);
    const text = get("sentence").getBoundingClientRect();
    places = words.map((w) => { const r = w.getBoundingClientRect(); return { x: r.left + r.width / 2 - box.left, y: r.top + r.height / 2 - box.top }; });
    const small = width < 700;
    const gap = small ? 9 : 10;
    const top = text.top - box.top;
    const bottom = text.bottom - box.top;
    const low = small ? .38 : 1;  // from the water to where the curve begins, in units
    const unit = Math.max(8, Math.min((small ? Math.min(296, width - 64) : 320) / 8, (top - 10) / (3.71 + low)));  // smaller arches where there is little room above the sentence
    const wall = low * unit;
    const many = Math.ceil(width / unit / 9.45) | 1;
    const place = (x, y) => {  // 5: in a lit arch, 6: in its reflection, 0: in the dark
      const up = y <= top ? top - y : y - bottom;
      const drift = y <= top ? 0 : Math.sin(y * .5) * up * .04;  // the water breaks the picture a little
      for (let i = 0; i < many; i++)
        if (inside((x - width / 2 - (i - (many - 1) / 2) * unit * 9.45 + drift) / unit, (up - wall) / unit)) return y <= top ? 5 : 6;
      return 0;
    };
    const ys = [];
    for (let y = text.top - box.top; y > 6; y -= gap) ys.unshift(y);
    for (let y = text.bottom - box.top; y < height - 6; y += gap) ys.push(y);
    const dice = random(77);
    const n = Math.floor(width / STEP) + 1;
    strings = ys.map((y, k) => {
      const ink = new Uint8Array(n);  // where a word stands
      let x = width - (k % 9 === 8 ? 34 : 0);
      while (x > 0) {
        const long = 16 + 58 * dice() * dice() + 14 * dice();
        for (let i = Math.max(0, Math.ceil((x - long) / STEP)); i <= Math.min(n - 2, x / STEP); i++) ink[i] = 1;
        x -= long + 8;
      }
      return { y, ink, rest: Uint8Array.from({ length: n }, (_, i) => place(i * STEP, y)), u: new Float32Array(n), v: new Float32Array(n), glow: new Float32Array(n) };
    });
    draw();
  }

  function pluck(k, x, strength) {
    const s = strings[k];
    if (!s) return;
    const c = Math.round(x / STEP);
    for (let i = Math.max(1, c - 12); i <= Math.min(s.v.length - 2, c + 12); i++) {
      const far = ((i - c) / 3) ** 2;
      s.v[i] += strength * (1 - far) * Math.exp(-far / 2);  // as much up as down, so that waves run away from it
    }
  }

  let phase = 0;
  function step(word, loud) {
    phase += .33;
    for (const s of strings) {
      const { u, v, glow } = s;
      if (word) {
        const far = Math.abs(s.y - word.y);
        const push = loud * 3.6 * Math.exp(-far / 120) * Math.sin(phase - far * .045);
        const c = word.x / STEP;
        for (let i = Math.max(1, Math.floor(c - 12)); i <= Math.min(u.length - 2, c + 12); i++) v[i] += push * Math.exp(-((i - c) ** 2) / 9);
      }
      for (let i = 1; i < u.length - 1; i++) v[i] = (v[i] + .24 * (u[i - 1] + u[i + 1] - 2 * u[i]) - .006 * u[i]) * .984;
      for (let i = 1; i < u.length - 1; i++) {
        u[i] += v[i];
        glow[i] = Math.max(glow[i] * .975, Math.min(1, Math.abs(u[i]) / 6));
      }
    }
  }

  function draw() {
    paint.clearRect(0, 0, width, height);
    paint.lineWidth = 2.4;
    paint.lineCap = paint.lineJoin = "round";
    const paths = COLORS.map(() => new Path2D());
    for (const s of strings) {
      let level = -1;
      for (let i = 0; i < s.u.length - 1; i++) {
        const now = Math.min(4, Math.floor(s.glow[i] * 7));
        const seen = now > (s.rest[i] ? 2 : 0) ? now : s.ink[i] && s.ink[i + 1] ? s.rest[i] : -1;  // a trembling string has no gaps between its words
        if (seen < 0) { level = -1; continue; }
        if (seen !== level) paths[seen].moveTo(i * STEP, s.y + s.u[i]);
        paths[seen].lineTo((i + 1) * STEP, s.y + s.u[i + 1]);
        level = seen;
      }
    }
    paths.forEach((p, k) => { paint.strokeStyle = COLORS[k]; paint.stroke(p); });
  }

  // ---- the voice

  const voice = new Audio();
  voice.preload = "none";
  voice.src = "voice.mp3";
  let begun = 0;  // when the sound began, on the clock of the frames

  function said(at) {
    let now = -1;
    WORDS.forEach((w, k) => { if (at >= w[2]) now = k; });
    if (at > END) now = WORDS.length;
    words.forEach((w, k) => {
      w.classList.toggle("said", k <= now);
      w.classList.toggle("now", k === now);
    });
    return now;
  }

  function end() {
    begun = 0;
    get("listen").classList.remove("on");
    get("playword").textContent = "دوباره";
  }
  voice.addEventListener("playing", () => { begun = performance.now() - voice.currentTime * 1000; wake(); });
  voice.addEventListener("ended", () => { said(99); end(); });
  get("listen").addEventListener("click", () => {
    if (!voice.paused) { voice.pause(); said(99); end(); return; }
    said(-1);
    voice.currentTime = 0;
    get("listen").classList.add("on");
    get("playword").textContent = "بسه";
    voice.play().catch(end);
  });

  // ---- three small pictures: a page, a page that turns into sound, sound. Beside each stands the window of the book

  const steps = [...document.querySelectorAll("[data-step]")].map((c) => ({ canvas: c, kind: Number(c.dataset.step), paint: c.getContext("2d") }));

  function picture({ canvas: c, kind, paint: p }, time) {
    const w = c.clientWidth;
    const h = c.clientHeight;
    const sharp = Math.min(devicePixelRatio || 1, 2);
    if (!w) return;
    if (c.width !== Math.round(w * sharp)) { c.width = Math.round(w * sharp); c.height = Math.round(h * sharp); }
    p.setTransform(sharp, 0, 0, sharp, 0, 0);
    p.clearRect(0, 0, w, h);
    p.lineWidth = 2.6;
    p.lineCap = "round";
    const color = getComputedStyle(c);
    const ink = color.getPropertyValue("--main");
    const lamp = "#e8930c";
    const front = kind === 0 ? -99 : kind === 2 ? w + 99 : w * (.5 + .42 * Math.sin(time / 2600));  // from here to the right it is sound
    const dice = random(kind * 31 + 5);
    for (let k = 0; k < 7; k++) {
      const y = 14 + k * (h - 28) / 6;
      const from = k === 6 ? w * .45 : 0;
      let x = w - 2;
      const gaps = [];
      while (x > from) { const long = 14 + 44 * dice(); gaps.push([Math.max(from, x - long), x]); x -= long + 10; }
      p.strokeStyle = ink;
      p.globalAlpha = .38;
      p.beginPath();
      for (const [a, b] of gaps) if (a < w - front || kind === 0) { p.moveTo(a, y); p.lineTo(kind === 0 ? b : Math.min(b, w - front), y); }
      if (kind < 2) p.stroke();
      if (kind === 0) continue;
      p.strokeStyle = lamp;
      p.globalAlpha = 1;
      p.beginPath();
      const start = Math.max(from, w - front);
      for (let i = start; i <= w - 2; i += 3) {
        const calm = Math.min(1, (i - start) / 50) * Math.min(1, (w - 2 - i) / 30);
        const swell = Math.sin(i * .021 + k * 1.7 - time / 900) * Math.sin(i * .008 - k + time / 1700);
        const at = y + calm * swell * 8.5 * Math.sin(i * .17 + time / 160 + k);
        if (i === start) p.moveTo(i, at); else p.lineTo(i, at);
      }
      p.stroke();
    }
    p.globalAlpha = 1;
  }

  // ---- moving, only while somebody can see it

  let shown = null;
  let awake = false;
  let last = 0;
  let idle = 0;
  const visible = new Set();

  function frame(time) {
    awake = shown && visible.size > 0 && !document.hidden;
    if (!awake) return;
    requestAnimationFrame(frame);
    const passed = Math.min(50, time - last);
    last = time;
    if (visible.has(canvas)) {
      const at = begun ? (time - begun) / 1000 : -1;
      const word = begun ? places[said(at)] : null;
      if (!still) {
        const loud = begun ? Number(LOUD[Math.floor(at * 25)] || 0) / 9 : 0;
        for (let n = Math.round(passed / 8.3); n > 0; n--) step(word, loud);
        idle += passed;
        if (!begun && idle > 2600) {  // a breath, now and then
          idle = 0;
          pluck(Math.floor(Math.random() * strings.length), width * (.15 + .7 * Math.random()), 2.4);
        }
        draw();
      }
    }
    if (!still) for (const s of steps) if (visible.has(s.canvas)) picture(s, time);
  }

  function wake() {
    if (awake || !shown) return;
    awake = true;
    last = performance.now();
    requestAnimationFrame(frame);
  }

  const watch = new IntersectionObserver((list) => {
    for (const e of list) if (e.isIntersecting) visible.add(e.target); else visible.delete(e.target);
    wake();
  });
  watch.observe(canvas);
  for (const s of steps) watch.observe(s.canvas);
  document.addEventListener("visibilitychange", wake);

  let before = null;
  get("page").addEventListener("pointermove", (e) => {
    const box = canvas.getBoundingClientRect();
    const x = e.clientX - box.left;
    const y = e.clientY - box.top;
    if (before) strings.forEach((s, k) => {
      if ((before.y - s.y) * (y - s.y) <= 0 && before.y !== y) pluck(k, x, Math.max(-4, Math.min(4, (y - before.y) * .45)));
    });
    before = { x, y };
  });
  get("page").addEventListener("pointerleave", () => { before = null; });
  get("page").addEventListener("pointerdown", (e) => {
    const y = e.clientY - canvas.getBoundingClientRect().top;
    strings.forEach((s, k) => { const far = Math.abs(s.y - y); if (far < 60) pluck(k, e.clientX - canvas.getBoundingClientRect().left, 4 * (1 - far / 60)); });
  });

  new ResizeObserver(lay).observe(get("page"));
  document.fonts.ready.then(lay);

  window.landing = (show) => {
    if (show === shown) return;
    shown = show;
    get("landing").hidden = !show;
    if (!show) {
      voice.pause();
      end();
      said(-1);  // as new, for the next time
      get("playword").textContent = "گوش کنید";
      return;
    }
    lay();
    const windows = [EMPTY, windowOf("شازده کوچولو", .45), windowOf("شازده کوچولو", 1, true)];
    document.querySelectorAll(".step i").forEach((i, k) => { i.innerHTML = windows[k]; });
    for (const s of steps) picture(s, 900);
    if (!still) strings.forEach((_, k) => setTimeout(() => pluck(k, width * (.92 - .05 * k), 5), 350 + k * 70));  // the first sound of the page
    wake();
  };
}
