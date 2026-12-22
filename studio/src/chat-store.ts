import { randomUUID } from "node:crypto";
import type { DatabaseSync } from "node:sqlite";
import { z } from "zod";
import { transaction } from "./pack-store";
import { sharedPack, type SharedPack } from "./packs";
import { confirmation, hasConfirmation } from "./grilling";
import type { Thread, Job, Turn } from "./chat";
import type { Creature } from "./model";

const owner = `${process.pid}:${performance.timeOrigin}`;
export class ChatConflict extends Error {}
const scope = z.object({
  packId: z.uuid(),
  creatureId: z.string().max(31),
  id: z.union([z.uuid(), z.literal("")]).default(""),
});
export const submission = scope
  .extend({
    id: z.uuid(),
    version: z.int().nonnegative(),
    revision: z.uuid(),
    action: z.enum(["send", "confirm", "retry"]),
    previewForm: z.enum(["adult", "baby"]).optional(),
    text: z.string().max(64000).default(""),
    images: z
      .array(
        z
          .string()
          .max(11184850)
          .regex(/^data:image\/(png|jpeg|webp);base64,[A-Za-z0-9+/]+={0,2}$/)
          .refine(
            (x) =>
              Buffer.byteLength(x.slice(x.indexOf(",") + 1), "base64") <=
              8388608,
          ),
      )
      .max(10)
      .default([]),
    model: z
      .string()
      .regex(/^[\w.:/-]{0,100}$/)
      .default(""),
  })
  .strict();
