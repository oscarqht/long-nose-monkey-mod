import AdvancedFields from "./advanced-fields";
import EventFields from "./event-fields";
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
  function removePhase(index: number) {
    change({
      phases: phases.filter((_, j) => j !== index),
      attacks: c.engine?.attacks?.map((a) =>
        a.phase !== undefined && a.phase > index + 1
          ? { ...a, phase: a.phase - 1 }
          : a,
      ),
    });
  }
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
          disabled={!!behavior?.treeSeeking}
          value={movement?.type ?? "walk"}
          onChange={(e) => {
            const type = e.target.value as
              NonNullable<Engine["movement"]>["type"] | "walk";
            if (type === "walk") change({ movement: undefined });
            else if (type === "hop" || type === "hop_only")
              change({
                movement: {
                  jumpHeight: 2.5,
                  hopInterval: 0.8,
                  ...(movement && "jumpHeight" in movement ? movement : {}),
                  type,
                },
              });
            else change({ movement: { type } });
          }}
        >
          <option value="walk">Walk</option>
          <option value="hop" disabled={!!conversion}>
            Walk + hop
          </option>
          <option value="hop_only" disabled={!!conversion}>
            Hop only
          </option>
          <option value="fly" disabled={!!conversion}>
            Fly
          </option>
          <option value="hover" disabled={!!conversion}>
            Hover
          </option>
          <option value="swim" disabled={!!conversion}>
            Swim
          </option>
          <option value="amphibious" disabled={!!conversion}>
            Amphibious
          </option>
          <option value="climb" disabled={!!conversion}>
            Climb walls
          </option>
        </select>
      </label>
      {conversion && !behavior?.treeSeeking && (
        <>
          <small>
            Replace visual movement lifts with one physical hop (
            {+conversion.engine.movement.jumpHeight.toFixed(2)} blocks). Joint
            tracks stay; lift-only movement clips are removed.
          </small>
          <button onClick={() => edit(conversion)}>Convert visual hops</button>
        </>
      )}
      {(movement?.type === "fly" || movement?.type === "hover") && (
        <>
          {value(
            "Cruise height (blocks)",
            movement.altitude ?? (movement.type === "fly" ? 3 : 1),
            0.5,
            12,
            (altitude) => change({ movement: { ...movement, altitude } }),
          )}
          {toggle(
            "Fly only in combat",
            movement.combatOnly ?? false,
            (combatOnly) => change({ movement: { ...movement, combatOnly } }),
          )}
          <small>
            Height is measured above terrain. Hover adjusts more slowly. Combat
            flight requires a target.
          </small>
        </>
      )}
      {movement?.type === "swim" && (
        <small>
          Spawn in water. Swimmers breathe underwater and do not walk on land.
        </small>
      )}
      {movement?.type === "amphibious" && (
        <small>Walk on land and switch to swimming in water.</small>
      )}
      {movement?.type === "climb" && (
        <small>
          Climb toward a destination when a wall blocks the way and there is
          room overhead.
        </small>
      )}
      {movement && "jumpHeight" in movement && (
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
          {movement.type === "hop_only" && (
            <>
              <div className="row">
                {value(
                  "Distance (blocks)",
                  movement.distance ?? 2,
                  0.25,
                  6,
                  (distance) => change({ movement: { ...movement, distance } }),
                )}
                {value(
                  "Air steering",
                  movement.airSteering ?? 0,
                  0,
                  1,
                  (airSteering) =>
                    change({ movement: { ...movement, airSteering } }),
                )}
              </div>
              <div className="row">
                {value(
                  "Prepare (s)",
                  movement.preparation ?? 0.15,
                  0,
                  3,
                  (preparation) =>
                    change({ movement: { ...movement, preparation } }),
                )}
                {value(
                  "Recovery (s)",
                  movement.recovery ?? 0.2,
                  0,
                  5,
                  (recovery) => change({ movement: { ...movement, recovery } }),
                )}
              </div>
              {toggle(
                "Check overhead clearance",
                movement.avoidObstacles,
                (avoidObstacles) =>
                  change({ movement: { ...movement, avoidObstacles } }),
              )}
              <small>
                Forward movement happens in the air. Steering ranges from 0
                (fixed) to 1 (follow path).
              </small>
            </>
          )}
          <small>
            Preview with Walk. Automatic hops need a path and solid ground. The
            interval is a minimum.
          </small>
        </>
      )}
      {toggle("Fall damage", physics?.fallDamage, (fallDamage) =>
        change({ physics: { ...physics, fallDamage } }),
      )}
      {value("Step height (blocks)", physics?.stepHeight, 0, 2, (stepHeight) =>
        change({ physics: { fallDamage: true, ...physics, stepHeight } }),
      )}
      {toggle(
        "Fit Paper collision",
        physics?.fitCollision ?? (!!movement && !("jumpHeight" in movement)),
        (fitCollision) =>
          change({ physics: { fallDamage: true, ...physics, fitCollision } }),
      )}
      <small>
        Fabric uses the dimensions in Basics. Paper can fit its proxy and check
        that box against terrain. Step height applies to Java.
      </small>
      <label>
        Seek trees
        <select
          disabled={!!movement}
          value={behavior?.treeSeeking ?? "off"}
          onChange={(e) => {
            const mode = e.target.value;
            change({
              behavior:
                mode === "off"
                  ? {
                      ...behavior,
                      treeSeeking: undefined,
                      maxClimbHeight: undefined,
                      canopyTicks: undefined,
                    }
                  : {
                      ...behavior,
                      treeSeeking: mode as "idle" | "danger" | "both",
                    },
            });
          }}
        >
          <option value="off">Off</option>
          <option value="idle">When idle</option>
          <option value="danger">When threatened</option>
          <option value="both">Idle or threatened</option>
        </select>
      </label>
      {movement && <small>Choose Walk to enable tree seeking.</small>}
      {behavior?.treeSeeking && (
        <>
          <small>
            Adults climb leafy trunks, rest in the canopy and descend. Turn this
            off to change movement.
          </small>
          {value(
            "Max climb (blocks)",
            behavior.maxClimbHeight ?? 16,
            2,
            24,
            (maxClimbHeight) =>
              change({ behavior: { ...behavior, maxClimbHeight } }),
          )}
          {value(
            "Canopy rest (ticks)",
            behavior.canopyTicks ?? 160,
            20,
            1200,
            (canopyTicks) => change({ behavior: { ...behavior, canopyTicks } }),
          )}
        </>
      )}
      {c.breed === "none" ? (
        <small>Choose a breeding food to enable offspring carrying.</small>
      ) : (
        toggle(
          "Carry offspring",
          !!behavior?.carryOffspring,
          (carryOffspring) =>
            change({ behavior: { ...behavior, carryOffspring } }),
        )
      )}
      {behavior?.carryOffspring && (
        <small>
          One baby rides its parent until half grown, then waits for safe
          ground.
        </small>
      )}
      {(behavior?.treeSeeking || behavior?.carryOffspring) && (
        <small>
          Fabric and Paper/Geyser only. Test terrain and family interactions in
          game.
        </small>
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
      <h4>Health phases</h4>
      <small>
        All platforms. Set up to four thresholds, highest first. Healing
        restores the earlier stats. Phase damage applies to basic melee, not
        custom attacks.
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
          {c.engine?.attacks?.some((a) => a.phase === i + 1) ? (
            <small>Unlink attacks before removing phase {i + 1}.</small>
          ) : (
            <button onClick={() => removePhase(i)}>Remove phase {i + 1}</button>
          )}
        </div>
      ))}
      {phases.length < 4 && lastThreshold > 0.01 && (
        <button
          onClick={() =>
            change({
              combat: combat ?? { damage: 3 },
              phases: [
                ...phases,
                {
                  belowHealth: Math.max(
                    0.01,
                    Math.floor(lastThreshold * 50) / 100,
                  ),
                  speed: c.speed,
                  damage: combat?.damage ?? 3,
                },
              ],
            })
          }
        >
          Add health phase
        </button>
      )}
      <AdvancedFields c={c} change={change} />
      <EventFields key={c.id} c={c} save={(events) => change({ events })} />
      {c.engine && (
        <button onClick={() => edit({ engine: undefined })}>
          Reset engine settings
        </button>
      )}
    </>
  );
}
