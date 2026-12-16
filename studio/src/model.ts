import { z } from "zod";
const num = (a: number, b: number) => z.number().min(a).max(b);
const vec = (v: z.ZodNumber) => z.tuple([v, v, v]);
const id = z.string().regex(/^[a-z][a-z0-9_]{0,30}$/);
export const food = [
  "none",
  "apple",
  "carrot",
  "wheat",
  "melon_slice",
  "sweet_berries",
  "bone",
] as const;
export const options = {
  temperament: ["Passive", "Neutral", "Hostile"],
  habitat: ["forest", "plains", "jungle", "manual"],
  tame: food,
  breed: food,
  drop: [
    "none",
    "feather",
    "leather",
    "emerald",
    "bone",
    "string",
    "glowstone_dust",
  ],
} as const;
export const ranges = {
  health: [1, 200],
  speed: [0.05, 0.6],
  width: [0.2, 4],
  height: [0.2, 4],
  tempo: [0.1, 4],
  swing: [0, 80],
} as const;
const part = z.strictObject({
  id,
  parent: id.nullable(),
  at: vec(num(-48, 48)),
  size: vec(num(1, 24).int()),
  color: num(0, 5).int(),
  motion: z.enum(["fixed", "head", "leg", "tail", "wing"]),
});
export const creature = z
  .strictObject({
    id,
    name: z
      .string()
      .trim()
      .min(1)
      .max(36)
      .regex(/^[\p{L}\p{N} _'-]+$/u),
    colors: z.array(z.string().regex(/^#[0-9a-fA-F]{6}$/)).length(6),
    parts: z.array(part).min(1).max(48),
    health: num(...ranges.health).int(),
    speed: num(...ranges.speed),
    width: num(...ranges.width),
    height: num(...ranges.height),
    tempo: num(...ranges.tempo),
    swing: num(...ranges.swing),
    tame: z.enum(food),
    breed: z.enum(food),
    drop: z.enum(options.drop),
    temperament: z.enum(options.temperament),
    habitat: z.enum(options.habitat),
  })
  .refine((c) => {
    const seen = new Set<string>();
    return c.parts.every(
      (p, i) =>
        !seen.has(p.id) &&
        (i === 0 ? p.parent === null : !!p.parent && seen.has(p.parent)) &&
        seen.add(p.id),
    );
  }, "Use unique parts in parent-first order with one root");
export type Creature = z.infer<typeof creature>;
export type Part = Creature["parts"][number];
export const pack = z
  .strictObject({
    version: z.literal(1),
    creatures: z.array(creature).min(1).max(16),
  })
  .refine(
    (p) => new Set(p.creatures.map((c) => c.id)).size === p.creatures.length,
  );
export function sample(index = 0): Creature {
  const parts: Part[] = [];
  function box(
    id: string,
    at: Part["at"],
    size: Part["size"],
    color: number,
    parent: string | null = "body",
    motion: Part["motion"] = "fixed",
  ) {
    parts.push({ id, parent, at, size, color, motion });
  }
  box("body", [0, 9, 0], [11, 10, 15], 0, null);
  box("bib", [0, 9, 7], [9, 8, 3], 1);
  box("head", [0, 15, 8], [14, 11, 11], 0, "body", "head");
  box("snout", [0, 13, 14], [8, 4, 4], 1, "head");
  box("nose", [0, 14.5, 16], [4, 2, 2], 4, "snout");
  for (const s of [-1, 1]) {
    const side = s === 1 ? "left" : "right";
    box(side + "_ear", [s * 5, 22, 6], [4, 6, 4], 2, "head");
    box(side + "_tip", [s * 5, 25, 6], [3, 2, 3], 3, side + "_ear");
    box(side + "_eye", [s * 4.5, 16, 13.5], [3, 4, 1], 4, "head");
    box(side + "_glint", [s * 4, 17, 14], [1, 1, 1], 5, side + "_eye");
    box(side + "_cheek", [s * 7, 13, 10], [2, 3, 6], 1, "head");
    for (const z of [-5, 5]) {
      const leg = side + (z < 0 ? "_hind" : "_front");
      box(leg, [s * 3.6, 3.5, z], [4, 7, 4], 2, "body", "leg");
      box(leg + "_paw", [s * 3.6, 1.5, z + 0.5], [4, 3, 5], 1, leg);
    }
    if (index !== 1) {
      box(side + "_wing", [s * 10, 14, -2], [11, 2, 10], 2, "body", "wing");
      box(side + "_fan", [s * 14, 14, -6], [7, 2, 8], 3, side + "_wing");
      box(side + "_edge", [s * 9, 15, 2], [10, 2, 2], 1, side + "_wing");
    }
  }
  box("tail", [0, 9, -11], [6, 6, 9], 0, "body", "tail");
  box("tail_tip", [0, 12, -16], [5, 6, 5], 3, "tail");
  if (index !== 1)
    for (let i = 0; i < 4; i++)
      box("spine_" + i, [0, 15 - i * 0.5, 3 - i * 4], [3, 4, 3], 3);
  return creature.parse({
    id: ["mosswing", "emberfox", "frostfin"][index],
    name: ["Mosswing", "Ember Fox", "Frostfin"][index],
    colors: [
      ["#62ac80", "#ffedbd", "#286c62", "#b8e36a"],
      ["#ee7a40", "#ffeaca", "#783831", "#ffb643"],
      ["#66bdef", "#f3faff", "#5652a2", "#c099ff"],
    ][index].concat("#231d35", "#ffffff"),
    parts,
    health: 24,
    speed: 0.28,
    width: 0.9,
    height: 1.5,
    tempo: 1,
    swing: 32,
    tame: "apple",
    breed: "sweet_berries",
    drop: "feather",
    habitat: "forest",
    temperament: "Neutral",
  });
}
export function pixels(c: Creature) {
  const data = new Uint8Array(256 * 512 * 4);
  for (let i = 0; i < 131072; i++) {
    const color = parseInt(
        c.colors[Math.floor(i / 16384)]?.slice(1) ?? "000000",
        16,
      ),
      d = (((Math.imul(i + 37, 2654435761) >>> 25) % 9) - 4) * 3;
    for (let j = 0; j < 3; j++)
      data[4 * i + j] = Math.max(
        0,
        Math.min(255, ((color >> (16 - 8 * j)) & 255) + d),
      );
    data[4 * i + 3] = 255;
  }
  return data;
}
export function parseReply(text: string, id: string) {
  const result = z
    .strictObject({ message: z.string().min(1).max(600), creature })
    .parse(JSON.parse(text.trim().replace(/^```(?:json)?\s*|```$/g, "")));
  return { ...result, creature: { ...result.creature, id } };
}
