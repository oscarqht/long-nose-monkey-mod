import { useEffect, useState } from "react";
import {
  generationState,
  pendingGeneration,
  type PendingGeneration,
  type SharedPack,
  type Snapshot,
} from "../src/packs";

import { uuidV4 } from "../src/uuid";

const pendingKey = "studio-pending-generation-v1";
function remember(pending?: PendingGeneration) {
  try {
    if (pending) sessionStorage.setItem(pendingKey, JSON.stringify(pending));
    else sessionStorage.removeItem(pendingKey);
    return true;
  } catch {
    return false;
  }
}

const selectionKey = "studio-selection-v1";

export function usePacks() {
  const [base, ack] = useState<Snapshot>(),
    [packs, setPacks] = useState<SharedPack[]>([]),
    [active, activate] = useState(""),
    [idx, select] = useState(0),
    [error, report] = useState(""),
    [pending, setPending] = useState<PendingGeneration>(),
    [saving, setSaving] = useState(false);
  const current = packs.find((x) => x.id === active) ?? packs[0],
    packId = current?.id,
    creatureId = current?.creatures[idx]?.id;
  useEffect(() => {
    if (!packId) return;
    try {
      localStorage.setItem(
        selectionKey,
        JSON.stringify({ packId, creatureId }),
      );
    } catch {
      // Browser storage is optional; shared packs still work without it.
    }
  }, [packId, creatureId]);
  const dirty = !!pending || saving || (!!base && base.packs !== packs);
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
          try {
            const saved = JSON.parse(
              localStorage.getItem(selectionKey) ?? "null",
            );
            const pack = data.packs.find((p) => p.id === saved?.packId);
            if (pack) {
              activate(pack.id);
              const index = pack.creatures.findIndex(
                (c) => c.id === saved.creatureId,
              );
              if (index >= 0) select(index);
            }
          } catch {
            // Invalid or unavailable preferences leave the defaults intact.
          }
          try {
            const raw = sessionStorage.getItem(pendingKey);
            if (raw) {
              const draft = pendingGeneration.parse(JSON.parse(raw));
              if (generationState(data, draft) === "saved") remember();
              else {
                setPending(draft);
                report(
                  "Generated creature not confirmed saved. Recover it before continuing.",
                );
              }
            }
          } catch {
            /* Optional per-tab recovery unavailable. */
          }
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
    if (!base || !dirty || saving || error || pending) return;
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
  }, [base, dirty, packs, saving, error, pending]);

  // Generation is a separate save barrier, not a debounced editor change.
  async function saveGeneration(
    draft: PendingGeneration,
    copy = false,
    saved?: PendingGeneration,
  ) {
    if (!base || saving || base.packs !== packs) return false;
    const { creatureId } = draft;
    if (copy) {
      const original = draft.value;
      draft = {
        creatureId,
        revision: null,
        value: {
          id: uuidV4(),
          name: original.name.slice(0, 52) + " (recovered)",
          creatures: original.creatures.filter((c) => c.id === creatureId),
        },
      };
    }
    const { value, revision } = saved ?? draft;
    const cached = remember(draft);
    setPending(draft);
    setSaving(true);
    report("");
    try {
      let revisions: Snapshot["revisions"];
      if (saved?.revision && saved.creatureId === creatureId) {
        revisions = { [value.id]: saved.revision };
      } else {
        const body = JSON.stringify([{ id: value.id, value, revision }]);
        const response = await fetch("/api/packs", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body,
          keepalive: new Blob([body]).size < 64000,
          signal: AbortSignal.timeout(15000),
        });
        if (!response.ok) throw Error();
        revisions = (await response.json()).revisions;
      }
      if (!revisions[value.id]) throw Error();
      const next = packs.some((p) => p.id === value.id)
        ? packs.map((p) => (p.id === value.id ? value : p))
        : [...packs, value];
      ack({ packs: next, revisions: { ...base.revisions, ...revisions } });
      setPacks(next);
      activate(value.id);
      select(value.creatures.findIndex((c) => c.id === creatureId));
      setPending(undefined);
      remember();
      return true;
    } catch {
      report(
        "Generated creature not confirmed saved. " +
          (cached
            ? "Retry or recover in a new pack."
            : "Keep this tab open until saved."),
      );
      return false;
    } finally {
      setSaving(false);
    }
  }
  return {
    packs,
    setPacks,
    current,
    activate,
    idx,
    select,
    ready: !!base,
    revision: base?.revisions[packId] ?? null,
    pending,
    saveGeneration,
    canRetry: !!base && !!pending && generationState(base, pending) === "retry",
    discard: () => {
      remember();
      setPending(undefined);
      report("");
    },
    dirty,
    error,
    retry: () => report(""),
  };
}
