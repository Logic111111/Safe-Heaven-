// Particle portrait: the guardian angel from the Safe Heaven logo, rebuilt from thousands of points of light.
// They stream out of the tear in the sky as it opens, settle into the portrait, and scatter from your finger.
// Cost control: the canvas covers only the portrait (not the whole screen), and once every point has settled and
// nothing touches it, frames are skipped entirely.
import { clamp, weak } from "../util.js";

const MARGIN = 90; // room around the portrait for points to scatter into

export function angelParticles(canvas, stage) {
  const ctx = canvas.getContext("2d");
  let cw = 0, ch = 0, img = null, buf = null, big = false, posL = 0, posT = 0;
  let n = 0, x, y, vx, vy, hx, hy, sx, sy, col;
  let lastA = -1, settled = false;
  const pointer = { cx: -9999, cy: -9999 };
  const src = new Image();
  src.src = "assets/emblem.png";

  // Raw screen coordinates only; they are turned into canvas coordinates once per frame, not per event.
  stage.addEventListener("pointermove", (e) => { pointer.cx = e.clientX; pointer.cy = e.clientY; settled = false; });
  stage.addEventListener("pointerleave", () => { pointer.cx = pointer.cy = -9999; settled = false; });

  function build() {
    const W = stage.clientWidth, H = stage.clientHeight;
    if (!W || !H || !src.complete || !src.naturalWidth) return false;
    const bw = Math.min(W * 0.66, H * 0.66 * (src.naturalWidth / src.naturalHeight), 820);
    const bh = bw * src.naturalHeight / src.naturalWidth;
    const left = (W - bw) / 2 - MARGIN, top = H * 0.44 - bh / 2 - MARGIN;
    cw = Math.round(bw + MARGIN * 2); ch = Math.round(bh + MARGIN * 2);
    posL = left; posT = top;
    Object.assign(canvas.style, { left: `${left}px`, top: `${top}px`, width: `${cw}px`, height: `${ch}px` });
    canvas.width = cw; canvas.height = ch;
    img = ctx.createImageData(cw, ch);
    buf = new Uint32Array(img.data.buffer);

    const sample = document.createElement("canvas");
    sample.width = src.naturalWidth; sample.height = src.naturalHeight;
    const sctx = sample.getContext("2d", { willReadFrequently: true });
    sctx.drawImage(src, 0, 0);
    const px = sctx.getImageData(0, 0, sample.width, sample.height).data;
    const cap = weak ? 3500 : 9000;
    let gap = 3;
    while (Math.floor(bw / gap) * Math.floor(bh / gap) * 0.5 > cap) gap += 0.5;
    big = gap > 4; // sparser grids get 3x3 dots so the portrait still reads as a picture
    const pts = [];
    for (let gy = 0; gy < bh; gy += gap) {
      for (let gx = 0; gx < bw; gx += gap) {
        const i = (Math.floor(gy / bh * sample.height) * sample.width + Math.floor(gx / bw * sample.width)) * 4;
        const r = px[i], g = px[i + 1], b = px[i + 2];
        // Skip the logo's dark indigo backdrop: keep only the lit artwork.
        if (r + g + b < 170 || (b > r + 30 && b > g + 30 && r + g + b < 260)) continue;
        pts.push(gx + MARGIN, gy + MARGIN, r, g, b);
      }
    }
    n = pts.length / 5;
    x = new Float32Array(n); y = new Float32Array(n); vx = new Float32Array(n); vy = new Float32Array(n);
    hx = new Float32Array(n); hy = new Float32Array(n); sx = new Float32Array(n); sy = new Float32Array(n);
    col = new Uint32Array(n);
    for (let i = 0; i < n; i++) {
      hx[i] = pts[i * 5]; hy[i] = pts[i * 5 + 1];
      // Start inside the tear: a thin column down the middle.
      sx[i] = cw / 2 + (Math.random() - 0.5) * 24;
      sy[i] = Math.random() * ch;
      x[i] = sx[i]; y[i] = sy[i];
      col[i] = (255 << 24) | (pts[i * 5 + 4] << 16) | (pts[i * 5 + 3] << 8) | pts[i * 5 + 2];
    }
    lastA = -1; settled = false;
    return true;
  }

  let ready = false;
  src.onload = () => { ready = build(); };
  addEventListener("resize", () => { if (src.complete) ready = build(); });

  /** One frame. a: 0 = still in the tear, 1 = fully formed. stageTop: the stage's top on screen, in px. */
  return function frame(a, stageTop) {
    if (!ready) { ready = build(); if (!ready) return; }
    // From numbers we already have: reading the canvas box here would force a page layout every frame.
    const px = pointer.cx - posL, py = pointer.cy - (stageTop + posT);
    const R = weak ? 70 : 90, R2 = R * R;
    const near = px > -R && py > -R && px < cw + R && py < ch + R;
    // Everything at rest and nobody touching it: the last frame is still right.
    if (a === lastA && settled && !near) return;
    lastA = a;
    canvas.style.opacity = clamp(a * 3);
    buf.fill(0);
    if (a <= 0.001) { ctx.putImageData(img, 0, 0); settled = true; return; }
    const k = 0.035 + a * 0.05;
    let motion = 0;
    for (let i = 0; i < n; i++) {
      vx[i] += (sx[i] + (hx[i] - sx[i]) * a - x[i]) * k;
      vy[i] += (sy[i] + (hy[i] - sy[i]) * a - y[i]) * k;
      if (near) {
        const dx = x[i] - px, dy = y[i] - py, d2 = dx * dx + dy * dy;
        if (d2 < R2) {
          const f = (1 - d2 / R2) * 9 / Math.sqrt(d2 + 1);
          vx[i] += dx * f; vy[i] += dy * f;
        }
      }
      vx[i] *= 0.84; vy[i] *= 0.84;
      x[i] += vx[i]; y[i] += vy[i];
      motion += Math.abs(vx[i]) + Math.abs(vy[i]);
      const ix = x[i] | 0, iy = y[i] | 0;
      if (ix < 0 || iy < 0 || ix >= cw - 2 || iy >= ch - 2) continue;
      const o = iy * cw + ix, c = col[i];
      buf[o] = buf[o + 1] = buf[o + cw] = buf[o + cw + 1] = c;
      if (big) buf[o + 2] = buf[o + cw + 2] = buf[o + 2 * cw] = buf[o + 2 * cw + 1] = buf[o + 2 * cw + 2] = c;
    }
    ctx.putImageData(img, 0, 0);
    settled = motion < n * 0.01;
  };
}
