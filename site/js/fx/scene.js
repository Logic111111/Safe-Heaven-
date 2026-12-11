// The night street in Colombo, drawn in SVG: Lotus Tower, a tuk-tuk, street lamps, a woman with her phone, and a
// shop that is a safe haven. The hero draws it twice (without and with Safe Heaven); the parallax uses its layers.
// Both versions draw from the same seeded random numbers in the same order, so their buildings line up exactly.
import { rng } from "../util.js";

const W = 1600, H = 900;

const pal = (after) => after
  ? { skyTop: "#0A0220", skyMid: "#251070", skyLow: "#6A2390", far: "#1D0A55", mid: "#13053F", ground: "#0C0328", trim: "#C65BFF", lit: 0.34 }
  : { skyTop: "#04010C", skyMid: "#0C0329", skyLow: "#1B0A3A", far: "#0D0430", mid: "#080120", ground: "#05010F", trim: "#2A1356", lit: 0.07 };

function defs(id, p) {
  return `<defs>
    <linearGradient id="sky${id}" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="${p.skyTop}"/><stop offset="0.6" stop-color="${p.skyMid}"/><stop offset="1" stop-color="${p.skyLow}"/>
    </linearGradient>
    <linearGradient id="cone${id}" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#FFD98A" stop-opacity="0.55"/><stop offset="1" stop-color="#FFD98A" stop-opacity="0"/>
    </linearGradient>
    <radialGradient id="glow${id}"><stop offset="0" stop-color="#C65BFF" stop-opacity="0.9"/><stop offset="1" stop-color="#C65BFF" stop-opacity="0"/></radialGradient>
    <radialGradient id="warn${id}"><stop offset="0" stop-color="#FF3D6E" stop-opacity="0.7"/><stop offset="1" stop-color="#FF3D6E" stop-opacity="0"/></radialGradient>
    <radialGradient id="gold${id}"><stop offset="0" stop-color="#F6C445" stop-opacity="0.85"/><stop offset="1" stop-color="#F6C445" stop-opacity="0"/></radialGradient>
    <mask id="moon${id}"><circle cx="1340" cy="150" r="46" fill="#fff"/><circle cx="1360" cy="136" r="44" fill="#000"/></mask>
  </defs>`;
}

export function skyLayer(after, id = "") {
  const p = pal(after), r = rng(11);
  let stars = "";
  for (let i = 0; i < 110; i++) {
    const x = r() * W, y = r() * 560, s = 0.5 + r() * 1.6, o = 0.25 + r() * 0.75, tw = r() < 0.18;
    stars += `<circle cx="${x.toFixed(1)}" cy="${y.toFixed(1)}" r="${s.toFixed(2)}" fill="#fff" opacity="${(after ? o : o * 0.55).toFixed(2)}"${tw && after ? ` class="twinkle" style="animation-delay:${(r() * 4).toFixed(2)}s"` : ""}/>`;
  }
  return `<rect width="${W}" height="${H}" fill="url(#sky${id})"/>${stars}
    <circle cx="1340" cy="150" r="46" fill="${after ? "#FBEAB8" : "#8C8270"}" mask="url(#moon${id})"/>`;
}

function lotusTower(after) {
  const body = after ? "#2A1270" : "#100535", light = after ? "#F6C445" : "#3A2A50";
  return `<g>
    <polygon points="1066,705 1094,705 1088,335 1072,335" fill="${body}"/>
    <path d="M1036,336 C1032,292 1054,262 1080,248 C1106,262 1128,292 1124,336 Z" fill="${body}"/>
    <path d="M1048,334 C1050,300 1064,276 1080,264 M1112,334 C1110,300 1096,276 1080,264" stroke="${after ? "#C65BFF" : "#1E0E40"}" stroke-width="3" fill="none"/>
    <rect x="1075" y="206" width="10" height="44" fill="${body}"/>
    <polygon points="1077,207 1083,207 1080,112" fill="${body}"/>
    <circle cx="1080" cy="114" r="3.5" fill="${after ? "#FF3D6E" : "#3A1020"}"/>
    ${[300, 312, 324].map((y) => `<line x1="1046" y1="${y}" x2="1114" y2="${y}" stroke="${light}" stroke-width="1.5" opacity="${after ? 0.75 : 0.25}"/>`).join("")}
  </g>`;
}

export function farLayer(after) {
  const p = pal(after), r = rng(23);
  let s = "";
  for (let x = -20; x < W;) {
    const w = 60 + r() * 90, h = 110 + r() * 170, lit = r();
    if (!(x > 1020 && x < 1140)) s += `<rect x="${x.toFixed(0)}" y="${(705 - h).toFixed(0)}" width="${w.toFixed(0)}" height="${h.toFixed(0)}" fill="${p.far}"/>`;
    if (lit < p.lit * 1.5) s += `<rect x="${(x + w * 0.3).toFixed(0)}" y="${(705 - h * 0.7).toFixed(0)}" width="5" height="7" fill="#F6C445" opacity="0.5"/>`;
    x += w + 4 + r() * 18;
  }
  return lotusTower(after) + s;
}

