import { capabilityCatalog } from "./src/capabilities";
import {
  confirmation,
  grilling,
  generateInterview,
  readInterview,
  hasConfirmation,
} from "./src/grilling";
import {
  advance,
  arena,
  initial,
  inspectArena,
  hopTest,
} from "./src/simulation";
import Simulation from "./app/simulation";
import {
  sampleTrack,
  loopTrigger,
  hopArc,
  eventHops,
  exportWarnings,
  convertVisualHops,
} from "./src/engine";
import { rig, joint } from "./src/rig";
import { Box3, Euler, Group, OrthographicCamera, Vector3 } from "three";
import { framePack, packLineup, previewActions } from "./src/preview";
import { generationState, pendingGeneration } from "./src/packs";
import { GET, POST } from "./app/api/packs/route";
import { mkdirSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import test from "node:test";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import EngineFields from "./app/engine-fields";
import View from "./app/view";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { unzipSync, strFromU8, zipSync } from "fflate";
import { decode } from "fast-png";
import {
  animationPrompt,
  dimensions,
  collision,
  blankCreature,
  options,
  creature,
  sample,
  pack,
  generateReply,
  parseReply,
  pixels,
  sampleHop,
  sampleRotation,
  surfaceOffsets,
} from "./src/model";
import { bundle, fabricJar } from "./src/export";
import { collarDyes, collarRow, redDye } from "./src/collar";
import { readPlan } from "./src/plan-stream";
const creatures = [sample(), sample(1), sample(2)];
creatures[0].animations = [
  {
    name: "Curious tilt",
    trigger: "idle",
    seconds: 2,
    tracks: [
      {
        part: "head",
        frames: [
          [0, 0, 0],
          [0, 0, 30],
          [0, 0, 0],
          [0, 0, -30],
        ],
      },
    ],
  },
  {
    name: "Strut",
    trigger: "walk",
    seconds: 1,
    tracks: [
      {
        part: "head",
        frames: [
          [15, 12, 0],
          [-15, -12, 0],
        ],
      },
      ...creatures[0].parts
        .filter((p) => p.motion === "leg")
        .map((p) => ({
          part: p.id,
          frames: [
            [30 * Math.sign(p.at[0] * p.at[2]), 0, 0],
            [-30 * Math.sign(p.at[0] * p.at[2]), 0, 0],
          ] as [number, number, number][],
        })),
    ],
  },
  {
    name: "Bow",
    trigger: "sit",
    seconds: 1,
    tracks: [{ part: "head", frames: [[35, 0, 0]] }],
  },
];
const json = (x: Uint8Array) => JSON.parse(strFromU8(x));

test("cookie taming survives AI replies and all exports independently of luring and breeding", () => {
  const base = { ...blankCreature(), id: "wrinkler", name: "Wrinkler" };
  for (const tame of ["cookie", "golden_carrot", "cooked_salmon", "honey_bottle", "wheat", "bone", "none"]) {
    assert.ok(options.tame.includes(tame));
    assert.equal(creature.parse({ ...base, tame }).tame, tame);
  }
  for (const tame of ["not_a_food", "minecraft:cookie", "air", ""]) {
    assert.ok(!creature.safeParse({ ...base, tame }).success);
  }
  assert.ok(!creature.safeParse({ ...base, breed: "cookie" }).success);
  for (const prompt of [grilling, animationPrompt])
    assert.match(prompt, /"tame":"cookie"/);
  const engine = {
    rules: [{ when: "player_holds", item: "cocoa_beans", action: "approach" }],
    behavior: { followOwner: true },
  };
  const mob = parseReply(
    JSON.stringify({
      message: "Tame with cookies",
      creature: { ...base, tame: "cookie", engine },
    }),
    base,
  ).creature;
  const jar = unzipSync(
    fabricJar(readFileSync("public/Fabric-loader.jar"), [mob]),
  );
  assert.deepEqual(
    json(jar["com/longnosemonkey/taming-items.json"]),
    options.tame,
  );
  const paper = unzipSync(bundle("Paper", [mob]));
  assert.ok(paper["studio-geyser.zip"]);
  for (const spec of [jar["studio/creatures.json"], paper["creatures.json"]]) {
    const [saved] = json(spec).creatures;
    assert.equal(saved.tame, "cookie");
    assert.deepEqual(saved.engine.rules, engine.rules);
    assert.equal(saved.engine.behavior.followOwner, true);
  }
  const addon = unzipSync(bundle("Bedrock", [mob]));
  const bp = unzipSync(addon["Woodland-BP.mcpack"]);
  const entity = json(bp["entities/wrinkler.json"])["minecraft:entity"];
  const groups = entity.component_groups;
  assert.deepEqual(groups["studio:wild"]["minecraft:tameable"].tame_items, [
    "minecraft:cookie",
  ]);
  assert.deepEqual(entity.components["minecraft:behavior.tempt"].items, [
    "minecraft:cocoa_beans",
  ]);
  assert.ok(groups["studio:tamed"]["minecraft:behavior.follow_owner"]);
});

test("reject duplicate IDs, broken hierarchy, executable fields and invalid bounds", () => {
  const a = sample();
  for (const value of [
    [a, a],
    [{ ...a, health: 0 }],
    [{ ...a, parts: a.parts.reverse() }],
    [{ ...a, command: "no" }],
  ])
    assert.throws(() => pack.parse({ version: 1, creatures: value }));
  assert.throws(() => parseReply("bad", "a"));
  assert.equal(
    parseReply(
      JSON.stringify({ message: "done", creature: sample() }),
      "original",
    ).creature.id,
    "original",
  );
});
test("correct an out-of-bounds tall creature without relaxing validation", async () => {
  const current = sample();
  const reply = {
    message: "完成",
    creature: { ...sample(1), name: "呆头鸵鸟" },
  };
  const head = reply.creature.parts.find((part) => part.id === "head")!;
  head.at[1] = 49;
  const invalid = JSON.stringify(reply);
  assert.throws(() => parseReply(invalid, current), { name: "ZodError" });
  const result = await generateReply(current, async (correction) => {
    if (!correction) return invalid;
    assert.equal(correction.text, invalid);
    assert.match(correction.feedback, /creature\.parts\.\d+\.at\.1.*48/);
    head.at[1] = 48;
    return JSON.stringify(reply);
  });
  assert.equal(result.creature.id, current.id);
  assert.equal(result.creature.name, "呆头鸵鸟");
  assert.deepEqual(result.creature.parts, reply.creature.parts);
});
test("failed correction preserves the last creature and never retries transport errors", async () => {
  const current = sample(),
    snapshot = structuredClone(current);
  let calls = 0;
  await assert.rejects(
    generateReply(current, async (correction) => {
      calls++;
      if (!correction) return "{";
      assert.match(correction.feedback, /Malformed JSON/);
      return JSON.stringify({
        message: "bad",
        creature: { ...current, health: 0 },
      });
    }),
    { name: "ZodError" },
  );
  assert.equal(calls, 2);
  assert.deepEqual(current, snapshot);
  await assert.rejects(
    generateReply(current, async () => {
      calls++;
      throw new SyntaxError("broken stream");
    }),
    /broken stream/,
  );
  assert.equal(calls, 3);
});
test("split UTF8 and incomplete stream", async () => {
  async function* chunks(done = true) {
    for (const b of Buffer.from(
      'data: {"choices":[{"delta":{"content":"葉"}}]}\n' +
        (done ? "data: [DONE]\n" : ""),
    ))
      yield Uint8Array.of(b);
  }
  assert.equal(await readPlan(chunks(), () => {}), "葉");
  await assert.rejects(readPlan(chunks(false), () => {}));
});
test("custom baby geometry keeps identity, legacy fallback and age-selected exports", () => {
  const adult = sample();
  const kit = creature.parse({
    ...adult,
    babyParts: adult.parts.map((p) =>
      p.id === "body"
        ? { ...p, size: [8, 7, 11] }
        : p.id.endsWith("_eye")
          ? { ...p, size: [5, 7, 1] }
          : p,
    ),
    animations: [
      {
        name: "Tilt",
        trigger: "idle",
        seconds: 1,
        tracks: [{ part: "head", frames: [[0, 0, 10]] }],
      },
    ],
  });
  assert.equal(kit.id, adult.id);
  assert.deepEqual(kit.parts, adult.parts);
  assert.throws(() => creature.parse({ ...kit, babyParts: [] }));
  assert.throws(() =>
    creature.parse({ ...kit, babyParts: [kit.babyParts![1]] }),
  );
  assert.deepEqual(
    parseReply(
      JSON.stringify({
        message: "Renamed",
        creature: { ...adult, name: "New name" },
      }),
      kit,
    ).creature.babyParts,
    kit.babyParts,
  );
  const paper = unzipSync(bundle("Paper", [kit, sample(1)]));
  const fabric = unzipSync(bundle("Fabric", [kit]));
  assert.deepEqual(json(fabric["creatures.json"]).creatures[0], kit);
  assert.deepEqual(json(paper["creatures.json"]).creatures[0], kit);
  const java = unzipSync(paper["studio-java.zip"]);
  const body = (path: string) =>
    json(java[`assets/studio/models/item/mosswing/${path}.json`]).elements[0];
  assert.equal(body("body").to[0] - body("body").from[0], 11 / 4);
  assert.equal(body("baby/body").to[0] - body("baby/body").from[0], 8 / 4);
  assert.ok(!Object.keys(java).some((k) => k.includes("emberfox/baby/")));
  const standalone = unzipSync(bundle("Bedrock", [kit, sample(1)]));
  for (const [file, test] of [
    [paper["studio-geyser.zip"], "query.property('studio:baby_model') == 1"],
    [standalone["Woodland-RP.mcpack"], "query.is_baby"],
  ] as const) {
    const rp = unzipSync(file);
    const models = json(rp["models/entity/mosswing.geo.json"])[
      "minecraft:geometry"
    ];
    assert.equal(models.length, 2);
    assert.deepEqual(
      json(rp["entity/mosswing.entity.json"])["minecraft:client_entity"]
        .description.geometry,
      {
        default: models[0].description.identifier,
        baby: models[1].description.identifier,
      },
    );
    assert.deepEqual(models[1].bones[0].cubes[0].size, [8, 7, 11]);
    assert.equal(
      models[1].bones.filter(
        (b: { cubes: { size: number[] }[] }) =>
          b.cubes[0].size.join() === "5,7,1",
      ).length,
      2,
    );
    const controller = json(rp["render_controllers/mosswing.json"])
      .render_controllers["controller.render.studio.mosswing"];
    assert.deepEqual(controller.arrays.geometries["Array.forms"], [
      "Geometry.default",
      "Geometry.baby",
    ]);
    assert.equal(controller.geometry, `Array.forms[${test} ? 1 : 0]`);
    const bones = json(rp["animations/mosswing.json"]).animations[
      "animation.studio.mosswing.idle"
    ].bones;
    assert.deepEqual(
      bones.head.rotation,
      bones[models[1].bones[2].name].rotation,
    );
    assert.equal(
      json(rp["models/entity/emberfox.geo.json"])["minecraft:geometry"].length,
      1,
    );
  }
  const entity = "entities/mosswing.json";
  const bp = json(unzipSync(standalone["Woodland-BP.mcpack"])[entity])[
    "minecraft:entity"
  ];
  const legacy = unzipSync(bundle("Bedrock", [adult]));
  const legacyEntity = json(unzipSync(legacy["Woodland-BP.mcpack"])[entity])[
    "minecraft:entity"
  ];
  assert.deepEqual(bp.component_groups, legacyEntity.component_groups);
  assert.deepEqual(bp.events, legacyEntity.events);
});

for (const target of ["Bedrock", "Fabric", "Paper"] as const)
  test(target + " multi-creature roundtrip", () => {
    const bytes = bundle(target, creatures),
      outer = unzipSync(bytes);
    const bed = target === "Bedrock";
    if (!bed)
      assert.deepEqual(json(outer["creatures.json"]), {
        version: 1,
        creatures,
      });
    const assets = unzipSync(
      outer[bed ? "Woodland-RP.mcpack" : "studio-java.zip"],
    );
    for (const c of creatures) {
      const { id } = c;
      assert.deepEqual(
        decode(
          assets[
            (bed ? "" : "assets/studio/") +
              `textures/${target === "Paper" ? "item" : "entity"}/${id}.png`
          ],
        ).data,
        pixels(c),
      );
      if (bed) {
        const bones = json(assets[`models/entity/${id}.geo.json`])[
          "minecraft:geometry"
        ][0].bones;
        const paw = c.parts.findIndex((p) => p.id === "left_front_paw");
        assert.equal(bones[paw].cubes[0].inflate, 1 / 64);
        const bp = unzipSync(outer["Woodland-BP.mcpack"]);
        assert.equal(
          json(bp["manifest.json"]).dependencies[0].uuid,
          json(assets["manifest.json"]).header.uuid,
        );
        assert.equal(
          json(bp[`entities/${id}.json`])["minecraft:entity"].components[
            "minecraft:health"
          ].max,
          c.health,
        );
        assert.equal(
          json(assets[`models/entity/${id}.geo.json`])["minecraft:geometry"][0]
            .bones.length,
          c.parts.length,
        );
      }
      if (target === "Paper") {
        const paw = c.parts.findIndex((p) => p.id === "left_front_paw");
        const element = json(assets[`assets/studio/models/item/${id}.json`])
          .elements[paw];
        assert.ok(
          Math.abs(
            (element.to[0] - element.from[0]) * 4 -
              (c.parts[paw].size[0] + 2 / 64),
          ) < 1e-6,
        );
        assert.equal(
          json(assets[`assets/studio/models/item/${id}.json`]).elements.length,
          c.parts.length,
        );
        assert.equal(
          json(
            unzipSync(outer["studio-geyser.zip"])[`entity/${id}.entity.json`],
          )["minecraft:client_entity"].description.identifier,
          "studio:" + id,
        );
      }
    }
    if (process.env.SAMPLES)
      writeFileSync(
        "../outputs/" + target + (bed ? ".mcaddon" : ".zip"),
        bytes,
      );
  });
test("pose patches preserve non-animation data and reject invalid tracks", () => {
  const original = sample(),
    clips = creatures[0].animations!,
    clip = clips[0];
  const apply = (animations: unknown) =>
    parseReply(JSON.stringify({ message: "Done", animations }), original)
      .creature;
  assert.deepEqual(apply(clips), creatures[0]);
  const hop = {
    ...clip,
    trigger: "walk",
    seconds: 1,
    hopHeight: 32,
    tracks: [],
  };
  const hopping = apply([hop]);
  const walk = hopping.animations![0];
  assert.equal(sampleHop(clip, 0.5), 0);
  assert.deepEqual(
    [0, 0.25, 0.5, 0.75, 1, 1.5].map((t) => sampleHop(walk, t)),
    [0, 24, 32, 24, 0, 32],
  );
  for (const hopHeight of [-1, 0, 65])
    assert.throws(() => apply([{ ...hop, hopHeight }]));
  for (const tracks of [[], [{ part: "body", frames: [[10, 0, 0]] }]]) {
    const mob = apply([{ ...hop, tracks }]);
    for (const bytes of [
      unzipSync(bundle("Bedrock", [mob]))["Woodland-RP.mcpack"],
      unzipSync(bundle("Paper", [mob]))["studio-geyser.zip"],
    ]) {
      const animations = json(
        unzipSync(bytes)[`animations/${mob.id}.json`],
      ).animations;
      const root = animations[`animation.studio.${mob.id}.walk`].bones.body;
      assert.deepEqual(root.position["0.50000"], [0, 32, 0]);
      assert.deepEqual(root.position["1.00000"], [0, 0, 0]);
      if (tracks.length) assert.deepEqual(root.rotation, [-10, 0, 0]);
    }
  }
  assert.deepEqual(
    parseReply(
      JSON.stringify({ message: "ok", creature: original }),
      apply(clips),
    ).creature.animations,
    clips,
  );
  for (const bad of [
    [clip, clip],
    [{ ...clip, trigger: "burrow" }],
    [{ ...clip, seconds: 0 }],
    [{ ...clip, tracks: [...clip.tracks, ...clip.tracks] }],
    [{ ...clip, tracks: [{ part: "missing", frames: [[0, 0, 0]] }] }],
    [{ ...clip, tracks: [{ part: "head", frames: [[0, 300, 0]] }] }],
  ])
    assert.throws(() => apply(bad));
  assert.deepEqual(sampleRotation(clip.tracks[0].frames, 0.875), [0, 0, -15]);
  assert.deepEqual(sampleRotation(clips[2].tracks[0].frames, 2.4), [35, 0, 0]);
});
test("state driven Bedrock and Geyser clips and Paper rigid child groups", () => {
  const paper = unzipSync(bundle("Paper", creatures)),
    java = unzipSync(paper["studio-java.zip"]);
  const models = Object.keys(java).filter((k) =>
    k.startsWith("assets/studio/models/item/mosswing/"),
  );
  assert.equal(
    models.reduce((n, k) => n + json(java[k]).elements.length, 0),
    creatures[0].parts.length,
  );
  assert.ok(
    json(java["assets/studio/models/item/mosswing/head.json"]).elements.length >
      1,
  );
  for (const bytes of [
    paper["studio-geyser.zip"],
    unzipSync(bundle("Bedrock", creatures))["Woodland-RP.mcpack"],
  ]) {
    const r = unzipSync(bytes),
      desc = json(r["entity/mosswing.entity.json"])["minecraft:client_entity"]
        .description;
    const geometry = json(r["models/entity/mosswing.geo.json"])[
      "minecraft:geometry"
    ][0];
    const hip = geometry.bones.find(
      (b: { name: string }) => b.name === "left_front",
    );
    assert.deepEqual(hip.pivot, [3.55, 5.5, -5]);
    assert.deepEqual(hip.cubes[0].origin, [1.6, 0, -7]);
    const clips = json(r["animations/mosswing.json"]).animations;
    assert.match(
      clips[desc.animations.move].bones.left_front.rotation[0],
      bytes === paper["studio-geyser.zip"]
        ? /studio:movement_state/
        : /query.is_sitting/,
    );
    assert.ok(clips[desc.animations.move].bones.body.position);
    assert.equal(desc.scripts.animate.length, 4);
    assert.deepEqual(
      clips[desc.animations.idle].bones.head.rotation["0.50000"],
      [0, 0, 30],
    );
    assert.deepEqual(
      clips[desc.animations.sit].bones.head.rotation,
      [-35, 0, 0],
    );
    assert.ok(clips[desc.animations.walk]);
  }
});

test("Bedrock manifests use distinct v4 IDs without crypto.randomUUID", () => {
  const original = Object.getOwnPropertyDescriptor(crypto, "randomUUID");
  Object.defineProperty(crypto, "randomUUID", {
    configurable: true,
    value: undefined,
  });
  try {
    const files = unzipSync(bundle("Bedrock", [sample()]));
    const ids = Object.values(files).flatMap((bytes) => {
      const manifest = json(unzipSync(bytes)["manifest.json"]);
      return [manifest.header.uuid, manifest.modules[0].uuid];
    });
    assert.equal(new Set(ids).size, 4);
    for (const id of ids)
      assert.match(
        id,
        /^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/,
      );
  } finally {
    if (original) Object.defineProperty(crypto, "randomUUID", original);
    else Reflect.deleteProperty(crypto, "randomUUID");
  }
});

test("Fabric JAR contains the mod entrypoints, embedded pack and named spawn eggs", () => {
  const bytes = fabricJar(readFileSync("public/Fabric-loader.jar"), creatures);
  const files = unzipSync(bytes),
    meta = json(files["fabric.mod.json"]);
  assert.ok(files["com/longnosemonkey/CreatureRig.class"]);
  assert.equal(meta.id, "longnosemonkey");
  for (const entry of [...meta.entrypoints.main, ...meta.entrypoints.client])
    assert.ok(files[entry.replaceAll(".", "/") + ".class"]);
  assert.deepEqual(json(files["studio/creatures.json"]).creatures, creatures);
  for (const c of creatures) {
    const egg = c.id + "_spawn_egg";
    assert.equal(
      json(files["assets/studio/lang/en_us.json"])["item.studio." + egg],
      c.name + " Spawn Egg",
    );
    assert.equal(
      json(files[`assets/studio/items/${egg}.json`]).model.model,
      "studio:item/" + egg,
    );
    assert.equal(
      json(files[`assets/studio/models/item/${egg}.json`]).textures.layer0,
      "studio:item/" + egg,
    );
    assert.equal(
      decode(files[`assets/studio/textures/item/${egg}.png`]).width,
      16,
    );
  }
  if (process.env.SAMPLES)
    writeFileSync("../outputs/woodland-Fabric.jar", bytes);
});

test("separate ear and paw surfaces without moving pivots or touching neighbors", () => {
  const { parts } = sample(1);
  const before = structuredClone(parts);
  const offsets = surfaceOffsets(parts);
  for (const part of parts.filter((p) => /_(ear|paw)$/.test(p.id))) {
    const parent = parts.find((p) => p.id === part.parent)!;
    assert.ok(offsets.get(part)! > offsets.get(parent)!);
  }
  assert.deepEqual(parts, before);
  const body = parts[0];
  const adjacent = {
    ...body,
    at: [body.size[0], body.at[1], body.at[2]] as typeof body.at,
  };
  assert.deepEqual(
    [...surfaceOffsets([body, adjacent, { ...body }, { ...body }]).values()],
    [0, 0, 1 / 64, 2 / 64],
  );
});

test("pack preview grounds custom and default babies beside their adults at scale", () => {
  const wide = sample();
  wide.parts.find((p) => p.id === "left_fan")!.at = [48, 10, 0];
  wide.parts.find((p) => p.id === "tail_tip")!.at = [-43, -5, -48];
  const tiny = { ...blankCreature(), scale: 0.005 };
  tiny.babyParts = [{ ...tiny.parts[0], size: [8, 7, 11] }];
  const list = [tiny, wide, { ...blankCreature(), scale: 128 }];
  const before = structuredClone(list);
  const { group, bounds, dispose } = packLineup(list);
  group.updateMatrixWorld();
  const boxes = group.children
    .filter((root) => root instanceof Group)
    .map((root) => new Box3().setFromObject(root, true));
  assert.equal(boxes.length, list.length * 2);
  for (const [i, box] of boxes.entries()) {
    assert.ok(Math.abs(box.min.y) < 1e-6);
    assert.ok(Math.abs(box.getCenter(new Vector3()).z) < 1e-6);
    if (i) assert.ok(box.min.x > boxes[i - 1].max.x);
  }
  assert.equal(boxes[0].max.y, 16 * 0.005);
  const custom = boxes[1].getSize(new Vector3());
  assert.ok(
    custom.distanceTo(new Vector3(8, 7, 11).multiplyScalar(0.005 * 0.55)) <
      1e-6,
  );
  assert.ok(boxes[2].getSize(new Vector3()).x >= 97);
  assert.equal(boxes[4].max.y, 16 * 128);
  assert.equal(boxes[5].max.y, 16 * 128 * 0.55);
  assert.ok(Math.abs(bounds.min.x + bounds.max.x) < 1e-6);
  dispose();
  assert.deepEqual(list, before);
});

test("pack actions intersect Single presets, movement and authored triggers", () => {
  const wing = sample(),
    fox = sample(1);
  const base = ["Idle", "Walk", "Fast walk", "Sit"];
  assert.deepEqual(previewActions([]), []);
  assert.deepEqual(previewActions([wing]), [...base, "Fly"]);
  assert.deepEqual(previewActions([wing, fox]), base);
  const clip = { name: "Pounce", seconds: 1, hopHeight: 8, tracks: [] };
  wing.animations = [
    { ...clip, trigger: "attack" },
    { ...clip, trigger: "custom_wave" },
    { ...clip, trigger: "hurt" },
  ];
  fox.engine = { movement: { type: "hover" } };
  fox.animations = [
    { ...clip, name: "Bite", trigger: "attack" },
    { ...clip, name: "Hello", trigger: "custom_wave" },
    { ...clip, trigger: "custom_cheer" },
  ];
  assert.deepEqual(previewActions([wing, fox]), [
    ...base,
    "Attack",
    "Custom_wave",
    "Fly",
  ]);
  assert.deepEqual(previewActions([wing, fox, blankCreature()]), base);
});

test("pack reactions start together, keep individual tempo and wait for the last clip", () => {
  const a = blankCreature(),
    b = blankCreature();
  a.scale = 0.5;
  a.tempo = 2;
  b.scale = 2;
  a.animations = [
    { trigger: "attack", name: "Bounce", seconds: 1, hopHeight: 8, tracks: [] },
  ];
  b.animations = [
    {
      trigger: "attack",
      name: "Lunge",
      seconds: 1,
      tracks: [
        {
          part: "body",
          frames: [
            [0, 0, 0],
            [0, 0, 0],
          ],
          offsets: [
            [0, 0, 0],
            [-48, 0, 0],
          ],
          scales: [1, 2],
        },
      ],
    },
  ];
  const before = structuredClone([a, b]);
  const { group, animate, bounds, dispose } = packLineup([a, b]);
  const roots = group.children.filter((o) => o instanceof Group);
  const boxes = () => roots.map((root) => new Box3().setFromObject(root));
  assert.ok(!animate("Attack", 0.25).finished);
  assert.equal(boxes()[0].min.y, 4);
  assert.equal(boxes()[1].min.y, 4 * 0.55);
  assert.equal(boxes()[2].getSize(new Vector3()).x, 48);
  const framed = bounds.clone();
  for (const t of [0.5, 0.75]) {
    assert.ok(!animate("Attack", t).finished);
    const current = boxes();
    assert.ok(Math.abs(current[0].min.y) < 0.1);
    for (const [i, box] of current.entries()) {
      assert.ok(framed.containsBox(box));
      if (i) assert.ok(current[i - 1].max.x < box.min.x);
    }
  }
  assert.ok(animate("Attack", 1).finished);
  assert.equal(boxes()[2].getSize(new Vector3()).x, 32);
  dispose();
  assert.deepEqual([a, b], before);
});

test("a full pack keeps a steady frame while every creature walks", () => {
  const list = Array.from({ length: 16 }, (_, i) => ({
    ...sample(i % 3),
    scale: 0.25 + i * 0.18,
    tempo: 0.5 + i / 10,
  }));
  const { group, animate, bounds, dispose } = packLineup(list);
  const roots = group.children.filter((o) => o instanceof Group);
  animate("Walk", 0);
  const frame = bounds.clone();
  for (let i = 1; i <= 30; i++) {
    animate("Walk", i / 15);
    assert.ok(bounds.equals(frame));
    let edge = -Infinity;
    for (const root of roots) {
      const box = new Box3().setFromObject(root, true);
      assert.ok(frame.containsBox(box) && box.min.x > edge);
      edge = box.max.x;
    }
  }
  dispose();
});

test("physical flight keeps block altitude independent of pack scale", () => {
  const list = [0.25, 2].map((scale) => ({
    ...blankCreature(),
    scale,
    engine: { movement: { type: "fly" as const, altitude: 3 } },
  }));
  const { group, animate, bounds, dispose } = packLineup(list);
  animate("Fly", 0);
  for (const root of group.children.filter((o) => o instanceof Group)) {
    const box = new Box3().setFromObject(root);
    assert.equal(box.min.y, 48);
    assert.ok(bounds.containsBox(box));
  }
  dispose();
});

test("pack camera refits a single model and a full lineup after zoom and resize", () => {
  const camera = new OrthographicCamera();
  for (const count of [1, 3, 16]) {
    const list = Array.from({ length: count }, (_, i) => sample(i % 3));
    const { bounds, dispose } = packLineup(list);
    for (const [width, height] of [
      [320, 660],
      [1160, 800],
      [1600, 360],
    ]) {
      camera.zoom = 12;
      camera.position.set(-500, 700, 300);
      framePack(camera, bounds, width, height);
      assert.equal(camera.zoom, 1);
      assert.ok(
        bounds.getCenter(new Vector3()).project(camera).length() < 1e-6,
      );
      for (const { x } of [bounds.min, bounds.max])
        for (const { y } of [bounds.min, bounds.max])
          for (const { z } of [bounds.min, bounds.max]) {
            const point = new Vector3(x, y, z).project(camera);
            assert.ok(Math.abs(point.x) < 0.87);
            assert.ok(Math.abs(point.y) < 0.8);
            assert.ok(Math.abs(point.z) < 1);
          }
    }
    dispose();
  }
});

test("resize patches preserve the rig and propagate to every export", () => {
  const c = creatures[0];
  const resize = (resize: object, current = c) =>
    parseReply(JSON.stringify({ message: "Sized", resize }), current).creature;
  for (const height of [0.05, 60, 128]) {
    const x = resize({ height });
    assert.ok(Math.abs(dimensions(x).height - height) < 1e-8);
    assert.deepEqual(x, { ...c, scale: x.scale });
    for (const t of ["Fabric", "Paper", "Bedrock"] as const) {
      const files = unzipSync(bundle(t, [x]));
      if (t !== "Bedrock")
        assert.deepEqual(json(files["creatures.json"]).creatures[0], x);
      if (t === "Fabric") continue;
      const rp = unzipSync(
        files[t === "Paper" ? "studio-geyser.zip" : "Woodland-RP.mcpack"],
      );
      assert.equal(
        Number(
          json(rp[`entity/${x.id}.entity.json`])["minecraft:client_entity"]
            .description.scripts.scale,
        ),
        x.scale,
      );
      if (t === "Bedrock")
        assert.deepEqual(
          json(unzipSync(files["Woodland-BP.mcpack"])[`entities/${x.id}.json`])[
            "minecraft:entity"
          ].components["minecraft:collision_box"],
          collision(x),
        );
    }
  }
  assert.equal(resize({ factor: 2 }, resize({ factor: 3 })).scale, 6);
  assert.throws(() => resize({ factor: 129 }));
  assert.throws(() => resize({ height: 0 }));
});

test("shared packs: empty lifecycle, validation, atomic conflict rollback and isolated export", async (t) => {
  const dir = mkdtempSync(tmpdir() + "/studio-test-"),
    old = process.env.STUDIO_DATA_DIR;
  process.env.STUDIO_DATA_DIR = dir;
  t.after(() => {
    if (old === undefined) delete process.env.STUDIO_DATA_DIR;
    else process.env.STUDIO_DATA_DIR = old;
    rmSync(dir, { recursive: true, force: true });
  });
  const read = () => GET().json();
  const write = (...changes: unknown[]) =>
    POST(
      new Request("http://localhost/api/packs", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify(changes),
      }),
    );
  const {
      packs: [source],
      revisions,
    } = await read(),
    id = crypto.randomUUID(),
    empty = { id, name: "Ocean", creatures: [] };
  assert.equal((await write({ id, revision: null, value: empty })).status, 200);
  const revision = (await read()).revisions[id];
  assert.throws(() => bundle("Paper", []));
  for (const creatures of [
    [sample(), sample()],
    Array(17).fill(sample()),
    [{ ...sample(), images: ["private"] }],
  ])
    assert.equal(
      (await write({ id, revision, value: { ...empty, creatures } })).status,
      400,
    );
  const moved = {
      id,
      revision,
      value: { ...empty, name: "Reef", creatures: [source.creatures[0]] },
    },
    remove = {
      id: source.id,
      revision: revisions[source.id],
      value: { ...source, creatures: source.creatures.slice(1) },
    };
  assert.equal((await write(remove, moved)).status, 200);
  const saved = await read();
  assert.equal(
    (
      await write(
        { ...remove, revision: saved.revisions[source.id], value: null },
        moved,
      )
    ).status,
    409,
  );
  assert.deepEqual(await read(), saved);
  const data = unzipSync(bundle("Paper", saved.packs[1].creatures));
  assert.deepEqual(
    JSON.parse(strFromU8(data["creatures.json"])).creatures,
    moved.value.creatures,
  );
  assert.equal(
    (
      await write(
        ...saved.packs.map(({ id }: { id: string }) => ({
          id,
          revision: saved.revisions[id],
          value: null,
        })),
      )
    ).status,
    200,
  );
  assert.deepEqual((await read()).packs, []);
});

