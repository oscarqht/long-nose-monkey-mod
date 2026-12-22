import { useState, useEffect, useRef } from "react";
import type { History, Thread } from "../src/chat";
import { uuidV4 } from "../src/uuid";
import {
  pendingGeneration,
  type Snapshot,
  type PendingGeneration,
} from "../src/packs";

export function useChat(
  packId: string,
  creatureId: string,
  revision: string | null | undefined,
  onSaved: (receipt: PendingGeneration) => void,
) {
  const key = `${packId}:${creatureId}`;
  const [view, setView] = useState<
      History & { key: string; selected: string }
    >(),
    [sending, setSending] = useState(false),
    [warning, warn] = useState("");
  const active = view?.key === key ? view : undefined,
    thread = active?.thread,
    job = thread?.job,
    selected = active?.selected ?? "";
  const sequence = useRef(0),
    lock = useRef(false),
    saved = useRef(onSaved);
  saved.current = onSaved;
  useEffect(() => {
    if (!packId || sending) return;
    const token = ++sequence.current;
    let timer: ReturnType<typeof setTimeout>;
    async function load() {
      try {
        const response = await fetch(
          "/api/chats?" +
            new URLSearchParams({
              packId,
              creatureId,
              id: selected,
              watch: job?.state === "running" ? job.id : "",
            }),
          { cache: "no-store" },
        );
        if (!response.ok) throw Error();
        const data: History & { progress?: string } = await response.json();
        if (token !== sequence.current) return;
        if (data.progress && thread) {
          data.thread = {
            ...thread,
            job: { ...thread.job, progress: data.progress },
          };
        }
        const next = data.thread?.job,
          result = next?.result;
        if (
          result &&
          ((job?.state === "running" && job.id === next.id) ||
            (result.packId === packId &&
              next.revision === revision &&
              result.revision !== revision))
        ) {
          const response = await fetch("/api/packs", { cache: "no-store" });
          const snapshot: Snapshot = await response.json();
          if (token !== sequence.current) return;
          const value = snapshot.packs.find((p) => p.id === result.packId);
          if (value?.creatures.some((c) => c.id === result.creatureId))
            saved.current(
              pendingGeneration.parse({
                value,
                revision: snapshot.revisions[result.packId],
                creatureId: result.creatureId,
              }),
            );
        }
        warn("");
        setView({ ...data, key, selected: data.thread?.id ?? selected });
        if (next?.state === "running") timer = setTimeout(load, 450);
      } catch {
        if (token === sequence.current) {
          warn("Shared chat unavailable. Reconnecting…");
          timer = setTimeout(load, 2000);
        }
      }
    }
    void load();
    return () => {
      sequence.current++;
      clearTimeout(timer);
    };
  }, [key, selected, sending, thread?.version, revision]);
  function open(id: string) {
    sequence.current++;
    warn("");
    setView({ key, threads: active?.threads ?? [], selected: id || uuidV4() });
  }
  async function submit(
    action: "send" | "confirm" | "retry",
    text: string,
    images: string[],
    model: string,
    previewForm: "adult" | "baby",
  ) {
    if (!active || lock.current || !revision) return false;
    const id = selected || uuidV4();
    lock.current = true;
    sequence.current++;
    setSending(true);
    try {
      const res = await fetch("/api/chats", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          packId,
          creatureId,
          id,
          version: thread?.version ?? 0,
          revision,
          action,
          model,
          ...(action === "send" ? { text, images, previewForm } : {}),
        }),
      });
      const data = await res.json();
      if (!res.ok)
        throw Error(data.error || "Could not submit. Check shared history.");
      setView({ ...active, selected: id, thread: data as Thread });
      return true;
    } catch (e) {
      setView({ ...active, selected: id });
      throw e;
    } finally {
      lock.current = false;
      setSending(false);
    }
  }
  return {
    thread,
    threads: active?.threads ?? [],
    open,
    submit,
    warning,
    loading: !active || !!warning,
    progress: sending
      ? "Submitting…"
      : job?.state === "running"
        ? job.progress
        : "",
    failed:
      job?.state === "failed" || job?.state === "interrupted"
        ? job.progress
        : "",
  };
}
