// Liquid distortion: an SVG turbulence + displacement filter whose strength and grain drift over time.
// Used on the hero's "before" street (a slow, uneasy shimmer) and on each route photo (a ripple when it opens).

/** Controls one <filter> that holds an feTurbulence and an feDisplacementMap. */
export function liquid(filter) {
  const turb = filter.querySelector("feTurbulence");
  const disp = filter.querySelector("feDisplacementMap");
  const [fx, fy] = turb.getAttribute("baseFrequency").split(/\s+/).map(Number);
  let kickAt = -1;
  return {
    /** Draws one frame: a resting strength, plus a decaying ripple after kick(). */
    frame(t, rest = 0) {
      let s = rest;
      if (kickAt >= 0) {
        const k = t - kickAt;
        if (k > 1.4) kickAt = -1;
        else s += 70 * Math.sin(Math.min(1, k / 0.25) * Math.PI / 2) * Math.exp(-k * 3.2);
      }
      disp.setAttribute("scale", s.toFixed(1));
      turb.setAttribute("baseFrequency", `${(fx * (1 + 0.3 * Math.sin(t * 0.6))).toFixed(5)} ${(fy * (1 + 0.3 * Math.cos(t * 0.45))).toFixed(5)}`);
    },
    kick(t) { kickAt = t; },
  };
}

/** A copy of the shared filter with its own id, so one photo can ripple without the others. */
export function cloneFilter(id, newId) {
  const f = document.getElementById(id).cloneNode(true);
  f.id = newId;
  document.getElementById(id).parentNode.appendChild(f);
  return f;
}
