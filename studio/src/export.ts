import { bedrockCombat } from "./bedrock-combat";
import { bedrockMotion } from "./bedrock-motion";
import { loopTrigger, reaction } from "./engine";
import { rig } from "./rig";
import { collarDyes, hasCollar, redDye, textureRow } from "./collar";
import { uuidV4 } from "./uuid";
import { strToU8, strFromU8, unzipSync, zipSync } from "fflate";
import { encode } from "fast-png";
import {
  Creature,
  collision,
  modelForAge,
  pack,
  pixels,
  sampleHop,
  surfaceOffsets,
} from "./model";
type Files = Record<string, Uint8Array>;
const json = (x: unknown) => strToU8(JSON.stringify(x));
function manifest(
  name: string,
  type: string,
  uuid: string,
  dependency?: string,
) {
  const version = [1, 0, 0];
  return json({
    format_version: 2,
    header: {
      name: `${name} ${type}`,
      description: "Creature Studio",
      uuid,
      version,
      min_engine_version: [1, 21, 0],
    },
    modules: [{ type, uuid: uuidV4(), version }],
    dependencies: dependency ? [{ uuid: dependency, version }] : undefined,
  });
}
function bedrock(c: Creature, r: Files, b: Files, geyser: boolean) {
  const { id, breed, tame, temperament } = c,
    identifier = "studio:" + id,
    geometry = "geometry.studio." + id,
    animation = "animation.studio." + id,
    controller = "controller.render.studio." + id;
  const collar = hasCollar(c);
  const collarTextures = collar
    ? Object.fromEntries(
        collarDyes.map((_, i) => [
          `collar_${i}`,
          `textures/entity/${id}.collar_${i}`,
        ]),
      )
    : {};
  const clips = (c.animations ?? []).filter((a) => !reaction(a.trigger));
  const standing = "!query.is_sitting";
  const airborne = "!query.is_on_ground && !query.is_in_water";
  const ground = clips.some((a) => a.trigger === "airborne")
    ? `${standing} && !(${airborne})`
    : standing;
  const walking = clips.some((a) => a.trigger === "run")
    ? " && query.modified_move_speed <= 0.65"
    : "";
  const conditions: Record<string, string> = {
    sit: "query.is_sitting",
    airborne: `${standing} && ${airborne}`,
    run: `${ground} && query.modified_move_speed > 0.65`,
    walk: `${ground} && query.modified_move_speed > 0.02${walking}`,
    idle: `${ground} && query.modified_move_speed <= 0.02`,
  };
  const property = (name: string) => `query.property('studio:${name}')`;
  const movement = property("movement_state");
  const action = property("action");
  if (geyser) {
    conditions.sit = `${movement} == 3`;
    conditions.airborne = `${property("airborne")} && ${movement} == 4`;
    conditions.run = `${movement} == 2`;
    conditions.walk = clips.some((a) => a.trigger === "run")
      ? `${movement} == 1`
      : `(${movement} == 1 || ${movement} == 2)`;
    conditions.idle =
      c.engine?.movement?.type === "hop_only" &&
      !clips.some((a) => a.trigger === "airborne")
        ? `(${movement} == 0 || ${movement} == 4)`
        : `${movement} == 0`;
  }
  const profile = c.engine?.movement;
  const mode = profile?.type;
  const flight = mode === "fly" || mode === "hover";
  const aquatic = mode === "swim" || mode === "amphibious";
  const underwater =
    mode === "swim" || (aquatic && ["river", "ocean"].includes(c.habitat));
  const spatial = { fly: flight, swim: aquatic, climb: mode === "climb" };
  const combatFlight = profile && "combatOnly" in profile && profile.combatOnly;
  for (const [name, id, query] of [
    ["fly", 5, combatFlight ? property("flying") : airborne],
    ["swim", 6, "query.is_in_water"],
    ["climb", 7, "query.is_wall_climbing"],
  ] as const) {
    const test = geyser
      ? `${movement} == ${id}`
      : spatial[name]
        ? `${standing} && ${query}`
        : "0";
    conditions[name] = test;
    if (!geyser && !spatial[name]) continue;
    // Geyser IDs are exclusive already. Native Molang queries overlap (a
    // climbing mob is also airborne), so mask normal locomotion first.
    if (!geyser) {
      for (const other of ["idle", "walk", "run", "airborne"])
        conditions[other] = `(${conditions[other]}) && !(${test})`;
    }
    const loop = loopTrigger(clips, name);
    if (loop !== name) conditions[loop] = `(${conditions[loop]}) || (${test})`;
  }
  const baby = c.babyParts && modelForAge(c, true);
  const ageQuery = geyser ? `${property("baby_model")} == 1` : "query.is_baby";
  const models = [c, ...(baby ? [baby] : [])].map((model, i) => {
    const parts = model.parts;
    const names = new Map(parts.map((p, j) => [p.id, i ? `baby_${j}` : p.id]));
    // Make age-specific bone names disjoint, even if a user picked baby_0.
    if (i) {
      const used = new Set(c.parts.map((p) => p.id));
      for (const [id, name] of names) {
        let key = name;
        while (used.has(key)) key += "_";
        names.set(id, key);
        used.add(key);
      }
    }
    return { model, names, ...rig(parts) };
  });
  const stride = `math.sin(query.life_time * ${((7 * 180) / Math.PI) * c.tempo})`;
  const wave = `${stride} * ${c.swing}`;
  const moving = geyser
    ? `(${movement} == 1 || ${movement} == 2 || ${movement} == 6 || ${movement} == 7)`
    : flight
      ? `(query.modified_move_speed > 0.02 && !(${conditions.fly}))`
      : aquatic || mode === "climb"
        ? `(query.modified_move_speed > 0.02 || (${conditions.swim}) || (${conditions.climb}))`
        : "query.modified_move_speed > 0.02";
  const fast = geyser
    ? `(${movement} == 2)`
    : "math.clamp((query.modified_move_speed - 0.5) * 2, 0, 1)";
  const preset = Object.fromEntries(
    models.flatMap(({ model, names, legs, drop }) => {
      const height = `${conditions.sit} ? ${-drop} : (${moving} ? (0.28 + 0.2 * ${fast}) * ${stride} * ${stride} : 0.08 * math.sin(query.life_time * ${((2 * 180) / Math.PI) * c.tempo}))`;
      function legRotation(id: string) {
        const leg = legs.get(id);
        return leg
          ? `${conditions.sit} ? ${-leg.tuck} : (${moving} ? ${-leg.stride} * ${stride} * math.min(85, ${c.swing} * (1 + 0.3 * ${fast})) : 0)`
          : 0;
      }
      return model.parts.map(
        (p) =>
          [
            names.get(p.id)!,
            {
              position: p.parent ? undefined : [0, height, 0],
              rotation: [
                legRotation(p.id),
                p.motion === "head"
                  ? "query.target_y_rotation"
                  : p.motion === "tail"
                    ? wave
                    : 0,
                p.motion === "wing"
                  ? `${wave} * ${Math.sign(p.at[0])} * ((${conditions.fly}) ? 1 : 0.25)`
                  : 0,
              ],
            },
          ] as const,
      );
    }),
  );
  const custom: Record<string, unknown> = {};
  const aliases: Record<string, string> = { move: animation };
  const signals = (["hurt", "attack"] as const).filter(
    (name) =>
      !geyser &&
      (name !== "attack" || temperament !== "Passive") &&
      c.animations?.some((a) => a.trigger === name),
  );
  const exported = (c.animations ?? []).filter(
    (a) =>
      geyser ||
      !reaction(a.trigger) ||
      signals.some((name) => name === a.trigger),
  );
  for (const clip of exported) {
    const key = animation + "." + clip.trigger;
    aliases[clip.trigger] = key;
    const duration = +(clip.seconds / c.tempo).toFixed(5);
    type Channels = { rotation?: unknown; position?: unknown; scale?: unknown };
    const channels: Record<string, Channels> = Object.create(null);
    if (clip.overlay) {
      for (const [id, bone] of Object.entries(preset))
        channels[id] = { ...bone };
    }
    for (const { model, names } of models) {
      const ageClip = model.animations!.find(
        (a) => a.trigger === clip.trigger,
      )!;
      for (const {
        part,
        frames,
        times,
        interpolation,
        offsets,
        scales,
      } of ageClip.tracks) {
        function keys(values: number[][]) {
          if (values.length === 1) return values[0];
          return Object.fromEntries(
            [...values, values[0]].map((v, i) => [
              (duration * (times?.[i] ?? i / values.length)).toFixed(5),
              interpolation === "step" && i
                ? { pre: values[i - 1], post: v }
                : v,
            ]),
          );
        }
        // Geometry reflects Z, so rotation signs flip on the other two axes.
        const bone = (channels[names.get(part)!] ??= {});
        bone.rotation = keys(frames.map(([x, y, z]) => [-x, -y, z]));
        if (offsets)
          bone.position = keys(offsets.map(([x, y, z]) => [x, y, -z]));
        if (scales) bone.scale = keys(scales.map((k) => [k, k, k]));
      }
      if (clip.hopHeight) {
        const id = names.get(model.parts[0].id)!;
        if (!Object.hasOwn(channels, id)) channels[id] = {};
        const root = channels[id];
        root.position = Object.fromEntries(
          Array.from({ length: 17 }, (_, i) => [
            ((duration * i) / 16).toFixed(5),
            [0, sampleHop(clip, i / 16), 0],
          ]),
        );
      }
    }
    custom[key] = {
      loop: !reaction(clip.trigger),
      animation_length: duration,
      ...(geyser && reaction(clip.trigger)
        ? { anim_time_update: `${property("action_ticks")} / 20.0` }
        : {}),
      bones: channels,
    };
  }
  let animate = clips.length
    ? [
        { move: clips.map((a) => `!(${conditions[a.trigger]})`).join(" && ") },
        ...clips.map((a) => ({ [a.trigger]: conditions[a.trigger] })),
      ]
    : ["move"];
  if (geyser && c.animations?.some((clip) => reaction(clip.trigger))) {
    // Alternating states restart even identical one-shots. Paper decides when to interrupt,
    // advance or return to locomotion; late viewers sample the current server tick.
    const sequence = property("action_sequence");
    const actions = c.animations.flatMap((clip, i) =>
      reaction(clip.trigger)
        ? [{ [clip.trigger]: `${action} == ${i + 1}` }]
        : [],
    );
    const playing = (other: string) => ({
      on_entry: [`variable.studio_sequence = ${sequence};`],
      animations: actions,
      transitions: [
        { default: `${action} == 0` },
        { [other]: `${sequence} != variable.studio_sequence` },
      ],
    });
    const key = `controller.animation.studio.${id}`;
    r[`animation_controllers/${id}.json`] = json({
      format_version: "1.10.0",
      animation_controllers: {
        [key]: {
          initial_state: "default",
          states: {
            default: {
              animations: animate,
              transitions: [{ first: `${action} != 0` }],
            },
            first: playing("second"),
            second: playing("first"),
          },
        },
      },
    });
    aliases.playback = key;
    animate = ["playback"];
  }
  // Standalone packs use native server events, not Geyser's action clock. Two
  // alternating states restart the same clip without looping while a flag is set.
  const properties: Record<string, unknown> = {},
    nativeEvents: Record<string, unknown> = {};
  if (signals.length) {
    const key = `controller.animation.studio.${id}`;
    const states: Record<string, unknown> = {};
    const mark = signals.map(
      (name) => `variable.last_${name} = ${property(name)};`,
    );
    const transitions = (current = "") =>
      signals
        .filter((name) => name === "hurt" || !current.startsWith("hurt"))
        .map((name) => ({
          [current === name ? name + "_again" : name]:
            `${property(name)} != variable.last_${name}`,
        }));
    states.default = { animations: animate, transitions: transitions() };
    for (const name of signals) {
      properties[`studio:${name}`] = {
        type: "int",
        range: [0, 255],
        default: 0,
        client_sync: true,
      };
      nativeEvents[`studio:${name}`] = {
        set_property: {
          [`studio:${name}`]: `math.mod(${property(name)} + 1, 256)`,
        },
      };
      for (const state of [name, name + "_again"])
        states[state] = {
          on_entry: mark,
          animations: [name],
          transitions: [
            ...transitions(state),
            { default: "query.all_animations_finished" },
          ],
          // Drop an attack that arrived during a higher priority hurt reaction.
          ...(name === "hurt" && signals.includes("attack")
            ? { on_exit: [`variable.last_attack = ${property("attack")};`] }
            : {}),
        };
    }
    r[`animation_controllers/${id}.json`] = json({
      format_version: "1.10.0",
      animation_controllers: { [key]: { initial_state: "default", states } },
    });
    aliases.playback = key;
    animate = ["playback"];
  }
  const geometries = models.map(({ model, names, pivots }, i) => {
    const offsets = surfaceOffsets(model.parts);
    const bones = model.parts.map((p) => {
      const [x, y, z] = pivots.get(p.id)!;
      const pivot = [x, y, -z];
      return {
        name: names.get(p.id)!,
        parent: p.parent ? names.get(p.parent) : undefined,
        pivot,
        cubes: [
          {
            origin: [p.at[0], p.at[1], -p.at[2]].map(
              (x, i) => x - p.size[i] / 2,
            ),
            size: p.size,
            inflate: offsets.get(p),
            uv: [0, textureRow(p) * 64],
          },
        ],
      };
    });
    return {
      description: {
        identifier: i ? `${geometry}.baby` : geometry,
        texture_width: 256,
        texture_height: 512,
        visible_bounds_width: 9,
        visible_bounds_height: 9,
        visible_bounds_offset: [0, 1, 0],
      },
      bones,
    };
  });
  r[`models/entity/${id}.geo.json`] = json({
    format_version: "1.12.0",
    "minecraft:geometry": geometries,
  });
  r[`entity/${id}.entity.json`] = json({
    format_version: "1.10.0",
    "minecraft:client_entity": {
      description: {
        identifier,
        materials: { default: "entity_alphatest" },
        textures: { default: "textures/entity/" + id, ...collarTextures },
        geometry: {
          default: geometry,
          ...(baby && { baby: `${geometry}.baby` }),
        },
        animations: aliases,
        scripts: {
          animate,
          scale: String(c.scale ?? 1),
          ...(signals.length
            ? {
                // Joining a running world must not replay the last historical hit.
                initialize: signals.map(
                  (name) => `variable.last_${name} = ${property(name)};`,
                ),
              }
            : {}),
        },
        render_controllers: [controller],
        spawn_egg: { base_color: c.colors[0], overlay_color: c.colors[1] },
      },
    },
  });
  r[`render_controllers/${id}.json`] = json({
    format_version: "1.8.0",
    render_controllers: {
      [controller]: {
        ...((baby || collar) && {
          arrays: {
            ...(baby && {
              geometries: {
                "Array.forms": ["Geometry.default", "Geometry.baby"],
              },
            }),
            ...(collar && {
              textures: {
                "Array.collars": [
                  "Texture.default",
                  ...Object.keys(collarTextures).map((key) => `Texture.${key}`),
                ],
              },
            }),
          },
        }),
        geometry: baby
          ? `Array.forms[${ageQuery} ? 1 : 0]`
          : "Geometry.default",
        materials: [{ "*": "Material.default" }],
        textures: [
          collar ? `Array.collars[${property("collar")}]` : "Texture.default",
        ],
      },
    },
  });
  r[`animations/${id}.json`] = json({
    format_version: "1.8.0",
    animations: {
      ...custom,
      [animation]: {
        loop: true,
        bones: preset,
      },
    },
  });
  const loot = `loot_tables/entities/${id}.json`;
  b[loot] = json({
    pools:
      c.drop === "none"
        ? []
        : [
            {
              rolls: 1,
              entries: [
                { type: "item", name: "minecraft:" + c.drop, weight: 1 },
              ],
            },
          ],
  });
  const adult =
    breed === "none"
      ? {}
      : {
          "minecraft:breedable": {
            require_tame: false,
            breed_items: ["minecraft:" + breed],
            breeds_with: [
              {
                mate_type: identifier,
                baby_type: identifier,
                breed_event: { event: "minecraft:entity_born", target: "baby" },
              },
            ],
          },
          "minecraft:behavior.breed": { priority: 3, speed_multiplier: 1 },
        };
  const wild: Record<string, unknown> = {};
  if (tame !== "none")
    wild["minecraft:tameable"] = {
      probability: 1,
      tame_items: ["minecraft:" + tame],
      tame_event: { event: "studio:tamed", target: "self" },
    };
  const traits = c.engine?.personality;
  const aggression =
    traits?.aggression ?? (temperament === "Hostile" ? 0.75 : 0);
  if (temperament !== "Passive" && aggression > 0)
    wild["minecraft:behavior.nearest_attackable_target"] = {
      priority: 2,
      entity_types: [
        {
          filters: { test: "is_family", subject: "other", value: "player" },
          max_dist: 16 * aggression,
        },
      ],
    };
  const engine = c.engine;
  const { base, switchModes } = bedrockMotion(c);
  const lure = engine?.rules?.find(
    (r) =>
      r.when === "player_holds" &&
      r.action === "approach" &&
      r.tamed === undefined &&
      !r.cooldown &&
      !r.duration,
  );
  const components: Record<string, unknown> = {
    "minecraft:type_family": { family: [id, "mob"] },
    "minecraft:health": { value: c.health, max: c.health },
    "minecraft:collision_box": collision(c),
    "minecraft:movement": { value: c.speed },
    ...base,
    "minecraft:behavior.look_at_player":
      engine?.behavior?.wander === false &&
      engine.behavior.followOwner === false &&
      !traits?.curiosity
        ? undefined
        : {
            priority: 7,
            ...(traits?.curiosity
              ? { look_distance: 12 * traits.curiosity }
              : {}),
          },
    ...(lure
      ? {
          "minecraft:behavior.tempt": {
            priority: 5,
            items: [`minecraft:${lure.item}`],
            within_radius: lure.distance ?? 10,
          },
        }
      : {}),
    "minecraft:loot": { table: loot },
  };
  const noFall = engine?.physics?.fallDamage === false;
  if (noFall || signals.includes("hurt"))
    components["minecraft:damage_sensor"] = {
      triggers: [
        ...(noFall ? [{ cause: "fall", deals_damage: false }] : []),
        ...(signals.includes("hurt")
          ? [
              {
                cause: "all",
                on_damage: {
                  event: "studio:hurt",
                  target: "self",
                  ...(noFall
                    ? {
                        filters: {
                          test: "has_damage",
                          subject: "self",
                          operator: "!=",
                          value: "fall",
                        },
                      }
                    : {}),
                },
              },
            ]
          : []),
      ],
    };
  if (temperament !== "Passive")
    components["minecraft:behavior.hurt_by_target"] = { priority: 1 };
  const attacks = (phase: number, damage: number) =>
    bedrockCombat(c, phase, damage, signals.includes("attack"), b, r);
  const phasedAttacks = engine?.phases?.length && engine.attacks?.length;
  if (!phasedAttacks && !geyser)
    Object.assign(components, attacks(0, engine?.combat?.damage ?? 3));
  // Evaluate disjoint health bands on the server, including healing, reload
  // and damage that skips several thresholds. Never replace wild/tame/age groups.
  const phases = engine?.phases ?? [];
  const groups: Record<string, unknown> = {};
  const controllers: Record<string, string> = {};
  if (switchModes) {
    const key = `controller.animation.studio.${id}.flight`;
    controllers.flight = key;
    properties["studio:flying"] = {
      type: "bool",
      default: false,
      client_sync: true,
    };
    for (const name of ["air", "ground"] as const) {
      const other = name === "air" ? "ground" : "air";
      groups[`studio:${name}`] = switchModes[name];
      nativeEvents[`studio:${name}`] = {
        remove: { component_groups: [`studio:${other}`] },
        add: { component_groups: [`studio:${name}`] },
        set_property: { "studio:flying": name === "air" },
      };
    }
    b[`animation_controllers/${id}.flight.json`] = json({
      format_version: "1.10.0",
      animation_controllers: {
        [key]: {
          initial_state: "default",
          states: {
            default: {
              transitions: [
                { air: "query.has_target && !query.is_sitting" },
                { ground: "1" },
              ],
            },
            ground: {
              on_entry: ["@s studio:ground"],
              transitions: [{ air: "query.has_target && !query.is_sitting" }],
            },
            air: {
              on_entry: ["@s studio:air"],
              transitions: [
                { ground: "!query.has_target || query.is_sitting" },
              ],
            },
          },
        },
      },
    });
  }
  const phaseController = `controller.animation.studio.${id}.health`;
  if (phases.length) {
    controllers.health = phaseController;
    const bands = [
      { speed: c.speed, damage: engine!.combat!.damage },
      ...phases,
    ];
    const names = bands.map((_, i) => `studio:phase_${i}`);
    const health = "(query.health / query.max_health)";
    const transitions = bands.map((_, i) => ({
      [`phase_${i}`]: [
        ...(i ? [`${health} < ${phases[i - 1].belowHealth}`] : []),
        ...(i < phases.length ? [`${health} >= ${phases[i].belowHealth}`] : []),
      ].join(" && "),
    }));
    const states: Record<string, unknown> = { default: { transitions } };
    bands.forEach(({ speed, damage }, i) => {
      const name = names[i];
      groups[name] = {
        "minecraft:movement": { value: speed },
        ...(flight ? { "minecraft:flying_speed": { value: speed } } : {}),
        ...(aquatic
          ? { "minecraft:underwater_movement": { value: speed } }
          : {}),
        ...(phasedAttacks && !geyser
          ? attacks(i, damage)
          : temperament !== "Passive"
            ? { "minecraft:attack": { damage } }
            : {}),
      };
      nativeEvents[name] = {
        remove: { component_groups: names.filter((n) => n !== name) },
        add: { component_groups: [name] },
      };
      states[`phase_${i}`] = {
        on_entry: [`@s ${name}`],
        transitions: transitions.filter((_, j) => j !== i),
      };
    });
    b[`animation_controllers/${id}.health.json`] = json({
      format_version: "1.10.0",
      animation_controllers: {
        [phaseController]: { initial_state: "default", states },
      },
    });
  }
  if (collar && !geyser) {
    properties["studio:collar"] = {
      type: "int",
      range: [0, collarDyes.length],
      default: 0,
      client_sync: true,
    };
    for (const [i, [name]] of collarDyes.entries()) {
      nativeEvents[`studio:dye_${name}`] = {
        set_property: { "studio:collar": i + 1 },
      };
    }
  }
  b[`entities/${id}.json`] = json({
    format_version: "1.21.0",
    "minecraft:entity": {
      description: {
        identifier,
        is_spawnable: true,
        is_summonable: true,
        is_experimental: false,
        ...(Object.keys(properties).length ? { properties } : {}),
        ...(Object.keys(controllers).length
          ? {
              animations: controllers,
              scripts: { animate: Object.keys(controllers) },
            }
          : {}),
      },
      components,
      component_groups: {
        ...groups,
        "studio:wild": wild,
        "studio:tamed": {
          "minecraft:is_tamed": {},
          "minecraft:sittable": {},
          ...(collar &&
            !geyser && {
              "minecraft:interact": {
                interactions: collarDyes.map(([name], i) => ({
                  on_interact: {
                    filters: {
                      all_of: [
                        { test: "is_owner", subject: "other", value: true },
                        {
                          test: "has_equipment",
                          subject: "other",
                          domain: "hand",
                          value: `minecraft:${name}_dye`,
                        },
                        {
                          test: "int_property",
                          domain: "studio:collar",
                          operator: "!=",
                          value: i + 1,
                        },
                      ],
                    },
                    event: `studio:dye_${name}`,
                    target: "self",
                  },
                  use_item: true,
                  interact_text: "action.interact.dye",
                })),
              },
            }),
          "minecraft:behavior.stay_while_sitting": { priority: 1 },
          "minecraft:behavior.follow_owner":
            engine?.behavior?.followOwner === false
              ? undefined
              : {
                  priority: 5,
                  speed_multiplier: 1.2,
                  start_distance: 6 - 4 * (traits?.loyalty ?? 0),
                  stop_distance: 2,
                },
        },
        "studio:adult": adult,
        "studio:baby": {
          "minecraft:is_baby": {},
          "minecraft:scale": { value: 0.55 },
          "minecraft:ageable": {
            duration: 1200,
            grow_up: { event: "studio:grow", target: "self" },
          },
        },
      },
      events: {
        ...nativeEvents,
        "minecraft:entity_spawned": {
          add: { component_groups: ["studio:wild", "studio:adult"] },
        },
        "minecraft:entity_born": {
          remove: { component_groups: ["studio:adult"] },
          add: { component_groups: ["studio:wild", "studio:baby"] },
        },
        "studio:grow": {
          remove: { component_groups: ["studio:baby"] },
          add: { component_groups: ["studio:adult"] },
        },
        "studio:tamed": {
          remove: { component_groups: ["studio:wild"] },
          add: { component_groups: ["studio:tamed"] },
          ...(collar &&
            !geyser && { set_property: { "studio:collar": redDye + 1 } }),
        },
      },
    },
  });
  if (c.habitat !== "manual")
    b[`spawn_rules/${id}.json`] = json({
      format_version: "1.8.0",
      "minecraft:spawn_rules": {
        description: {
          identifier,
          population_control: underwater ? "water_animal" : "animal",
        },
        conditions: [
          {
            [underwater
              ? "minecraft:spawns_underwater"
              : "minecraft:spawns_on_surface"]: {},
            "minecraft:weight": { default: 6 },
            "minecraft:biome_filter": {
              test: "has_biome_tag",
              operator: "==",
              value: c.habitat,
            },
          },
        ],
      },
    });
}
// Use the creature palette for a distinct, transparent inventory sprite.
function eggIcon(colors: string[]) {
  const pattern = [
    "     ######     ",
    "    #......#    ",
    "   #..**....#   ",
    "   #..**..**#   ",
    "  #.......***#  ",
    "  #.**.....**#  ",
    " #.****.......# ",
    " #.***...**...# ",
    " #......****..# ",
    " #......***...# ",
    " #..**......**# ",
    " #.****.....**# ",
    "  #.**..**...#  ",
    "   #....**..#   ",
    "    ##....##    ",
    "      ####      ",
  ];
  const data = new Uint8Array(16 * 16 * 4);
  for (const [i, pixel] of [...pattern.join("")].entries()) {
    if (pixel === " ") continue;
    const rgb = parseInt(colors[pixel === "*" ? 3 : 0].slice(1), 16);
    const shade = pixel === "#" ? 0.45 : i >= 160 ? 0.8 : 1;
    data.set(
      [
        ((rgb >> 16) & 255) * shade,
        ((rgb >> 8) & 255) * shade,
        (rgb & 255) * shade,
        255,
      ],
      i * 4,
    );
  }
  return encode({ width: 16, height: 16, channels: 4, data });
}

