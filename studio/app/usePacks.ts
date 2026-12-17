import { useEffect, useState } from "react";
import type { SharedPack, Snapshot } from "../src/packs";

export function usePacks() {
  const [base, ack] = useState<Snapshot>(),
    [packs, setPacks] = useState<SharedPack[]>([]),
    [error, report] = useState(""),
    [saving, setSaving] = useState(false);
  const dirty = !!base && base.packs !== packs;
  useEffect(() => {
    if (base || error) return;
    const controller = new AbortController();
    fetch("/api/packs", {
      cache: "no-store",
      signal: AbortSignal.any([controller.signal, AbortSignal.timeout(15000)]),
    })
      .then(async (response) => {
        if (!response.ok) throw Error();
        const data: Snapshot = await response.json();
        if (!controller.signal.aborted) {
          ack(data);
          setPacks(data.packs);
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) report("Cannot load shared packs.");
      });
    return () => controller.abort();
  }, [base, error]);
  useEffect(() => {
    if (!dirty) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);
  // Only advance the baseline to the submitted snapshot. Edits during a
  // request stay in packs and are diffed against the acknowledged revisions.
  useEffect(() => {
    if (!base || !dirty || saving || error) return;
    const timer = setTimeout(async () => {
      const before = new Map(base.packs.map((p) => [p.id, p])),
        after = new Map(packs.map((p) => [p.id, p]));
      const batch = Array.from(new Set([...before.keys(), ...after.keys()]))
        .filter((id) => before.get(id) !== after.get(id))
        .map((id) => ({
          id,
          revision: base.revisions[id] ?? null,
          value: after.get(id) ?? null,
        }));
      if (!batch.length) {
        ack({ ...base, packs });
        return;
      }
      setSaving(true);
      try {
        const response = await fetch("/api/packs", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(batch),
          signal: AbortSignal.timeout(15000),
        });
        if (response.status === 409)
          return report(
            "Conflict: another user changed a pack. Your edits are not saved.",
          );
        if (!response.ok) throw Error();
        const data: Snapshot = await response.json();
        ack({ packs, revisions: { ...base.revisions, ...data.revisions } });
      } catch {
        report("Save not confirmed. Check server storage or connection.");
      } finally {
        setSaving(false);
      }
    }, 200);
    return () => clearTimeout(timer);
  }, [base, dirty, packs, saving, error]);
  return {
    packs,
    setPacks,
    ready: !!base,
    dirty,
    error,
    retry: () => report(""),
  };
}
