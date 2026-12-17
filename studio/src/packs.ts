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
