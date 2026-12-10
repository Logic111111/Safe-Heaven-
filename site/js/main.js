// Starts each effect on its section. One effect failing must never take the page (or the download) down with it.
import { beforeAfter } from "./fx/beforeafter.js";
import { skyTear } from "./fx/skytear.js";
import { accordion } from "./fx/accordion.js";
import { ascii } from "./fx/ascii.js";
import { heatmap } from "./fx/heatmap.js";
import { parallax } from "./fx/parallax.js";
import { spiral } from "./fx/spiral.js";
import { exploded } from "./fx/exploded.js";
import { venom } from "./fx/venom.js";

const effects = {
  "before-after": beforeAfter,
  "sky-tear": skyTear,
  accordion,
  ascii,
  heatmap,
  parallax,
  spiral,
  exploded,
};

for (const el of document.querySelectorAll("[data-fx]")) {
  try { effects[el.dataset.fx]?.(el); } catch (e) { console.error(`effect ${el.dataset.fx} failed`, e); }
}
for (const btn of document.querySelectorAll(".venom")) {
  try { venom(btn); } catch (e) { console.error("venom button failed", e); }
}