export function midLayer(after, id = "") {
  const p = pal(after), r = rng(37);
  let s = "";
  for (let x = -30; x < 1180;) {
    const w = 100 + r() * 90, h = 150 + r() * 190;
    s += `<rect x="${x.toFixed(0)}" y="${(770 - h).toFixed(0)}" width="${w.toFixed(0)}" height="${h.toFixed(0)}" fill="${p.mid}"/>`;
    for (let wy = 770 - h + 18; wy < 740; wy += 26) {
      for (let wx = x + 12; wx < x + w - 14; wx += 22) {
        const v = r();
        if (v < p.lit) s += `<rect x="${wx.toFixed(0)}" y="${wy.toFixed(0)}" width="10" height="13" fill="#F6C445" opacity="${(0.35 + v).toFixed(2)}"/>`;
      }
    }
    x += w + 6;
  }
  // The shop on the right: a safe haven once Safe Heaven is on.
  const shopLight = after ? "#FFD98A" : "#2A1A40";
  s += `<g>
    <rect x="1190" y="600" width="250" height="170" fill="${after ? "#1E0A55" : "#0B0226"}"/>
    <path d="M1180,640 L1450,640 L1436,672 L1194,672 Z" fill="${after ? "#3A1490" : "#120533"}"/>
    ${[0, 1, 2, 3, 4, 5].map((i) => `<path d="M${1194 + i * 41},672 l20,0 l-4,10 l-12,0 Z" fill="${after ? "#F6C445" : "#2A1A40"}" opacity="0.9"/>`).join("")}
    <rect x="1210" y="690" width="140" height="70" fill="${shopLight}" opacity="${after ? 0.85 : 0.35}"/>
    <rect x="1366" y="690" width="54" height="80" fill="${after ? "#2C0F78" : "#080120"}"/>
  </g>`;
  if (after) {
    s += `<g class="haven-badge">
      <circle cx="1315" cy="585" r="70" fill="url(#gold${id})" class="breathe"/>
      <path d="M1315,560 L1335,568 L1335,588 C1335,601 1325,610 1315,614 C1305,610 1295,601 1295,588 L1295,568 Z" fill="#F6C445"/>
      <path d="M1305,587 l7,7 l13,-14" stroke="#150347" stroke-width="4" fill="none" stroke-linecap="round" stroke-linejoin="round"/>
    </g>`;
  }
  return s;
}

function person(x, y, s, fill, trim, phone) {
  return `<g transform="translate(${x} ${y}) scale(${s})">
    <circle cx="0" cy="0" r="13" fill="${fill}" stroke="${trim}" stroke-width="1.5"/>
    <circle cx="-10" cy="-6" r="7" fill="${fill}"/>
    <path d="M-12,16 Q0,10 12,16 L21,72 Q0,80 -21,72 Z" fill="${fill}" stroke="${trim}" stroke-width="1.5"/>
    <path d="M-6,74 L-14,124 M7,74 L19,121" stroke="${fill}" stroke-width="7" stroke-linecap="round"/>
    ${phone ? `<path d="M10,24 L25,6" stroke="${fill}" stroke-width="6" stroke-linecap="round"/><rect x="22" y="-10" width="10" height="17" rx="2" fill="${phone}"/>` : ""}
  </g>`;
}

function tukTuk(after, id) {
  const body = after ? "#14064A" : "#07011A", trim = after ? "#C65BFF" : "#1A0B38";
  return `<g transform="translate(110 696)">
    <path d="M0,62 L8,22 Q12,6 30,4 L150,4 Q176,6 182,26 L188,62 Q190,70 182,72 L6,72 Q-2,70 0,62 Z" fill="${body}" stroke="${trim}" stroke-width="2"/>
    <path d="M16,26 L28,12 L72,12 L72,42 L16,42 Z" fill="${after ? "#3A1490" : "#0B0226"}"/>
    <path d="M84,12 L150,12 Q166,14 170,30 L170,42 L84,42 Z" fill="${after ? "#2C0F78" : "#0B0226"}"/>
    <circle cx="30" cy="76" r="14" fill="#020008" stroke="${trim}" stroke-width="2"/>
    <circle cx="162" cy="76" r="14" fill="#020008" stroke="${trim}" stroke-width="2"/>
    <circle cx="5" cy="50" r="5" fill="${after ? "#FFE7A3" : "#3A2A30"}"/>
    ${after ? `<path d="M2,50 L-120,28 L-120,74 Z" fill="url(#cone${id})" opacity="0.5"/>` : ""}
  </g>`;
}

function lamp(x, lit, id) {
  return `<g>
    ${lit ? `<polygon points="${x - 12},590 ${x - 110},772 ${x + 110},772 ${x + 12},590" fill="url(#cone${id})" opacity="${lit}"/>` : ""}
    <rect x="${x - 3}" y="560" width="6" height="212" fill="#1A0A44"/>
    <path d="M${x},562 Q${x + 4},548 ${x + 22},548" stroke="#1A0A44" stroke-width="5" fill="none"/>
    <rect x="${x + 14}" y="546" width="22" height="8" rx="3" fill="${lit ? "#FFE7A3" : "#1A0A44"}"/>
  </g>`;
}

export function streetLayer(after, id = "") {
  const p = pal(after);
  const herPhone = after ? "#E9B8FF" : "#FF3D6E";
  let s = `<rect x="0" y="770" width="${W}" height="130" fill="${p.ground}"/>
    <rect x="0" y="770" width="${W}" height="4" fill="${after ? "#2C0F78" : "#100535"}"/>
    ${Array.from({ length: 14 }, (_, i) => `<rect x="${i * 120 + 20}" y="846" width="60" height="5" fill="${after ? "#3A1E7A" : "#140840"}"/>`).join("")}
    ${lamp(210, after ? 1 : 0.35, id)}${lamp(760, after ? 1 : 0, id)}${lamp(1520, after ? 1 : 0.2, id)}
    ${tukTuk(after, id)}`;
  // Her phone's glow: rose with no signal, orchid once her SOS is out.
  s += `<circle cx="868" cy="632" r="${after ? 60 : 40}" fill="url(#${after ? "glow" : "warn"}${id})"/>`;
  s += person(845, 642, 1.05, after ? "#0B0225" : "#05010F", after ? p.trim : "#1A0B38", herPhone);
  s += person(470, 690, 0.62, "#0A0222", after ? "#3A1E7A" : "#120533", after ? "#F6C445" : null);
  s += person(1235, 682, 0.66, "#0A0222", after ? "#3A1E7A" : "#120533", after ? "#F6C445" : null);
  s += person(1560, 700, 0.55, "#0A0222", after ? "#3A1E7A" : "#120533", after ? "#F6C445" : null);
  if (!after) {
    // No service: crossed-out signal bars beside her phone.
    s += `<g transform="translate(892 586)" opacity="0.95">
      ${[0, 1, 2, 3].map((i) => `<rect x="${i * 7}" y="${18 - i * 5}" width="4" height="${4 + i * 5}" fill="#5A4A70"/>`).join("")}
      <path d="M-3,-2 L28,26 M28,-2 L-3,26" stroke="#FF3D6E" stroke-width="3" stroke-linecap="round"/>
    </g>`;
  } else {
    // A volunteer on the way, with a small halo, like the angel in the logo.
    s += `<ellipse cx="640" cy="664" rx="16" ry="5" fill="none" stroke="#F6C445" stroke-width="3" class="breathe"/>`;
    s += person(640, 684, 0.72, "#0A0222", "#F6C445", null);
    // Her SOS rippling out, and the hops it takes.
    s += [0, 0.85, 1.7].map((d) => `<circle cx="872" cy="628" r="150" fill="none" stroke="#C65BFF" stroke-width="2.5" class="pulse" style="animation-delay:${d}s"/>`).join("");
    s += [[875, 620, 484, 650], [875, 620, 1252, 642], [875, 620, 1315, 590], [875, 620, 1572, 664], [875, 620, 640, 650]]
      .map(([a, b, c, d]) => `<path d="M${a},${b} Q${(a + c) / 2},${Math.min(b, d) - 90} ${c},${d}" stroke="#F6C445" stroke-width="2" fill="none" class="dash"/>`).join("");
    // The internet route: up to Safe Heaven, a point of light clear of the moon.
    s += `<path d="M875,615 C910,400 1260,240 1500,96" stroke="#F6C445" stroke-width="2" fill="none" class="dash" opacity="0.8"/>
      <circle cx="1500" cy="96" r="9" fill="#FFE7A3" class="breathe"/>`;
  }
  return s;
}

/** The whole street in one SVG (the hero's two layers). */
export function cityScene(after) {
  const id = after ? "a" : "b";
  return `<svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="xMidYMax slice" xmlns="http://www.w3.org/2000/svg">
    ${defs(id, pal(after))}
    ${skyLayer(after, id)}${farLayer(after)}${midLayer(after, id)}${streetLayer(after, id)}
  </svg>`;
}

/** One parallax layer as its own SVG; all share the "after" look. */
export function layerSvg(kind) {
  const id = "p" + kind;
  const inner = { sky: skyLayer(true, id), far: farLayer(true), mid: midLayer(true, id), street: streetLayer(true, id) }[kind];
  return `<svg viewBox="0 0 ${W} ${H}" preserveAspectRatio="xMidYMax slice" xmlns="http://www.w3.org/2000/svg">${defs(id, pal(true))}${inner}</svg>`;
}
