import type { Creature } from "./model";
import { strToU8 } from "fflate";
import { encode } from "fast-png";

type Files = Record<string, Uint8Array>;
const json = (data: unknown) => strToU8(JSON.stringify(data));

// Bedrock allows one shooter and one melee goal per entity. Resolve ties in
// authoring order, just like the Java brain. Never broaden target restrictions.
export function bedrockCombat(
  c: Creature,
  phase: number,
  damage: number,
  signal: boolean,
  bp: Files,
  rp: Files,
) {
  const goals: Record<string, unknown> = {};
  if (c.temperament === "Passive") return goals;
  const attacks = c.engine?.attacks ?? [];
  const eligible = attacks
    .filter(
      (a) =>
        (a.phase == null || a.phase === phase) &&
        (!a.target || a.target === "any"),
    )
    .sort((a, b) => (b.priority ?? 0) - (a.priority ?? 0));
  const melee = eligible.find((a) => !a.projectile);
  if (!attacks.length || melee) {
    goals["minecraft:attack"] = { damage: melee?.damage ?? damage };
    goals["minecraft:behavior.melee_attack"] = {
      priority: 4,
      ...(melee ? { cooldown_time: melee.cooldown / 20 } : {}),
      ...(signal
        ? { on_attack: { event: "studio:attack", target: "self" } }
        : {}),
    };
  }
  const shot = eligible.find(
    (a) =>
      a.projectile &&
      c.engine?.projectiles?.some(
        (p) => p.id === a.projectile && p.trajectory !== "homing",
      ),
  );
  const p = c.engine?.projectiles?.find((p) => p.id === shot?.projectile);
  if (!shot || !p) return goals;
  const interval = Math.max(shot.cooldown, shot.windup + shot.recovery) / 20;
  // Separate namespace prevents collisions with user-defined species IDs.
  const key = `${c.id}.${shot.id}`,
    identifier = `studio_shot:${key}`;
  goals["minecraft:shooter"] = { def: identifier };
  goals["minecraft:behavior.ranged_attack"] = {
    priority: 3,
    attack_radius_min: shot.minRange ?? 0,
    attack_radius: shot.range,
    attack_interval_min: interval,
    attack_interval_max: interval,
  };
  if (bp[`entities/${key}.json`]) return goals;
  bp[`entities/${key}.json`] = json({
    format_version: "1.21.0",
    "minecraft:entity": {
      description: { identifier, is_spawnable: false, is_summonable: false },
      components: {
        "minecraft:collision_box": { width: 0.1875, height: 0.1875 },
        "minecraft:projectile": {
          power: p.speed / 20,
          gravity: p.trajectory === "ballistic" ? (p.gravity ?? 10) / 400 : 0,
          anchor: 1,
          inertia: 1,
          on_hit: {
            impact_damage: { damage: shot.damage, knockback: !!shot.knockback },
            remove_on_hit: {},
          },
        },
        "minecraft:timer": {
          looping: false,
          time: p.lifetime / 20,
          time_down_event: { event: "studio:expire", target: "self" },
        },
      },
      component_groups: {
        "studio:expired": { "minecraft:instant_despawn": {} },
      },
      events: {
        "studio:expire": { add: { component_groups: ["studio:expired"] } },
      },
    },
  });
  const geometry = `geometry.studio_shot.${key}`;
  rp[`entity/${key}.entity.json`] = json({
    format_version: "1.10.0",
    "minecraft:client_entity": {
      description: {
        identifier,
        materials: { default: "entity_alphatest" },
        textures: { default: `textures/entity/${key}` },
        geometry: { default: geometry },
        render_controllers: [`controller.render.studio.${c.id}`],
      },
    },
  });
  rp[`models/entity/${key}.geo.json`] = json({
    format_version: "1.12.0",
    "minecraft:geometry": [
      {
        description: {
          identifier: geometry,
          texture_width: 16,
          texture_height: 16,
        },
        bones: [
          {
            name: "shot",
            pivot: [0, 0, 0],
            cubes: [
              { origin: [-1.5, -1.5, -1.5], size: [3, 3, 3], uv: [0, 0] },
            ],
          },
        ],
      },
    ],
  });
  const color =
    p.appearance === "fire"
      ? [255, 112, 32, 255]
      : p.appearance === "crystal"
        ? [145, 116, 255, 255]
        : [209, 246, 255, 255];
  rp[`textures/entity/${key}.png`] = encode({
    width: 16,
    height: 16,
    channels: 4,
    data: Uint8Array.from({ length: 1024 }, (_, i) => color[i % 4]),
  });
  return goals;
}
