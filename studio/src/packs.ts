import { z } from "zod";
import { creature } from "./model";

export const sharedPack = z.strictObject({
  id: z.uuid(),
  name: z.string().trim().min(1).max(64),
  creatures: z
    .array(creature)
    .max(16)
    .refine((xs) => new Set(xs.map((x) => x.id)).size === xs.length),
});
export type SharedPack = z.infer<typeof sharedPack>;
export type Snapshot = {
  packs: SharedPack[];
  revisions: Record<string, string>;
};
export const changes = z
  .array(
    z
      .strictObject({
        id: z.uuid(),
        revision: z.uuid().nullable(),
        value: sharedPack.nullable(),
      })
      .refine((x) => (x.value ? x.value.id === x.id : !!x.revision)),
  )
  .min(1);

// Only the validated pack is recoverable, never prompts or reference images.
export const pendingGeneration = z.strictObject({
  value: sharedPack,
  revision: z.uuid().nullable(),
  creatureId: z.string(),
});
export type PendingGeneration = z.infer<typeof pendingGeneration>;

export function generationState(
  snapshot: Snapshot,
  pending: PendingGeneration,
) {
  const { value, revision } = pending;
  const stored = snapshot.packs.find((p) => p.id === value.id);
  const generated = value.creatures.find((c) => c.id === pending.creatureId);
  if (
    generated &&
    stored?.creatures.some(
      (c) => JSON.stringify(c) === JSON.stringify(generated),
    )
  )
    return "saved";
  return (snapshot.revisions[value.id] ?? null) === revision
    ? "retry"
    : "conflict";
}