test("seal generation: interrupted save, stale revision and reload after lost acknowledgement", async (t) => {
  const dir = mkdtempSync(tmpdir() + "/seal-test-"),
    old = process.env.STUDIO_DATA_DIR;
  process.env.STUDIO_DATA_DIR = dir;
  t.after(() => {
    if (old === undefined) delete process.env.STUDIO_DATA_DIR;
    else process.env.STUDIO_DATA_DIR = old;
    rmSync(dir, { recursive: true, force: true });
  });
  const initial = await GET().json(),
    pack = initial.packs[0];
  const { creature } = await generateReply(sample(), async () =>
    JSON.stringify({
      message: "Created",
      creature: { ...sample(), name: "Snow Seal" },
    }),
  );
  const draft = pendingGeneration.parse({
    value: { ...pack, creatures: [creature, ...pack.creatures.slice(1)] },
    creatureId: creature.id,
    revision: initial.revisions[pack.id],
  });
  const submit = (value: typeof draft.value, revision: string) =>
    POST(
      new Request("http://localhost/api/packs", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify([{ id: value.id, value, revision }]),
      }),
    );
  assert.equal(generationState(await GET().json(), draft), "retry");
  assert.equal(
    (await submit({ ...pack, name: "Changed elsewhere" }, draft.revision!))
      .status,
    200,
  );
  assert.equal((await submit(draft.value, draft.revision!)).status, 409);
  const fresh = await GET().json();
  assert.equal(generationState(fresh, draft), "conflict");
  assert.equal(
    (
      await submit(
        { ...draft.value, name: fresh.packs[0].name },
        fresh.revisions[pack.id],
      )
    ).status,
    200,
  );
  const reloaded = await GET().json();
  assert.equal(generationState(reloaded, draft), "saved");
  assert.deepEqual(reloaded.packs[0].creatures[0], creature);
  assert.equal(reloaded.packs[0].name, "Changed elsewhere");
});

