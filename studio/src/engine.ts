import { z } from "zod";
import type { Creature, Clip } from "./model";

const damage = z.number().min(0).max(100);
const phase = z.strictObject({
  belowHealth: z.number().min(0.01).max(0.99),
  speed: z.number().min(0.05).max(0.6),
  damage,
});
const poses = ["idle", "walk", "sit", "run", "airborne"] as const;
export const events = [
  "prepare",
  "takeoff",
  "landing",
  "turn",
  "run_start",
  "attack",
  "hit",
  "miss",
  "recovery",
  "hurt",
  "low_health",
  "healed",
  "death",
  "fed",
  "tamed",
  "petted",
  "commanded",
  "enemy_spotted",
  "owner_nearby",
  "target_lost",
  "enter_water",
  "night",
  "rain",
] as const;
export const triggers = [...poses, ...events] as const;
const named = z.string().regex(/^custom_[a-z][a-z0-9_]{0,23}$/);
export const trigger = z.union([z.enum(triggers), named]);
export function reaction(trigger: string) {
  return events.some((e) => e === trigger) || trigger.startsWith("custom_");
}
const delay = z.int().min(0).max(200).optional();
const action = z.discriminatedUnion("type", [
  z.strictObject({
    type: z.literal("animation"),
    value: trigger.refine(reaction),
    delay,
  }),
  z.strictObject({
    type: z.literal("sound"),
    value: z.enum(["chime", "pop", "jump"]),
    delay,
  }),
  z.strictObject({
    type: z.literal("particle"),
    value: z.enum(["snow", "heart", "smoke", "cloud"]),
    delay,
  }),
  z.strictObject({ type: z.literal("action"), value: named, delay }),
  z.strictObject({
    type: z.literal("pause"),
    ticks: z.int().min(1).max(200),
    delay,
  }),
  z.strictObject({ type: z.literal("hop"), delay }),
]);
const rule = z.strictObject({
  on: z.union([z.enum(events), named]),
  actions: z.array(action).min(1).max(8),
  cooldown: z.int().min(0).max(1200).optional(),
});

// Optional on v1 packs. An absent section leaves native behavior alone.
export const engine = z
  .strictObject({
    events: z
      .array(rule)
      .max(32)
      .refine((rules) => {
        const names = new Set(rules.map((r) => r.on));
        return (
          names.size === rules.length &&
          rules.every((r) =>
            r.actions.every(
              (a) =>
                a.type !== "action" ||
                (!r.on.startsWith("custom_") && names.has(a.value)),
            ),
          )
        );
      }, "Use unique events and existing, non-nested named actions")
      .optional(),
    movement: z
      .strictObject({
        type: z.enum(["hop", "hop_only"]),
        distance: z.number().min(0.25).max(6).optional(),
        preparation: z.number().min(0).max(3).optional(),
        recovery: z.number().min(0).max(5).optional(),
        airSteering: z.number().min(0).max(1).optional(),
        avoidObstacles: z.boolean().optional(),
        jumpHeight: z.number().min(0.25).max(4),
        hopInterval: z.number().min(0.2).max(10),
      })
      .optional(),
    physics: z.strictObject({ fallDamage: z.boolean() }).optional(),
    combat: z.strictObject({ damage }).optional(),
    behavior: z
      .strictObject({
        followOwner: z.boolean().optional(),
        wander: z.boolean().optional(),
      })
      .optional(),
    phases: z
      .array(phase)
      .max(4)
      .refine(
        (xs) => xs.every((x, i) => !i || x.belowHealth < xs[i - 1].belowHealth),
        "Use descending health thresholds",
      )
      .optional(),
  })
  .refine(
    (e) => !e.phases?.length || !!e.combat,
    "Set base combat damage before adding phases",
  );

export function visualMovementHop(clip: Clip) {
  return !!clip.hopHeight && ["walk", "run", "airborne"].includes(clip.trigger);
}

// Explicit opt-in only: keep all joint tracks and non-movement clips intact.
export function convertVisualHops(c: Creature) {
  const visual = c.animations?.filter(visualMovementHop);
  if (!visual?.length) return;
  const source = visual.find((a) => a.trigger === "walk") ?? visual[0];
  const movement = {
    type: "hop" as const,
    jumpHeight: Math.max(
      0.25,
      Math.min(4, (source.hopHeight! * (c.scale ?? 1)) / 16),
    ),
    hopInterval: Math.max(0.2, Math.min(10, source.seconds / c.tempo)),
  };
  return {
    engine: { ...c.engine, movement },
    animations: c.animations!.flatMap((a) => {
      if (!visualMovementHop(a)) return [a];
      const { hopHeight, ...pose } = a;
      return pose.tracks.length ? [pose] : [];
    }),
  };
}

