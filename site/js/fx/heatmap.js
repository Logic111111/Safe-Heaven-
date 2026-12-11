// Heat map: a simulation of an SOS crossing a city with no network. Tap to send one; each phone that hears it
// passes it on (at most five hops, like the real app) until a phone with internet delivers it. Every relay leaves
// heat behind, so the map glows where the SOS travelled. Made-up phones only: no real people or places.
import { clamp, fitCanvas, reduced, rng, weak, whileVisible } from "../util.js";

const STOPS = [[0, [21, 6, 66, 0]], [0.18, [44, 15, 120, 150]], [0.42, [198, 91, 255, 210]], [0.66, [255, 61, 110, 230]], [0.86, [246, 196, 69, 245]], [1, [255, 244, 208, 255]]];
const palette = (() => {
  const out = new Uint8ClampedArray(256 * 4);
  for (let i = 0; i < 256; i++) {
    const t = i / 255;
    let j = 0;
    while (j < STOPS.length - 2 && t > STOPS[j + 1][0]) j++;
    const [t0, a] = STOPS[j], [t1, b] = STOPS[j + 1], k = clamp((t - t0) / (t1 - t0));
    for (let c = 0; c < 4; c++) out[i * 4 + c] = a[c] + (b[c] - a[c]) * k;
  }
  return out;
})();