async function useTestProvider(
  t: import("node:test").TestContext,
  provider: import("node:http").Server,
) {
  const dir = mkdtempSync(tmpdir() + "/studio-generation-");
  await new Promise<void>((resolve) =>
    provider.listen(0, "127.0.0.1", resolve),
  );
  const addr = provider.address();
  assert.ok(addr && typeof addr !== "string");
  const endpoint = `http://127.0.0.1:${addr.port}/v1`;
  const env = {
    STUDIO_DATA_DIR: dir,
    VOXELUME_API_ENDPOINT: endpoint,
    VOXELUME_PRIVATE_ENDPOINT: endpoint,
    VOXELUME_API_KEY: "fixture-only",
  };
  const prior = Object.keys(env).map((k) => [k, process.env[k]] as const);
  t.after(() => {
    provider.closeAllConnections();
    provider.close();
    for (const [k, v] of prior) {
      if (v === undefined) delete process.env[k];
      else process.env[k] = v;
    }
    rmSync(dir, { recursive: true, force: true });
  });
  Object.assign(process.env, env);
}

test("chat keeps the original baby when making only adult monkey eyes rectangular", async (t) => {
  const { createServer } = await import("node:http");
  const { run } = await import("./src/chat-runner");
  const { accept, submission, history } = await import("./src/chat-store");
  const monkey = { ...sample(), name: "Snuffle Monkey" };
  const parts = structuredClone(monkey.parts);
  for (const p of parts) if (p.id.endsWith("_eye")) p.size = [3, 1, 1];
  assert.notDeepEqual(parts, monkey.parts);
  const plan = {
    plan: "Make adult eyes horizontal rectangles.",
    behavior: "Keep big eyes until maturity.",
    features: [{ id: "appearance", request: "Change adult eyes only" }],
  };
  const replies = [
    plan, // Missing scope must be corrected before confirmation.
    { ...plan, modelForm: "adult" },
    { message: "Oops", parts, babyParts: parts }, // Reject a cross-form write.
    { message: "Adult eyes updated", parts },
  ];
  const prompts: string[] = [];
  await useTestProvider(
    t,
    createServer(async (req, res) => {
      let body = "";
      for await (const part of req) body += part;
      prompts.push(JSON.parse(body).messages[0].content);
      const content = JSON.stringify(replies.shift());
      res.setHeader("Content-Type", "application/json");
      res.end(JSON.stringify({ choices: [{ message: { content } }] }));
    }),
  );
  const { access } = await import("./src/pack-store");
  const packId = crypto.randomUUID(),
    id = crypto.randomUUID(),
    creatureId = monkey.id;
  const saved = await access([
    {
      id: packId,
      revision: null,
      value: { id: packId, name: "Monkeys", creatures: [monkey] },
    },
  ]).json();
  const input = submission.parse({
    packId,
    id,
    creatureId,
    version: 0,
    revision: saved.revisions[packId],
    action: "send",
    previewForm: "baby",
    text: "pls make adult eyes smaller and horizontal rectangle shape, looking silly. while keeping big eyes for baby",
  });
  const interview = accept(input);
  await run(interview.thread, interview.pack, creatureId, "");
  const thread = history(
    new URLSearchParams({ packId, id, creatureId }),
  ).thread!;
  const review = thread.turns.at(-1)!;
  assert.match(prompts[0], /Selected preview: baby/);
  assert.match(prompts[0], /babyParts/);
  assert.match(review.text, /Adult only · keep baby unchanged/);
  assert.ok(
    !hasConfirmation(
      [
        { role: "assistant", content: review.text },
        { role: "user", content: confirmation },
      ],
      { ...review.proposal, modelForm: "both" },
    ),
  );
  const legacy = readInterview(JSON.stringify(plan), false);
  const approved = [
    { role: "assistant", content: legacy.text },
    { role: "user", content: confirmation },
  ];
  assert.ok(hasConfirmation(approved, plan, false)); // Creation needs no existing model.
  assert.ok(!hasConfirmation(approved, plan, true));
  const job = accept({ ...input, action: "confirm", version: thread.version });
  await run(job.thread, job.pack, creatureId, "");
  assert.match(prompts[2], /"parts" \(adult only\)/);
  assert.equal(prompts.length, 4);
  const reloaded = await GET().json();
  assert.deepEqual(
    reloaded.packs.find((p: { id: string }) => p.id === packId).creatures,
    [{ ...monkey, parts, babyParts: monkey.parts }],
  );
});

