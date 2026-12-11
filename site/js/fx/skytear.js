// Sky tear: the page's one big moment. Scrolling splits the night along a jagged, glowing seam; light pours
// through and the guardian angel streams out of the crack as particles.
import { angelParticles } from "./particles.js";
import { geom, progress, reduced, rng, smooth, span, whileVisible } from "../util.js";

function drawNight(canvas) {
  const w = canvas.width = canvas.clientWidth, h = canvas.height = canvas.clientHeight;
  const c = canvas.getContext("2d");
  const g = c.createLinearGradient(0, 0, 0, h);
  g.addColorStop(0, "#03010A"); g.addColorStop(0.7, "#0D0330"); g.addColorStop(1, "#1E0A4C");
  c.fillStyle = g; c.fillRect(0, 0, w, h);
  // A faint violet haze, then stars. Same seed for both halves, so the sky lines up across the seam.
  const r = rng(99);
  for (let i = 0; i < 5; i++) {
    const cx = r() * w, cy = r() * h * 0.7, rad = (0.2 + r() * 0.35) * Math.max(w, h);
    const n = c.createRadialGradient(cx, cy, 0, cx, cy, rad);
    n.addColorStop(0, "rgba(108, 40, 170, 0.18)"); n.addColorStop(1, "rgba(108, 40, 170, 0)");
    c.fillStyle = n; c.fillRect(0, 0, w, h);
  }
  const stars = Math.round(w * h / 2600);
  for (let i = 0; i < stars; i++) {
    const s = r() * 1.5 + 0.3;
    c.globalAlpha = 0.25 + r() * 0.75;
    c.fillStyle = r() < 0.1 ? "#FFE7A3" : "#FFFFFF";
    c.beginPath(); c.arc(r() * w, r() * h, s, 0, Math.PI * 2); c.fill();
  }
  c.globalAlpha = 1;
}

export function skyTear(stage) {
  const section = stage.closest(".tear");
  const halves = [...stage.querySelectorAll(".half")];
  const lines = [...stage.querySelectorAll(".night-line")];
  const copy = stage.querySelector(".heaven-copy");
  const angel = angelParticles(stage.querySelector(".angel"), stage);
  // Where the sticky stage sits on screen, from the cached section box (no layout read).
  const stageTop = () => {
    const g = geom(section), top = g.top - scrollY;
    return top > 0 ? top : Math.min(0, top + g.height - innerHeight);
  };

  if (reduced) {
    // No tear and no scroll-driven motion: the angel simply stands, formed, behind the text.
    whileVisible(stage, () => angel(1, stageTop()));
    return;
  }

  // The jagged line of the tear, top to bottom, in percent of the stage.
  const r = rng(5), pts = [];
  for (let i = 0; i <= 28; i++) pts.push([50 + (r() - 0.5) * (i % 2 ? 10 : 4) + Math.sin(i * 0.8) * 2.5, (i * 100) / 28]);
  const edge = pts.map(([x, y]) => `${x.toFixed(2)}% ${y.toFixed(2)}%`).join(", ");
  halves[0].querySelector(".sky").style.clipPath = `polygon(0% 0%, ${edge}, 0% 100%)`;
  halves[1].querySelector(".sky").style.clipPath = `polygon(100% 0%, ${edge}, 100% 100%)`;
  const line = pts.map(([x, y]) => `${x.toFixed(2)},${y.toFixed(2)}`).join(" ");
  halves.forEach((h) => h.querySelector("polyline").setAttribute("points", line));

  const paint = () => halves.forEach((h) => drawNight(h.querySelector("canvas")));
  paint();
  addEventListener("resize", paint);

  let lastP = -1;
  whileVisible(section, (t) => {
    const p = progress(section);
    // Not scrolling: leave the page alone and only let the angel settle (it stops drawing once still).
    if (p === lastP) { angel(smooth(span(p, 0.4, 0.82)), stageTop()); return; }
    lastP = p;
    lines[0].style.opacity = span(p, 0.02, 0.1) * (1 - span(p, 0.26, 0.33));
    lines[1].style.opacity = span(p, 0.11, 0.19) * (1 - span(p, 0.3, 0.37));
    lines.forEach((l) => { l.style.translate = `0 ${(1 - +l.style.opacity) * 20}px`; });

    const tear = smooth(span(p, 0.3, 0.8));
    const gap = tear * innerWidth * 0.62;
    // Scaled up a little as they turn, so the halves' outer edges never come into view.
    const grow = 1 + tear * 0.14;
    halves[0].style.transform = `translateX(${-gap / 2}px) rotate(${-tear * 5}deg) scale(${grow})`;
    halves[1].style.transform = `translateX(${gap / 2}px) rotate(${tear * 5}deg) scale(${grow})`;
    // The seam glows hottest the instant it splits, then cools as the halves part.
    stage.style.setProperty("--seam", (span(p, 0.27, 0.32) * (1 - tear * 0.6)).toFixed(3));

    angel(smooth(span(p, 0.4, 0.82)), stageTop());
    const c = span(p, 0.78, 0.9);
    copy.style.opacity = c;
    copy.style.translate = `0 ${(1 - c) * 30}px`;
  });
}
