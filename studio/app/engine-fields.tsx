import { convertVisualHops } from "../src/engine";
import type { Creature } from "../src/model";

type Engine = NonNullable<Creature["engine"]>;
export default function EngineFields({
  c,
  edit,
}: {
  c: Creature;
  edit: (patch: Partial<Creature>) => void;
}) {
  const { movement, physics, combat, behavior, phases = [] } = c.engine ?? {};
  const change = (patch: Engine) => edit({ engine: { ...c.engine, ...patch } });
  function value(
    label: string,
    current: number | undefined,
    min: number,
    max: number,
    apply: (n: number) => void,
  ) {
    return (
      <label>
        {label}
        <input
          key={current ?? "default"}
          type="number"
          step="0.01"
          min={min}
          max={max}
          defaultValue={current}
          placeholder="Platform default"
          onBlur={(e) => {
            const field = e.currentTarget;
            if (field.value !== "" && field.valueAsNumber !== current)
              apply(field.valueAsNumber);
            field.value = String(current ?? "");
          }}
        />
      </label>
    );
  }
  function toggle(
    label: string,
    enabled: boolean | undefined,
    apply: (on: boolean) => void,
  ) {
    return (
      <label>
        {label}
        <select
          value={enabled === false ? "off" : "on"}
          onChange={(e) => apply(e.target.value === "on")}
        >
          <option value="on">On</option>
          <option value="off">Off</option>
        </select>
      </label>
    );
  }
  const conversion = convertVisualHops(c);
  const lastThreshold = phases.at(-1)?.belowHealth ?? 1;
  const setPhase = (i: number, patch: Partial<(typeof phases)[number]>) =>
    change({
      phases: phases.map((p, j) => (i === j ? { ...p, ...patch } : p)),
    });
  return (
    <>
      <label>
        Movement
        <select
          value={movement?.type ?? "walk"}
          onChange={(e) =>
            change({
              movement:
                e.target.value === "hop"
                  ? { type: "hop", jumpHeight: 2.5, hopInterval: 0.8 }
                  : undefined,
            })
          }
        >
          <option value="walk">Walk</option>
          <option value="hop" disabled={!!conversion}>
            Physical hop
          </option>
        </select>
      </label>
      {conversion && (
        <>
          <small>
            Replace visual movement lifts with one physical hop (
            {+conversion.engine.movement.jumpHeight.toFixed(2)} blocks). Joint
            tracks stay; lift-only movement clips are removed.
          </small>
          <button onClick={() => edit(conversion)}>Convert visual hops</button>
        </>
      )}
      {movement && (
        <>
          <div className="row">
            {value(
              "Height (blocks)",
              movement.jumpHeight,
              0.25,
              4,
              (jumpHeight) => change({ movement: { ...movement, jumpHeight } }),
            )}
            {value(
              "Interval (s)",
              movement.hopInterval,
              0.2,
              10,
              (hopInterval) =>
                change({ movement: { ...movement, hopInterval } }),
            )}
          </div>
          <small>
            Preview with Walk. Hops require a path and ground contact. The
            interval is a minimum.
          </small>
        </>
      )}
      {toggle("Fall damage", physics?.fallDamage, (fallDamage) =>
        change({ physics: { fallDamage } }),
      )}
      {toggle("Wander", behavior?.wander, (wander) =>
        change({ behavior: { ...behavior, wander } }),
      )}
      {c.tame !== "none" &&
        toggle("Follow owner", behavior?.followOwner, (followOwner) =>
          change({ behavior: { ...behavior, followOwner } }),
        )}
      {c.temperament !== "Passive" &&
        value("Melee damage", combat?.damage, 0, 100, (damage) =>
          change({ combat: { damage } }),
        )}
      {combat && (
        <>
          <h4>Health phases</h4>
          <small>
            Fabric and Paper only. Set up to four thresholds, highest first.
            Healing restores the earlier stats.
          </small>
          {phases.map((p, i) => (
            <div key={i}>
              {value(
                "Below health (%)",
                +(p.belowHealth * 100).toFixed(8),
                1,
                99,
                (n) => setPhase(i, { belowHealth: n / 100 }),
              )}
              <div className="row">
                {value("Phase speed", p.speed, 0.05, 0.6, (speed) =>
                  setPhase(i, { speed }),
                )}
                {value("Phase damage", p.damage, 0, 100, (damage) =>
                  setPhase(i, { damage }),
                )}
              </div>
              <button
                onClick={() =>
                  change({ phases: phases.filter((_, j) => i !== j) })
                }
              >
                Remove phase {i + 1}
              </button>
            </div>
          ))}
          {phases.length < 4 && lastThreshold > 0.01 && (
            <button
              onClick={() =>
                change({
                  phases: [
                    ...phases,
                    {
                      belowHealth: Math.max(
                        0.01,
                        Math.floor(lastThreshold * 50) / 100,
                      ),
                      speed: c.speed,
                      damage: combat.damage,
                    },
                  ],
                })
              }
            >
              Add health phase
            </button>
          )}
        </>
      )}
      {c.engine && (
        <button onClick={() => edit({ engine: undefined })}>
          Reset engine settings
        </button>
      )}
    </>
  );
}