test("confirmed model patches isolate both directions and reject out-of-scope fields", () => {
  const current = creatures[0];
  const parts = structuredClone(current.parts),
    babyParts = structuredClone(current.parts);
  for (const p of parts) if (p.id.endsWith("_eye")) p.size = [3, 1, 1];
  for (const p of babyParts) {
    if (p.id.endsWith("_eye")) p.size = [5, 7, 1];
    if (p.id === "body") p.size = [8, 7, 11];
  }
  const reply = (patch: object) =>
    JSON.stringify({ message: "Done", ...patch });
  const baby = parseReply(reply({ babyParts }), current, "baby").creature;
  assert.deepEqual(baby, { ...current, babyParts });
  const adult = parseReply(reply({ parts }), baby, "adult").creature;
  assert.deepEqual(adult, { ...current, parts, babyParts });
  assert.deepEqual(
    parseReply(reply({ parts, babyParts }), current, "both").creature,
    adult,
  );
  assert.deepEqual(
    parseReply(
      reply({ creature: { ...adult, name: "Monkey", babyParts: parts } }),
      adult,
      "shared",
    ).creature,
    { ...adult, name: "Monkey" },
  );
  for (const patch of [
    { parts },
    { babyParts, scale: 2 },
    { creature: adult },
    { resize: { factor: 2 } },
    { babyParts: [] },
  ])
    assert.throws(() => parseReply(reply(patch), current, "baby"), {
      name: "ZodError",
    });
  assert.throws(() => parseReply(reply({ parts }), current, "both"));
});

test("generation commits after disconnect and preserves concurrent changes", async (t) => {
  const { createServer } = await import("node:http");
  const { POST: generate } = await import("./app/api/generate/route");
  const name = "Harbor Seal";
  const content = JSON.stringify({
    message: "Done",
    creature: { ...sample(), name },
  });
  let finish: () => void = () => assert.fail("no stream");
  const provider = createServer(async (req, res) => {
    let body = "";
    for await (const part of req) body += part;
    if (!JSON.parse(body).stream) {
      res.setHeader("Content-Type", "application/json");
      res.end(JSON.stringify({ choices: [{ message: { content } }] }));
      return;
    }
    finish = () =>
      res.end(
        "data: " +
          JSON.stringify({ choices: [{ delta: { content } }] }) +
          "\n\ndata: [DONE]\n\n",
      );
    res.writeHead(200, { "Content-Type": "text/event-stream" });
    res.flushHeaders();
  });
  await useTestProvider(t, provider);
  const initial = await GET().json(),
    pack = initial.packs[0];
  const controller = new AbortController();
  const seal = readInterview(
    JSON.stringify({
      plan: "Make a seal.",
      behavior: "Swims.",
      features: [{ id: "swimming", request: "Swim" }],
    }),
    true,
  );
  const request = (
    revision: string,
    stream: boolean,
    confirmed = true,
    review = seal,
  ) =>
    generate(
      new Request("http://localhost/api/generate", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          accept: stream ? "application/x-ndjson" : "application/json",
        },
        signal:
          stream && !controller.signal.aborted ? controller.signal : undefined,
        body: JSON.stringify({
          proposal: review.kind === "plan" ? review.proposal : undefined,
          messages: confirmed
            ? [
                {
                  role: "assistant",
                  content: review.text,
                },
                { role: "user", content: confirmation },
              ]
            : [{ role: "user", content: "seal" }],
          destination: {
            packId: pack.id,
            revision,
            creatureId: pack.creatures[0].id,
          },
        }),
      }),
    );
  const revision = initial.revisions[pack.id];
  assert.equal((await request(revision, false, false)).status, 400);
  const unscoped = readInterview(
    JSON.stringify({
      plan: "Change eyes",
      behavior: "Keep baby eyes",
      features: [{ id: "appearance", request: "Adult eyes" }],
    }),
    true,
  );
  assert.equal((await request(revision, false, true, unscoped)).status, 400);
  const unsupported = readInterview(
    JSON.stringify({
      plan: "Carry a baby.",
      behavior: "Standalone Bedrock.",
      features: [{ id: "carryOffspring", request: "Carry", target: "Bedrock" }],
    }),
    true,
  );
  assert.equal((await request(revision, false, true, unsupported)).status, 400);
  const stream = await request(revision, true);
  assert.equal(stream.status, 200);
  controller.abort();
  await stream.body!.cancel();
  finish();
  for (
    let i = 0;
    i < 100 && (await GET().json()).revisions[pack.id] === revision;
    i++
  )
    await new Promise((r) => setTimeout(r, 10));
  const fresh = await GET().json();
  assert.equal(fresh.packs[0].creatures[0].name, name);
  assert.equal((await request(revision, false)).status, 409);
  const race = await request(fresh.revisions[pack.id], true);
  const normal = await request(fresh.revisions[pack.id], false);
  const receipt = (await normal.json()).saved;
  assert.equal(receipt.revision, (await GET().json()).revisions[pack.id]);
  finish();
  await race.text();
  const final = await GET().json();
  assert.equal(final.packs.length, 2);
  assert.equal(final.revisions[pack.id], receipt.revision);
  assert.equal(final.packs[1].creatures[0].name, name);
});

test("flush leg contact survives full multi-axis loops without changing rest data", () => {
  for (const height of [2, 6, 15]) {
    const c = sample(1),
      body = c.parts[0],
      leg = c.parts.find((p) => p.id === "left_front")!;
    leg.size = [2, height, 2];
    leg.at = [3, 4 - height / 2, 5];
    const saved = JSON.stringify(c);
    const { pivots, legs, drop } = rig(c.parts);
    const hip = new Vector3(...pivots.get(leg.id)!);
    assert.deepEqual(hip.toArray(), [3, 4.125, 5]);
    assert.equal(legs.get(leg.id)!.stride, -legs.get("right_front")!.stride);
    assert.equal(legs.get(leg.id)!.stride, legs.get("right_hind")!.stride);
    assert.ok(drop > 0 && drop < height);
    for (let i = 0; i <= 240; i++) {
      const [x, y, z] = sampleRotation(
        [
          [0, 0, 0],
          [180, 80, -80],
          [-180, 0, 90],
        ],
        i / 240,
      );
      const point = new Vector3(3, 4, 5)
        .sub(hip)
        .applyEuler(
          new Euler(
            (x * Math.PI) / 180,
            (y * Math.PI) / 180,
            (z * Math.PI) / 180,
            "ZYX",
          ),
        )
        .add(hip);
      // A point on the rotated leg's top face stays inside the torso.
      point
        .toArray()
        .forEach((v, k) =>
          assert.ok(Math.abs(v - body.at[k]) <= body.size[k] / 2 + 1e-8),
        );
    }
    assert.deepEqual(
      joint({ ...leg, at: [3, -30, 5], motion: "fixed" }, body),
      [3, -30, 5],
    );
    assert.equal(JSON.stringify(c), saved);
  }
});

test("Paper presets split limbs even without custom clips and keep paws rigid", () => {
  const pack = unzipSync(bundle("Paper", [sample(1)]));
  const files = unzipSync(pack["studio-java.zip"]);
  assert.equal(
    json(files["assets/studio/models/item/emberfox/left_front.json"]).elements
      .length,
    2,
  );
});

function hopper() {
  return pack.parse(json(readFileSync("../shared/test/hopper.json")))
    .creatures[0];
}

test("converting an old visual hop preserves limb tracks and unrelated settings", () => {
  const c = hopper();
  const walk = c.animations![0];
  const original = {
    ...c,
    scale: 2,
    tempo: 2,
    engine: { behavior: c.engine!.behavior },
    animations: [
      { ...walk, hopHeight: 20 },
      { ...walk, trigger: "run" as const, tracks: [], hopHeight: 10 },
      { ...walk, trigger: "idle" as const, hopHeight: 2 },
    ],
  };
  const form = renderToStaticMarkup(
    createElement(EngineFields, { c: original, edit() {} }),
  );
  assert.match(form, /Convert visual hops/);
  assert.match(form, /value="hop_only" disabled/);
  const converted = convertVisualHops(original)!;
  assert.deepEqual(converted.engine.movement, {
    type: "hop",
    jumpHeight: 2.5,
    hopInterval: 0.5,
  });
  assert.deepEqual(converted.engine.behavior, original.engine.behavior);
  assert.deepEqual(converted.animations, [walk, original.animations[2]]);
  assert.equal(original.animations[0].hopHeight, 20);
  const result = parseReply(
    JSON.stringify({ message: "Converted", ...converted }),
    original,
  ).creature;
  assert.equal(convertVisualHops(result), undefined);
  assert.deepEqual(result.parts, original.parts);
});

test("engine patches preserve the rig and reject invalid profiles and double hops", () => {
  const c = hopper(),
    engine = c.engine!;
  const patch = (next: unknown) =>
    parseReply(JSON.stringify({ message: "ok", engine: next }), c).creature;
  assert.deepEqual(patch({}).animations, c.animations);
  assert.deepEqual(patch(engine), c);
  for (const invalid of [
    { ...engine, movement: { ...engine.movement, jumpHeight: 5 } },
    { ...engine, movement: { ...engine.movement, hopInterval: 0 } },
    { ...engine, phases: engine.phases!.slice().reverse() },
    { ...engine, combat: undefined },
    { combat: { damage: -1 } },
    { behavior: { followOwner: "yes" } },
    { script: "invalid" },
  ])
    assert.throws(() => patch(invalid));
  const walk = c.animations![0];
  const apply = (track: unknown, hopHeight = 0) =>
    parseReply(
      JSON.stringify({
        message: "ok",
        animations: [{ ...walk, hopHeight, tracks: [track] }],
      }),
      c,
    );
  assert.throws(() => apply(walk.tracks[0], 32));
  for (const times of [[0], [0, 0], [0.1, 0.5], [0, 1]])
    assert.throws(() => apply({ ...walk.tracks[0], times }));
  assert.throws(() => apply({ ...walk.tracks[0], scales: [1, 2] }));
  assert.throws(() =>
    apply({
      ...walk.tracks[0],
      offsets: [
        [0, 0, 0],
        [0, 1, 0],
      ],
    }),
  );
});

test("only explicit event hops lift a one-shot, even without a movement profile", () => {
  const pose = {
    name: "Startled Monkey Jump",
    seconds: 0.75,
    tracks: [
      {
        part: "head",
        frames: [
          [0, 0, 0],
          [-20, 0, 0],
        ],
      },
    ],
  };
  const { creature: c } = parseReply(
    JSON.stringify({
      message: "Jump on fright",
      animations: [
        "custom_fright",
        "custom_jump",
        "walk",
        "idle",
        "airborne",
      ].map((trigger) => ({ ...pose, trigger })),
      engine: {
        events: [
          { on: "hurt", actions: [{ type: "action", value: "custom_fright" }] },
          { on: "custom_fright", actions: [{ type: "hop" }] },
          { on: "custom_jump", actions: [{ type: "sound", value: "jump" }] },
        ],
      },
    }),
    { ...sample(), tempo: 1.25, scale: 0.53333 },
  );
  const hops = eventHops(c);
  assert.deepEqual([...hops.keys()], ["custom_fright"]);
  const jump = hops.get("custom_fright")!;
  assert.equal(jump.height(0), 0);
  assert.equal(jump.height(0.05), 0.42);
  assert.ok(Math.abs(jump.height(0.3) - 1.2522) < 0.00001);
  assert.ok(jump.height(0.55) > 0 && jump.height(0.55) < jump.peak);
  assert.equal(jump.duration, 0.6);
  assert.equal(jump.height(0.6), 0);
  assert.equal(jump.height(1.5), 0);
  assert.equal(eventHops({ ...c, engine: {} }).size, 0);
});

