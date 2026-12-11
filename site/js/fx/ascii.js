// ASCII animation: what a stranger's phone actually carries. Encrypted bytes rain down and a padlock forms out of
// them. Switch to "What Safe Heaven sees" and the lock opens to show the location inside. Hovering scrambles it.
import { reduced, whileVisible } from "../util.js";

const HEX = "0123456789ABCDEF";
const hex2 = () => HEX[(Math.random() * 16) | 0] + HEX[(Math.random() * 16) | 0];
// The shape of one SOS packet (core/MeshPacket.kt): header, sender, counter, hop budget, sealed body, signature.
const packet = () => ["A4", hex2(), hex2(), hex2(), hex2(), "00", "01", hex2(), "05",
  ...Array.from({ length: 14 }, hex2), ...Array.from({ length: 4 }, hex2)];
const SERVER_LINES = ["lat     6.92710 N", "lon    79.84500 E", "battery     64 %", "SOS     0:42 ago", "hops         1"];

export function ascii(root) {
  const rainEl = root.querySelector(".ascii-rain");
  const lockEl = root.querySelector(".ascii-lock");
  const section = root.closest("section");
  let view = "stranger", cols = 0, rows = 0, drops = [], bytes = packet().join(" "), scramble = new Map();
  let cell = { w: 8, h: 14 };

  section.querySelectorAll("[data-view]").forEach((b) => b.addEventListener("click", () => {
    view = b.dataset.view;
    root.dataset.view = view;
    section.querySelectorAll("[data-view]").forEach((o) => o.setAttribute("aria-pressed", String(o === b)));
    bytes = packet().join(" ");
  }));

  const measure = () => {
    const probe = document.createElement("span");
    probe.textContent = "M".repeat(20);
    lockEl.appendChild(probe);
    const r = probe.getBoundingClientRect();
    cell = { w: r.width / 20 || 8, h: parseFloat(getComputedStyle(lockEl).lineHeight) || 14 };
    probe.remove();
    const box = root.getBoundingClientRect();
    cols = Math.max(20, Math.floor((box.width - 24) / cell.w));
    rows = Math.max(12, Math.floor((box.height - 24) / cell.h));
    drops = Array.from({ length: cols }, () => ({ y: Math.random() * rows, v: 0.15 + Math.random() * 0.5 }));
  };
  measure();
  addEventListener("resize", measure);

  root.addEventListener("pointermove", (e) => {
    const r = root.getBoundingClientRect();
    const c = Math.floor((e.clientX - r.left - 12) / cell.w), rr = Math.floor((e.clientY - r.top - 12) / cell.h);
    for (let dy = -2; dy <= 2; dy++) for (let dx = -4; dx <= 4; dx++) scramble.set((rr + dy) * 1000 + (c + dx), 10);
  });

  // What is at (c, r): 0 nothing, 1 shackle, 2 lock body edge, 3 inside the body. open lifts the shackle.
  const lockAt = (c, r, open) => {
    const cx = cols / 2, top = rows * 0.12, bodyTop = rows * 0.46, bodyBot = rows * 0.86, half = Math.min(cols * 0.26, rows * 0.62);
    const x = (c - cx) / half;
    if (r >= bodyTop && r <= bodyBot && Math.abs(x) <= 1) {
      const edge = r < bodyTop + 1 || r > bodyBot - 1 || Math.abs(x) > 1 - 2 / half;
      return edge ? 2 : 3;
    }
    const sx = open ? x - 0.5 : x, lift = open ? rows * 0.1 : 0;
    const ry = (r - (bodyTop - lift)) / (bodyTop - top);
    if (ry > 0.05 || ry < -1.05) return 0;
    const d = Math.hypot(sx / 0.62, ry);
    return d > 0.72 && d < 1 ? 1 : 0;
  };

  let tick = 0;
  const render = () => {
    const open = view === "server";
    let rain = "", lock = "", k = 0;
    const flat = bytes.replace(/ /g, "");
    for (let r = 0; r < rows; r++) {
      for (let c = 0; c < cols; c++) {
        const d = drops[c], dist = d.y - r;
        const part = lockAt(c, r, open);
        // No rain behind the lock or the bottom line, so both stay readable.
        rain += !part && r < rows - 1 && dist >= 0 && dist < 9 && (c + r) % 2 === 0 ? HEX[(Math.random() * 16) | 0] : " ";
        const key = r * 1000 + c;
        if (open && part === 3) {
          lock += " "; // opened: the inside is cleared for what the server reads
        } else if (scramble.has(key)) {
          lock += part ? "#@%&*+"[(Math.random() * 6) | 0] : " ";
        } else if (part) {
          lock += flat[(k++ + tick) % flat.length];
        } else lock += " ";
      }
      rain += "\n"; lock += "\n";
    }
    // Open: write what the server reads, into the lock's body.
    if (open) {
      const L = lock.split("\n");
      SERVER_LINES.forEach((s, i) => {
        const r = Math.floor(rows * 0.5) + 1 + Math.round(i * (rows * 0.33) / SERVER_LINES.length);
        if (r >= rows - 1) return;
        const start = Math.max(1, Math.floor(cols / 2 - s.length / 2));
        L[r] = L[r].slice(0, start) + s + L[r].slice(start + s.length);
      });
      lock = L.join("\n");
    }
    const footer = open ? "  SOS from member, verified by its signature" : "  " + bytes;
    const R = lock.split("\n");
    R[rows - 1] = footer.padEnd(cols).slice(0, cols);
    lockEl.textContent = R.join("\n");
    rainEl.textContent = rain;
  };

  if (reduced) { render(); return; }
  let acc = 0;
  whileVisible(root, (t, dt) => {
    acc += dt;
    if (acc < 1 / 18) return;
    acc = 0; tick++;
    drops.forEach((d) => { d.y += d.v * 2; if (d.y - 9 > rows) { d.y = -Math.random() * 10; d.v = 0.15 + Math.random() * 0.5; } });
    scramble.forEach((v, key) => (v <= 1 ? scramble.delete(key) : scramble.set(key, v - 1)));
    if (tick % 40 === 0) bytes = packet().join(" ");
    render();
  });
}