function setup(db: DatabaseSync) {
  db.exec(`CREATE TABLE IF NOT EXISTS chats(id TEXT PRIMARY KEY,pack TEXT,creature TEXT,title TEXT,version INTEGER,turns TEXT,job TEXT);
CREATE INDEX IF NOT EXISTS chat_scope ON chats(pack,creature);
CREATE TABLE IF NOT EXISTS jobs(id TEXT PRIMARY KEY,owner TEXT,state TEXT,progress TEXT,details TEXT);
CREATE INDEX IF NOT EXISTS live_jobs ON jobs(owner) WHERE state='running';`);
  // One Studio server owns this SQLite directory. Never replay an abandoned request.
  db.prepare(
    "UPDATE jobs SET state='interrupted',progress='Studio restarted. Job interrupted.' WHERE state='running' AND owner<>?",
  ).run(owner);
}
function read(
  db: DatabaseSync,
  id: string,
  pack: string,
  creature: string,
): Thread | undefined {
  const row = db
    .prepare(
      `SELECT version,turns,state,progress,details FROM chats c JOIN jobs j ON c.job=j.id WHERE c.id=? AND pack=? AND creature=?`,
    )
    .get(id, pack, creature);
  if (row)
    return {
      id,
      version: Number(row.version),
      turns: JSON.parse(String(row.turns)),
      job: {
        ...JSON.parse(String(row.details)),
        state: row.state,
        progress: row.progress,
      },
    };
}
export function history(params: URLSearchParams) {
  const { packId, creatureId, id } = scope.parse(Object.fromEntries(params));
  return transaction((db) => {
    setup(db);
    const threads = db
      .prepare(
        `SELECT c.id,title,state FROM chats c JOIN jobs j ON c.job=j.id WHERE pack=? AND creature=? ORDER BY j.rowid DESC`,
      )
      .all(packId, creatureId);
    const selected = id || String(threads[0]?.id ?? "");
    // Poll only the live status, not megabytes of reference images.
    const watching = params.get("watch");
    if (watching) {
      const current = db
        .prepare(
          `SELECT creature,state,progress,details FROM chats c JOIN jobs j ON c.job=j.id WHERE c.id=? AND pack=? AND j.id=?`,
        )
        .get(selected, packId, watching);
      if (current?.creature === creatureId && current.state === "running")
        return { threads, progress: current.progress };
      // Follow only the matching first-generation receipt across the empty-slot transition.
      if (
        current &&
        !creatureId &&
        current.state === "done" &&
        JSON.parse(String(current.details)).result?.creatureId ===
          current.creature
      )
        return {
          threads,
          thread: read(db, selected, packId, String(current.creature)),
        };
    }
    const thread = read(db, selected, packId, creatureId);
    return { threads, thread };
  });
}
export function accept(input: z.infer<typeof submission>) {
  const { id, packId, creatureId, version, revision, action, text, images } =
    input;
  return transaction((db) => {
    setup(db);
    const row = db
      .prepare("SELECT data FROM packs WHERE id=? AND revision=?")
      .get(packId, revision);
    if (!row) throw new ChatConflict("Pack changed. Reload before continuing.");
    const pack = sharedPack.parse(JSON.parse(String(row.data)));
    if (
      pack.creatures.length
        ? !pack.creatures.some((c) => c.id === creatureId)
        : !!creatureId
    )
      throw new ChatConflict("Creature changed. Reload the pack.");
    const old = read(db, id, packId, creatureId);
    if (
      (old?.version ?? 0) !== version ||
      old?.job.state === "running" ||
      (!old && db.prepare("SELECT 1 FROM chats WHERE id=?").get(id))
    )
      throw new ChatConflict("Chat changed. Review the latest messages.");
    const turns = old?.turns ?? [],
      started = Date.now();
    // Keep past notices with the submitted turn, outside provider context.
    const last = turns.at(-1);
    if (
      last &&
      old &&
      (old.job.state === "failed" || old.job.state === "interrupted")
    )
      (last.failures ??= []).push(old.job.progress);
    let generate = action === "confirm";
    if (action === "retry") {
      if (
        !old ||
        !["interrupted", "failed"].includes(old.job.state) ||
        old.job.revision !== revision
      )
        throw new ChatConflict("Request a new plan before retrying.");
      generate = old.job.generate;
    } else {
      if (!generate && !text.trim() && !images.length)
        throw new ChatConflict("Provide text or a reference image.");
      turns.push({
        role: "user",
        timestamp: started,
        text: generate ? confirmation : text,
        images: generate ? [] : images,
        ...(!generate && input.previewForm && { previewForm: input.previewForm }),
      });
    }
    const review = turns.at(-2);
    if (
      generate &&
      (review?.kind !== "plan" ||
        review.revision !== revision ||
        !hasConfirmation(
          turns.slice(-2).map((t) => ({ role: t.role, content: t.text })),
          review.proposal,
          !!creatureId,
        ))
    )
      throw new ChatConflict("Review and confirm a current plan first.");
    const data = JSON.stringify(turns);
    if (
      turns.reduce((n, t) => n + (t.images?.length ?? 0), 0) > 10 ||
      Buffer.byteLength(data) > 23 * 1024 * 1024
    )
      throw new ChatConflict(
        "Chat too large. Start a new chat or use smaller images.",
      );
    const job: Job = {
      threadId: id,
      id: randomUUID(),
      started,
      generate,
      revision,
      state: "running",
      progress: generate
        ? "Designing creature…"
        : "Reviewing creature behavior…",
    };
    db.prepare("INSERT INTO jobs VALUES(?,?,?,?,?)").run(
      job.id,
      owner,
      job.state,
      job.progress,
      JSON.stringify(job),
    );
    if (old)
      db.prepare(
        "UPDATE chats SET turns=?,version=version+1,job=? WHERE id=?",
      ).run(data, job.id, id);
    else
      db.prepare("INSERT INTO chats VALUES(?,?,?,?,1,?,?)").run(
        id,
        packId,
        creatureId,
        text.trim().slice(0, 60) || "Reference image",
        data,
        job.id,
      );
    return { thread: { id, version: version + 1, turns, job }, pack };
  });
}
export function progress(id: string, message: string, failed = false) {
  transaction((db) => {
    db.prepare(
      "UPDATE jobs SET progress=?,state=? WHERE id=? AND state='running' AND owner=?",
    ).run(message, failed ? "failed" : "running", id, owner);
  });
}
export function finish(
  { id, turns, job }: Thread,
  pack: SharedPack,
  creatureId: string,
  turn: Turn,
  generated?: Creature,
) {
  transaction((db) => {
    // Claim completion and publish the creature and transcript in one commit.
    if (
      !db
        .prepare(
          "UPDATE jobs SET state='done',progress='' WHERE id=? AND state='running' AND owner=?",
        )
        .run(job.id, owner).changes
    )
      return;
    if (generated) {
      const target = creatureId || "mob_" + randomUUID().slice(0, 8),
        creature = { ...generated, id: target },
        revision = randomUUID();
      let value = sharedPack.parse({
        ...pack,
        creatures: creatureId
          ? pack.creatures.map((c) => (c.id === target ? creature : c))
          : [creature],
      });
      if (
        !db
          .prepare(
            "UPDATE packs SET revision=?,data=? WHERE id=? AND revision=?",
          )
          .run(revision, JSON.stringify(value), pack.id, job.revision).changes
      ) {
        value = {
          id: randomUUID(),
          name: pack.name.slice(0, 52) + " (recovered)",
          creatures: [creature],
        };
        db.prepare("INSERT INTO packs VALUES(?,?,?)").run(
          value.id,
          revision,
          JSON.stringify(value),
        );
        turn.text +=
          "\nPack changed during generation. Saved in a new recovered pack: " +
          value.name;
      } else if (!creatureId)
        db.prepare(
          "UPDATE chats SET creature=? WHERE pack=? AND creature=''",
        ).run(target, pack.id);
      job.result = { packId: value.id, creatureId: target, revision };
      db.prepare("UPDATE jobs SET details=? WHERE id=?").run(
        JSON.stringify({ ...job, creature }),
        job.id,
      );
    }
    db.prepare(
      "UPDATE chats SET turns=?,version=version+1 WHERE id=? AND job=?",
    ).run(JSON.stringify([...turns, turn]), id, job.id);
  });
}
