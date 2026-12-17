import { DatabaseSync } from "node:sqlite";
import { randomUUID } from "node:crypto";
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { sample } from "../../../src/model";
import { changes, sharedPack, type Snapshot } from "../../../src/packs";
import type { z } from "zod";

function access(batch?: z.infer<typeof changes>) {
  const dir =
    process.env.STUDIO_DATA_DIR || join(process.cwd(), ".studio-data");
  let db: DatabaseSync | undefined;
  try {
    mkdirSync(dir, { recursive: true });
    db = new DatabaseSync(join(dir, "packs.sqlite"));
    db.exec("PRAGMA busy_timeout=3000; BEGIN IMMEDIATE");
    // Initialize once, even if users later delete every pack.
    if (!db.prepare("SELECT 1 FROM sqlite_master WHERE name='packs'").get()) {
      db.exec(
        "CREATE TABLE packs (id TEXT PRIMARY KEY, revision TEXT NOT NULL, data TEXT NOT NULL)",
      );
      const id = randomUUID();
      db.prepare("INSERT INTO packs VALUES (?,?,?)").run(
        id,
        randomUUID(),
        JSON.stringify({
          id,
          name: "Woodland Pack",
          creatures: [sample(), sample(1), sample(2)],
        }),
      );
    }
    const result: Snapshot = { packs: [], revisions: {} };
    if (batch) {
      for (const { id, revision, value } of batch) {
        const next = randomUUID();
        const write = !revision
          ? db
              .prepare("INSERT OR IGNORE INTO packs VALUES (?,?,?)")
              .run(id, next, JSON.stringify(value))
          : value
            ? db
                .prepare(
                  "UPDATE packs SET revision=?, data=? WHERE id=? AND revision=?",
                )
                .run(next, JSON.stringify(value), id, revision)
            : db
                .prepare("DELETE FROM packs WHERE id=? AND revision=?")
                .run(id, revision);
        if (!write.changes) {
          db.exec("ROLLBACK");
          return Response.json(
            { error: "Pack changed on the server." },
            { status: 409 },
          );
        }
        if (value) result.revisions[id] = next;
      }
    } else {
      for (const row of db
        .prepare("SELECT * FROM packs ORDER BY rowid")
        .all()) {
        const pack = sharedPack.parse(JSON.parse(String(row.data)));
        result.packs.push(pack);
        result.revisions[pack.id] = String(row.revision);
      }
    }
    db.exec("COMMIT");
    return Response.json(result, { headers: { "Cache-Control": "no-store" } });
  } catch {
    return Response.json(
      { error: "Pack storage unavailable." },
      { status: 503 },
    );
  } finally {
    db?.close();
  }
}
export function GET() {
  return access();
}
export async function POST(request: Request) {
  if (request.headers.get("content-type")?.split(";")[0] !== "application/json")
    return new Response(null, { status: 415 });
  const parsed = changes.safeParse(await request.json().catch(() => null));
  return parsed.success
    ? access(parsed.data)
    : Response.json({ error: "Invalid pack changes." }, { status: 400 });
}