test("event hops include named delays, pauses and preparation without repeating locomotion", () => {
  const c = sample();
  c.animations = [
    {
      name: "Flinch",
      trigger: "hurt",
      seconds: 0.4,
      tracks: [{ part: "head", frames: [[12, 0, 0]] }],
    },
  ];
  c.engine = {
    movement: {
      type: "hop_only",
      jumpHeight: 2,
      hopInterval: 1,
      preparation: 0.1,
    },
    events: [
      {
        on: "hurt",
        actions: [{ type: "action", value: "custom_bounce", delay: 4 }],
      },
      {
        on: "custom_bounce",
        actions: [
          { type: "hop", delay: 2 },
          { type: "pause", ticks: 5 },
          { type: "hop" },
        ],
      },
    ],
  };
  const jump = eventHops(c).get("hurt")!;
  // Four ticks until the named action, five paused, two preparing. Both requests coalesce.
  assert.equal(jump.height(11 / 20), 0);
  assert.ok(jump.height(12 / 20) > 0);
  assert.ok(Math.abs(jump.peak - 2) < 0.00001);
  assert.ok(jump.duration > 1 && jump.duration < 1.5);
  assert.equal(jump.height(jump.duration + 1), 0);
});

test("timed root motion, holds and physical hop height stay independent of tempo", () => {
  const c = hopper(),
    [, run, air] = c.animations!;
  assert.deepEqual(sampleTrack(run.tracks[0], 1.125), {
    rotation: [0, 0, 45],
    offset: [0.5, 2, 1],
    scale: 1.25,
  });
  assert.deepEqual(
    sampleTrack(run.tracks[0], 0.625),
    sampleTrack(run.tracks[0], 0.125),
  );
  assert.equal(sampleTrack(air.tracks[0], 0.49).rotation[0], 0);
  assert.equal(sampleTrack(air.tracks[0], 0.5).rotation[0], 50);
  const motion = c.engine!.movement!;
  assert.ok("jumpHeight" in motion);
  for (const jumpHeight of [0.25, 2.5, 4]) {
    const arc = hopArc({ ...motion, jumpHeight, hopInterval: 2 })!;
    const heights: number[] = Array.from({ length: 41 }, (_, i) =>
      arc.height(i / 20),
    );
    assert.ok(Math.abs(Math.max(...heights) - jumpHeight) < 0.00001);
    assert.equal(heights[39], 0);
    assert.equal(heights[40], 0);
  }
});

test("Java preserves the profile; Bedrock and Geyser select only supported channels", () => {
  const c = hopper();
  const paper = unzipSync(bundle("Paper", [c]));
  const fabric = unzipSync(
    fabricJar(readFileSync("public/Fabric-loader.jar"), [c]),
  );
  assert.ok(fabric["com/longnosemonkey/CreatureEngine$Controller.class"]);
  assert.ok(fabric["com/longnosemonkey/MovementController.class"]);
  assert.ok(fabric["com/longnosemonkey/CreatureEvents.class"]);
  for (const file of [paper["creatures.json"], fabric["studio/creatures.json"]])
    assert.deepEqual(json(file).creatures, [c]);
  assert.deepEqual(exportWarnings("Fabric", [sample(1)]), []);
  assert.match(
    exportWarnings("Fabric", [c]).join(" "),
    /model only, not collision/,
  );
  assert.match(exportWarnings("Paper", [c]).join(" "), /Geyser/);
  assert.match(
    exportWarnings("Bedrock", [c]).join(" "),
    /native health phases/,
  );
  const addon = unzipSync(bundle("Bedrock", [c]));
  const bp = unzipSync(addon["Woodland-BP.mcpack"]);
  const entity = json(bp["entities/hopper.json"])["minecraft:entity"];
  const components = entity.components;
  assert.ok(components["minecraft:movement.jump"]);
  assert.equal(components["minecraft:movement.basic"], undefined);
  assert.ok(components["minecraft:jump.static"].jump_power > 0.42);
  assert.equal(components["minecraft:attack"].damage, 5);
  assert.equal(
    components["minecraft:behavior.melee_attack"].on_attack.event,
    "studio:attack",
  );
  assert.equal(
    components["minecraft:damage_sensor"].triggers[1].on_damage.event,
    "studio:hurt",
  );
  assert.deepEqual(
    components["minecraft:damage_sensor"].triggers[1].on_damage.filters,
    {
      test: "has_damage",
      subject: "self",
      operator: "!=",
      value: "fall",
    },
  );
  assert.equal(entity.description.properties["studio:hurt"].client_sync, true);
  const key = entity.description.animations.health;
  const bands = json(bp["animation_controllers/hopper.health.json"])
    .animation_controllers[key].states;
  // Follow the actual exported conditions through a skipped band and full healing.
  let state = "default";
  for (const [hp, expected] of [
    [40, 0],
    [8, 2],
    [12, 1],
    [24, 0],
    [17, 1],
    [40, 0],
  ]) {
    const matches: string[] = [];
    for (const transition of bands[state].transitions) {
      const [dest, condition] = Object.entries<string>(transition)[0];
      const eligible = condition.split(" && ").every((term) => {
        const match =
          /^\(query\.health \/ query\.max_health\) (<|>=) ([\d.]+)$/.exec(term);
        assert.ok(match, term);
        return match[1] === "<"
          ? hp / 40 < Number(match[2])
          : hp / 40 >= Number(match[2]);
      });
      if (eligible) matches.push(dest);
    }
    assert.deepEqual(matches, [`phase_${expected}`]);
    state = matches[0];
    assert.deepEqual(bands[state].on_entry, [`@s studio:${state}`]);
    assert.deepEqual(entity.events[`studio:${state}`].add.component_groups, [
      `studio:${state}`,
    ]);
  }
  assert.match(bands.phase_2.transitions[0].phase_0, />= 0.6/);
  assert.match(bands.phase_0.transitions[1].phase_2, /< 0.3/);
  assert.equal(
    entity.component_groups["studio:phase_2"]["minecraft:attack"].damage,
    10,
  );
  assert.equal(
    entity.component_groups["studio:phase_0"]["minecraft:movement"].value,
    c.speed,
  );
  assert.deepEqual(entity.events["studio:phase_0"].remove.component_groups, [
    "studio:phase_1",
    "studio:phase_2",
  ]);
  assert.equal(
    components["minecraft:damage_sensor"].triggers[0].deals_damage,
    false,
  );
  assert.equal(components["minecraft:behavior.random_stroll"], undefined);
  assert.equal(
    entity.component_groups["studio:tamed"]["minecraft:behavior.follow_owner"],
    undefined,
  );
  for (const bytes of [
    addon["Woodland-RP.mcpack"],
    paper["studio-geyser.zip"],
  ]) {
    const rp = unzipSync(bytes);
    const aliases = json(rp["entity/hopper.entity.json"])[
      "minecraft:client_entity"
    ].description.animations;
    const clips = json(rp["animations/hopper.json"]).animations;
    if (bytes === paper["studio-geyser.zip"]) {
      assert.equal(clips[aliases.attack].loop, false);
      assert.equal(clips[aliases.hurt].loop, false);
      assert.match(clips[aliases.walk].bones.leg.rotation[0], /movement_state/);
    } else {
      assert.equal(clips[aliases.attack].loop, false);
      assert.equal(clips[aliases.hurt].loop, false);
      assert.equal(clips[aliases.attack].anim_time_update, undefined);
      const { states } = json(rp["animation_controllers/hopper.json"])
        .animation_controllers[aliases.playback];
      const scripts = json(rp["entity/hopper.entity.json"])[
        "minecraft:client_entity"
      ].description.scripts;
      for (const trigger of ["hurt", "attack"]) {
        const property = `query.property('studio:${trigger}')`;
        assert.ok(
          scripts.initialize.includes(
            `variable.last_${trigger} = ${property};`,
          ),
        );
        assert.equal(
          entity.events[`studio:${trigger}`].set_property[`studio:${trigger}`],
          `math.mod(${property} + 1, 256)`,
        );
        assert.equal(
          states[`${trigger}_again`].transitions.at(-2)[trigger],
          `${property} != variable.last_${trigger}`,
        );
      }
      assert.match(states.attack.transitions[0].hurt, /studio:hurt/);
      assert.match(states.attack.transitions[1].attack_again, /studio:attack/);
      assert.equal(
        states.hurt.transitions.at(-1).default,
        "query.all_animations_finished",
      );
      assert.match(clips[aliases.walk].bones.leg.rotation[0], /move_speed/);
    }
    assert.deepEqual(clips[aliases.airborne].bones.leg.rotation["0.50000"], {
      pre: [0, 0, 0],
      post: [-50, 0, 0],
    });
    const body = clips[aliases.run].bones.body;
    assert.deepEqual(body.position["0.25000"], [1, 4, -2]);
    assert.deepEqual(body.scale["0.25000"], [1.5, 1.5, 1.5]);
    assert.deepEqual(body.rotation["1.00000"], [0, 0, 0]);
  }
});

test("Behavior renders the movement profile, reaction choices and named dependencies", () => {
  const c = pack.parse(json(readFileSync("../shared/test/hop-only.json")))
    .creatures[0];
  const form = renderToStaticMarkup(
    createElement(EngineFields, { c, edit() {} }),
  );
  assert.match(form, /value="hop_only" selected/);
  assert.match(form, /Air steering/);
  assert.match(form, /selected="">action: custom_bounce/);
  assert.match(form, /selected="">sound: chime/);
  assert.match(form, /disabled="">Remove rule/);
  assert.match(form, /Pause length/);
  assert.doesNotMatch(form, /animation: walk/);
  const preview = renderToStaticMarkup(createElement(View, { c }));
  assert.match(preview, />Custom bounce</);
  assert.match(preview, />Airborne</);
  assert.doesNotMatch(preview, />Walk<span/);
});

test("hop-only movement, named rules and delayed steps survive AI patches", () => {
  const c = pack.parse(json(readFileSync("../shared/test/hop-only.json")))
    .creatures[0];
  const engine = c.engine!,
    movement = engine.movement!;
  const patch = (next: unknown) =>
    parseReply(JSON.stringify({ message: "ok", engine: next }), c).creature;
  assert.deepEqual(patch(engine), c);
  assert.equal(hopper().engine!.movement!.type, "hop");
  const arc = hopArc(movement);
  assert.ok(arc);
  assert.equal(arc.phase(0.1).trigger, "prepare");
  assert.equal(arc.height(0.1), 0);
  assert.equal(arc.phase(0.6).trigger, "airborne");
  assert.equal(arc.phase(1.2).trigger, "landing");
  for (const bad of [
    { distance: 7 },
    { preparation: -1 },
    { recovery: 6 },
    { airSteering: 1.1 },
    { avoidObstacles: 1 },
  ])
    assert.throws(() =>
      patch({ ...engine, movement: { ...movement, ...bad } }),
    );
  const rule = (on: string, ...actions: unknown[]) => ({ on, actions });
  const call = { type: "action", value: "custom_test" };
  const hop = { type: "hop" };
  for (const events of [
    [rule("landing", call)],
    [rule("custom_test", call)],
    [rule("unknown", hop)],
    [rule("hurt", hop), rule("hurt", hop)],
    [rule("hurt", ...Array(9).fill(hop))],
    [rule("hurt", { type: "sound", value: "command" })],
    [rule("hurt", { type: "animation", value: "fed" })],
    [rule("hurt", { type: "animation", value: "walk" })],
    [rule("hurt", { ...hop, delay: 201 })],
    [rule("hurt", { ...hop, script: "unsafe" })],
    [rule("hurt", { type: "pause", ticks: 0 })],
  ])
    assert.throws(() => patch({ ...engine, events }));
  assert.ok(
    patch({
      ...engine,
      events: [
        rule("custom_test", hop),
        rule("landing", call, { type: "animation", value: "hurt", delay: 2 }),
      ],
    }),
  );
});

