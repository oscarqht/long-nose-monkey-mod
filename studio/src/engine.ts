import { z } from "zod";
import type { Creature, Clip } from "./model";

const damage = z.number().min(0).max(100);
const phase = z.strictObject({
  belowHealth: z.number().min(0.01).max(0.99),
  speed: z.number().min(0.05).max(0.6),
  damage,
});
const poses = [
  "idle",
  "walk",
  "sit",
  "run",
  "airborne",
  "fly",
  "swim",
  "climb",
] as const;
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
// Match CreatureEngine.Controller: resolve the loop independently of the
// physical pose, so overlay clips still use the correct gait and wing presets.
export function loopTrigger(clips: Clip[] | undefined, requested: string) {
  if (clips?.some((a) => a.trigger === requested)) return requested;
  if (requested === "fly")
    return clips?.some((a) => a.trigger === "airborne") ? "airborne" : "idle";
  if (["swim", "climb", "run"].includes(requested)) return "walk";
  return requested;
}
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

export const traits = [
  "curiosity",
  "aggression",
  "courage",
  "loyalty",
  "sociability",
  "playfulness",
  "territoriality",
] as const;
export const conditions = [
  "health_below",
  "owner_attacked",
  "approaching",
  "player_holds",
  "hostile_near",
  "attacked",
  "player_near",
  "tamed",
  "always",
] as const;
export const decisions = [
  "flee",
  "defend",
  "approach",
  "attack",
  "follow",
  "wander",
  "play",
  "idle",
] as const;
const id = z.string().regex(/^[a-z][a-z0-9_]{0,30}$/);
const priority = z.int().min(0).max(100).optional();
const ticks = z.int().min(0).max(200);
const decisionRule = z
  .strictObject({
    when: z.enum(conditions),
    action: z.enum(decisions),
    priority,
    belowHealth: z.number().min(0.01).max(1).optional(),
    item: id.optional(),
    distance: z.number().min(0.5).max(32).optional(),
    tamed: z.boolean().optional(),
    cooldown: z.int().min(0).max(1200).optional(),
    duration: z.int().min(1).max(200).optional(),
  })
  .refine(
    (r) =>
      (r.when === "health_below") === (r.belowHealth !== undefined) &&
      (r.when === "player_holds") === (r.item !== undefined),
    "Specify belowHealth for health_below or item for player_holds",
  );
const attack = z
  .strictObject({
    id,
    damage,
    range: z.number().min(0.5).max(32),
    minRange: z.number().min(0).max(32).optional(),
    cooldown: z.int().min(1).max(1200),
    windup: ticks,
    recovery: ticks,
    priority,
    target: z.enum(["any", "player", "monster"]).optional(),
    phase: z.int().min(0).max(4).optional(),
    animation: trigger.refine(reaction).optional(),
    projectile: id.optional(),
    knockback: z.number().min(0).max(3).optional(),
    radius: z.number().min(0).max(6).optional(),
    effect: z.enum(["slow", "poison", "weakness"]).optional(),
    effectTicks: z.int().min(1).max(400).optional(),
  })
  .refine(
    (a) => (a.minRange ?? 0) < a.range && (!a.effectTicks || a.effect),
    "Check attack range and effect",
  );
