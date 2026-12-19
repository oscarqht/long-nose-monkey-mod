import { useState, useEffect } from "react";
import type { Creature } from "../src/model";
import {
  advance,
  arena,
  initial,
  inspectArena,
  hopTest,
} from "../src/simulation";

export default function Simulation({
  c,
  preview,
}: {
  c: Creature;
  preview: (trigger: string) => void;
}) {
  const [env, configure] = useState(arena),
    [s, set] = useState(initial),
    [run, play] = useState(false);
  const { action, reason, phase, speed, options, selected } = inspectArena(
    c,
    env,
    s,
  );
  const hop = hopTest(c, env.obstacle);
  useEffect(() => {
    if (!run) return;
    const timer = setInterval(() => set((prev) => advance(c, env, prev)), 50);
    return () => clearInterval(timer);
  }, [c, env, run]);
  useEffect(() => {
    if (s.sequence) preview(s.clip);
  }, [s.sequence]);
  const x = (v: number) => 18 + (215 * v) / env.distance,
    y = (v: number) => 104 - 21 * v;
  const last = s.path.at(-1);
  function slider(
    k: "distance" | "hp" | "obstacle" | "ownerDistance",
    label: string,
    min: number,
    max: number,
    step: number,
  ) {
    return (
      <label>
        {label} · {env[k]}
        <input
          type="range"
          min={min}
          max={max}
          step={step}
          value={env[k]}
          onChange={(e) => configure({ ...env, [k]: e.target.valueAsNumber })}
        />
      </label>
    );
  }
  function flag(
    k: "attacked" | "approaching" | "tamed" | "ownerAttacked",
    label: string,
  ) {
    return (
      <label>
        <input
          type="checkbox"
          checked={env[k]}
          onChange={(e) => configure({ ...env, [k]: e.target.checked })}
        />
        {label}
      </label>
    );
  }
  return (
    <div className="arena">
      <h4>Test arena · {s.tick}t</h4>
      <small>Local simulation · No pack changes</small>
      <svg
        viewBox="0 0 252 128"
        role="img"
        aria-label="Side view of creature, obstacle, projectile path and target dummy"
      >
        <path d="M0 104H252" stroke="currentColor" opacity=".45" />
        <rect
          x="118"
          y={y(env.obstacle)}
          width="12"
          height={env.obstacle * 21}
          fill="currentColor"
          opacity=".5"
        />
        <rect x="8" y="81" width="20" height="23" rx="4" fill={c.colors[0]} />
        <rect x="21" y="85" width="4" height="4" />
        <path d="M233 78V104M223 83H243" stroke="#c88f51" strokeWidth="5" />
        <circle cx="233" cy="72" r="10" fill="#eb765b" />
        <circle cx="233" cy="72" r="5" fill="white" />
        <text x="6" y="119" fill="currentColor" fontSize="10">
          HP {+((env.hp * c.health) / 100).toFixed(1)}
        </text>
        <text
          x="246"
          y="119"
          textAnchor="end"
          fill="currentColor"
          fontSize="10"
        >
          Dummy {+s.dummy.toFixed(1)} HP
        </text>
        <polyline
          fill="none"
          stroke="currentColor"
          strokeDasharray="3 3"
          points={s.path.map((p) => `${x(p.x)},${y(p.y)}`).join(" ")}
        />
        {last && (
          <circle cx={x(last.x)} cy={y(last.y)} r="4" fill="var(--accent)" />
        )}
      </svg>
      <div className="row">
        <button className="primary" onClick={() => play(!run)}>
          {run ? "Pause" : "Run"}
        </button>
        <button disabled={run} onClick={() => set(advance(c, env, s))}>
          Step 1t
        </button>
        <button
          onClick={() => {
            play(false);
            set(initial());
          }}
        >
          Reset
        </button>
      </div>
      <p>
        <strong>{action.toUpperCase()}</strong> · {reason}
        <br />
        Phase {phase} · Speed {speed}
        <br />
        {s.pending
          ? `${s.pending.a.id} · ${s.pending.due - s.tick}t to impact / launch`
          : s.free > s.tick
            ? "Recovering"
            : `Ready: ${selected?.id ?? "none"}`}
      </p>
      {slider("hp", "Health (%)", 1, 100, 1)}
      {slider("distance", "Dummy distance (blocks)", 0.5, 32, 0.5)}
      {slider("obstacle", "Midpoint obstacle", 0, 4, 0.25)}
      {hop && (
        <small>
          One hop · {hop.distance.toFixed(1)} blocks ·{" "}
          {hop.clears ? "clears" : "blocked by"} this height at mid-hop.
        </small>
      )}
      <h4>Trigger attack</h4>
      {options.map(({ a, blocked }) => (
        <button
          key={a.id}
          disabled={!!blocked}
          onClick={() => {
            set(advance(c, env, s, a.id));
            play(true);
          }}
        >
          {a.id} · {blocked || `${a.damage} damage`}
        </button>
      ))}
      <h4>Event inspector</h4>
      <ol>
        {s.log.length ? (
          s.log.map((msg, i) => <li key={i}>{msg}</li>)
        ) : (
          <li>Run or step to inspect decisions.</li>
        )}
      </ol>
      <label>
        Target dummy
        <select
          value={env.kind}
          onChange={(e) => configure({ ...env, kind: e.target.value })}
        >
          <option value="player">Player</option>
          <option value="monster">Hostile mob</option>
          <option value="friend">Same species</option>
        </select>
      </label>
      {env.kind === "player" && (
        <>
          <label>
            Held item
            <input
              value={env.item}
              onChange={(e) => configure({ ...env, item: e.target.value })}
            />
          </label>
          {flag("approaching", "Approaching quickly")}
        </>
      )}
      {flag("attacked", "Creature attacked")}
      {flag("tamed", "Tamed")}
      {env.tamed && (
        <>
          {flag("ownerAttacked", "Owner attacked")}
          {slider("ownerDistance", "Owner distance", 0, 32, 1)}
        </>
      )}
      <p>
        Fixed dummy, raw damage, approximate launch height. No world navigation,
        armor or secondary targets. Attack buttons override AI intent; Run
        follows the rules.
      </p>
    </div>
  );
}