test("Geyser keeps one-based clip IDs, interruption states and the server clock", () => {
  const c = pack.parse(json(readFileSync("../shared/test/hop-only.json")))
    .creatures[0];
  c.tempo = 2;
  const rp = unzipSync(unzipSync(bundle("Paper", [c]))["studio-geyser.zip"]);
  assert.doesNotMatch(
    strFromU8(rp["animations/hopper.json"]),
    /query\.(is_sitting|modified_move_speed)/,
  );
  const desc = json(rp["entity/hopper.entity.json"])["minecraft:client_entity"]
    .description;
  const clips = json(rp["animations/hopper.json"]).animations;
  const { states } = json(rp["animation_controllers/hopper.json"])
    .animation_controllers[desc.animations.playback];
  assert.deepEqual(desc.scripts.animate, ["playback"]);
  assert.match(JSON.stringify(states.default.animations), /studio:airborne/);
  assert.match(
    JSON.stringify(states.default.animations),
    /studio:movement_state/,
  );
  assert.match(states.first.on_entry[0], /studio:action_sequence/);
  assert.match(states.first.transitions[1].second, /studio:action_sequence/);
  assert.match(states.second.transitions[1].first, /studio:action_sequence/);
  assert.match(states.first.transitions[0].default, /== 0/);
  for (const [i, clip] of c.animations!.entries()) {
    if (["walk", "run", "airborne"].includes(clip.trigger)) continue;
    const oneShot = clips[desc.animations[clip.trigger]];
    assert.equal(oneShot.loop, false);
    assert.equal(oneShot.animation_length, clip.seconds / c.tempo);
    assert.match(oneShot.anim_time_update, /studio:action_ticks/);
    assert.equal(
      Object.assign({}, ...states.first.animations)[clip.trigger],
      `query.property('studio:action') == ${i + 1}`,
    );
  }
  const standalone = unzipSync(
    unzipSync(bundle("Bedrock", [c]))["Woodland-RP.mcpack"],
  );
  assert.ok(standalone["animation_controllers/hopper.json"]);
  assert.doesNotMatch(
    strFromU8(standalone["entity/hopper.entity.json"]),
    /custom_bounce|studio:action/,
  );
  assert.match(
    exportWarnings("Bedrock", [c]).join(" "),
    /hop-only.*event rules/,
  );
  assert.doesNotMatch(exportWarnings("Paper", [c]).join(" "), /omit/);
});

function spatialPack() {
  return pack.parse(json(readFileSync("../shared/test/spatial.json")))
    .creatures;
}

test("spatial modes round-trip through AI edits and never enter hop calculations", () => {
  const all = spatialPack();
  for (const [i, c] of all.entries()) {
    const update = {
      message: "ok",
      engine: c.engine,
      animations: c.animations,
    };
    assert.deepEqual(
      parseReply(JSON.stringify(update), {
        ...c,
        engine: undefined,
        animations: undefined,
      }).creature,
      c,
    );
    const visual = {
      name: "Lift",
      trigger: c.animations![0].trigger,
      seconds: 1,
      tracks: [],
      hopHeight: 1,
    };
    assert.throws(
      () =>
        parseReply(JSON.stringify({ message: "ok", animations: [visual] }), c),
      /visual hopHeight/,
    );
    assert.equal(hopArc(c.engine?.movement), undefined);
    assert.equal(hopTest(c, 1), undefined);
    const ui = renderToStaticMarkup(
      createElement(EngineFields, { c, edit() {} }),
    );
    assert.match(ui, /Fit Paper collision/);
    assert.match(ui, /Step height/);
    assert.equal(ui.includes("Fly only in combat"), i < 2);
    const view = renderToStaticMarkup(createElement(View, { c }));
    assert.match(view, /Show collision box/);
    assert.equal(
      view.split(`>${["Fly", "Fly", "Swim", "Swim", "Climb"][i]}<`).length,
      2,
    );
    assert.equal(
      loopTrigger(c.animations, ["fly", "fly", "swim", "swim", "climb"][i]),
      ["fly", "airborne", "swim", "walk", "climb"][i],
    );
  }
  assert.equal(loopTrigger([], "fly"), "idle");
  assert.equal(loopTrigger([], "climb"), "walk");
  const reply = (engine: unknown) =>
    parseReply(JSON.stringify({ message: "ok", engine }), all[0]);
  for (const movement of [
    { type: "fly", jumpHeight: 1 },
    { type: "hover", altitude: 0.49 },
    { type: "fly", altitude: 13 },
    { type: "fly", combatOnly: "true" },
    { type: "climb", combatOnly: false },
    { type: "amphibious", altitude: 2 },
    { type: "swim", distance: 2 },
    { type: "burrow" },
  ])
    assert.throws(() => reply({ movement }));
  for (const physics of [
    { stepHeight: 1 },
    { fallDamage: true, stepHeight: 2.1 },
    { fallDamage: false, fitCollision: 1 },
  ])
    assert.throws(() => reply({ physics }));
  for (const altitude of [0.5, 12])
    reply({
      movement: { type: "fly", altitude },
      physics: { fallDamage: false, fitCollision: false, stepHeight: 0 },
    });
});

test("spatial exports keep one active navigator, independent flight/phase groups and synchronized loops", () => {
  const all = spatialPack(),
    paper = bundle("Paper", all),
    addon = bundle("Bedrock", all);
  const files = unzipSync(paper),
    geyser = unzipSync(files["studio-geyser.zip"]),
    packs = unzipSync(addon),
    bp = unzipSync(packs["Woodland-BP.mcpack"]),
    rp = unzipSync(packs["Woodland-RP.mcpack"]);
  assert.deepEqual(json(files["creatures.json"]).creatures, all);
  const entity = (id: string) =>
    json(bp[`entities/${id}.json`])["minecraft:entity"];
  const loops = (pack: typeof rp, id: string) => {
    const key = json(pack[`entity/${id}.entity.json`])[
      "minecraft:client_entity"
    ].description.animations.playback;
    const states = json(pack[`animation_controllers/${id}.json`])
      .animation_controllers[key].states;
    return Object.assign({}, ...states.default.animations);
  };
  for (const [id, nav, move, trigger, wire] of [
    ["glider", "fly", "fly", "fly", 5],
    ["sentinel", "hover", "hover", "airborne", 5],
    ["minnow", "generic", "sway", "swim", 6],
    ["skipper", "generic", "amphibious", "walk", 6],
    ["gecko", "climb", "basic", "climb", 7],
  ] as const) {
    const { components, component_groups } = entity(id);
    const active = { ...components, ...component_groups["studio:air"] };
    assert.deepEqual(
      Object.keys(active).filter((k) => k.startsWith("minecraft:navigation.")),
      [`minecraft:navigation.${nav}`],
    );
    assert.deepEqual(
      Object.keys(active).filter((k) => k.startsWith("minecraft:movement.")),
      [`minecraft:movement.${move}`],
    );
    const synced = loops(geyser, id);
    assert.match(
      synced[trigger],
      new RegExp(`studio:movement_state'\\) == ${wire}`),
    );
    assert.doesNotMatch(
      JSON.stringify(synced),
      /query\.(is_in_water|modified_move_speed|is_wall_climbing)/,
    );
    if (wire === 6) {
      assert.equal(
        active["minecraft:navigation.generic"].can_walk,
        id === "skipper",
      );
      const spawn = json(bp[`spawn_rules/${id}.json`])["minecraft:spawn_rules"];
      assert.ok(spawn.conditions[0]["minecraft:spawns_underwater"]);
      assert.equal(
        spawn.conditions[0]["minecraft:biome_filter"].value,
        id === "minnow" ? "river" : "ocean",
      );
      assert.match(loops(rp, id)[trigger], /query.is_in_water/);
    }
  }
  const guard = entity("sentinel"),
    groups = guard.component_groups;
  assert.deepEqual(guard.description.scripts.animate, ["flight", "health"]);
  assert.ok(groups["studio:ground"]["minecraft:navigation.walk"]);
  assert.equal(groups["studio:air"]["minecraft:physics"].has_gravity, false);
  assert.equal(groups["studio:phase_1"]["minecraft:flying_speed"].value, 0.3);
  assert.deepEqual(guard.events["studio:air"].remove.component_groups, [
    "studio:ground",
  ]);
  assert.deepEqual(guard.events["studio:phase_1"].remove.component_groups, [
    "studio:phase_0",
  ]);
  assert.ok(guard.description.properties["studio:flying"].client_sync);
  assert.match(loops(rp, "sentinel").airborne, /studio:flying/);
  assert.match(loops(rp, "gecko").climb, /query.is_wall_climbing/);
  assert.match(
    strFromU8(bp["animation_controllers/sentinel.flight.json"]),
    /query.has_target/,
  );
  const fabric = fabricJar(readFileSync("public/Fabric-loader.jar"), all),
    jar = unzipSync(fabric);
  assert.deepEqual(json(jar["studio/creatures.json"]).creatures, all);
  delete jar["com/longnosemonkey/SpatialMotion.class"];
  assert.throws(() => fabricJar(zipSync(jar), all), /outdated Fabric loader/);
  if (process.env.SAMPLES) {
    mkdirSync("../outputs/spatial", { recursive: true });
    const prefix = "../outputs/spatial/Spatial-";
    writeFileSync(prefix + "Fabric.jar", fabric);
    writeFileSync(prefix + "Paper.zip", paper);
    writeFileSync(prefix + "Bedrock.mcaddon", addon);
  }
});

function frostbun() {
  return pack.parse(json(readFileSync("../shared/test/frostbun.json")))
    .creatures[0];
}
test("native combat resolves phase priorities, projectile assets, expiry and unsupported-only bands", () => {
  const c = frostbun();
  function compile() {
    const addon = unzipSync(bundle("Bedrock", [c]));
    const bp = unzipSync(addon["Woodland-BP.mcpack"]),
      rp = unzipSync(addon["Woodland-RP.mcpack"]);
    const mob = json(bp["entities/frostbun.json"])["minecraft:entity"];
    return {
      bp,
      rp,
      mob,
      groups: [0, 1, 2].map((i) => mob.component_groups[`studio:phase_${i}`]),
    };
  }
  const { bp, rp, mob, groups } = compile();
  assert.equal(mob.components["minecraft:attack"], undefined);
  assert.deepEqual(
    groups.map((g) => g["minecraft:attack"].damage),
    [4, 9, 4],
  );
  assert.deepEqual(
    groups.map((g) => g["minecraft:behavior.melee_attack"].cooldown_time),
    [1, 2, 1],
  );
  const key = "frostbun.frostball";
  const shot = json(bp[`entities/${key}.json`])["minecraft:entity"];
  assert.equal(shot.description.identifier, `studio_shot:${key}`);
  for (const group of groups) {
    assert.equal(group["minecraft:shooter"].def, shot.description.identifier);
    const ranged = group["minecraft:behavior.ranged_attack"];
    assert.deepEqual(
      [
        ranged.attack_radius_min,
        ranged.attack_radius,
        ranged.attack_interval_min,
        ranged.attack_interval_max,
      ],
      [2, 16, 1.5, 1.5],
    );
    assert.equal(
      group["minecraft:behavior.melee_attack"].on_attack.event,
      "studio:attack",
    );
  }
  const projectile = shot.components["minecraft:projectile"],
    timer = shot.components["minecraft:timer"];
  assert.deepEqual(
    [
      projectile.power,
      projectile.gravity,
      projectile.on_hit.impact_damage.damage,
      timer.time,
    ],
    [1, 0, 6, 1.5],
  );
  assert.ok(projectile.on_hit.remove_on_hit);
  const [expiry] =
    shot.events[timer.time_down_event.event].add.component_groups;
  assert.ok(shot.component_groups[expiry]["minecraft:instant_despawn"]);
  const client = json(rp[`entity/${key}.entity.json`])[
    "minecraft:client_entity"
  ].description;
  assert.equal(client.identifier, shot.description.identifier);
  assert.ok(
    json(rp["render_controllers/frostbun.json"]).render_controllers[
      client.render_controllers[0]
    ],
  );
  assert.equal(
    client.geometry.default,
    json(rp[`models/entity/${key}.geo.json`])["minecraft:geometry"][0]
      .description.identifier,
  );
  assert.ok(rp[client.textures.default + ".png"].length > 0);
  const engine = c.engine!,
    [kick, burst, ice] = engine.attacks!;
  engine.attacks = [kick, { ...burst, priority: 0 }, ice];
  assert.equal(compile().groups[1]["minecraft:attack"].damage, kick.damage);
  engine.attacks = [
    { ...kick, target: "monster" },
    { ...ice, phase: 1 },
  ];
  engine.projectiles![0].trajectory = "ballistic";
  engine.projectiles![0].gravity = 16;
  const limited = compile();
  assert.equal(
    json(limited.bp[`entities/${key}.json`])["minecraft:entity"].components[
      "minecraft:projectile"
    ].gravity,
    0.04,
  );
  assert.deepEqual(
    limited.groups.map((g) => !!g["minecraft:shooter"]),
    [false, true, false],
  );
  engine.projectiles![0].trajectory = "homing";
  const unsupported = compile();
  assert.equal(unsupported.bp[`entities/${key}.json`], undefined);
  for (const group of unsupported.groups)
    assert.doesNotMatch(
      JSON.stringify(group),
      /minecraft:(attack|shooter|behavior\.(melee|ranged)_attack)/,
    );
  assert.match(exportWarnings("Bedrock", [c]).join(" "), /no supported move/);
});