export function fabricJar(loader: Uint8Array, creatures: Creature[]) {
  const mod = unzipSync(loader);
  const metadata = JSON.parse(strFromU8(mod["fabric.mod.json"]));
  if (
    metadata.id !== "longnosemonkey" ||
    !mod["com/longnosemonkey/StudioMob.class"]?.length ||
    !mod["com/longnosemonkey/FabricDriver.class"]?.length ||
    !mod["com/longnosemonkey/TreeSequence.class"]?.length ||
    !mod["com/longnosemonkey/CreatureFamily.class"]?.length ||
    !mod["com/longnosemonkey/taming-items.json"]?.length ||
    !mod["com/longnosemonkey/SpatialMotion.class"]?.length ||
    !mod["com/longnosemonkey/CreatureCombat.class"]?.length
  )
    throw Error(
      "Invalid or outdated Fabric loader. Rebuild the Studio loader.",
    );
  const files = unzipSync(bundle("Fabric", creatures));
  const assets = unzipSync(files["studio-java.zip"]);
  metadata.name = "Creature Studio: " + creatures.map((c) => c.name).join(", ");
  metadata.description =
    "Creature Studio pack with Creative spawn eggs. Includes Long-Nose Monkey.";
  return zipSync({
    ...mod,
    ...assets,
    "fabric.mod.json": json(metadata),
    "studio/creatures.json": files["creatures.json"],
  });
}

