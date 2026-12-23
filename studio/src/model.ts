import type { Proposal } from "./grilling";
import { capabilityCatalog } from "./capabilities";
import { engine, trigger, sampleTrack, visualMovementHop } from "./engine";
import { z } from "zod";
import tamingItems from "./taming-items.json";
import { collarRow, hasCollar } from "./collar";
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
  habitat: ["forest", "plains", "jungle", "river", "ocean", "manual"],
  tame: tamingItems,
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
  collar: z.boolean().optional(),
});
const modelParts = z
  .array(part)
  .min(1)
  .max(48)
  .refine((parts) => {
    const seen = new Set<string>();
    return parts.every(
      (p, i) =>
        !seen.has(p.id) &&
        (i === 0 ? p.parent === null : !!p.parent && seen.has(p.parent)) &&
        seen.add(p.id),
    );
  }, "Use unique parts in parent-first order with one root");
const track = z
  .strictObject({
    part: id,
    frames: z
      .array(vec(num(-180, 180).int()))
      .min(1)
      .max(16),
    times: z.array(num(0, 0.999)).max(16).optional(),
    interpolation: z.enum(["linear", "step"]).optional(),
    offsets: z
      .array(vec(num(-64, 64)))
      .max(16)
      .optional(),
    scales: z.array(num(0.25, 4)).max(16).optional(),
  })
  .refine(
    (t) =>
      [t.times, t.offsets, t.scales].every(
        (a) => !a || a.length === t.frames.length,
      ) &&
      (!t.times ||
        t.times.every((x, i, a) =>
          i === 0 ? x === 0 : x - a[i - 1] >= 0.00099,
        )),
    "Align channels with frames; times must start at 0 and increase by at least 0.001",
  );
const clip = z
  .strictObject({
    name: z.string().trim().min(1).max(32),
    trigger,
    overlay: z.boolean().optional(),
    seconds: num(0.4, 12),
    hopHeight: num(0, 64).optional(),
    tracks: z.array(track).max(12),
  })
  .refine((a) => a.tracks.length > 0 || !!a.hopHeight, "Add a track or a hop");