// Solve the discrete vanilla gravity/drag recurrence, not a continuous parabola.
// Mirror CreatureEngine.launchSpeed. Cache the trajectory outside the render loop.
export function hopArc(movement: NonNullable<Creature["engine"]>["movement"]) {
  if (!movement) return;
  function arc(v: number) {
    const y = [0];
    while (y[y.length - 1] + v > 0) {
      y.push(y[y.length - 1] + v);
      v = (v - 0.08) * 0.98;
    }
    return [...y, 0];
  }
  let lo = 0,
    hi = 1;
  for (let i = 0; i < 24; i++) {
    const mid = (lo + hi) / 2;
    if (Math.max(...arc(mid)) < movement.jumpHeight) lo = mid;
    else hi = mid;
  }
  const y = arc(hi);
  const only = movement.type === "hop_only";
  const prep = only ? Math.ceil((movement.preparation ?? 0.15) * 20) : 0;
  const recovery = only ? Math.ceil((movement.recovery ?? 0.2) * 20) : 0;
  const period =
    prep +
    Math.max(y.length - 1 + recovery, Math.ceil(movement.hopInterval * 20));
  return {
    power: hi,
    landingDelay: (period - (y.length - 1)) / 20,
    phase(seconds: number) {
      const t = (seconds * 20) % period;
      if (t < prep) return { trigger: "prepare", time: t / 20 };
      const landed = t - prep - (y.length - 1);
      if (landed < 0) return { trigger: "airborne", time: (t - prep) / 20 };
      return { trigger: "landing", time: landed / 20 };
    },
    height(seconds: number) {
      const tick = Math.max(0, ((seconds * 20) % period) - prep),
        i = Math.floor(tick);
      return (y[i] ?? 0) * (1 - tick + i) + (y[i + 1] ?? 0) * (tick - i);
    },
  };
}

export function exportWarnings(
  target: "Paper" | "Bedrock" | "Fabric",
  creatures: Creature[],
) {
  const warnings = new Set<string>();
  for (const c of creatures) {
    const e = c.engine;
    if (c.animations?.some((a) => a.hopHeight))
      warnings.add("Visual hops lift the model only, not its hitbox.");
    if (c.animations?.some((a) => a.tracks.some((t) => t.offsets || t.scales)))
      warnings.add(
        "Animated offsets and scale affect the model only, not collision.",
      );
    if (
      e?.movement &&
      e.movement.jumpHeight > 3 &&
      e.physics?.fallDamage !== false
    )
      warnings.add(
        "High hops can cause fall damage. Disable it in Behavior if needed.",
      );
    if (
      target === "Paper" &&
      (e || c.scale !== undefined || c.animations?.length)
    )
      warnings.add(
        "Update the Paper loader. The hidden wolf still handles navigation and physical collision; the interaction box uses your dimensions.",
      );
    if (target === "Bedrock" && e?.movement)
      warnings.add(
        "Bedrock uses native jumping. Height and timing are approximate.",
      );
    if (target === "Bedrock" && e?.movement?.type === "hop_only")
      warnings.add(
        "Standalone Bedrock cannot enforce hop-only travel, steering or recovery.",
      );
    if (target === "Bedrock" && e?.events?.length)
      warnings.add(
        "Standalone Bedrock omits event rules, named actions and their effects.",
      );
    if (target === "Paper" && (e?.events?.length || c.animations?.length))
      warnings.add(
        "Geyser animation sync requires the updated Paper loader, matching studio-geyser.zip and custom entity properties.",
      );
    if (target === "Bedrock" && e?.phases?.length)
      warnings.add(
        "Bedrock uses base speed and damage, without health phases.",
      );
    if (target === "Bedrock" && c.animations?.some((a) => reaction(a.trigger)))
      warnings.add(
        "Standalone Bedrock omits attack and hurt clips and other one-shot reactions. Gameplay damage is separate.",
      );
  }
  return [...warnings];
}

export function sampleTrack(track: Clip["tracks"][number], phase: number) {
  const { frames, times, offsets, scales } = track;
  const t = phase % 1,
    n = frames.length;
  let i = 0;
  if (times) {
    while (i + 1 < n && times[i + 1] <= t) i++;
  } else i = Math.floor(t * n);
  const j = (i + 1) % n;
  const w =
    track.interpolation === "step"
      ? 0
      : times
        ? (t - times[i]) / ((times[i + 1] ?? 1) - times[i])
        : t * n - i;
  const mix = (a: number, b: number) => a + (b - a) * w;
  const vector = (values: number[][]) =>
    values[i].map((v, k) => mix(v, values[j][k]));
  return {
    rotation: vector(frames),
    offset: offsets && vector(offsets),
    scale: scales ? mix(scales[i], scales[j]) : 1,
  };
}
