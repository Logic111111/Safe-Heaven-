// Spiral gallery: twelve features on a 3D helix that turns as you scroll, or as you drag it.
import { clamp, progress, reduced, whileVisible } from "../util.js";

export function spiral(root) {
  const section = root.closest(".features");
  if (reduced) { section.classList.add("flat"); return; }
  const cards = [...root.querySelectorAll(".card")];
  const helix = root.querySelector(".helix");
  const STEP = 360 / cards.length;
  let drag = 0, vel = 0, down = null;

  root.addEventListener("pointerdown", (e) => { down = { x: e.clientX, drag }; root.setPointerCapture(e.pointerId); vel = 0; });
  root.addEventListener("pointermove", (e) => {
    if (!down) return;
    const next = down.drag + (e.clientX - down.x) * 0.35;
    vel = next - drag;
    drag = next;
  });
  const up = () => { down = null; };
  root.addEventListener("pointerup", up);
  root.addEventListener("pointercancel", up);

  whileVisible(section, () => {
    if (!down) { drag += vel; vel *= 0.92; }
    // Wide enough that neighbouring cards on the circle never cut through each other.
    const R = 1.12 * cards[0].offsetWidth / (2 * Math.sin((STEP * Math.PI) / 360));
    const V = clamp(innerHeight * 0.06, 34, 60);
    const rot = -progress(section) * 360 * 1.15 + drag;
    cards.forEach((card, i) => {
      let k = i + rot / STEP; // 0 = facing you
      k = ((k % cards.length) + cards.length * 1.5) % cards.length - cards.length / 2;
      const a = k * STEP;
      const facing = Math.cos((a * Math.PI) / 180);
      card.style.transform = `translateY(${(k * V).toFixed(1)}px) rotateY(${a.toFixed(2)}deg) translateZ(${R.toFixed(0)}px) scale(${(0.86 + 0.14 * Math.max(0, facing)).toFixed(3)})`;
      card.style.opacity = clamp(0.15 + facing * 0.85, 0, 1).toFixed(3);
      card.style.zIndex = String(Math.round(facing * 100) + 100);
    });
    // Pushed back by the radius, so the card facing you shows at its own size instead of up against the lens.
    helix.style.transform = `translateZ(${(-R).toFixed(0)}px) rotateX(-8deg)`;
  });
}
