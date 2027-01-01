"use strict";
// The cover of a book: an orosi, the window of coloured glass and lattice in old Iranian houses. Colours and lattice come
// from the title; how much of it is lit is how much of the book is ready; it slides open when the book speaks.

const GLASS = [["#0b4552", "#17808c"], ["#1c3479", "#3d63bd"], ["#7a2136", "#b8425a"], ["#23543a", "#3f8a60"],
  ["#46306f", "#7656a6"], ["#6b3a17", "#a8662f"], ["#174f4a", "#2f8f84"], ["#33424f", "#5f7889"]];  // ground, glass
const NETS = [[8, 45], [8, 60], [8, 67.5], [12, 45], [12, 60], [12, 75]];  // points of the star, angle of the straps
const ARCH = "M0,448V148.33A80,80 0 0 1 16,100.33A280,280 0 0 1 160,0A280,280 0 0 1 304,100.33A80,80 0 0 1 320,148.33V448Z";  // four centres, set out with a compass

function star(x, y, n, a, turn, t) {  // Hankin's way: two straps leave the middle of every side of a polygon at the angle t
  const r = a * Math.cos(t) / Math.cos(t - Math.PI / n);
  const p = [];
  for (let i = 0; i < 2 * n; i++) {
    const f = turn + i * Math.PI / n;
    const q = i % 2 ? r : a;
    p.push((x + q * Math.cos(f)).toFixed(1) + "," + (y + q * Math.sin(f)).toFixed(1));
  }
  return "M" + p.join("L") + "Z";
}

function girih(n, degrees) {  // over 320 x 448, one star in the middle: [stars, the small shapes between them]
  const t = degrees * Math.PI / 180;
  const a = n === 8 ? 160 / 3 : 80;
  const big = [];
  const small = [];
  for (let j = -4; j <= 4; j++) for (let i = -3; i <= 3; i++) {
    const x = 160 + 2 * a * i + (n === 12 && j & 1 ? a : 0);
    const y = 224 + j * a * (n === 8 ? 2 : Math.sqrt(3));
    if (Math.abs(x - 160) > 161 + a || Math.abs(y - 224) > 225 + a) continue;
    big.push(star(x, y, n, a, 0, t));
    if (n === 8) {
      small.push(star(x + a, y + a, 4, a * Math.tan(Math.PI / 8), Math.PI / 4, t));
    } else {
      const v = a / Math.cos(Math.PI / 6);
      const s = a * Math.tan(Math.PI / 12) / Math.sqrt(3);
      small.push(star(x, y + v, 3, s, 5 * Math.PI / 6, t), star(x, y - v, 3, s, Math.PI / 2, t));
    }
  }
  return [big.join(""), small.join("")];
}

function look(title) {  // the title goes in only as a number
  let h = 0;
  for (let i = 0; i < title.length; i++) h = (31 * h + title.charCodeAt(i)) | 0;
  return [GLASS[(h >>> 0) % 8], NETS[(h >>> 3) % 6]];
}

const glassOf = (title) => look(title)[0][1];

let windows = 0;

/** The window as SVG. light: 0 to 1. sash: it can slide up (the style sheet moves .sash), and the opening behind it is plain. */
function windowOf(title, light, sash) {
  const [[ground, glass], [n, angle]] = look(title);
  const [big, small] = girih(n, angle);
  const k = "w" + ++windows;
  const pane = `<g clip-path="url(#${k}p)"><path fill="${ground}" d="M0,0H320V448H0Z"/><path d="${big}" fill="${glass}" opacity=".35"/>
<path d="${big + small}" fill="none" stroke="#f3ead6" stroke-opacity=".28" stroke-width="2.5"/>
<g clip-path="url(#${k}l)"><path d="${big}" fill="${glass}"/><path d="${big + small}" fill="none" stroke="#ffb648" stroke-width="4.5" stroke-linejoin="round"/></g></g>`;
  return `<svg viewBox="0 0 320 448" aria-hidden="true"><clipPath id="${k}a"><path d="${ARCH}"/></clipPath>
<clipPath id="${k}p"><rect width="320" height="448"/></clipPath><clipPath id="${k}l"><rect class="light" width="320" height="448" style="transform:translateY(${448 * (1 - light)}px)"/></clipPath>
${sash ? `<radialGradient id="${k}g" cx=".5" cy="1" r=".75"><stop stop-color="#5a4a35"/><stop offset=".5" stop-color="#2a4440"/><stop offset="1" stop-color="#0d3641"/></radialGradient>` : ""}
<g clip-path="url(#${k}a)">${sash ? `<path fill="url(#${k}g)" d="M0,0H320V448H0Z"/><g class="sash">${pane}<path stroke="#ffb648" stroke-width="4" d="M0,448H320"/></g>` : pane}<path class="frame" d="${ARCH}"/></g></svg>`;
}

/** From now on so much of the windows in these places is lit, and the floor below them. */
function lit(places, light) {
  for (const e of document.querySelectorAll(`:is(${places}) .light`)) {
    e.style.transform = `translateY(${448 * (1 - light)}px)`;
    e.closest("svg").parentNode.style.setProperty("--lit", light);
  }
}

/** The empty place for a book. */
const EMPTY = `<svg viewBox="-2 -2 324 452" aria-hidden="true"><path d="${ARCH}" fill="none" stroke="#a9c2c0" stroke-width="3"/>
<path class="plus" d="M160,180v88M116,224h88" stroke="#ffb648" stroke-width="8" stroke-linecap="round"/></svg>`;
const NOTHING = EMPTY.replace(/<path class="plus".*?\/>/, "");  // a book that we do not know
