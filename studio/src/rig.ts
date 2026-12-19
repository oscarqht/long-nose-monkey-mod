import type { Part } from "./model";

// Absolute rest coordinates, mirrored by CreatureRig on the Java loaders.
// The overlap midpoint belongs to both boxes. For flush faces place the
// hinge just inside the parent, never moving the geometry at rest.
export function joint(p: Part, parent?: Part): Part["at"] {
  if (!parent) return p.at;
  const pivot: Part["at"] = [0, 0, 0];
  for (let i = 0; i < 3; i++) {
    const a = p.at[i],
      b = parent.at[i],
      r = p.size[i] / 2,
      s = parent.size[i] / 2;
    const lo = Math.max(a - r, b - s),
      hi = Math.min(a + r, b + s);
    if (lo > hi + 1e-5) return p.at; // deliberately separate accessories
    pivot[i] = (lo + hi) / 2;
    if (hi - lo < 1e-5) pivot[i] += Math.sign(b - a) * 0.125;
  }
  return pivot;
}

export function rig(parts: Part[]) {
  const byId = new Map(parts.map((p) => [p.id, p]));
  const pivots = new Map<string, Part["at"]>();
  const legs = new Map<string, { stride: number; tuck: number }>();
  let drop = Infinity;
  for (const p of parts) {
    const parent = byId.get(p.parent ?? "");
    const pivot = joint(p, parent);
    pivots.set(p.id, pivot);
    if (p.motion !== "leg" || parent?.motion === "leg") continue;
    const side = Math.sign(p.at[0] - parts[0].at[0]) || 1;
    const end = Math.sign(p.at[2] - parts[0].at[2]) || -1;
    legs.set(p.id, { stride: side * end, tuck: end * 68 });
    const reach = pivot[1] - p.at[1] + p.size[1] / 2;
    drop = Math.min(
      drop,
      Math.max(0.12 * reach, 0.625 * reach - 0.464 * p.size[2]),
    );
  }
  return { pivots, legs, drop: legs.size ? drop : 0 };
}