export function bundle(
  target: "Paper" | "Fabric" | "Bedrock",
  creatures: Creature[],
) {
  const data = pack.parse({ version: 1, creatures }),
    r: Files = {},
    b: Files = {},
    j: Files = {},
    uuid = uuidV4();
  const label =
    data.creatures.length === 1 ? data.creatures[0].name : "Woodland";
  r["manifest.json"] = manifest(label, "resources", uuid);
  b["manifest.json"] = manifest(label, "data", uuidV4(), uuid);
  j["pack.mcmeta"] = json({
    pack: { description: "Creature Studio", min_format: 97, max_format: 97 },
  });
  const names = Object.fromEntries(
    creatures.map((c) => ["entity.studio." + c.id, c.name]),
  );
  if (target === "Fabric")
    for (const c of data.creatures) {
      const egg = c.id + "_spawn_egg";
      names["item.studio." + egg] = c.name + " Spawn Egg";
      j[`assets/studio/items/${egg}.json`] = json({
        model: { type: "minecraft:model", model: "studio:item/" + egg },
      });
      j[`assets/studio/models/item/${egg}.json`] = json({
        parent: "minecraft:item/generated",
        textures: { layer0: "studio:item/" + egg },
      });
      j[`assets/studio/textures/item/${egg}.png`] = eggIcon(c.colors);
    }
  j["assets/studio/lang/en_us.json"] = json(names);
  r["texts/languages.json"] = json(["en_US"]);
  r["texts/en_US.lang"] = strToU8(
    creatures
      .map(
        (c) =>
          `entity.studio:${c.id}.name=${c.name}\nitem.spawn_egg.entity.studio:${c.id}.name=${c.name} Spawn Egg`,
      )
      .join("\n"),
  );
  for (const c of data.creatures) {
    const { id } = c,
      atlas = (collarRgb?: number) =>
        encode({
          width: 256,
          height: 512,
          channels: 4,
          data: pixels(c, collarRgb),
        }),
      texture = atlas();
    j[
      `assets/studio/textures/${target === "Paper" ? "item" : "entity"}/${id}.png`
    ] = target === "Paper" && hasCollar(c) ? atlas(0xffffff) : texture;
    if (target !== "Fabric") r[`textures/entity/${id}.png`] = texture;
    if (hasCollar(c))
      collarDyes.forEach(([, rgb], i) => {
        const path = `textures/entity/${id}.collar_${i}.png`;
        if (target === "Fabric") j[`assets/studio/${path}`] = atlas(rgb);
        else r[path] = atlas(rgb);
      });
    if (target !== "Fabric") bedrock(c, r, b, target === "Paper");
    if (target === "Paper") {
      for (const isBaby of c.babyParts ? [false, true] : [false]) {
        const model = modelForAge(c, isBaby);
        const offsets = surfaceOffsets(model.parts);
        // Rigid descendants share their closest animated ancestor's display.
        const base = isBaby ? `${id}/baby` : id;
        const groups = new Map<string, Creature["parts"]>();
        if (!isBaby) groups.set(id, model.parts);
        const moving = new Set(
          (model.animations ?? []).flatMap((a) => a.tracks.map((t) => t.part)),
        );
        const owners = new Map<string, string>();
        for (const part of model.parts) {
          const owner =
            !part.parent || part.motion !== "fixed" || moving.has(part.id)
              ? part.id
              : owners.get(part.parent)!;
          owners.set(part.id, owner);
          const path = `${base}/${owner}`;
          if (!groups.has(path)) groups.set(path, []);
          groups.get(path)!.push(part);
        }
        for (const [path, parts] of groups) {
          const item = (key: string) => ({
            type: "minecraft:model",
            model: "studio:item/" + key,
          });
          const variant = `${id}/_collar/${path.slice(id.length + 1) || "_whole"}`;
          const hasDyeablePart = parts.some((p) => p.collar);
          const writeModel = (key: string, parts: Creature["parts"]) => {
            j[`assets/studio/models/item/${key}.json`] = json({
              textures: {
                skin: "studio:item/" + id,
                particle: "studio:item/" + id,
              },
              elements: parts.map((p) => {
                const point = (s: number) =>
                  p.at.map(
                    (v, i) =>
                      8 + (v + s * (p.size[i] / 2 + offsets.get(p)!)) / 4,
                  );
                return {
                  from: point(-1),
                  to: point(1),
                  faces: Object.fromEntries(
                    ["north", "south", "east", "west", "up", "down"].map(
                      (f) => [
                        f,
                        {
                          texture: "#skin",
                          uv: [0, textureRow(p) * 2, 1, textureRow(p) * 2 + 1],
                          ...(p.collar && { tintindex: 0 }),
                        },
                      ],
                    ),
                  ),
                };
              }),
            });
          };
          const wild = hasDyeablePart ? parts.filter((p) => !p.collar) : parts;
          if (wild.length) writeModel(path, wild);
          if (hasDyeablePart) writeModel(variant, parts);
          j[`assets/studio/items/${path}.json`] = json({
            model: hasDyeablePart
              ? {
                  type: "minecraft:condition",
                  property: "minecraft:custom_model_data",
                  index: 0,
                  on_false: wild.length
                    ? item(path)
                    : { type: "minecraft:empty" },
                  on_true: {
                    ...item(variant),
                    tints: [
                      {
                        type: "minecraft:custom_model_data",
                        index: 0,
                        default: 0xff000000 | collarDyes[redDye][1],
                      },
                    ],
                  },
                }
              : item(path),
          });
        }
      }
    }
  }
  if (target === "Bedrock")
    return zipSync({
      "Woodland-RP.mcpack": zipSync(r),
      "Woodland-BP.mcpack": zipSync(b),
    });
  const spec = json(data);
  if (spec.length >= 1_000_000)
    throw new RangeError(
      "Creature definitions exceed the Java loader limit; split this pack.",
    );
  const files: Files = {
    "creatures.json": spec,
    "studio-java.zip": zipSync(j),
  };
  if (target === "Paper") files["studio-geyser.zip"] = zipSync(r);
  return zipSync(files);
}
