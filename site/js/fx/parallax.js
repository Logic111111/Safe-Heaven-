// 3D parallax: the same street, split into depth layers with floating pins for everyone who answers. It tilts
// toward the pointer and drifts with the scroll, so the city has real depth.
import { layerSvg } from "./scene.js";
import { finePointer, reduced, whileVisible } from "../util.js";

const P = 900; // must match the CSS perspective
const LAYERS = [["sky", -520], ["far", -300], ["mid", -140], ["street", 0]];
const PINS = [
  { label: "Police post, 600 m", x: 14, y: 52, z: 40 },
  { label: "Pharmacy, open", x: 34, y: 60, z: 90, cls: "p-orchid" },
  { label: "Safe haven shop", x: 82, y: 69, z: 150 },
  { label: "Volunteer on the way", x: 40, y: 74, z: 200, cls: "p-orchid" },
  { label: "You", x: 53, y: 70, z: 240, cls: "p-rose" },
];

export function parallax(root) {
  const stage = root.querySelector(".plx-stage");
  const section = root.closest("section");
  const layers = LAYERS.map(([kind, z]) => {
    const el = document.createElement("div");
    el.className = "plx-layer";
    el.innerHTML = layerSvg(kind);
    // Pushed back by z, so scaled up by (P - z) / P to still fill the frame.
    el.style.transform = `translateZ(${z}px) scale(${((P - z) / P).toFixed(3)})`;
    stage.appendChild(el);
    return { el, z };
  });
  PINS.forEach((p, i) => {
    const el = document.createElement("div");
    el.className = `pin ${p.cls || ""}`;
    el.style.cssText = `left:${p.x}%;top:${p.y}%;transform:translateZ(${p.z}px);animation-delay:${i * 0.6}s`;
    el.innerHTML = `<b>${p.label}</b><i></i>`;
    stage.appendChild(el);
  });
  if (reduced) return;

  let tx = 0, ty = 0, cx = 0, cy = 0;
  if (finePointer) {
    section.addEventListener("pointermove", (e) => {
      const r = section.getBoundingClientRect();
      tx = (e.clientX - r.left) / r.width - 0.5;
      ty = (e.clientY - r.top) / r.height - 0.5;
    });
    section.addEventListener("pointerleave", () => { tx = ty = 0; });
  }
  whileVisible(root, () => {
    const r = section.getBoundingClientRect();
    const s = (r.top + r.height / 2 - innerHeight / 2) / innerHeight; // -1..1 as it passes the middle
    cx += (tx - cx) * 0.08; cy += (ty - cy) * 0.08;
    stage.style.transform = `rotateY(${(cx * 9).toFixed(2)}deg) rotateX(${(-cy * 6 + s * 4).toFixed(2)}deg) translateY(${(s * 40).toFixed(1)}px)`;
    layers.forEach(({ el, z }) => {
      el.style.translate = `0 ${(s * (z / 6)).toFixed(1)}px`;
    });
  });
}
