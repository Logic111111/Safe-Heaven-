// Before / after hero: drag across the street. The headline widens from cramped to open as more of the safe
// side shows, and the dark side wavers under a liquid distortion.
import { cityScene } from "./scene.js";
import { liquid } from "./liquid.js";
import { clamp, reduced, weak, whileVisible } from "../util.js";

export function beforeAfter(root) {
  const hero = root.closest(".hero");
  const before = root.querySelector(".ba-before");
  before.innerHTML = cityScene(false);
  root.querySelector(".ba-after").innerHTML = cityScene(true);
  const input = root.querySelector("input");
  const tagB = root.querySelector(".ba-tag-before");
  const tagA = root.querySelector(".ba-tag-after");

  const set = (v) => {
    v = clamp(v, 0, 100);
    root.style.setProperty("--split", v + "%");
    input.value = Math.round(v);
    hero.style.setProperty("--wdth", (66 + (1 - v / 100) * 56).toFixed(1) + "%");
    tagB.style.opacity = v < 20 ? 0 : 1;
    tagA.style.opacity = v > 80 ? 0 : 1;
  };

  // One page-load moment: the safe side sweeps in from the right, then stops halfway for her to take over.
  let intro = reduced ? null : { from: 94, to: 48, start: performance.now() + 350, dur: 1700 };
  set(reduced ? 50 : 94);
  if (intro) {
    const step = (now) => {
      if (!intro) return;
      const k = clamp((now - intro.start) / intro.dur);
      set(intro.from + (intro.to - intro.from) * (1 - Math.pow(1 - k, 4)));
      if (k < 1) requestAnimationFrame(step); else intro = null;
    };
    requestAnimationFrame(step);
  }

  let dragging = false;
  const fromPointer = (e) => {
    const r = root.getBoundingClientRect();
    set(((e.clientX - r.left) / r.width) * 100);
  };
  root.addEventListener("pointerdown", (e) => {
    intro = null;
    dragging = true;
    root.setPointerCapture(e.pointerId);
    fromPointer(e);
  });
  root.addEventListener("pointermove", (e) => { if (dragging) fromPointer(e); });
  const stop = () => { dragging = false; };
  root.addEventListener("pointerup", stop);
  root.addEventListener("pointercancel", stop);
  input.addEventListener("input", () => { intro = null; set(+input.value); });

  // The shimmer costs a full-screen filter pass, so budget phones and reduced motion get the still version.
  if (reduced || weak) {
    before.style.filter = "saturate(0.35) brightness(0.62)";
    return;
  }
  const shimmer = liquid(document.getElementById("liquid-hero"));
  whileVisible(root, (t) => shimmer.frame(t, 9));
}
