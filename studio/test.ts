import { GET, POST } from "./app/api/packs/route";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { unzipSync, strFromU8 } from "fflate";
import { decode } from "fast-png";
import {
  dimensions,
  collision,
  sample,
  pack,
  generateReply,
  parseReply,
  pixels,
  sampleRotation,
  surfaceOffsets,
} from "./src/model";
import { bundle, fabricJar } from "./src/export";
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
  assert.deepEqual(
    parseReply(
      JSON.stringify({ message: "ok", creature: original }),
      apply(clips),
    ).creature.animations,
    clips,
  );
  for (const bad of [
    [clip, clip],
    [{ ...clip, trigger: "fly" }],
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
    const clips = json(r["animations/mosswing.json"]).animations;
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
