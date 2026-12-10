// Shared helpers for the effects.
export const reduced = matchMedia("(prefers-reduced-motion: reduce)").matches;
// Budget phones (the main audience) get lighter versions of the heavy effects.
export const weak = (navigator.hardwareConcurrency || 4) <= 4 || (navigator.deviceMemory || 4) <= 4 || innerWidth < 700;
export const finePointer = matchMedia("(pointer: fine)").matches;

export const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v));
export const lerp = (a, b, t) => a + (b - a) * t;
export const smooth = (t) => t * t * (3 - 2 * t);
/** 0..1 over the part of [from, to] that t has covered. */
export const span = (t, from, to) => clamp((t - from) / (to - from));

/** Seeded random numbers, so a scene draws the same every time (both halves of the torn sky must match). */
export function rng(seed) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6D2B79F5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

// Page positions of the elements the effects follow, measured only when the layout changes. Measuring them every
// frame forced the browser to redo the whole page's layout each frame: the stutter in the sky tear.
const geometry = new Map();
const measure = () => geometry.forEach((g, el) => {
  const r = el.getBoundingClientRect();
  g.top = r.top + scrollY; g.left = r.left + scrollX; g.width = r.width; g.height = r.height;
});
new ResizeObserver(measure).observe(document.documentElement);
addEventListener("load", measure);

/** An element's cached page box: { top, left, width, height } in page (not viewport) coordinates. */
export function geom(el) {
  let g = geometry.get(el);
  if (!g) { g = {}; geometry.set(el, g); measure(); }
  return g;
}

/** How far the page has scrolled through a tall "sticky" section: 0 at its top, 1 at its end. */
export function progress(section) {
  const g = geom(section);
  const room = g.height - innerHeight;
  return room <= 0 ? 0 : clamp((scrollY - g.top) / room);
}

/**
 * Runs frame(t, dt) every animation frame, but only while el is on screen (an off-screen canvas costs battery
 * for nothing). Returns a function that stops it for good.
 */
export function whileVisible(el, frame, margin = "100px") {
  let raf = 0, last = 0, on = false;
  const tick = (t) => {
    const dt = Math.min(0.05, (t - (last || t)) / 1000);
    last = t;
    frame(t / 1000, dt);
    if (on) raf = requestAnimationFrame(tick);
  };
  const io = new IntersectionObserver(([e]) => {
    if (e.isIntersecting && !on) { on = true; last = 0; raf = requestAnimationFrame(tick); }
    else if (!e.isIntersecting && on) { on = false; cancelAnimationFrame(raf); }
  }, { rootMargin: margin });
  io.observe(el);
  return () => { on = false; cancelAnimationFrame(raf); io.disconnect(); };
}

/** A canvas sized to its CSS box at a capped pixel ratio; returns its 2D context. Call again after a resize. */
export function fitCanvas(canvas, maxRatio = weak ? 1 : 1.75) {
  const r = Math.min(devicePixelRatio || 1, maxRatio);
  const w = Math.max(1, Math.round(canvas.clientWidth * r));
  const h = Math.max(1, Math.round(canvas.clientHeight * r));
  if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; }
  const ctx = canvas.getContext("2d");
  ctx.setTransform(r, 0, 0, r, 0, 0);
  return { ctx, w: canvas.clientWidth, h: canvas.clientHeight, ratio: r };
}

export const svgNS = "http://www.w3.org/2000/svg";