export function heatmap(root) {
  const canvas = root.querySelector("canvas");
  const section = root.closest("section");
  const status = section.querySelector(".reach-status");
  const GW = 96, GH = 72;
  const heat = new Float32Array(GW * GH);
  const tiny = document.createElement("canvas");
  tiny.width = GW; tiny.height = GH;
  const tctx = tiny.getContext("2d");
  const tImg = tctx.createImageData(GW, GH);

  const r = rng(77);
  const phones = Array.from({ length: weak ? 110 : 190 }, () => ({
    x: 0.03 + r() * 0.94, y: 0.04 + r() * 0.92, online: r() < 0.16, heard: -1, hops: 0,
  }));
  let range = "normal", waves = [], sos = null, clock = 0, demoDone = false;

  section.querySelectorAll("[data-range]").forEach((b) => b.addEventListener("click", () => {
    range = b.dataset.range;
    section.querySelectorAll("[data-range]").forEach((o) => o.setAttribute("aria-pressed", String(o === b)));
    status.textContent = range === "long"
      ? "Long-range Bluetooth reaches about four times as far. Tap the map to try it."
      : "Normal Bluetooth. Tap the map to send an SOS.";
  }));

  const reach = () => (range === "long" ? 0.3 : 0.085);

  function send(fx, fy) {
    phones.forEach((p) => { p.heard = -1; p.hops = 0; });
    sos = { x: fx, y: fy, at: clock, done: false };
    waves = [{ x: fx, y: fy, at: clock, hops: 0 }];
    status.textContent = "Her phone has no network. It is calling out over Bluetooth.";
  }

  canvas.addEventListener("click", (e) => {
    const b = canvas.getBoundingClientRect();
    send((e.clientX - b.left) / b.width, (e.clientY - b.top) / b.height);
    demoDone = true;
  });

  function addHeat(fx, fy, rad) {
    const cx = fx * GW, cy = fy * GH, R = rad * GW;
    for (let gy = Math.max(0, (cy - R) | 0); gy < Math.min(GH, cy + R + 1); gy++) {
      for (let gx = Math.max(0, (cx - R) | 0); gx < Math.min(GW, cx + R + 1); gx++) {
        const d = Math.hypot(gx - cx, (gy - cy) * (GW / GH) * 0.75) / R;
        if (d < 1) heat[gy * GW + gx] = Math.min(1.4, heat[gy * GW + gx] + 0.16 * (1 - d * d));
      }
    }
  }

  function step(dt) {
    clock += dt;
    const R = reach();
    for (const w of waves) {
      if (w.fired) continue;
      if (clock - w.at < 0.55) continue;
      w.fired = true;
      addHeat(w.x, w.y, R);
      for (const p of phones) {
        if (p.heard >= 0) continue;
        if (Math.hypot(p.x - w.x, (p.y - w.y) * 0.74) > R) continue;
        p.heard = clock; p.hops = w.hops + 1;
        if (p.online) {
          if (sos && !sos.done) {
            sos.done = true;
            status.textContent = `Reached Safe Heaven after ${p.hops} ${p.hops === 1 ? "hop" : "hops"}, in about ${(clock - sos.at).toFixed(1)} s. Havens and volunteers are alerted.`;
          }
        } else if (p.hops < 5) {
          waves.push({ x: p.x, y: p.y, at: clock, hops: p.hops });
        }
      }
    }
    if (sos && !sos.done && waves.every((w) => w.fired) && clock - sos.at > 1) {
      sos.done = true;
      status.textContent = "No phone with internet in range yet. Her phone keeps calling every second, and texts Safe Heaven as soon as it has signal.";
    }
    for (let i = 0; i < heat.length; i++) heat[i] *= 0.9965;
  }

  function draw() {
    const { ctx, w, h } = fitCanvas(canvas);
    ctx.fillStyle = "#08011C";
    ctx.fillRect(0, 0, w, h);
    // Streets.
    ctx.strokeStyle = "rgba(185, 171, 227, 0.07)";
    ctx.lineWidth = 1;
    for (let i = 1; i < 12; i++) {
      ctx.beginPath(); ctx.moveTo((i / 12) * w, 0); ctx.lineTo((i / 12) * w + 30, h); ctx.stroke();
      ctx.beginPath(); ctx.moveTo(0, (i / 9) * h); ctx.lineTo(w, (i / 9) * h - 20); ctx.stroke();
    }
    // Heat.
    const d = tImg.data;
    for (let i = 0; i < heat.length; i++) {
      const v = Math.min(255, (heat[i] / 1.4) * 255) | 0;
      d[i * 4] = palette[v * 4]; d[i * 4 + 1] = palette[v * 4 + 1]; d[i * 4 + 2] = palette[v * 4 + 2]; d[i * 4 + 3] = v < 3 ? 0 : palette[v * 4 + 3];
    }
    tctx.putImageData(tImg, 0, 0);
    ctx.imageSmoothingEnabled = true;
    ctx.drawImage(tiny, 0, 0, w, h);
    // Rings of each relay.
    const R = reach();
    for (const wv of waves) {
      const k = (clock - wv.at) / 0.55;
      if (k < 0 || k > 1.6) continue;
      ctx.strokeStyle = `rgba(198, 91, 255, ${Math.max(0, 1 - k / 1.6) * 0.8})`;
      ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(wv.x * w, wv.y * h, Math.min(1, k) * R * w, 0, Math.PI * 2); ctx.stroke();
    }
    // Phones: lilac without internet, gold with it, white once they have heard her.
    for (const p of phones) {
      ctx.fillStyle = p.heard >= 0 ? "#FFF4D0" : p.online ? "#F6C445" : "rgba(185, 171, 227, 0.55)";
      ctx.beginPath(); ctx.arc(p.x * w, p.y * h, p.online ? 3.2 : 2.2, 0, Math.PI * 2); ctx.fill();
      if (p.online) { ctx.strokeStyle = "rgba(246, 196, 69, 0.45)"; ctx.beginPath(); ctx.arc(p.x * w, p.y * h, 7, 0, Math.PI * 2); ctx.stroke(); }
    }
    if (sos) {
      const pulse = 8 + Math.sin(clock * 6) * 2;
      ctx.fillStyle = "#FF3D6E";
      ctx.beginPath(); ctx.arc(sos.x * w, sos.y * h, 6, 0, Math.PI * 2); ctx.fill();
      ctx.strokeStyle = "rgba(255, 61, 110, 0.7)"; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(sos.x * w, sos.y * h, pulse, 0, Math.PI * 2); ctx.stroke();
    }
  }

  if (reduced) {
    // Show a finished run instead of animating one.
    send(0.3, 0.6);
    for (let i = 0; i < 400; i++) step(0.02);
    draw();
    canvas.addEventListener("click", () => { for (let i = 0; i < 400; i++) step(0.02); draw(); });
    return;
  }
  whileVisible(root, (t, dt) => {
    step(dt);
    // A first run on its own, so the map is not empty when she arrives.
    if (!demoDone && clock > 1.2) { demoDone = true; send(0.28, 0.62); }
    draw();
  });
}
