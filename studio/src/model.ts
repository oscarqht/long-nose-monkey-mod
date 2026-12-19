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
const track = z.strictObject({
  part: id,
  frames: z
    .array(vec(num(-180, 180).int()))
    .min(1)
    .max(16),
});
const clip = z.strictObject({
  name: z.string().trim().min(1).max(32),
  trigger: z.enum(["idle", "walk", "sit"]),
  seconds: num(0.4, 12),
  tracks: z.array(track).min(1).max(12),
});
const animations = z.array(clip).max(3);
export type Clip = z.infer<typeof clip>;
// Frames are evenly spaced; the last interval returns to the first pose.
export function sampleRotation(
  frames: Clip["tracks"][number]["frames"],
  phase: number,
) {
  const pos = (phase % 1) * frames.length,
    i = Math.floor(pos),
    next = frames[(i + 1) % frames.length];
  return frames[i].map((v, axis) => v + (next[axis] - v) * (pos - i));
}
export const animationPrompt = `For animation-only edits return ONLY {"message":"brief changes","animations":[{"name":"Curious tilt","trigger":"idle","seconds":2,"tracks":[{"part":"head","frames":[[0,0,0],[0,0,25],[0,0,0],[0,0,-25]]}]}]}. Return the whole animations array including unchanged clips, [] to clear. For combined changes put animations inside creature. One named clip per trigger: idle (default), walk, sit (requires taming). Use only these automatic world triggers; explain unsupported triggers. Each clip replaces that state's pose, untracked parts stay at rest and inherit parent motion. 0.4-12 seconds at tempo 1. 1-12 unique tracks referencing existing part IDs. Each has 1-16 evenly spaced local [x,y,z] integer degree rotations (-180..180) about the joint with its parent (center for the root or separate decorations). Place limbs touching or slightly overlapping their parent, parent each segment to the previous one, and attach paws to legs. One frame holds a pose, multiple frames loop linearly back to the first. No code.`;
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
    animations: animations.optional(),
    parts: z.array(part).min(1).max(48),
    health: num(...ranges.health).int(),
    speed: num(...ranges.speed),
    scale: num(0.005, 128).optional(),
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
  }, "Use unique parts in parent-first order with one root")
  .refine((c) => {
    const clips = c.animations ?? [];
    return (
      new Set(clips.map((a) => a.trigger)).size === clips.length &&
      clips.every(
        (a) =>
          (a.trigger !== "sit" || c.tame !== "none") &&
          new Set(a.tracks.map((t) => t.part)).size === a.tracks.length &&
          a.tracks.every((t) => c.parts.some((p) => p.id === t.part)),
      )
    );
  }, "Use one animation per state, one track per existing part, and enable taming for sitting.");
export type Creature = z.infer<typeof creature>;

// Rest-pose bounds exclude the tiny rendering offsets used to prevent flicker.
export function dimensions(c: Creature, scale = c.scale ?? 1) {
  const extent = (i: number) => {
    const edge = (sign: number) =>
      c.parts.map((p) => p.at[i] + (sign * p.size[i]) / 2);
    return ((Math.max(...edge(1)) - Math.min(...edge(-1))) * scale) / 16;
  };
  return { width: extent(0), height: extent(1), length: extent(2) };
}

export function collision(c: Creature) {
  const bound = (n: number) =>
    Math.max(0.05, Math.min(128, n * (c.scale ?? 1)));
  return { width: bound(c.width), height: bound(c.height) };
}

export function extreme(c: Creature) {
  const { width, height, length } = dimensions(c);
  return (
    height < 0.2 ||
    Math.max(width, height, length, ...Object.values(collision(c))) > 4 ||
    Math.min(...Object.values(collision(c))) < 0.2
  );
}

export type Part = Creature["parts"][number];
// Parent-first order gives later details priority. Expand only the rendered
// shell, never the pivot, UV dimensions or saved model. Mirror in StudioRenderer.
export function surfaceOffsets(parts: Part[]) {
  const offsets = new Map<Part, number>();
  for (const part of parts) {
    let offset = 0;
    for (const [other, layer] of offsets) {
      const distance = part.at.map((v, i) => Math.abs(v - other.at[i]));
      if (distance.some((d, i) => d >= (part.size[i] + other.size[i]) / 2))
        continue; // Disjoint or merely touching, not overlapping.
      if (
        distance.some(
          (d, i) =>
            Math.abs(d - Math.abs(part.size[i] - other.size[i]) / 2) < 0.0001,
        )
      )
        offset = Math.max(offset, layer + 1 / 64);
    }
    offsets.set(part, offset);
  }
  return offsets;
}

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
// Only completed replies are eligible for one correction. Transport errors propagate.
export async function generateReply(
  current: Creature,
  request: (correction?: { text: string; feedback: string }) => Promise<string>,
) {
  const text = await request();
  try {
    return parseReply(text, current);
  } catch (error) {
    let reason: string;
    if (error instanceof SyntaxError) reason = "Malformed JSON";
    else if (error instanceof z.ZodError)
      reason = error.issues
        .slice(0, 6)
        .map((issue) => `${issue.path.join(".") || "reply"}: ${issue.message}`)
        .join("; ");
    else throw error;
    const feedback = `Correct your previous reply: ${reason}. Preserve the requested design and reply format. Return the complete corrected JSON only.`;
    return parseReply(await request({ text, feedback }), current);
  }
}

export function parseReply(text: string, current: Creature | string) {
  const input = JSON.parse(text.trim().replace(/^```(?:json)?\s*|```$/g, ""));
  const message = z.string().min(1).max(600);
  if (typeof current !== "string" && input?.resize !== undefined) {
    const positive = z.number().positive();
    const { resize } = z
      .strictObject({
        message,
        resize: z.union([
          z.strictObject({ factor: positive }),
          z.strictObject({ height: positive }),
          z.strictObject({ width: positive }),
          z.strictObject({ length: positive }),
        ]),
      })
      .parse(input);
    const base = dimensions(current, 1);
    const scale =
      "factor" in resize
        ? (current.scale ?? 1) * resize.factor
        : "height" in resize
          ? resize.height / base.height
          : "width" in resize
            ? resize.width / base.width
            : resize.length / base.length;
    return {
      message: input.message as string,
      creature: creature.parse({ ...current, scale }),
    };
  }
  if (typeof current !== "string" && input?.animations !== undefined) {
    const patch = z.strictObject({ message, animations }).parse(input);
    return {
      message: patch.message,
      creature: creature.parse({ ...current, animations: patch.animations }),
    };
  }
  const result = z.strictObject({ message, creature }).parse(input);
  const previous = typeof current === "string" ? { id: current } : current;
  return {
    message: result.message,
    creature: creature.parse({
      ...previous,
      ...result.creature,
      id: previous.id,
    }),
  };
}