const animations = z.array(clip).max(32);
export type Clip = z.infer<typeof clip>;
// One parabolic hop per loop, in model pixels above the rest pose.
export function sampleHop(clip: Clip, phase: number) {
  const t = phase % 1;
  return 4 * (clip.hopHeight ?? 0) * t * (1 - t);
}
// Frames are evenly spaced; the last interval returns to the first pose.
export function sampleRotation(
  frames: Clip["tracks"][number]["frames"],
  phase: number,
) {
  return sampleTrack({ part: "", frames }, phase).rotation;
}
export const animationPrompt = `Only claim supported features. For animation or engine edits return {"message":"brief changes and limitations","animations":[{"name":"Curious tilt","trigger":"idle","seconds":2,"overlay":true,"tracks":[{"part":"head","frames":[[0,0,0],[0,0,25],[0,0,-25]]}]}]} or {"message":"Physical hop","engine":{"movement":{"type":"hop","jumpHeight":2.5,"hopInterval":0.8}}}. Include only changed sections, each in full including unchanged entries. [] clears clips; {} resets engine. For combined model edits put both inside creature.
${capabilityCatalog}`;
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
    engine: engine.optional(),
    parts: modelParts,
    babyParts: modelParts.optional(),
    health: num(...ranges.health).int(),
    speed: num(...ranges.speed),
    scale: num(0.005, 128).optional(),
    width: num(...ranges.width),
    height: num(...ranges.height),
    tempo: num(...ranges.tempo),
    swing: num(...ranges.swing),
    tame: z.enum(options.tame),
    breed: z.enum(food),
    drop: z.enum(options.drop),
    temperament: z.enum(options.temperament),
    habitat: z.enum(options.habitat),
  })
  .refine(
    (c) => !c.engine?.behavior?.carryOffspring || c.breed !== "none",
    "Select a breeding food before enabling offspring carrying",
  )
  .refine(
    (c) =>
      !c.animations?.some((a) =>
        a.tracks.some(
          (t) => (t.offsets || t.scales) && t.part !== c.parts[0]?.id,
        ),
      ),
    "Only the root can translate or scale",
  )
  .refine(
    (c) =>
      !c.animations?.some(
        (a) =>
          a.hopHeight &&
          (a.tracks.some((t) => t.offsets) ||
            (c.engine?.movement && visualMovementHop(a))),
      ),
    "Do not combine visual hopHeight with root offsets or physical movement hops",
  )
  .refine((c) => {
    const clips = c.animations ?? [];
    return (
      (c.engine?.attacks ?? []).every(
        (a) =>
          !a.animation || clips.some((clip) => clip.trigger === a.animation),
      ) &&
      (c.engine?.projectiles ?? []).every(
        (p) => !p.origin || c.parts.some((part) => part.id === p.origin),
      ) &&
      (c.engine?.events ?? []).every((r) =>
        r.actions.every(
          (a) =>
            a.type !== "animation" ||
            clips.some((clip) => clip.trigger === a.value),
        ),
      ) &&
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

// Use the matching part IDs for animation, and keep root-only channels on the root.
export function modelForAge(c: Creature, baby: boolean): Creature {
  if (!baby || !c.babyParts) return c;
  const parts = c.babyParts;
  const ids = new Set(parts.map((p) => p.id));
  return {
    ...c,
    parts,
    animations: c.animations?.map((clip) => ({
      ...clip,
      tracks: clip.tracks.flatMap((track) => {
        if (!ids.has(track.part)) return [];
        if (track.part === parts[0].id) return [track];
        const { offsets, scales, ...rotation } = track;
        return [rotation];
      }),
    })),
  };
}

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
// The model schema needs one root even before the user designs a shape.
export function blankCreature(): Creature {
  return creature.parse({
    id: "new_creature",
    name: "New Creature",
    colors: ["#cccccc", "#aaaaaa", "#888888", "#666666", "#333333", "#ffffff"],
    parts: [
      {
        id: "body",
        parent: null,
        at: [0, 8, 0],
        size: [16, 16, 16],
        color: 0,
        motion: "fixed",
      },
    ],
    health: 20,
    speed: 0.25,
    width: 1,
    height: 1,
    tempo: 1,
    swing: 0,
    tame: "none",
    breed: "none",
    drop: "none",
    habitat: "manual",
    temperament: "Passive",
    engine: { behavior: { wander: false, followOwner: false } },
  });
}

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
export function pixels(c: Creature, collarRgb?: number) {
  const data = new Uint8Array(256 * 512 * 4);
  const collar = hasCollar(c);
  const palette = c.colors.map((hex) => parseInt(hex.slice(1), 16));
  for (let i = 0; i < 131072; i++) {
    const row = Math.floor(i / 16384);
    if (collar && row === collarRow && collarRgb === undefined) continue;
    const color = (row === collarRow ? collarRgb : palette[row]) ?? 0,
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
  form?: Proposal["modelForm"],
) {
  const text = await request();
  try {
    return parseReply(text, current, form);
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
    return parseReply(await request({ text, feedback }), current, form);
  }
}

// Older Java loaders enable both goals when omitted. An unrelated engine
// edit must not opt a stationary creature back into following or wandering.
function preserveDisabledGoals(
  current: Creature | string,
  next: Creature["engine"],
) {
  const previous = typeof current === "string" ? undefined : current.engine;
  if (!next) return previous;
  const behavior = previous?.behavior;
  if (behavior?.wander !== false && behavior?.followOwner !== false)
    return next;
  return {
    ...next,
    behavior: {
      ...(behavior.wander === false && { wander: false }),
      ...(behavior.followOwner === false && { followOwner: false }),
      ...next.behavior,
    },
  };
}

export function parseReply(
  text: string,
  current: Creature | string,
  form?: Proposal["modelForm"],
) {
  const input = JSON.parse(text.trim().replace(/^```(?:json)?\s*|```$/g, ""));
  const message = z.string().min(1).max(600);
  // The confirmed plan, never the provider reply, selects the writable arrays.
  if (typeof current !== "string" && form && form !== "shared") {
    const models = z.strictObject({
      message,
      parts: modelParts,
      babyParts: modelParts,
    });
    const schema =
      form === "adult"
        ? models.omit({ babyParts: true })
        : form === "baby"
          ? models.omit({ parts: true })
          : models;
    const { message: reply, ...patch } = schema.parse(input);
    return {
      message: reply,
      // Materialize a linked baby's pre-edit geometry before replacing the adult.
      creature: creature.parse({
        ...current,
        babyParts: current.babyParts ?? current.parts,
        ...patch,
      }),
    };
  }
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
  if (
    typeof current !== "string" &&
    (input?.animations !== undefined || input?.engine !== undefined)
  ) {
    const { message: reply, ...patch } = z
      .strictObject({
        message,
        animations: animations.optional(),
        engine: engine.optional(),
      })
      .parse(input);
    return {
      message: reply,
      creature: creature.parse({
        ...current,
        ...patch,
        ...(patch.engine && {
          engine: preserveDisabledGoals(current, patch.engine),
        }),
      }),
    };
  }
  const result = z.strictObject({ message, creature }).parse(input);
  // Whole-creature edits must not regenerate a custom baby or break legacy linking.
  if (form === "shared") delete result.creature.babyParts;
  const previous = typeof current === "string" ? { id: current } : current;
  return {
    message: result.message,
    creature: creature.parse({
      ...previous,
      ...result.creature,
      ...(result.creature.engine && {
        engine: preserveDisabledGoals(current, result.creature.engine),
      }),
      id: previous.id,
    }),
  };
}
