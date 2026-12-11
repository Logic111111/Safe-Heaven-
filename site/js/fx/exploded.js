// Exploded view: SafeBand comes apart layer by layer as you scroll, each part labelled where it floats.
// Drawn from the real build: ESP32-C3 SuperMini, a push button, a vibration motor, the status LED, USB-C power.
import { clamp, progress, reduced, smooth, span, svgNS, whileVisible } from "../util.js";

const GOLD = "#F6C445";
// [width, height, resting height, sideways offset, SVG]
const PARTS = [
  [52, 52, 46, 0, `<defs><radialGradient id="cap" cx="40%" cy="35%"><stop offset="0" stop-color="#FFF1C2"/><stop offset="0.5" stop-color="${GOLD}"/><stop offset="1" stop-color="#9C6E10"/></radialGradient></defs>
    <circle cx="26" cy="26" r="25" fill="#5A3E08"/><circle cx="26" cy="26" r="20" fill="url(#cap)"/><text x="26" y="30" font-size="11" font-weight="700" text-anchor="middle" fill="#3A2400" font-family="Archivo, sans-serif">SOS</text>`],
  [176, 128, 34, 0, `<defs><linearGradient id="shell" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#4A1AA8"/><stop offset="1" stop-color="#1C0752"/></linearGradient></defs>
    <rect x="1" y="1" width="174" height="126" rx="44" fill="url(#shell)" stroke="#C65BFF" stroke-width="1.5"/><circle cx="88" cy="64" r="29" fill="#12033A" stroke="#C65BFF" stroke-opacity="0.6"/>`],
  [118, 68, 22, 0, `<rect x="1" y="1" width="116" height="66" rx="5" fill="#0E0E2E" stroke="#3A3A7A"/>
    <rect x="44" y="18" width="32" height="32" rx="3" fill="#2C2C5A"/><text x="60" y="38" font-size="8" text-anchor="middle" fill="#9A93C8" font-family="JetBrains Mono, monospace">C3</text>
    ${Array.from({ length: 8 }, (_, i) => `<circle cx="${16 + i * 12}" cy="7" r="2.2" fill="${GOLD}"/><circle cx="${16 + i * 12}" cy="61" r="2.2" fill="${GOLD}"/>`).join("")}
    <path d="M96,16 l6,0 l0,8 l-6,0 l0,8 l6,0 l0,8 l-6,0" stroke="${GOLD}" stroke-width="2" fill="none"/>
    <rect x="0" y="25" width="10" height="18" rx="2" fill="#C9C9DD"/>`],
  [48, 48, 16, 22, `<line x1="10" y1="24" x2="-22" y2="16" stroke="#FF3D6E" stroke-width="2"/><line x1="10" y1="28" x2="-22" y2="30" stroke="#C65BFF" stroke-width="2"/>
    <circle cx="26" cy="26" r="20" fill="#7E7E9E"/><circle cx="26" cy="26" r="14" fill="#A8A8C4"/><circle cx="26" cy="26" r="5" fill="#5E5E7E"/>`],
  [26, 26, 14, -34, `<circle cx="13" cy="13" r="12" fill="#C65BFF" opacity="0.35"/><rect x="8" y="8" width="10" height="10" rx="2" fill="#E9B8FF"/>`],
  [140, 26, 8, -118, `<rect x="0" y="9" width="104" height="8" rx="4" fill="#2A1A55"/><rect x="100" y="5" width="30" height="16" rx="4" fill="#C9C9DD"/><rect x="128" y="9" width="10" height="8" rx="2" fill="#8A8AA8"/>`],
  [460, 132, 0, 0, `<rect x="0" y="22" width="460" height="88" rx="44" fill="#24104F" stroke="#3A1E7A"/>
    ${Array.from({ length: 6 }, (_, i) => `<circle cx="${36 + i * 22}" cy="66" r="5" fill="#140733"/>`).join("")}
    <rect x="142" y="2" width="176" height="128" rx="46" fill="#1A0848" stroke="#3A1E7A" stroke-width="1.5"/>`],
];

export function exploded(stage) {
  const section = stage.closest(".band");
  const iso = stage.querySelector(".iso");
  const box = stage.querySelector(".exploded");
  const leaders = stage.querySelector(".leaders");
  const items = [...stage.querySelectorAll(".parts li")];
  const names = items.map((li) => li.querySelector("strong").textContent);

  const parts = PARTS.map(([w, h, z, dx, svg], i) => {
    const el = document.createElement("div");
    el.className = "part";
    el.style.left = `${-w / 2 + dx}px`;
    el.style.top = `${-h / 2}px`;
    el.innerHTML = `<svg width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">${svg}</svg>`;
    iso.appendChild(el);
    const tag = document.createElement("span");
    tag.className = "tag";
    tag.textContent = names[i];
    box.appendChild(tag);
    const line = document.createElementNS(svgNS, "line");
    const dot = document.createElementNS(svgNS, "circle");
    dot.setAttribute("r", "3.5");
    leaders.append(line, dot);
    return { el, z, i, tag, line, dot };
  });

  const place = (e) => {
    const size = Math.min(1.3, Math.max(0.62, innerWidth / 1150));
    iso.style.transform = `scale(${size.toFixed(3)}) rotateX(58deg) rotateZ(${(-38 + e * 16).toFixed(2)}deg)`;
    parts.forEach(({ el, z, i }) => { el.style.transform = `translateZ(${(z + e * (6 - i) * 50).toFixed(1)}px)`; });
  };

  if (reduced) { place(1); labels(1, -1); return; }

  function labels(show, active) {
    const b = box.getBoundingClientRect();
    const colX = b.width - (innerWidth < 900 ? 130 : 170);
    let lastY = -99;
    parts.map((p) => {
      const r = p.el.getBoundingClientRect();
      return { p, x: r.left + r.width / 2 - b.left, y: r.top + r.height / 2 - b.top };
    }).sort((a, c) => a.y - c.y).forEach(({ p, x, y }) => {
      const ty = Math.max(y, lastY + 30);
      lastY = ty;
      const on = active < 0 || p.i === active;
      p.tag.style.transform = `translate(${colX}px, ${ty - 12}px)`;
      p.tag.style.opacity = (show * (on ? 1 : 0.45)).toFixed(2);
      p.tag.classList.toggle("on", on && show > 0.5);
      p.line.setAttribute("x1", x.toFixed(1)); p.line.setAttribute("y1", y.toFixed(1));
      p.line.setAttribute("x2", (colX - 8).toFixed(1)); p.line.setAttribute("y2", ty.toFixed(1));
      p.line.style.opacity = (show * (on ? 0.9 : 0.3)).toFixed(2);
      p.dot.setAttribute("cx", x.toFixed(1)); p.dot.setAttribute("cy", y.toFixed(1));
      p.dot.style.opacity = show.toFixed(2);
    });
  }

  whileVisible(section, () => {
    const p = progress(section);
    const e = smooth(span(p, 0.08, 0.6));
    place(e);
    const active = clamp(Math.floor(span(p, 0.55, 0.98) * 7), 0, 6);
    items.forEach((li, i) => li.classList.toggle("on", e > 0.95 && i === active));
    labels(span(e, 0.45, 0.9), e > 0.95 ? active : -1);
  });
}
