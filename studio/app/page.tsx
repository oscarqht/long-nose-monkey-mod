"use client";
import { uuidV4 } from "../src/uuid";
import { useState, useRef, useEffect } from "react";
import {
  Boxes,
  Box,
  Plus,
  Copy,
  Trash2,
  Sun,
  Moon,
  Settings2,
  Download,
  Sparkles,
  ArrowUp,
  Paperclip,
  X,
  SlidersHorizontal,
  MessageSquarePlus,
  Heart,
} from "lucide-react";
import {
  Creature,
  sample,
  creature,
  pack,
  parseReply,
  animationPrompt,
  options,
  ranges,
  dimensions,
  collision,
  extreme,
} from "../src/model";
import { lines, providerTimeout } from "../src/plan-stream";
import View from "./view";
const providers = {
  Alpha: "https://ai.alpha.insea.io/openai/v1",
  OpenAI: "https://api.openai.com/v1",
  Custom: "",
};
type Turn = { role: "user" | "assistant"; text: string; images?: string[] };
const targets = {
  Fabric:
    "Minecraft 26.3 + Fabric API. Add the .jar directly to Mods on both sides. Includes Long-Nose Monkey; disable older copies. Restart and search Creative → Spawn Eggs.",
  Paper:
    "Java resource pack + Geyser pack and plugin. Wolf physics and instincts. Custom poses require the updated loader and matching resource packs. Flight is preview only.",
  Bedrock:
    "Standalone add-on. Ground navigation, native breeding, spawn eggs and biome tags. No Java loader required.",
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
  const [list, save] = useState(() => [sample(), sample(1), sample(2)]),
    [idx, select] = useState(0),
    [dark, theme] = useState(true),
    [dialog, show] = useState(""),
    [provider, choose] = useState<keyof typeof providers>("Alpha"),
    [key, secret] = useState(""),
    [endpoint, url] = useState(providers.Alpha),
    [model, configure] = useState(""),
    [hist, record] = useState<Record<string, Turn[]>>({}),
    [draft, type] = useState(""),
    [images, attach] = useState<string[]>([]),
    [exportError, setExportError] = useState(""),
    [error, fail] = useState(""),
    [progress, status] = useState(""),
    [seconds, time] = useState(0),
    [part, pick] = useState(0),
    [tab, inspect] = useState("Basics"),
    uploadSession = useRef(0),
    file = useRef<HTMLInputElement>(null),
    end = useRef<HTMLDivElement>(null);
  const c = list[idx],
    dims = dimensions(c),
    hit = collision(c),
    p = c.parts[part] ?? c.parts[0],
    chat = hist[c.id] ?? [],
    busy = !!progress;
  useEffect(() => {
    try {
      const raw = localStorage.getItem("studio-v1");
      if (raw) {
        const r = pack.safeParse(JSON.parse(raw));
        if (r.success) save(r.data.creatures);
      }
    } catch {
      fail("Could not restore saved pack.");
    }
  }, []);
  useEffect(() => {
    end.current?.scrollIntoView({ block: "nearest" });
  }, [hist, progress, error]);
  function update(next: Creature[]) {
    save(next);
    try {
      localStorage.setItem(
        "studio-v1",
        JSON.stringify({ version: 1, creatures: next }),
      );
    } catch {
      fail("Browser storage unavailable. Export before closing.");
    }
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
  function switchTo(i: number) {
    uploadSession.current++;
    select(i);
    pick(0);
    type("");
    attach([]);
    fail("");
  }
  function add(copy: boolean) {
    update([
      ...list,
      {
        ...(copy ? c : sample(1)),
        name: copy ? c.name.slice(0, 30) + " Copy" : "New Creature",
        id: "mob_" + uuidV4().slice(0, 8),
      },
    ]);
    switchTo(list.length);
  }
  async function send() {
    if (busy || (!draft.trim() && !images.length)) return;
    if (!key) {
      show("Provider settings");
      return;
    }
    const turns: Turn[] = [...chat, { role: "user", text: draft, images }],
      messages = [
        {
          role: "system",
          content: `Design a Minecraft creature. For regular edits reply ONLY JSON {"message":"brief changes","creature":full updated object}. Keep the exact fields. Cuboid centers at absolute [x,y,z], +Y up +Z forward, feet y=0, 16px/block before uniform scale (optional scale 0.005..128, default 1). Width and height are BASE collision only, scaled automatically. For new creatures set scale = requested height in blocks / unscaled model height in blocks. For resize-only edits reply ONLY {"message":"brief change","resize":{"height":60}} with exactly one of height, width, length (absolute blocks) or factor (relative multiplier). Current model dimensions in blocks: ${JSON.stringify(dims)}. Player height 1.8, iron golem 2.7. 1-48 parts parent before child, one null root. IDs lowercase snake_case <=31 starting with letter. at -48..48, size integer 1..24, motion fixed/head/leg/tail/wing, color index 0-5, six #rrggbb colors. Choices ${JSON.stringify(options)}, bounds ${JSON.stringify(ranges)}. Health integer. ${animationPrompt} Current state (overrides prior turns): ${JSON.stringify(c)}`,
        },
        ...turns.map((t) => ({
          role: t.role,
          content: t.images?.length
            ? [
                { type: "text", text: t.text },
                ...t.images.map((url) => ({
                  type: "image_url",
                  image_url: { url },
                })),
              ]
            : t.text,
        })),
      ];
    fail("");
    status("Connecting to " + provider);
    time(0);
    const start = Date.now();
    let last = start;
    const timer = setInterval(() => {
      time(Math.floor((Date.now() - start) / 1000));
      if (Date.now() - last > 15000) status("Waiting for more output…");
    }, 1000);
    try {
      const response = await fetch("/api/generate", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Accept: "application/x-ndjson",
        },
        body: JSON.stringify({ key, endpoint, model, messages }),
        signal: AbortSignal.timeout(providerTimeout + 5000),
      });
      let text = "";
      for await (const line of lines(response.body!, 6e6)) {
        if (!line.trim()) continue;
        const e = JSON.parse(line);
        last = Date.now();
        if (e.error) throw Error(e.error);
        if (e.content) text = e.content;
        status(
          e.progress
            ? `Shaping ${e.progress.parts} parts · ${e.progress.characters} chars`
            : "Designing creature…",
        );
      }
      const result = parseReply(text, c);
      edit(result.creature);
      pick(0);
      record({
        ...hist,
        [c.id]: [...turns, { role: "assistant", text: result.message }],
      });
      type("");
      attach([]);
    } catch (e) {
      fail(
        e instanceof SyntaxError ||
          (e instanceof Error && e.name === "ZodError")
          ? "Invalid creature. Your last version is safe. Revise or retry."
          : e instanceof Error
            ? e.message
            : "Could not generate. Retry.",
      );
    } finally {
      clearInterval(timer);
      status("");
    }
  }
  async function download(target: keyof typeof targets) {
    setExportError("");
    try {
      const { bundle, fabricJar } = await import("../src/export");
      let bytes: Uint8Array;
      if (target === "Fabric") {
        const response = await fetch("/Fabric-loader.jar", {
          cache: "no-cache",
        });
        if (!response.ok) throw Error("Fabric loader not available");
        bytes = fabricJar(new Uint8Array(await response.arrayBuffer()), list);
      } else bytes = bundle(target, list);
      const a = document.createElement("a");
      a.href = URL.createObjectURL(new Blob([new Uint8Array(bytes)]));
      a.download =
        "woodland-" +
        target +
        (target === "Bedrock"
          ? ".mcaddon"
          : target === "Fabric"
            ? ".jar"
            : ".zip");
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 5000);
    } catch {
      setExportError(
        `Could not create ${target} export. Refresh the studio and try again.`,
      );
    }
  }
  function field(k: keyof typeof options, label: string) {
    return (
      <label>
        {label}
        <select value={c[k]} onChange={(e) => edit({ [k]: e.target.value })}>
          {options[k].map((x) => (
            <option key={x}>{x}</option>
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
  return (
    <main className={dark ? "dark" : ""}>
      <header>
        <b className="logo">
          <Boxes />
          Creature Studio
        </b>
        <span className="path">/　Woodland Pack</span>
        <div className="grow" />
        <button title="Theme" onClick={() => theme(!dark)}>
          {dark ? <Sun /> : <Moon />}
        </button>
        <button
          title="Provider settings"
          onClick={() => show("Provider settings")}
        >
          <Settings2 />
          {provider}
        </button>
        <button className="primary" onClick={() => show("Export pack")}>
          <Download />
          Export pack
        </button>
      </header>
      <aside>
        <fieldset disabled={busy}>
          <h3>
            <Boxes />
            Creatures <small>{list.length}/16</small>
            <i />
            <button
              title="Duplicate"
              disabled={list.length >= 16}
              onClick={() => add(true)}
            >
              <Copy />
            </button>
            <button
              title="Remove"
              disabled={list.length === 1}
              onClick={() => {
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
        </fieldset>
        <h3>
          <Sparkles />
          AI chat
          <i />
          <button
            title="New chat"
            disabled={busy}
            onClick={() => {
              record({ ...hist, [c.id]: [] });
              switchTo(idx);
            }}
          >
            <MessageSquarePlus />
          </button>
        </h3>
        <article>
          {!chat.length && (
            <>
              <strong>Let’s shape {c.name}.</strong>
              <p>
                Describe a new creature or refine this one. Attach an image to
                guide its look.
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
          )}
          {chat.map((t, i) => (
            <p key={i} className={t.role}>
              {t.images?.map((x, j) => (
                <img key={j} alt="Reference" src={x} />
              ))}
              {t.text}
            </p>
          ))}
          {busy && (
            <p role="status">
              {progress} · {seconds}s / 240s
            </p>
          )}
          {error && <p role="alert">{error}</p>}
          <div ref={end} />
        </article>
        <div className="composer">
          <textarea
            disabled={busy}
            placeholder="Describe your creature…"
            value={draft}
            onChange={(e) => type(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                send();
              }
            }}
          />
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
                if (
                  f.size > 8388608 ||
                  !/^image\/(png|jpeg|webp)$/.test(f.type) ||
                  images.length +
                    chat.reduce((n, t) => n + (t.images?.length ?? 0), 0) >=
                    10
                )
                  return fail(
                    "Use up to 10 PNG, JPEG or WebP images under 8 MiB each.",
                  );
                const r = new FileReader();
                const current = uploadSession.current;
                r.onload = () => {
                  if (current === uploadSession.current)
                    attach((v) => [...v, String(r.result)]);
                };
                r.readAsDataURL(f);
              }}
            />
            <button
              title="Attach image"
              disabled={busy}
              onClick={() => file.current?.click()}
            >
              <Paperclip />
            </button>
            {images.length > 0 ? (
              <button onClick={() => attach([])}>
                {images.length} images ×
              </button>
            ) : (
              <small>{provider}</small>
            )}
            <i />
            <button
              className="primary"
              title="Send"
              disabled={busy}
              onClick={send}
            >
              <ArrowUp />
            </button>
          </div>
        </div>
      </aside>
      <View key={c.id} c={c} />
      <aside className="properties">
        <h3>
          <SlidersHorizontal />
          Properties
        </h3>
        <nav>
          {["Basics", "Parts", "Behavior"].map((t) => (
            <button key={t} aria-pressed={tab === t} onClick={() => inspect(t)}>
              {t}
            </button>
          ))}
        </nav>
        <fieldset disabled={busy} key={c.id}>
          {tab === "Basics" ? (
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
                Ask chat for a pose or loop when idle, walking or sitting. Swing
                affects presets only.
              </small>
              <div className="row">
                {number("tempo", "Tempo ×")}
                {number("swing", "Swing °")}
              </div>
            </>
          ) : tab === "Behavior" ? (
            <>
              {field("habitat", "Natural spawning")}
              {field("tame", "Taming item")}
              {field("breed", "Breeding item")}
              {field("drop", "Death drop")}
              {field("temperament", "Temperament")}
            </>
          ) : (
            <>
              <label>
                Body part
                <select
                  value={p.id}
                  onChange={(e) => pick(e.target.selectedIndex)}
                >
                  {c.parts.map((x) => (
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
                            edit({
                              parts: c.parts.map((x) =>
                                x === p
                                  ? {
                                      ...p,
                                      [k]: p[k].map((n, i) =>
                                        i === j ? +e.target.value : n,
                                      ),
                                    }
                                  : x,
                              ),
                            });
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
                    edit({
                      parts: c.parts.map((x) =>
                        x === p
                          ? { ...p, motion: e.target.value as typeof p.motion }
                          : x,
                      ),
                    })
                  }
                >
                  {["fixed", "head", "tail", "wing", "leg"].map((x) => (
                    <option key={x}>{x}</option>
                  ))}
                </select>
              </label>
              <label>Material</label>
              <div className="row">
                {c.colors.map((x, i) => (
                  <button
                    key={i}
                    title={x}
                    style={{
                      background: x,
                      width: "16%",
                      outline: p.color === i ? "2px solid var(--text)" : "",
                    }}
                    onClick={() =>
                      edit({
                        parts: c.parts.map((y) =>
                          y === p ? { ...p, color: i } : y,
                        ),
                      })
                    }
                  />
                ))}
              </div>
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
            {dialog === "Provider settings" ? (
              <>
                <label>
                  Provider
                  <select
                    value={provider}
                    onChange={(e) => {
                      const v = e.target.value as keyof typeof providers;
                      choose(v);
                      url(providers[v]);
                      secret("");
                      configure("");
                    }}
                  >
                    {Object.keys(providers).map((x) => (
                      <option key={x}>{x}</option>
                    ))}
                  </select>
                </label>
                <label>
                  Endpoint
                  <input
                    readOnly={provider !== "Custom"}
                    value={endpoint}
                    onChange={(e) => {
                      url(e.target.value);
                      secret("");
                    }}
                  />
                </label>
                <label>
                  Model override
                  <input
                    placeholder="Automatic fallback"
                    value={model}
                    onChange={(e) => configure(e.target.value)}
                  />
                </label>
                <label>
                  API key
                  <input
                    type="password"
                    autoComplete="off"
                    value={key}
                    onChange={(e) => secret(e.target.value)}
                  />
                </label>
                <p>
                  Key stays in memory for this tab. Only use trusted endpoints.
                </p>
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
                {list.some((x) => (x.scale ?? 1) !== 1) && (
                  <p>
                    Paper requires the updated loader. Visuals and interaction
                    boxes scale, but movement and physical collision still use a
                    wolf.
                  </p>
                )}
                {exportError && <p role="alert">{exportError}</p>}
                {(Object.keys(targets) as (keyof typeof targets)[]).map((t) => (
                  <div key={t}>
                    <button className="primary" onClick={() => download(t)}>
                      <Download />
                      {t === "Paper" ? "Paper + Geyser" : t}
                    </button>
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
