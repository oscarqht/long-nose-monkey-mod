import { hopArc } from "./engine";
import type { Creature } from "./model";

type Components = Record<string, unknown>;

// One navigator and one move control per active group. Keep these independent
// of age, taming and health so those transitions can't reset locomotion.
export function bedrockMotion(c: Creature) {
  const m = c.engine?.movement;
  const wander = c.engine?.behavior?.wander !== false;
  const arc = hopArc(m);
  const ground: Components = {
    "minecraft:jump.static": arc ? { jump_power: arc.power } : {},
    "minecraft:physics": {},
    "minecraft:behavior.float": { priority: 0 },
    ...(arc
      ? {
          "minecraft:movement.jump": {
            jump_delay: { min: arc.landingDelay, max: arc.landingDelay },
          },
        }
      : { "minecraft:movement.basic": {} }),
    ...(m?.type === "climb"
      ? { "minecraft:can_climb": {}, "minecraft:navigation.climb": {} }
      : { "minecraft:navigation.walk": { can_path_over_water: true } }),
  };
  if (wander) ground["minecraft:behavior.random_stroll"] = { priority: 6 };
  if (m?.type === "fly" || m?.type === "hover") {
    const height = m.altitude ?? (m.type === "hover" ? 1 : 3);
    const air: Components = {
      "minecraft:can_fly": {},
      "minecraft:physics": { has_gravity: false, has_collision: true },
      [`minecraft:movement.${m.type}`]: {},
      [`minecraft:navigation.${m.type}`]: {
        can_path_from_air: true,
        can_path_over_water: true,
      },
    };
    if (wander)
      air[`minecraft:behavior.random_${m.type}`] = {
        priority: 6,
        xz_dist: 8,
        y_dist: Math.ceil(height),
        ...(m.type === "hover"
          ? { hover_height: [Math.floor(height), Math.ceil(height)] }
          : {}),
      };
    return {
      base: {
        "minecraft:flying_speed": { value: c.speed },
        ...(!m.combatOnly && air),
      },
      switchModes: m.combatOnly ? { air, ground } : undefined,
    };
  }
  if (m?.type === "swim" || m?.type === "amphibious") {
    const land = m.type === "amphibious";
    const base: Components = {
      "minecraft:physics": { has_gravity: land, has_collision: true },
      "minecraft:breathable": { breathes_air: true, breathes_water: true },
      "minecraft:underwater_movement": { value: c.speed },
      "minecraft:navigation.generic": {
        can_swim: true,
        can_sink: false,
        can_walk: land,
        can_path_over_water: land,
        is_amphibious: land,
      },
      ...(land
        ? { "minecraft:movement.amphibious": {}, "minecraft:jump.static": {} }
        : { "minecraft:movement.sway": { sway_amplitude: 0 } }),
    };
    if (wander) {
      base["minecraft:behavior.random_swim"] = {
        priority: 6,
        xz_dist: 6,
        y_dist: 2,
      };
      if (land) base["minecraft:behavior.random_stroll"] = { priority: 7 };
    }
    return { base };
  }
  return { base: ground };
}
