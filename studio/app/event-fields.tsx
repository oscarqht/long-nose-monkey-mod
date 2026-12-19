import { useState } from "react";
import { events, reaction } from "../src/engine";
import type { Creature } from "../src/model";

type Rules = NonNullable<NonNullable<Creature["engine"]>["events"]>;
type Action = Rules[number]["actions"][number];

function ticks(
  label: string,
  n: number,
  save: (n: number) => void,
  max = 200,
  min = 0,
) {
  return (
    <label>
      {label}
      <input
        key={n}
        type="number"
        min={min}
        max={max}
        defaultValue={n}
        onBlur={(e) => {
          const field = e.currentTarget;
          if (field.value && field.validity.valid && field.valueAsNumber !== n)
            save(field.valueAsNumber);
          field.value = String(n);
        }}
      />
    </label>
  );
}

export default function EventFields({
  c,
  save,
}: {
  c: Creature;
  save: (rules: Rules) => void;
}) {
  const rules = c.engine?.events ?? [];
  const [name, setName] = useState("");
  const custom = `custom_${name}`;
  const available = (on: string) => !rules.some((r) => r.on === on);
  const add = (on: string) =>
    save([...rules, { on, actions: [{ type: "particle", value: "snow" }] }]);
  const choices: Action[] = [
    ...(["snow", "heart", "smoke", "cloud"] as const).map((value) => ({
      type: "particle" as const,
      value,
    })),
    ...(["chime", "jump", "pop"] as const).map((value) => ({
      type: "sound" as const,
      value,
    })),
    { type: "hop" },
    { type: "pause", ticks: 10 },
    ...(c.animations ?? [])
      .filter((a) => reaction(a.trigger))
      .map((a) => ({ type: "animation" as const, value: a.trigger })),
    ...rules
      .filter((r) => r.on.startsWith("custom_"))
      .map((r) => ({ type: "action" as const, value: r.on })),
  ];
  const title = (a: Action) =>
    "value" in a ? `${a.type}: ${a.value}` : a.type;
  return (
    <>
      <h4>Events & actions</h4>
      <small>
        Matching clips play automatically. Delay is measured from the event in
        ticks (20 per second). Named actions can be reused by built-in events.
      </small>
      {rules.map((rule, i) => {
        const update = (actions: Action[], cooldown = rule.cooldown) =>
          save(
            rules.map((r, j) => (i === j ? { ...r, actions, cooldown } : r)),
          );
        const change = (index: number, action: Action) =>
          update(rule.actions.map((a, k) => (k === index ? action : a)));
        const used = rules.some((r) =>
          r.actions.some((a) => a.type === "action" && a.value === rule.on),
        );
        return (
          <details key={rule.on} open>
            <summary>
              {rule.on.replaceAll("_", " ")} · {rule.actions.length}
            </summary>
            {ticks(
              "Cooldown",
              rule.cooldown ?? 0,
              (n) => update(rule.actions, n),
              1200,
            )}
            {rule.actions.map((a, j) => (
              <div key={j}>
                <label>
                  Step {j + 1}
                  <select
                    value={title(a)}
                    onChange={(e) =>
                      change(j, {
                        ...choices.find((x) => title(x) === e.target.value)!,
                        delay: a.delay,
                      })
                    }
                  >
                    {choices
                      .filter(
                        (x) =>
                          x.type !== "action" || !rule.on.startsWith("custom_"),
                      )
                      .map((x) => (
                        <option key={title(x)}>{title(x)}</option>
                      ))}
                  </select>
                </label>
                <div className="row">
                  {ticks("Delay", a.delay ?? 0, (delay) =>
                    change(j, { ...a, delay }),
                  )}
                  {a.type === "pause" &&
                    ticks(
                      "Pause length",
                      a.ticks,
                      (ticks) => change(j, { ...a, ticks }),
                      200,
                      1,
                    )}
                  {rule.actions.length > 1 && (
                    <button
                      onClick={() =>
                        update(rule.actions.filter((_, k) => j !== k))
                      }
                    >
                      Remove step
                    </button>
                  )}
                </div>
              </div>
            ))}
            <div className="row">
              <button
                disabled={rule.actions.length >= 8}
                onClick={() => update([...rule.actions, choices[0]])}
              >
                Add step
              </button>
              <button
                disabled={used}
                onClick={() => save(rules.filter((_, j) => i !== j))}
              >
                Remove rule
              </button>
            </div>
            {used && (
              <small>Remove references before deleting this action.</small>
            )}
          </details>
        );
      })}
      {rules.length < 32 && (
        <>
          <label>
            Add event
            <select value="" onChange={(e) => add(e.target.value)}>
              <option value="" disabled>
                Choose an event
              </option>
              {events.filter(available).map((e) => (
                <option key={e} value={e}>
                  {e.replaceAll("_", " ")}
                </option>
              ))}
            </select>
          </label>
          <div className="row">
            <label>
              Named action
              <input
                placeholder="celebrate"
                value={name}
                maxLength={24}
                onChange={(e) => setName(e.target.value)}
              />
            </label>
            <button
              disabled={
                !/^[a-z][a-z0-9_]{0,23}$/.test(name) || !available(custom)
              }
              onClick={() => {
                add(custom);
                setName("");
              }}
            >
              Add action
            </button>
          </div>
        </>
      )}
    </>
  );
}
