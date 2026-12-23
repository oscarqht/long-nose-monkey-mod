"use client";
import { useChat } from "./useChat";
import type { Turn } from "../src/chat";
import { missingModelForm } from "../src/grilling";
import { uuidV4 } from "../src/uuid";
import { useState, useRef, useEffect, useMemo } from "react";
import type { ChatMessage } from "@bro-harness/core";
import {
  AgentChat,
  type AssistantSlots,
  type ChatComposerProps,
} from "@bro-harness/react";
import {
  Boxes,
  Box,
  Plus,
  Copy,
  Trash2,
  Settings2,
  Download,
  Sparkles,
  Paperclip,
  X,
  SlidersHorizontal,
  MessageSquarePlus,
  Heart,
} from "lucide-react";
import {
  Creature,
  blankCreature,
  creature,
  pack,
  options,
  ranges,
  dimensions,
  modelForAge,
  collision,
  extreme,
} from "../src/model";
import { BABY_PREVIEW_SCALE } from "../src/preview";
import { usePacks } from "./usePacks";
import View from "./view";
import Simulation from "./simulation";
import EngineFields from "./engine-fields";
import { exportWarnings } from "../src/engine";
import Intake from "./intake";
const emptyChat: Turn[] = [];
// Plans and capability labels are reviewed as literal text, not provider Markdown.
const chatSlots: AssistantSlots = {
  Text: ({ text }) => <span style={{ whiteSpace: "pre-wrap" }}>{text}</span>,
};
const targets = {
  Fabric:
    "Minecraft 26.3 + Fabric API. Add the .jar directly to Mods on both sides. Includes Long-Nose Monkey; disable older copies. Restart and search Creative → Spawn Eggs.",
  Paper:
    "Stop Paper in MCAI. Upload the LongNoseMonkey plugin JAR once, then upload each Paper + Geyser ZIP under Plugin settings → Creature packs. Leave ZIPs intact and start Paper.",
  Bedrock:
    "Standalone add-on. Native locomotion, breeding, spawn eggs and biome tags. No Java loader required.",
};
function Face({ colors: v }: { colors: string[] }) {
  return (
    <svg width="36" height="36" viewBox="0 0 16 16">
      <path fill={v[2]} d="M1 1h4v5H1zm10 0h4v5h-4z" />
      <path fill={v[0]} d="M1 4h14v10H1z" />
      <path fill={v[1]} d="M3 11h10v4H3z" />
      <path fill={v[4]} d="M3 7h2v3H3zm8 0h2v3h-2zm-5 4h4v2H6z" />
    </svg>
  );
}
export default function Studio() {
  const {
    packs,
    setPacks,
    current,
    activate,
    idx,
    select,
    ready,
    dirty,
    pending,
    saveGeneration,
    canRetry,
    discard,
    revision,
    error: storageError,
    retry,
  } = usePacks();
  const [legacy, setLegacy] = useState<Creature[]>(),
    [name, setName] = useState(""),
    [dialog, show] = useState(""),
    [model, configure] = useState(""),
    [chatSession, resetChat] = useState(0),
    [draft, type] = useState(""),
    [attachments, attach] = useState<(string | FileReader)[]>([]),
    [exportError, setExportError] = useState(""),
    [error, fail] = useState(""),
    [packMode, setPackMode] = useState(false),
    [part, pick] = useState(0),
    [babyKey, setBabyKey] = useState<string>(),
    [tab, inspect] = useState("Basics"),
    [cue, signal] = useState<{ creature: Creature; trigger: string }>(),
    uploadSession = useRef(0),
    file = useRef<HTMLInputElement>(null),
    end = useRef<HTMLDivElement>(null);
  const list = current?.creatures ?? [],
    inPack = packMode && list.length > 0,
    c = list[idx] ?? blankCreature(),
    dims = dimensions(c),
    hit = collision(c),
    chatKey = `${current?.id}:${list.length ? c.id : ""}`,
    baby = babyKey === chatKey,
    parts = (baby && c.babyParts) || c.parts,
    p = parts[part] ?? parts[0],
    shared = useChat(
      current?.id,
      list.length ? c.id : "",
      revision,
      (receipt) => {
        if (!dirty && !storageError) {
          void saveGeneration(receipt, false, receipt);
          pick(0);
          if (receipt.value.id !== current.id)
            fail(
              "Pack changed during generation. Saved in a new recovered pack.",
            );
        }
      },
    ),
    { thread, progress } = shared,
    chat = thread?.turns ?? emptyChat,
    images = attachments.filter((item) => typeof item === "string"),
    reading = images.length !== attachments.length,
    latest = chat.at(-1),
    interviewed = !!latest?.kind && !!revision && latest.revision === revision,
    intake = interviewed ? latest.questions : undefined,
    needsForm =
      !!list.length && !!latest?.proposal && missingModelForm(latest.proposal),
    canConfirm =
      interviewed &&
      latest.kind === "plan" &&
      !!latest.proposal &&
      !latest.blocked &&
      !needsForm &&
      !draft.trim() &&
      !attachments.length,
    busy = !!progress || !!pending;
  // History is append-only until New chat. Keep live answers out of virtualized rows.
  const transcript = useMemo<ChatMessage[]>(
    () =>
      (intake ? chat.slice(0, -1) : chat).map(
        ({ role, text, timestamp }, i) => ({
          id: `${chatKey}:${i}`,
          role,
          content: text,
          timestamp,
        }),
      ),
    [chat, chatKey, intake],
  );
  useEffect(() => {
    try {
      const raw = localStorage.getItem("studio-v1");
      if (raw) setLegacy(pack.parse(JSON.parse(raw)).creatures);
    } catch {
      /* Unavailable or invalid browser data is never uploaded. */
    }
  }, []);
  useEffect(() => {
    if (!intake || progress || error)
      end.current?.scrollIntoView({ block: "nearest" });
  }, [chat, progress, error, intake]);
  function update(next: Creature[]) {
    setPacks(packs.map((x) => (x === current ? { ...x, creatures: next } : x)));
  }
  function switchPack(id: string) {
    activate(id);
    switchTo(0);
    inspect("Basics");
    show("");
  }
  function manage(action: string) {
    setName(
      action === "Rename pack"
        ? current.name
        : action === "Import browser pack"
          ? "Imported pack"
          : "",
    );
    show(action);
  }
  function submitPack() {
    const title = name.trim();
    if (!title) return;
    if (dialog === "Rename pack") {
      setPacks(packs.map((x) => (x === current ? { ...x, name: title } : x)));
      show("");
      return;
    }
    const id = uuidV4();
    setPacks([
      ...packs,
      {
        id,
        name: title,
        creatures: dialog === "Import browser pack" ? (legacy ?? []) : [],
      },
    ]);
    switchPack(id);
  }
  function move(id: string) {
    setPacks(
      packs.map((x) =>
        x === current
          ? { ...x, creatures: list.filter((y) => y !== c) }
          : x.id === id
            ? { ...x, creatures: [...x.creatures, c] }
            : x,
      ),
    );
    switchTo(0);
    show("");
  }
  function selectForm(next: boolean) {
    setBabyKey(next ? chatKey : undefined);
    pick(0);
  }
  function editParts(update: (parts: Creature["parts"]) => Creature["parts"]) {
    if (baby && !c.babyParts) return;
    edit(baby ? { babyParts: update(parts) } : { parts: update(parts) });
  }
  function edit(patch: Partial<Creature>) {
    const r = creature.safeParse({ ...c, ...patch });
    if (!r.success) {
      fail("Check the selected value. " + r.error.issues[0].message);
      return;
    }
    fail("");
    update(list.map((x) => (x === c ? r.data : x)));
  }
  function addImages(files: File[]) {
    const used = chat.reduce(
      (n, t) => n + (t.images?.length ?? 0),
      attachments.length,
    );
    const session = uploadSession.current;
    let remaining = 10 - used;
    for (const image of files) {
      if (
        !remaining ||
        image.size > 8388608 ||
        !/^image\/(png|jpeg|webp)$/.test(image.type)
      ) {
        fail("Use up to 10 PNG, JPEG or WebP images under 8 MiB each.");
        continue;
      }
      remaining--;
      // Reserve each slot in paste order, even if the reads finish out of order.
      const reader = new FileReader();
      attach((items) => [...items, reader]);
      reader.onloadend = () => {
        if (session !== uploadSession.current) return;
        const result = reader.result;
        if (typeof result === "string") {
          attach((items) =>
            items.map((item) => (item === reader ? result : item)),
          );
        } else {
          attach((items) => items.filter((item) => item !== reader));
          fail("Could not read the image. Try again.");
        }
      };
      reader.readAsDataURL(image);
    }
  }
  function clearImages() {
    uploadSession.current++;
    attach([]);
  }
  function switchTo(i: number) {
    select(i);
    pick(0);
    type("");
    clearImages();
    fail("");
  }
  function add(copy: boolean) {
    setPackMode(false);
    update([
      ...list,
      {
        ...(copy ? c : blankCreature()),
        name: copy ? c.name.slice(0, 30) + " Copy" : "New Creature",
        id: "mob_" + uuidV4().slice(0, 8),
      },
    ]);
    switchTo(list.length);
  }
  async function send(confirmPlan = false, answer = draft, retryJob = false) {
    if (
      busy ||
      shared.loading ||
      reading ||
      dirty ||
      storageError ||
      !current ||
      (!retryJob &&
        (confirmPlan ? !canConfirm : !answer.trim() && !images.length))
    )
      return;
    fail("");
    try {
      if (
        await shared.submit(
          retryJob ? "retry" : confirmPlan ? "confirm" : "send",
          answer,
          images,
          model,
          baby ? "baby" : "adult",
        )
      ) {
        if (!retryJob) {
          type("");
          clearImages();
        }
      }
    } catch (e) {
      fail(
        e instanceof Error
          ? e.message
          : "Check shared history before retrying.",
      );
    }
  }
  function saveDownload(blob: Blob, filename: string) {
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = filename;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 5000);
  }
  async function download(target: keyof typeof targets | "Paper plugin") {
    setExportError("");
    try {
      if (target === "Paper plugin") {
        const url = process.env.NEXT_PUBLIC_PAPER_LOADER!;
        const response = await fetch(url);
        if (!response.ok) throw Error("Paper loader not available");
        return saveDownload(await response.blob(), url.split("/").pop()!);
      }
      const { bundle, fabricJar } = await import("../src/export");
      let bytes: Uint8Array;
      if (target === "Fabric") {
        const response = await fetch("/Fabric-loader.jar", {
          cache: "no-cache",
        });
        if (!response.ok) throw Error("Fabric loader not available");
        bytes = fabricJar(new Uint8Array(await response.arrayBuffer()), list);
      } else bytes = bundle(target, list);
      const filename =
        (current.name === "Woodland Pack"
          ? "woodland"
          : current.name.replace(/[^\p{L}\d_-]+/gu, "-")) +
        "-" +
        target +
        (target === "Bedrock"
          ? ".mcaddon"
          : target === "Fabric"
            ? ".jar"
            : ".zip");
      saveDownload(new Blob([new Uint8Array(bytes)]), filename);
    } catch (error) {
      setExportError(
        error instanceof RangeError
          ? error.message
          : `Could not create ${target} export. Refresh the studio and try again.`,
      );
    }
  }
  function field(k: keyof typeof options, label: string) {
    return (
      <label>
        {label}
        <select value={c[k]} onChange={(e) => edit({ [k]: e.target.value })}>
          {options[k].map((x) => (
            <option
              key={x}
              disabled={
                k === "breed" &&
                x === "none" &&
                !!c.engine?.behavior?.carryOffspring
              }
            >
              {x}
            </option>
          ))}
        </select>
      </label>
    );
  }
  function number(k: keyof typeof ranges, label: string) {
    return (
      <label>
        {label}
        <input
          key={k + c[k]}
          type="number"
          min={ranges[k][0]}
          max={ranges[k][1]}
          step={k === "health" ? 1 : 0.01}
          defaultValue={c[k]}
          onBlur={(e) => {
            if (+e.target.value === c[k]) return;
            edit({ [k]: +e.target.value });
            e.target.value = String(c[k]);
          }}
        />
      </label>
    );
  }
  const composer: ChatComposerProps = {
    value: draft,
    onChange: type,
    placeholder: "Describe your creature…",
    readOnly: busy,
    disabled: shared.loading || reading || dirty || !!storageError,
    sendTitle: "Send",
    onSend: () => send(),
    onPaste: (e) => {
      const files = Array.from(e.clipboardData.files).filter((f) =>
        f.type.startsWith("image/"),
      );
      if (!files.length) return;
      if (!e.clipboardData.types.includes("text/plain")) e.preventDefault();
      addImages(files);
    },
    controls: (
      <div className="row">
        <input
          hidden
          ref={file}
          type="file"
          accept="image/png,image/jpeg,image/webp"
          onChange={(e) => {
            const f = e.target.files?.[0];
            if (!f) return;
            e.target.value = "";
            addImages([f]);
          }}
        />
        <button
          title="Attach image"
          disabled={busy}
          onClick={() => file.current?.click()}
        >
          <Paperclip />
        </button>
        {attachments.length > 0 ? (
          <button onClick={clearImages}>{attachments.length} images ×</button>
        ) : (
          <small>{model || "Default model"}</small>
        )}
      </div>
    ),
  };
  return (
    <main>
      <header>
        <b className="logo">
          <img src="/creature-studio-icon.png" alt="" width={30} height={30} />
          Creature Studio
        </b>
        <select
          className="packSelect"
          aria-label="Shared pack"
          value={current?.id ?? ""}
          disabled={busy || !current}
          onChange={(e) => switchPack(e.target.value)}
        >
          {packs.map((x) => (
            <option key={x.id} value={x.id}>
              {x.name} · {x.creatures.length}
            </option>
          ))}
        </select>
        <button disabled={!ready || busy} onClick={() => manage("New pack")}>
          <Plus /> New pack
        </button>
        <button
          disabled={!ready || busy}
          onClick={() => manage("Manage packs")}
        >
          Manage packs
        </button>
        <small role="status">
          {storageError
            ? "Not saved"
            : !ready
              ? "Loading…"
              : dirty
                ? "Saving…"
                : "Saved · Shared"}
        </small>
        {storageError && (
          <div className="packError panel" role="alert">
            {storageError}
            {pending && (
              <>
                {canRetry && (
                  <button onClick={() => saveGeneration(pending)}>
                    Retry save
                  </button>
                )}
                <button onClick={() => saveGeneration(pending, true)}>
                  Save in new pack
                </button>
                <button
                  onClick={() => {
                    if (confirm("Discard this unsaved generated creature?"))
                      discard();
                  }}
                >
                  Discard result
                </button>
              </>
            )}
            {!pending && !storageError.startsWith("Conflict") && (
              <button onClick={retry}>Retry</button>
            )}
            {ready && !pending && (
              <button disabled={busy} onClick={() => location.reload()}>
                Reload server copy
              </button>
            )}
          </div>
        )}
        <div className="grow" />
        <button
          title="Provider settings"
          onClick={() => show("Provider settings")}
        >
          <Settings2 />
          Model
        </button>
        <button
          className="primary"
          disabled={!list.length}
          onClick={() => show("Export pack")}
        >
          <Download />
          Export pack
        </button>
      </header>
      {!current && (
        <div className="emptyPack noPacks">
          {ready ? (
            <>
              <h2>No shared packs yet</h2>
              <button className="primary" onClick={() => manage("New pack")}>
                Create a pack
              </button>
            </>
          ) : (
            storageError || "Loading shared packs…"
          )}
        </div>
      )}
      {inPack && (
        <aside className="lineup">
          <h3>
            <Boxes /> Lineup
            <i />
            <small>Adult / baby height</small>
          </h3>
          <div className="collection">
            {list.map((x, i) => (
              <button
                key={x.id}
                disabled={busy}
                title={`View ${x.name} in Single mode`}
                onClick={() => {
                  if (i !== idx) switchTo(i);
                  setPackMode(false);
                }}
              >
                <Face colors={x.colors} />
                {x.name}
                <i />
                <small>
                  {+dimensions(x).height.toPrecision(4)} /{" "}
                  {
                    +dimensions(
                      modelForAge(x, true),
                      (x.scale ?? 1) * BABY_PREVIEW_SCALE,
                    ).height.toPrecision(4)
                  }
                </small>
              </button>
            ))}
          </div>
          <small>
            Adult on the left, baby on the right. Heights are in blocks. Select
            a creature to open Single view.
          </small>
        </aside>
      )}
      <aside hidden={!current || inPack}>
        <fieldset disabled={busy}>
          <h3>
            <Boxes />
            Creatures <small>{list.length}/16</small>
            <i />
            <button
              title="Duplicate"
              disabled={!list.length || list.length >= 16}
              onClick={() => add(true)}
            >
              <Copy />
            </button>
            <button
              title="Remove"
              disabled={!list.length}
              onClick={() => {
                if (
                  !confirm(
                    `Remove ${c.name} from ${current.name} for everyone?`,
                  )
                )
                  return;
                update(list.filter((x) => x !== c));
                switchTo(0);
              }}
            >
              <Trash2 />
            </button>
            <button
              title="Add creature"
              disabled={list.length >= 16}
              onClick={() => add(false)}
            >
              <Plus />
            </button>
          </h3>
          <div className="collection">
            {list.map((x, i) => (
              <button
                key={x.id}
                aria-pressed={idx === i}
                onClick={() => switchTo(i)}
              >
                <Face colors={x.colors} />
                {x.name}
                <i />
                <small>{x.health} HP</small>
              </button>
            ))}
          </div>
          {list.length > 0 && packs.length > 1 && (
            <button className="movePack" onClick={() => show("Move creature")}>
              Move to another pack…
            </button>
          )}
        </fieldset>
        <h3>
          <Sparkles />
          AI chat
          <i />
          <select
            aria-label="Shared chat history"
            style={{ maxWidth: "49%", fontSize: 12 }}
            disabled={busy || shared.loading}
            value={thread?.id ?? ""}
            onChange={(e) => {
              switchTo(idx);
              shared.open(e.target.value);
            }}
          >
            <option value="">
              {shared.loading
                ? shared.warning
                  ? "Reconnecting…"
                  : "Loading…"
                : "New chat"}
            </option>
            {shared.threads.map((t, i) => (
              <option key={t.id} value={t.id}>
                {shared.threads.length - i} · {t.title}
                {t.state === "done" ? "" : ` · ${t.state}`}
              </option>
            ))}
          </select>
          <button
            title="New chat"
            disabled={busy || shared.loading}
            onClick={() => {
              shared.open("");
              resetChat((n) => n + 1);
              switchTo(idx);
            }}
          >
            <MessageSquarePlus />
          </button>
        </h3>
        <small style={{ marginTop: 6, lineHeight: 1.4 }}>
          Anyone with pack access can see sent messages and images.
        </small>
        <article>
          <AgentChat
            conversationId={`${chatKey}:${chatSession}:${thread?.id ?? ""}`}
            messages={transcript}
            slots={chatSlots}
            empty={
              shared.loading ? (
                shared.warning ? null : (
                  <strong className="chat-loading" role="status">
                    Loading chat history…
                  </strong>
                )
              ) : (
                <>
                  <strong>
                    {list.length
                      ? `Let’s shape ${c.name}.`
                      : "Describe your first creature."}
                  </strong>
                  <p>
                    Describe a new creature or refine this one. Attach an image
                    to guide its look. We’ll check behavior and ask you to
                    confirm a plan before making changes.
                  </p>
                  {[
                    "Add a curious idle head tilt",
                    "Make it tameable with carrots",
                  ].map((x) => (
                    <button className="chip" key={x} onClick={() => type(x)}>
                      {x}
                    </button>
                  ))}
                </>
              )
            }
            renderMessage={(_, i, body) => {
              const turn = chat[i];
              if (turn.questions)
                return (
                  <details>
                    <summary>{turn.questions.length} design questions</summary>
                    <p style={{ whiteSpace: "pre-wrap" }}>{turn.text}</p>
                  </details>
                );
              return (
                <>
                  {turn.images?.map((src, j) => (
                    <img key={j} alt="Reference" src={src} />
                  ))}
                  {body}
                  {turn.failures?.map((message, index) => (
                    <p key={index}>Earlier attempt: {message}</p>
                  ))}
                </>
              );
            }}
            footer={
              <>
                {intake && (
                  <Intake
                    key={`${chatKey}:${chat.length}`}
                    questions={intake}
                    disabled={busy || dirty || !!storageError}
                    submit={(answer) => send(false, answer)}
                  />
                )}
                {latest?.kind === "plan" &&
                  !busy &&
                  (interviewed && latest.blocked ? (
                    <p>
                      These mechanics need an engine extension. Send a revised
                      request to continue.
                    </p>
                  ) : interviewed && needsForm ? (
                    <p>
                      Send a new message specifying which model to edit: adult,
                      baby, or both.
                    </p>
                  ) : interviewed ? (
                    <>
                      <p>Confirm this plan or send revisions below.</p>
                      <button
                        className="primary"
                        disabled={!canConfirm || dirty || !!storageError}
                        onClick={() => send(true)}
                      >
                        Confirm plan
                      </button>
                    </>
                  ) : (
                    <p>
                      The pack changed. Send a message to review a new plan.
                    </p>
                  ))}
                {progress && <p role="status">{progress}</p>}
                {shared.warning && <p role="alert">{shared.warning}</p>}
                {shared.failed && (
                  <>
                    <p role="alert">{shared.failed}</p>
                    {thread?.job.revision === revision ? (
                      <button
                        disabled={busy || dirty || !!storageError}
                        onClick={() => send(false, "", true)}
                      >
                        Retry job
                      </button>
                    ) : (
                      <p>Pack changed. Send a message to review a new plan.</p>
                    )}
                  </>
                )}
                {error && <p role="alert">{error}</p>}
                <div ref={end} />
              </>
            }
            composer={intake ? undefined : composer}
          />
        </article>
      </aside>
      {current && !list.length && (
        <div className="emptyPack">
          <Boxes size={44} />
          <h2>This pack is empty</h2>
          <p>Describe a creature in AI chat or start with a model.</p>
          <button
            className="primary"
            disabled={busy}
            onClick={() => add(false)}
          >
            <Plus />
            Add first creature
          </button>
        </div>
      )}
      {list.length > 0 && (
        <View
          key={current.id + c.id}
          c={c}
          pack={inPack ? current : undefined}
          onPackChange={setPackMode}
          baby={baby}
          onAgeChange={selectForm}
          cue={cue?.creature === c ? cue : undefined}
        />
      )}
      <aside hidden={!list.length || inPack} className="properties">
        <h3>
          <SlidersHorizontal />
          Properties
        </h3>
        <nav>
          {["Basics", "Parts", "Behavior", "Simulate"].map((t) => (
            <button key={t} aria-pressed={tab === t} onClick={() => inspect(t)}>
              {t}
            </button>
          ))}
        </nav>
        <fieldset disabled={busy} key={current?.id + c.id}>
          {inPack ? null : tab === "Basics" ? (
            <>
              <label>
                Name
                <input
                  key={c.name}
                  maxLength={36}
                  defaultValue={c.name}
                  onBlur={(e) => {
                    if (e.target.value === c.name) return;
                    edit({ name: e.target.value });
                    e.target.value = c.name;
                  }}
                />
              </label>
              <small>studio:{c.id}</small>
              <label>Texture palette</label>
              <div className="row">
                {c.colors.map((x, i) => (
                  <input
                    aria-label={"Color " + i}
                    type="color"
                    key={i}
                    value={x}
                    onChange={(e) =>
                      edit({
                        colors: c.colors.map((y, j) =>
                          j === i ? e.target.value : y,
                        ),
                      })
                    }
                  />
                ))}
              </div>
              <h4>
                <Box />
                Size &amp; scale
              </h4>
              <label>
                Preset
                <select
                  value=""
                  onChange={(e) =>
                    edit({
                      scale: Number(e.target.value) / dimensions(c, 1).height,
                    })
                  }
                >
                  <option value="" disabled>
                    Set height…
                  </option>
                  {Object.entries({
                    Microscopic: 0.05,
                    Tiny: 0.25,
                    Small: 0.75,
                    Normal: 1.8,
                    Large: 3,
                    Giant: 10,
                    Colossal: 30,
                    Titan: 60,
                  }).map(([name, h]) => (
                    <option
                      key={name}
                      value={h}
                      disabled={h / dimensions(c, 1).height > 128}
                    >
                      {name} · {h} blocks
                    </option>
                  ))}
                </select>
              </label>
              <div className="row">
                {(["Scale ×", "Height (blocks)"] as const).map((label, i) => {
                  const value = i ? dims.height : (c.scale ?? 1);
                  const base = i ? dimensions(c, 1).height : 1;
                  return (
                    <label key={label}>
                      {label}
                      <input
                        key={c.id + value}
                        type="number"
                        step="any"
                        min={base * 0.005}
                        max={base * 128}
                        defaultValue={+value.toFixed(5)}
                        onBlur={(e) => {
                          if (+e.target.value !== +value.toFixed(5))
                            edit({ scale: +e.target.value / base });
                          e.target.value = String(+value.toFixed(5));
                        }}
                      />
                    </label>
                  );
                })}
              </div>
              <small>
                {+(dims.height / 1.8).toFixed(3)} players tall · proportions
                locked
              </small>
              {extreme(c) && (
                <p>
                  Experimental size. Adult collision is limited to 0.05–128
                  blocks per axis.
                </p>
              )}
              <h4>
                <Box />
                Base collision · at 1×
              </h4>
              <div className="row">
                {number("width", "Width")}
                {number("height", "Height")}
              </div>
              <small>
                In world: {+hit.width.toFixed(3)} × {+hit.height.toFixed(3)}{" "}
                blocks
              </small>
              <h4>
                <Heart />
                Attributes
              </h4>
              <div className="row">
                {number("health", "Health")}
                {number("speed", "Speed")}
              </div>
              {field("temperament", "Temperament")}
              <h4>Animation</h4>
              {c.animations?.map((a) => (
                <div key={a.trigger} className="row">
                  <span>
                    {a.name} · {a.trigger}
                  </span>
                  <i />
                  <button
                    title={"Remove " + a.name}
                    onClick={() =>
                      edit({ animations: c.animations?.filter((x) => x !== a) })
                    }
                  >
                    <X />
                  </button>
                </div>
              ))}
              <small>
                Ask chat for pose or event clips. Use Behavior for hop-only
                movement, landing effects and timed actions.
              </small>
              <div className="row">
                {number("tempo", "Tempo ×")}
                {number("swing", "Swing °")}
              </div>
            </>
          ) : tab === "Simulate" ? (
            <Simulation
              key={JSON.stringify([current.id, c.id, c.engine])}
              c={c}
              preview={(trigger) => signal({ creature: c, trigger })}
            />
          ) : tab === "Behavior" ? (
            <>
              {field("habitat", "Natural spawning")}
              {field("tame", "Taming item")}
              {field("breed", "Breeding item")}
              {field("drop", "Death drop")}
              {field("temperament", "Temperament")}
              <EngineFields c={c} edit={edit} />
            </>
          ) : (
            <>
              <div className="row" role="group" aria-label="Model form">
                <button
                  type="button"
                  aria-pressed={!baby}
                  onClick={() => selectForm(false)}
                >
                  Adult
                </button>
                <button
                  type="button"
                  aria-pressed={baby}
                  onClick={() => selectForm(true)}
                >
                  Baby
                </button>
              </div>
              {baby && !c.babyParts ? (
                <>
                  <p>Default baby · 55% of the adult model.</p>
                  <button
                    type="button"
                    onClick={() =>
                      edit({ babyParts: structuredClone(c.parts) })
                    }
                  >
                    Copy adult parts to baby
                  </button>
                </>
              ) : (
                <div key={baby ? "baby" : "adult"}>
                  {baby && <p>Custom baby model · rendered at 55%.</p>}
                  <label>
                    Body part
                    <select
                      value={p.id}
                      onChange={(e) => pick(e.target.selectedIndex)}
                    >
                      {parts.map((x) => (
                        <option key={x.id}>{x.id}</option>
                      ))}
                    </select>
                  </label>
                  <p>Parent: {p.parent ?? "Root"}</p>
                  {(["size", "at"] as const).map((k) => (
                    <div key={k}>
                      <h4>{k === "size" ? "Size" : "Center"} · pixels</h4>
                      <div className="row">
                        {p[k].map((v, j) => (
                          <label key={k + p.id + j + v}>
                            {"XYZ"[j]}
                            <input
                              type="number"
                              defaultValue={v}
                              onBlur={(e) => {
                                editParts((parts) =>
                                  parts.map((x) =>
                                    x === p
                                      ? {
                                          ...p,
                                          [k]: p[k].map((n, i) =>
                                            i === j ? +e.target.value : n,
                                          ),
                                        }
                                      : x,
                                  ),
                                );
                                e.target.value = String(v);
                              }}
                            />
                          </label>
                        ))}
                      </div>
                    </div>
                  ))}
                  <label>
                    Motion
                    <select
                      value={p.motion}
                      onChange={(e) =>
                        editParts((parts) =>
                          parts.map((x) =>
                            x === p
                              ? {
                                  ...p,
                                  motion: e.target.value as typeof p.motion,
                                }
                              : x,
                          ),
                        )
                      }
                    >
                      {["fixed", "head", "tail", "wing", "leg"].map((x) => (
                        <option key={x}>{x}</option>
                      ))}
                    </select>
                  </label>
                  <label>
                    <input
                      type="checkbox"
                      checked={p.collar ?? false}
                      style={{
                        width: "auto",
                        margin: "0 6px 0 0",
                        verticalAlign: "middle",
                      }}
                      onChange={(e) => {
                        const collar = e.target.checked || undefined;
                        editParts((parts) =>
                          parts.map((x) => (x === p ? { ...p, collar } : x)),
                        );
                      }}
                    />{" "}
                    Show as a dyeable collar when tamed
                  </label>
                  {p.collar ? (
                    <small>
                      {c.tame === "none"
                        ? "Choose a taming item in Behavior so this collar can appear in-game."
                        : "Preview shows the default red. In-game, the owner can change it with a dye."}
                    </small>
                  ) : (
                    <>
                      <label>Material</label>
                      <div className="row">
                        {c.colors.map((x, i) => (
                          <button
                            key={i}
                            title={x}
                            style={{
                              background: x,
                              width: "16%",
                              outline:
                                p.color === i ? "2px solid var(--text)" : "",
                            }}
                            onClick={() =>
                              editParts((parts) =>
                                parts.map((y) =>
                                  y === p ? { ...p, color: i } : y,
                                ),
                              )
                            }
                          />
                        ))}
                      </div>
                    </>
                  )}
                </div>
              )}
            </>
          )}
        </fieldset>
      </aside>
      {dialog && (
        <div className="overlay">
          <section className="modal panel" role="dialog">
            <h3>
              {dialog}
              <i />
              <button title="Close" onClick={() => show("")}>
                <X />
              </button>
            </h3>
            {dialog === "Manage packs" ? (
              <>
                <p>Everyone on this server can edit these packs.</p>
                {packs.map((x) => (
                  <button
                    key={x.id}
                    aria-pressed={x === current}
                    onClick={() => switchPack(x.id)}
                  >
                    {x.name} · {x.creatures.length}/16
                  </button>
                ))}
                {current && (
                  <>
                    <button onClick={() => manage("Rename pack")}>
                      Rename pack
                    </button>
                    <button
                      onClick={() => {
                        if (
                          confirm(
                            `Delete ${current.name} and all ${list.length} creatures for everyone?`,
                          )
                        ) {
                          setPacks(packs.filter((x) => x !== current));
                          switchPack("");
                        }
                      }}
                    >
                      <Trash2 />
                      Delete pack
                    </button>
                  </>
                )}
                {legacy && (
                  <button onClick={() => manage("Import browser pack")}>
                    Import browser pack
                  </button>
                )}
                <button disabled={dirty} onClick={() => location.reload()}>
                  Refresh shared packs
                </button>
              </>
            ) : dialog === "Move creature" ? (
              <>
                <p>
                  Move {c.name} from {current.name} to:
                </p>
                {packs
                  .filter((x) => x !== current)
                  .map((x) => {
                    const reason =
                      x.creatures.length >= 16
                        ? "Full"
                        : x.creatures.some((y) => y.id === c.id)
                          ? "Matching spawn ID"
                          : "";
                    return (
                      <button
                        key={x.id}
                        disabled={!!reason}
                        onClick={() => move(x.id)}
                      >
                        {x.name} · {reason || `${x.creatures.length}/16`}
                      </button>
                    );
                  })}
              </>
            ) : ["New pack", "Rename pack", "Import browser pack"].includes(
                dialog,
              ) ? (
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  submitPack();
                }}
              >
                <p>
                  {dialog === "Import browser pack"
                    ? `Share ${legacy?.length} browser creatures in a new pack with everyone on this server? Your browser copy stays untouched.`
                    : "This pack is shared with everyone on this server."}
                </p>
                <label>
                  Pack name
                  <input
                    autoFocus
                    required
                    maxLength={64}
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                  />
                </label>
                <button className="primary" disabled={!name.trim()}>
                  {dialog === "Import browser pack"
                    ? "Import and share"
                    : dialog === "Rename pack"
                      ? "Save name"
                      : "Create pack"}
                </button>
              </form>
            ) : dialog === "Provider settings" ? (
              <>
                <p>The server supplies the API endpoint and key.</p>
                <label>
                  Model override
                  <input
                    placeholder="Automatic fallback"
                    value={model}
                    onChange={(e) => configure(e.target.value)}
                  />
                </label>
                <button className="primary" onClick={() => show("")}>
                  Done
                </button>
              </>
            ) : (
              <>
                <p>
                  {list.length} creatures · {list.map((x) => x.name).join(", ")}
                </p>
                {list.some(extreme) && (
                  <p>
                    Experimental sizes: test Fabric spawning and navigation in
                    open terrain. Bedrock may clip large models or limit
                    collision sizes.
                  </p>
                )}
                {exportError && <p role="alert">{exportError}</p>}
                {(Object.keys(targets) as (keyof typeof targets)[]).map((t) => (
                  <div key={t}>
                    {exportWarnings(t, list).map((text) => (
                      <p key={text}>
                        <strong>{t}:</strong> {text}
                      </p>
                    ))}
                    <button className="primary" onClick={() => download(t)}>
                      <Download />
                      {t === "Paper" ? "Paper + Geyser" : t}
                    </button>
                    {t === "Paper" && (
                      <button onClick={() => download("Paper plugin")}>
                        <Download /> Paper plugin JAR
                      </button>
                    )}
                    <p>{targets[t]}</p>
                  </div>
                ))}
              </>
            )}
          </section>
        </div>
      )}
    </main>
  );
}