test("passive Bedrock creatures acquire no targets and emit no combat goals or shots", () => {
  const c = frostbun();
  c.temperament = "Passive";
  c.engine!.movement = { type: "fly", combatOnly: true };
  const addon = unzipSync(bundle("Bedrock", [c]));
  const bp = unzipSync(addon["Woodland-BP.mcpack"]);
  const rp = unzipSync(addon["Woodland-RP.mcpack"]);
  const mob = json(bp["entities/frostbun.json"])["minecraft:entity"];
  for (const group of [mob.components, ...Object.values(mob.component_groups)])
    assert.doesNotMatch(
      JSON.stringify(group),
      /minecraft:(attack|shooter|behavior\.(melee_attack|ranged_attack|nearest_attackable_target|hurt_by_target))/,
    );
  assert.equal(bp["entities/frostbun.frostball.json"], undefined);
  assert.equal(rp["entity/frostbun.frostball.entity.json"], undefined);
  assert.match(exportWarnings("Bedrock", [c]).join(" "), /stays grounded/);
});

test("movesets survive AI replies and Java export; invalid references fail closed", () => {
  const c = frostbun(),
    e = c.engine!,
    a = e.attacks![2],
    p = e.projectiles![0];
  const reply = (engine: unknown) =>
    parseReply(JSON.stringify({ message: "ok", engine }), hopper()).creature
      .engine;
  assert.deepEqual(reply(e), e);
  for (const patch of [
    { personality: { courage: 2 } },
    { rules: [{ when: "player_holds", action: "attack" }] },
    { attacks: [a, a] },
    { projectiles: [] },
    { projectiles: [{ ...p, origin: "missing" }] },
    { projectiles: [{ ...p, lifetime: 201 }] },
    { attacks: [{ ...a, phase: 3 }] },
    { attacks: [{ ...a, animation: "idle" }] },
    { attacks: [{ ...a, windup: -1 }] },
  ])
    assert.throws(() => reply({ ...e, ...patch }));
  const paper = bundle("Paper", [c]);
  const files = unzipSync(paper);
  assert.deepEqual(json(files["creatures.json"]).creatures, [c]);
  const addon = bundle("Bedrock", [c]);
  const packs = unzipSync(addon);
  for (const [bytes, type] of [
    [packs["Woodland-BP.mcpack"], "data"],
    [packs["Woodland-RP.mcpack"], "resources"],
    [files["studio-geyser.zip"], "resources"],
  ] as const) {
    const { header } = json(unzipSync(bytes)["manifest.json"]);
    assert.equal(header.name, `Frostbun ${type}`);
  }
  const fabric = fabricJar(readFileSync("public/Fabric-loader.jar"), [c]);
  const jar = unzipSync(fabric);
  assert.ok(jar["com/longnosemonkey/CreatureCombat.class"]);
  const legacy = zipSync({
    "fabric.mod.json": jar["fabric.mod.json"],
    "com/longnosemonkey/StudioMob.class":
      jar["com/longnosemonkey/StudioMob.class"],
  });
  assert.throws(() => fabricJar(legacy, [c]), /outdated Fabric loader/);
  assert.deepEqual(json(jar["studio/creatures.json"]).creatures, [c]);
  if (process.env.SAMPLES) {
    const prefix = "../outputs/frostbun/Frostbun-";
    writeFileSync(prefix + "Fabric.jar", fabric);
    writeFileSync(prefix + "Paper.zip", paper);
    writeFileSync(prefix + "Bedrock.mcaddon", addon);
  }
  assert.match(
    exportWarnings("Bedrock", [c]).join(" "),
    /timed attacks and projectiles/,
  );
  assert.match(
    renderToStaticMarkup(createElement(Simulation, { c, preview: () => {} })),
    /Event inspector/,
  );
});
test("arena resolves interruptions, attack priority and projectile contact, not animation hits", () => {
  const c = frostbun();
  const view = (patch: Partial<typeof arena>) =>
    inspectArena(c, { ...arena, ...patch }, initial());
  assert.equal(view({}).action, "approach");
  assert.equal(view({ approaching: true }).action, "flee");
  assert.equal(view({ kind: "monster" }).action, "flee");
  assert.equal(view({ hp: 30, attacked: true }).selected?.id, "burst");
  assert.equal(view({ hp: 29, attacked: true }).action, "flee");
  assert.equal(view({ distance: 1 }).selected?.id, "kick");
  const env = { ...arena, distance: 8, attacked: true };
  let s = advance(c, env, initial());
  assert.equal(s.pending?.a.id, "frostball");
  assert.equal(advance(c, { ...env, hp: 10 }, s).pending, null);
  for (let i = 0; i < 8; i++) s = advance(c, env, s);
  assert.equal(s.dummy, 100);
  assert.ok(s.path.length > 2);
  for (let i = 0; i < 5; i++) s = advance(c, env, s);
  assert.equal(s.dummy, 94);
  assert.equal(hopTest(c, 2)?.clears, true);
  assert.equal(hopTest(c, 3)?.clears, false);
  assert.equal(view({ obstacle: 3 }).options[0].blocked, "Sight blocked");
  // Raise a wall while the first shot is already flying.
  let blocked = initial();
  for (let i = 0; i < 4; i++) blocked = advance(c, env, blocked);
  for (let i = 0; i < 12; i++)
    blocked = advance(c, { ...env, obstacle: 3 }, blocked);
  assert.equal(blocked.dummy, 100);
  assert.match(blocked.log.join(" "), /blocked/);
});

test("zero recovery follows contact, even on a previous move’s recovery tick", () => {
  const c = frostbun(),
    env = { ...arena, distance: 1, attacked: true };
  const kick = c.engine!.attacks![0];
  function secondTick(windup: number, recovery: number) {
    c.engine!.attacks = [
      { ...kick, windup, recovery },
      { ...kick, id: "instant", windup: 0, recovery: 0 },
    ];
    return advance(c, env, advance(c, env, initial()))
      .log.filter((line) => line.startsWith("2t"))
      .reverse();
  }
  assert.deepEqual(secondTick(1, 0), [
    "2t · kick hit · 4 damage",
    "2t · Recovery complete",
  ]);
  assert.deepEqual(secondTick(0, 1), [
    "2t · Recovery complete",
    "2t · instant wind-up · 0t",
    "2t · instant hit · 4 damage",
    "2t · Recovery complete",
  ]);
});

test("arena releases invalid holds and matches Java recovery boundaries", () => {
  const c = frostbun();
  const held = advance(c, { ...arena, approaching: true }, initial());
  assert.equal(inspectArena(c, arena, held).action, "flee");
  assert.equal(
    inspectArena(c, { ...arena, tamed: true }, held).action,
    "approach",
  );
  const env = { ...arena, hp: 40, distance: 1, attacked: true };
  let s = advance(c, env, initial());
  assert.equal(s.pending?.a.id, "burst");
  assert.equal(advance(c, { ...env, hp: 100 }, s).dummy, 100);
  assert.notEqual(
    inspectArena(c, { ...env, kind: "friend" }, s).action,
    "attack",
  );
  assert.notEqual(inspectArena(c, env, { ...s, dummy: 0 }).action, "attack");
  for (let t = 2; t <= 11; t++) s = advance(c, env, s);
  assert.equal(s.dummy, 87);
  assert.equal(s.sequence, 2);
  assert.deepEqual(
    s.log.filter((line) => line.endsWith("Recovery complete")),
    ["11t · Recovery complete", "4t · Recovery complete"],
  );
  assert.equal(s.ready.kick, 24);
  const basic = hopper();
  assert.equal(
    inspectArena(basic, { ...env, hp: 20 }, initial()).selected?.damage,
    10,
  );
  assert.equal(inspectArena(basic, env, initial()).selected?.damage, 7);
  assert.equal(
    inspectArena(basic, { ...env, hp: 100 }, initial()).selected?.damage,
    5,
  );
});

test("plans and generation share physical capabilities, not output instructions", () => {
  for (const prompt of [grilling, animationPrompt]) {
    assert.ok(prompt.includes(capabilityCatalog));
    for (const key of [
      "hop_only",
      "wallClimbing",
      "treeSeeking",
      "carryOffspring",
      "engine.attacks",
    ])
      assert.ok(prompt.includes(key));
  }
  assert.ok(!grilling.includes("Include only changed sections"));
  const plan = (...features: object[]) =>
    readInterview(
      JSON.stringify({
        plan: "Climb trees",
        behavior: "Rest by the leaves",
        features,
      }),
      true,
    );
  const tree = { id: "treeSeeking", request: "Find a tree" };
  const branch = { id: "branchTravel", request: "Leap across branches" };
  const mixed = plan(tree, branch, {
    id: "collision",
    request: "Hitbox",
    target: "Paper",
  });
  assert.equal(mixed.kind, "plan");
  assert.equal(mixed.blocked, false);
  assert.throws(() => plan());
  assert.throws(() =>
    readInterview(JSON.stringify({ plan: "Climb", behavior: "Rest" }), true),
  );
  for (const review of [
    mixed,
    plan({ ...tree, target: "Fabric" }),
    plan({ ...tree, target: "Paper" }),
  ]) {
    assert.equal(review.kind, "plan");
    assert.ok(
      hasConfirmation(
        [
          { role: "assistant", content: review.text },
          { role: "user", content: confirmation },
        ],
        review.proposal,
      ),
    );
  }
  assert.match(
    mixed.text,
    /Find a tree: Supported on Fabric and Paper\/Geyser/,
  );
  assert.match(mixed.text, /Hitbox: Partially supported on Paper/);
  assert.match(mixed.text, /Leap across branches: Engine extension required/);
  for (const blocked of [plan(branch), plan({ ...tree, target: "Bedrock" })]) {
    assert.equal(blocked.kind, "plan");
    assert.ok(blocked.blocked);
    assert.ok(
      !hasConfirmation(
        [
          { role: "assistant", content: blocked.text },
          { role: "user", content: confirmation },
        ],
        blocked.proposal,
      ),
    );
  }
  assert.throws(() => plan({ ...tree, status: "Supported" }));
  assert.throws(() => plan({ ...tree, id: "invented" }));
});

test("tree and family behavior round-trips through generation, editor and Java exports", () => {
  const behavior = {
    treeSeeking: "both",
    maxClimbHeight: 24,
    canopyTicks: 20,
    carryOffspring: true,
  };
  const c = parseReply(
    JSON.stringify({ message: "Updated", engine: { behavior } }),
    sample(1),
  ).creature;
  const html = renderToStaticMarkup(
    createElement(EngineFields, { c, edit() {} }),
  );
  for (const label of [
    "Seek trees",
    "Max climb",
    "Canopy rest",
    "Carry offspring",
  ])
    assert.ok(html.includes(label));
  for (const target of ["Fabric", "Paper"] as const) {
    const files = unzipSync(bundle(target, [c]));
    assert.deepEqual(
      JSON.parse(strFromU8(files["creatures.json"])).creatures[0].engine
        .behavior,
      behavior,
    );
  }
  const jar = unzipSync(
    fabricJar(readFileSync("public/Fabric-loader.jar"), [c]),
  );
  assert.ok(jar["com/longnosemonkey/CreatureFamily.class"]);
  delete jar["com/longnosemonkey/TreeSequence.class"];
  assert.throws(() => fabricJar(zipSync(jar), [c]), /outdated/);
  assert.match(exportWarnings("Bedrock", [c]).join(" "), /omits tree seeking/);
  const addon = unzipSync(bundle("Bedrock", [c]));
  const bp = unzipSync(addon["Woodland-BP.mcpack"]);
  const native = strFromU8(bp[`entities/${c.id}.json`]);
  assert.match(native, /minecraft:breedable/);
  assert.doesNotMatch(
    native,
    /treeSeeking|carryOffspring|minecraft:rideable|minecraft:can_climb/,
  );
  for (const invalid of [
    { treeSeeking: "walls" },
    { canopyTicks: 30 },
    { maxClimbHeight: 4 },
    { ...behavior, maxClimbHeight: 1 },
    { ...behavior, maxClimbHeight: 25 },
    { ...behavior, canopyTicks: 19 },
    { ...behavior, canopyTicks: 1201 },
    { ...behavior, canopyTicks: 20.5 },
    { carryOffspring: "true" },
    { script: "run" },
  ])
    assert.throws(() =>
      pack.parse({
        version: 1,
        creatures: [{ ...c, engine: { behavior: invalid } }],
      }),
    );
  for (const invalid of [
    { ...c, breed: "none" },
    { ...c, engine: { behavior, movement: { type: "climb" } } },
  ])
    assert.throws(() => pack.parse({ version: 1, creatures: [invalid] }));
});

