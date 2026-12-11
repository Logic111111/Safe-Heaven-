// Image accordion: the five routes an SOS takes. Opening a route ripples its photo with a liquid distortion.
import { cloneFilter, liquid } from "./liquid.js";
import { finePointer, reduced, weak, whileVisible } from "../util.js";

export function accordion(root) {
  const panels = [...root.querySelectorAll(".panel")];
  // Displacement over large photos is heavy: budget phones and reduced motion keep the photos still.
  const fx = !(reduced || weak);
  const ripples = panels.map((panel, i) => {
    const img = panel.querySelector("img");
    if (!fx) { img.style.filter = "none"; return null; }
    const f = cloneFilter("liquid", `liquid-${i}`);
    img.style.filter = `url(#liquid-${i})`;
    return liquid(f);
  });
  let now = 0;

  const open = (panel) => {
    if (panel.classList.contains("is-open")) return;
    panels.forEach((p) => {
      const on = p === panel;
      p.classList.toggle("is-open", on);
      p.querySelector(".panel-head").setAttribute("aria-expanded", String(on));
    });
    ripples[panels.indexOf(panel)]?.kick(now);
  };

  panels.forEach((panel) => {
    panel.querySelector(".panel-head").addEventListener("click", () => open(panel));
    if (finePointer) {
      let timer = 0;
      panel.addEventListener("pointerenter", () => { timer = setTimeout(() => open(panel), 140); });
      panel.addEventListener("pointerleave", () => clearTimeout(timer));
    }
  });

  if (fx) whileVisible(root, (t) => { now = t; ripples.forEach((r) => r.frame(t, 0)); });
}
