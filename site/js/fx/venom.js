// Venom button: a glossy black-violet symbiote. Tendrils creep out of the download button and reach for the
// pointer when it comes near; a click makes them lash outward. The link itself stays a plain, accessible <a>.
import { finePointer, reduced, svgNS, whileVisible } from "../util.js";

const pointer = { x: -9999, y: -9999 };
addEventListener("pointermove", (e) => { pointer.x = e.clientX; pointer.y = e.clientY; }, { passive: true });

export function venom(btn) {
  if (reduced) return;
  const host = document.createElement("span");
  host.className = "venom-host";
  btn.parentNode.insertBefore(host, btn);
  const svg = document.createElementNS(svgNS, "svg");
  svg.setAttribute("aria-hidden", "true");
  host.append(svg, btn);
  const goo = document.createElementNS(svgNS, "g");
  goo.setAttribute("filter", "url(#goo)");
  const glints = document.createElementNS(svgNS, "g");
  svg.append(goo, glints);

  const PAD = 150, T = finePointer ? 9 : 7, BEADS = 7;
  let bw = 0, bh = 0;
  const body = document.createElementNS(svgNS, "rect");
  body.setAttribute("fill", "#0E0222");
  goo.appendChild(body);

  const tendrils = Array.from({ length: T }, (_, i) => {
    const a = (i / T) * Math.PI * 2 + 0.3;
    const beads = Array.from({ length: BEADS }, () => {
      const c = document.createElementNS(svgNS, "circle");
      c.setAttribute("fill", "#0E0222");
      goo.appendChild(c);
      return c;
    });
    const glint = document.createElementNS(svgNS, "circle");
    glint.setAttribute("fill", "#F1EBFF");
    glint.setAttribute("r", "2.2");
    glints.appendChild(glint);
    return { a, beads, glint, tx: null, ty: null, phase: Math.random() * 6 };
  });

  const layout = () => {
    bw = btn.offsetWidth; bh = btn.offsetHeight;
    svg.setAttribute("width", bw + PAD * 2);
    svg.setAttribute("height", bh + PAD * 2);
    svg.style.left = svg.style.top = -PAD + "px";
    body.setAttribute("x", PAD); body.setAttribute("y", PAD);
    body.setAttribute("width", bw); body.setAttribute("height", bh); body.setAttribute("rx", bh / 2);
  };
  layout();
  addEventListener("resize", layout);

  let lash = 0;
  btn.addEventListener("click", () => { lash = 1; });

  whileVisible(host, (t) => {
    const box = svg.getBoundingClientRect();
    const px = pointer.x - box.left, py = pointer.y - box.top;
    const cx = PAD + bw / 2, cy = PAD + bh / 2;
    lash *= 0.94;
    tendrils.forEach((td) => {
      // Root on the edge of the pill shape.
      const bx = cx + Math.cos(td.a) * (bw / 2 - bh * 0.2), by = cy + Math.sin(td.a) * (bh / 2 - 3);
      const nx = Math.cos(td.a), ny = Math.sin(td.a);
      const dx = px - bx, dy = py - by, dist = Math.hypot(dx, dy);
      const toward = dist > 1 && dist < 240 && (dx * nx + dy * ny) > -10;
      let gx, gy;
      if (toward) {
        const k = Math.min(dist * 0.72, 140) / dist;
        gx = bx + dx * k; gy = by + dy * k;
      } else {
        const idle = 8 + Math.sin(t * 2.2 + td.phase) * 6 + lash * 110;
        gx = bx + nx * idle; gy = by + ny * idle;
      }
      if (td.tx === null) { td.tx = bx; td.ty = by; }
      td.tx += (gx - td.tx) * 0.12;
      td.ty += (gy - td.ty) * 0.12;
      const len = Math.hypot(td.tx - bx, td.ty - by);
      td.beads.forEach((c, j) => {
        const f = j / (BEADS - 1);
        const wob = Math.sin(t * 5 + td.phase + f * 4) * 5 * f;
        c.setAttribute("cx", (bx + (td.tx - bx) * f - ny * wob).toFixed(1));
        c.setAttribute("cy", (by + (td.ty - by) * f + nx * wob).toFixed(1));
        c.setAttribute("r", (Math.max(3.5, 15 - f * 11) * (len < 14 ? 0.7 : 1)).toFixed(1));
      });
      td.glint.setAttribute("cx", (td.tx - 2).toFixed(1));
      td.glint.setAttribute("cy", (td.ty - 2).toFixed(1));
      td.glint.setAttribute("opacity", Math.min(0.85, len / 90).toFixed(2));
    });
  });
}