const projectile = z.strictObject({
  id,
  trajectory: z.enum(["straight", "ballistic", "homing"]),
  speed: z.number().min(1).max(60),
  gravity: z.number().min(0).max(40).optional(),
  lifetime: z.int().min(1).max(200),
  origin: id.optional(),
  appearance: z.enum(["snow", "fire", "crystal"]).optional(),
  trail: z.enum(["snow", "smoke", "cloud", "none"]).optional(),
  sound: z.enum(["chime", "pop", "jump"]).optional(),
});
// Optional extensions to v1 packs. Omitted lists preserve the basic attack.
export const engine = z
  .strictObject({
    personality: z
      .partialRecord(z.enum(traits), z.number().min(0).max(1))
      .optional(),
    rules: z.array(decisionRule).max(16).optional(),
    attacks: z.array(attack).max(12).optional(),
    projectiles: z.array(projectile).max(8).optional(),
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
      .discriminatedUnion("type", [
        z.strictObject({
          type: z.enum(["hop", "hop_only"]),
          distance: z.number().min(0.25).max(6).optional(),
          preparation: z.number().min(0).max(3).optional(),
          recovery: z.number().min(0).max(5).optional(),
          airSteering: z.number().min(0).max(1).optional(),
          avoidObstacles: z.boolean().optional(),
          jumpHeight: z.number().min(0.25).max(4),
          hopInterval: z.number().min(0.2).max(10),
        }),
        z.strictObject({
          type: z.enum(["fly", "hover"]),
          altitude: z.number().min(0.5).max(12).optional(),
          combatOnly: z.boolean().optional(),
        }),
        z.strictObject({ type: z.enum(["swim", "amphibious", "climb"]) }),
      ])
      .optional(),
    physics: z
      .strictObject({
        fallDamage: z.boolean(),
        fitCollision: z.boolean().optional(),
        stepHeight: z.number().min(0).max(2).optional(),
      })
      .optional(),
    combat: z.strictObject({ damage }).optional(),
    behavior: z
      .strictObject({
        followOwner: z.boolean().optional(),
        wander: z.boolean().optional(),
        treeSeeking: z.enum(["idle", "danger", "both"]).optional(),
        maxClimbHeight: z.int().min(2).max(24).optional(),
        canopyTicks: z.int().min(20).max(1200).optional(),
        carryOffspring: z.boolean().optional(),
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
    (e) =>
      e.behavior?.treeSeeking
        ? !e.movement
        : e.behavior?.maxClimbHeight === undefined &&
          e.behavior?.canopyTicks === undefined,
    "Tree seeking requires walking movement. Enable it before setting climbing height or canopy time.",
  )
  .refine(
    (e) => !e.phases?.length || !!e.combat,
    "Set base combat damage before adding phases",
  )
  .refine(
    (e) =>
      [e.attacks ?? [], e.projectiles ?? []].every(
        (xs) => new Set(xs.map((x) => x.id)).size === xs.length,
      ) &&
      (e.attacks ?? []).every(
        (a) =>
          (!a.projectile ||
            e.projectiles?.some((p) => p.id === a.projectile)) &&
          (a.phase ?? 0) <= (e.phases?.length ?? 0),
      ),
    "Use unique IDs, defined projectiles and existing health phases",
  );

export function visualMovementHop(clip: Clip) {
  return (
    !!clip.hopHeight &&
    ["walk", "run", "airborne", "fly", "swim", "climb"].includes(clip.trigger)
  );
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
function arc(v: number) {
  const y = [0];
  while (y[y.length - 1] + v > 0) {
    y.push(y[y.length - 1] + v);
    v = (v - 0.08) * 0.98;
  }
  return [...y, 0];
}

function heightAt(y: number[], tick: number) {
  if (tick <= 0 || tick >= y.length - 1) return 0;
  const i = Math.floor(tick);
  return y[i] * (1 - tick + i) + y[i + 1] * (tick - i);
}

// Mirror CreatureEngine.launchSpeed. Cache the trajectory outside the render loop.
export function hopArc(movement: NonNullable<Creature["engine"]>["movement"]) {
  if (!movement || !("jumpHeight" in movement)) return;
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
    preparationTicks: prep,
    intervalTicks: period - prep,
    landingDelay: (period - (y.length - 1)) / 20,
    phase(seconds: number) {
      const t = (seconds * 20) % period;
      if (t < prep) return { trigger: "prepare", time: t / 20 };
      const landed = t - prep - (y.length - 1);
      if (landed < 0) return { trigger: "airborne", time: (t - prep) / 20 };
      return { trigger: "landing", time: landed / 20 };
    },
    height(seconds: number) {
      return heightAt(y, ((seconds * 20) % period) - prep);
    },
  };
}

// A reaction fires its matching rule once, not a looping movement profile.
// Mirror CreatureEvents.drain and MovementController.step on clear, level ground.
export function eventHops(c: Creature, motion = hopArc(c.engine?.movement)) {
  const hops = new Map<
    string,
    { peak: number; duration: number; height: (seconds: number) => number }
  >();
  const rules = c.engine?.events ?? [];
  const y = arc(motion?.power ?? 0.42); // Native impulse without a hop profile.
  const interval = motion?.intervalTicks ?? Math.max(10, y.length - 1);
  for (const rule of rules) {
    if (!c.animations?.some((a) => a.trigger === rule.on)) continue;
    // Named actions can contain steps but cannot call other named actions.
    const steps = rule.actions
      .flatMap<z.infer<typeof action>>((step) => {
        if (step.type !== "action") return [step];
        const child = rules.find((r) => r.on === step.value);
        return (child?.actions ?? []).map((a) => ({
          ...a,
          delay: (step.delay ?? 0) + (a.delay ?? 0),
        }));
      })
      .sort((a, b) => (a.delay ?? 0) - (b.delay ?? 0));
    const launches: number[] = [];
    for (const step of steps) {
      if (step.type !== "hop") continue;
      const requested = step.delay ?? 0;
      const last = launches.at(-1);
      // Requests pending before the same legal launch coalesce.
      if (last !== undefined && requested <= last) continue;
      let ready = Math.max(requested, last === undefined ? 0 : last + interval);
      for (const pause of steps) {
        if (pause.type !== "pause") continue;
        const start = pause.delay ?? 0;
        if (start <= ready) ready = Math.max(ready, start + pause.ticks);
      }
      launches.push(ready + (motion?.preparationTicks ?? 0));
    }
    if (!launches.length) continue;
    hops.set(rule.on, {
      peak: Math.max(...y),
      duration: (launches.at(-1)! + y.length - 1) / 20,
      height(seconds) {
        const tick = seconds * 20;
        const start = launches.findLast((t) => t <= tick);
        return start === undefined ? 0 : heightAt(y, tick - start);
      },
    });
  }
  return hops;
}

export function exportWarnings(
  target: "Paper" | "Bedrock" | "Fabric",
  creatures: Creature[],
) {
  const warnings = new Set<string>();
  for (const c of creatures) {
    const e = c.engine;
    if (e?.behavior?.treeSeeking || e?.behavior?.carryOffspring)
      warnings.add(
        target === "Bedrock"
          ? "Standalone Bedrock omits tree seeking, canopy rests and parent carrying. Use Fabric or Paper with Geyser for these behaviors."
          : `Use the latest ${target} loader for tree seeking and parent carrying.`,
      );
    if (c.animations?.some((a) => a.hopHeight))
      warnings.add("Visual hops lift the model only, not its hitbox.");
    if (c.animations?.some((a) => a.tracks.some((t) => t.offsets || t.scales)))
      warnings.add(
        "Animated offsets and scale affect the model only, not collision.",
      );
    if (
      e?.movement &&
      "jumpHeight" in e.movement &&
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
        "Update the Paper loader. Studio directs the hidden wolf’s paths and combat. Fitted collision checks the authored box against terrain; native paths and entity contacts still use a uniformly scaled proxy.",
      );
    if (
      e?.movement &&
      "combatOnly" in e.movement &&
      e.movement.combatOnly &&
      c.temperament === "Passive"
    )
      warnings.add(
        "Passive creatures do not acquire combat targets, so combat-only flight stays grounded.",
      );
    if (target === "Bedrock" && e?.physics?.stepHeight !== undefined)
      warnings.add("Standalone Bedrock uses native step height.");
    if (target === "Bedrock" && e?.movement && !("jumpHeight" in e.movement))
      warnings.add(
        "Standalone Bedrock uses native navigation. Flight height, wall climbing and water transitions can differ from Java.",
      );
    if (target === "Bedrock" && e?.movement && "jumpHeight" in e.movement)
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
    if (
      target === "Bedrock" &&
      (e?.phases?.length ||
        c.animations?.some((a) => ["attack", "hurt"].includes(a.trigger)))
    )
      warnings.add(
        "Standalone Bedrock uses native health phases and successful melee attack/hurt signals; timing may differ from Java.",
      );
    if (
      target === "Bedrock" &&
      c.animations?.some(
        (a) => reaction(a.trigger) && !["attack", "hurt"].includes(a.trigger),
      )
    )
      warnings.add(
        "Standalone Bedrock omits one-shots other than attack and hurt.",
      );
    if (
      e?.attacks?.length ||
      e?.rules?.length ||
      e?.personality ||
      e?.projectiles?.length
    )
      warnings.add(
        target === "Bedrock"
          ? "Standalone Bedrock approximates aggression, loyalty, curiosity, simple item lures, timed attacks and projectiles. One unrestricted melee and one straight/ballistic shot per phase; no homing, target-specific moves, areas, effects or Java rule timing. Phases with no supported move have no attack. Shots use a fixed origin and do not trigger the melee animation."
          : "Use the updated loader for behavior rules, timed attacks and particle projectiles. Test in game before publishing.",
      );
    if (
      c.temperament === "Passive" &&
      (e?.attacks?.length || c.animations?.some((a) => a.trigger === "attack"))
    )
      warnings.add("Passive creatures never attack.");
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