test("new creatures have no sample mechanics or animated parts", () => {
  const c = blankCreature();
  assert.deepEqual(
    [c.tame, c.breed, c.drop, c.habitat, c.temperament],
    ["none", "none", "none", "manual", "Passive"],
  );
  assert.deepEqual(c.engine, {
    behavior: { wander: false, followOwner: false },
  });
  assert.deepEqual(
    c.parts.map((p) => p.motion),
    ["fixed"],
  );
  const edit = (behavior: object) =>
    parseReply(JSON.stringify({ message: "ok", engine: { behavior } }), c)
      .creature;
  assert.deepEqual(edit({}).engine, c.engine);
  assert.deepEqual(edit({ wander: true }).engine?.behavior, {
    wander: true,
    followOwner: false,
  });
  const files = unzipSync(bundle("Bedrock", [c]));
  const bp = unzipSync(files["Woodland-BP.mcpack"]);
  const components = json(bp[`entities/${c.id}.json`])["minecraft:entity"]
    .components;
  for (const goal of [
    "look_at_player",
    "follow_owner",
    "random_stroll",
    "tempt",
  ])
    assert.equal(components[`minecraft:behavior.${goal}`], undefined);
});

test("grilling allows a direct proposal but requires separate confirmation", () => {
  const plan = JSON.stringify({
    plan: "Add wings",
    behavior: "Glides when falling",
    features: [{ id: "animation", request: "Glide pose" }],
  });
  const round = JSON.stringify({
    questions: [
      { question: "Should it glide?", recommendation: "Yes, when falling." },
    ],
  });
  assert.equal(readInterview(plan, false).kind, "plan");
  assert.throws(() =>
    readInterview(
      JSON.stringify({
        questions: Array(4).fill(JSON.parse(round).questions[0]),
      }),
      false,
    ),
  );
  for (const interviewed of [false, true]) {
    assert.match(
      readInterview(round, interviewed).text,
      /Q1.*glide.*\n.*falling/s,
    );
    assert.throws(() => readInterview('{"resize":{"height":60}}', interviewed));
    assert.throws(() => readInterview('{"plan":"Add wings"}', interviewed));
  }
  const review = readInterview(plan, true);
  assert.equal(review.kind, "plan");
  const proposal = { role: "assistant", content: review.text };
  const approved = [proposal, { role: "user", content: confirmation }];
  assert.ok(
    !hasConfirmation(
      [proposal, { role: "user", content: "yes" }],
      review.proposal,
    ),
  );
  assert.ok(hasConfirmation(approved, review.proposal));
  assert.ok(!hasConfirmation(approved, undefined));
  assert.ok(
    !hasConfirmation(approved, { ...review.proposal, behavior: "Changed" }),
  );
  assert.ok(
    !hasConfirmation(
      [
        ...approved,
        { role: "assistant", content: "Done" },
        { role: "user", content: "Another edit" },
      ],
      review.proposal,
    ),
  );
  assert.ok(
    hasConfirmation(
      [
        ...approved,
        { role: "assistant", content: "invalid" },
        { role: "user", content: "Correct your previous reply: invalid" },
      ],
      review.proposal,
    ),
  );
});

test("interview repairs invalid plans once without relaxing validation", async () => {
  const proposal = {
    plan: "Escape",
    behavior: "Run when attacked",
    features: [{ id: "animation", request: "Frantic steps" }],
  };
  for (const [bad, field] of [
    [JSON.stringify({ ...proposal, behavior: "x".repeat(601) }), "behavior"],
    [
      JSON.stringify({
        ...proposal,
        features: [{ id: "flee", request: "Run" }],
      }),
      "features.0.id",
    ],
    ["not JSON", "JSON"],
  ]) {
    const result = await generateInterview(true, async (correction) => {
      if (!correction) return bad;
      assert.equal(correction.text, bad);
      assert.ok(correction.feedback.includes(field));
      return JSON.stringify(proposal);
    });
    assert.equal(result.kind, "plan");
  }
  let attempts = 0;
  await assert.rejects(
    generateInterview(false, async () => {
      attempts++;
      return JSON.stringify({ questions: [] });
    }),
    /questions/,
  );
  assert.equal(attempts, 2);
  await assert.rejects(
    generateInterview(true, async () => {
      attempts++;
      throw Error("offline");
    }),
    /offline/,
  );
  assert.equal(attempts, 3);
});

test("shared chats: first creature, isolation, duplicate claims, interruption, stale plan and edit race", async (t) => {
  const { accept, submission, history, finish, ChatConflict } =
    await import("./src/chat-store");
  const { transaction, access } = await import("./src/pack-store");
  const dir = mkdtempSync(tmpdir() + "/shared-chats-"),
    old = process.env.STUDIO_DATA_DIR;
  process.env.STUDIO_DATA_DIR = dir;
  t.after(() => {
    if (old === undefined) delete process.env.STUDIO_DATA_DIR;
    else process.env.STUDIO_DATA_DIR = old;
    rmSync(dir, { recursive: true, force: true });
  });
  const packId = crypto.randomUUID(),
    id = crypto.randomUUID();
  const write = await access([
    {
      id: packId,
      revision: null,
      value: { id: packId, name: "Empty", creatures: [] },
    },
  ]).json();
  const image = "data:image/png;base64,AAAA";
  const start = submission.parse({
    packId,
    id,
    creatureId: "",
    revision: write.revisions[packId],
    version: 0,
    action: "send",
    text: "Make a seal",
    images: [image],
  });
  assert.throws(() =>
    submission.parse({ ...start, images: Array(11).fill(image) }),
  );
  assert.throws(() => accept({ ...start, action: "confirm" }), ChatConflict);
  const query = (creatureId = "", pack = packId) =>
    history(new URLSearchParams({ packId: pack, creatureId, id })).thread;
  const review = readInterview(
    JSON.stringify({
      plan: "Make a seal.",
      behavior: "Swims.",
      features: [{ id: "swimming", request: "Swim" }],
    }),
    true,
  );
  const reply = {
    role: "assistant" as const,
    text: "Ready",
    timestamp: Date.now(),
  };
  function plan(input: typeof start) {
    const { thread, pack } = accept(input);
    assert.throws(() => accept(input), ChatConflict);
    finish(thread, pack, input.creatureId, {
      ...reply,
      ...review,
      revision: input.revision,
    });
    return { ...input, version: input.version + 2, action: "confirm" as const };
  }
  const confirm = plan(start);
  assert.equal(query()?.turns[0].images?.[0], image);
  assert.equal(query("other"), undefined);
  assert.equal(query("", crypto.randomUUID()), undefined);
  const original = accept(confirm);
  assert.throws(() => accept(confirm), ChatConflict);
  transaction((db) =>
    db.exec("UPDATE jobs SET owner='previous-process' WHERE state='running'"),
  );
  assert.equal(query()?.job.state, "interrupted");
  finish(original.thread, original.pack, "", reply, sample());
  assert.equal(query()?.job.state, "interrupted");
  const retry = { ...confirm, action: "retry" as const, version: 3 };
  const resumed = accept(retry);
  assert.throws(() => accept(retry), ChatConflict);
  finish(resumed.thread, resumed.pack, "", reply, sample());
  finish(resumed.thread, resumed.pack, "", reply, sample());
  const snapshot = await GET().json();
  assert.equal(snapshot.packs.length, 2);
  const value = snapshot.packs[1],
    creatureId = value.creatures[0].id,
    revision = snapshot.revisions[packId];
  assert.equal(query(), undefined);
  assert.equal(query(creatureId)?.turns.length, 4);
  const race = plan({ ...start, creatureId, revision, version: 5 });
  const pending = accept(race);
  const stale = plan({
    ...start,
    id: crypto.randomUUID(),
    creatureId,
    revision,
  });
  const edited = await access([
    { id: packId, revision, value: { ...value, name: "Other editor" } },
  ]).json();
  assert.throws(() => accept(stale), ChatConflict);
  assert.throws(
    () => accept({ ...stale, revision: edited.revisions[packId] }),
    ChatConflict,
  );
  finish(pending.thread, pending.pack, creatureId, reply, sample(1));
  const final = await GET().json();
  assert.equal(final.packs.length, 3);
  assert.equal(final.packs[1].name, "Other editor");
  assert.match(final.packs[2].name, /recovered/);
  assert.equal(query(creatureId)?.job.result?.packId, final.packs[2].id);
});

test("tame-only collars preserve wild models and export all 16 dyes", () => {
  const base = {
    ...blankCreature(),
    id: "collar_probe",
    tame: "apple" as const,
  };
  const root = base.parts[0];
  const band = { ...root, id: "band", parent: root.id, collar: true };
  const c = creature.parse({
    ...base,
    parts: [root, band],
    babyParts: [root, band],
  });
  const pixel = (png: Uint8Array) =>
    Array.from(
      decode(png).data.slice(
        256 * 64 * collarRow * 4,
        256 * 64 * collarRow * 4 + 4,
      ),
    );
  const paper = unzipSync(bundle("Paper", [c, { ...base, id: "no_collar" }]));
  const java = unzipSync(paper["studio-java.zip"]);
  const geyser = unzipSync(paper["studio-geyser.zip"]);
  const javaModel = json(
    java[`assets/studio/items/${c.id}/${root.id}.json`],
  ).model;
  assert.equal(javaModel.property, "minecraft:custom_model_data");
  assert.equal(
    json(java[`assets/studio/models/item/${c.id}/${root.id}.json`]).elements
      .length,
    1,
  );
  for (const path of [root.id, `baby/${root.id}`]) {
    const { elements } = json(
      java[`assets/studio/models/item/${c.id}/_collar/${path}.json`],
    );
    assert.equal(elements[0].faces.north.tintindex, undefined);
    assert.equal(elements[1].faces.north.tintindex, 0);
  }
  assert.equal(
    json(java[`assets/studio/items/no_collar/${root.id}.json`]).model.type,
    "minecraft:model",
  );
  const bedrock = unzipSync(bundle("Bedrock", [c]));
  const rp = unzipSync(bedrock["Woodland-RP.mcpack"]);
  const bp = unzipSync(bedrock["Woodland-BP.mcpack"]);
  const entity = json(bp[`entities/${c.id}.json`])["minecraft:entity"];
  assert.deepEqual(entity.description.properties["studio:collar"], {
    type: "int",
    range: [0, 16],
    default: 0,
    client_sync: true,
  });
  assert.equal(
    entity.events["studio:tamed"].set_property["studio:collar"],
    redDye + 1,
  );
  const interactions =
    entity.component_groups["studio:tamed"]["minecraft:interact"].interactions;
  const fabric = unzipSync(
    fabricJar(readFileSync("public/Fabric-loader.jar"), [c]),
  );
  assert.equal(
    json(fabric["studio/creatures.json"]).creatures[0].parts[1].collar,
    true,
  );
  for (const [index, [name]] of collarDyes.entries()) {
    const dye = interactions[index];
    assert.equal(dye.use_item, true);
    assert.deepEqual(dye.on_interact.filters.all_of[0], {
      test: "is_owner",
      subject: "other",
      value: true,
    });
    assert.equal(
      dye.on_interact.filters.all_of[1].value,
      `minecraft:${name}_dye`,
    );
    assert.equal(dye.on_interact.filters.all_of[2].value, index + 1);
    assert.equal(
      entity.events[dye.on_interact.event].set_property["studio:collar"],
      index + 1,
    );
    const path = `textures/entity/${c.id}.collar_${index}.png`;
    assert.equal(pixel(rp[path])[3], 255);
    assert.deepEqual(geyser[path], rp[path]);
    assert.deepEqual(fabric[`assets/studio/${path}`], rp[path]);
  }
  const wild = `textures/entity/${c.id}.png`;
  assert.equal(pixel(rp[wild])[3], 0);
  assert.equal(pixel(fabric[`assets/studio/${wild}`])[3], 0);
  assert.notDeepEqual(
    pixel(rp[`textures/entity/${c.id}.collar_0.png`]),
    pixel(rp[`textures/entity/${c.id}.collar_15.png`]),
  );
  const controller = json(geyser[`render_controllers/${c.id}.json`])
    .render_controllers[`controller.render.studio.${c.id}`];
  assert.equal(controller.arrays.textures["Array.collars"].length, 17);
  assert.deepEqual(controller.textures, [
    "Array.collars[query.property('studio:collar')]",
  ]);
  assert.equal(
    Object.keys(geyser).some((path) => path.includes("no_collar.collar_")),
    false,
  );
});
