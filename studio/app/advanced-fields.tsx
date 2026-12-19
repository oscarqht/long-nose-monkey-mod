import { conditions, decisions, reaction, traits } from "../src/engine";
import type { Creature } from "../src/model";

type Engine = NonNullable<Creature["engine"]>;
function nextId(prefix: string, list: { id: string }[]) {
  let n = 1;
  while (list.some((x) => x.id === prefix + n)) n++;
  return prefix + n;
}
function number(
  label: string,
  value: number,
  min: number,
  max: number,
  apply: (value: number) => void,
  step = 1,
) {
  return (
    <label>
      {label}
      <input
        key={value}
        type="number"
        min={min}
        max={max}
        step={step}
        defaultValue={value}
        onBlur={(e) => {
          const input = e.currentTarget;
          if (
            input.value &&
            input.checkValidity() &&
            input.valueAsNumber !== value
          )
            apply(input.valueAsNumber);
          input.value = String(value);
        }}
      />
    </label>
  );
}
function text(label: string, value: string, apply: (value: string) => void) {
  return (
    <label>
      {label}
      <input
        key={value}
        defaultValue={value}
        maxLength={31}
        pattern="[a-z][a-z0-9_]*"
        onBlur={(e) => {
          const input = e.currentTarget;
          if (input.value && input.checkValidity() && input.value !== value)
            apply(input.value);
          input.value = value;
        }}
      />
    </label>
  );
}
function pick<K extends string>(
  label: string,
  value: K,
  choices: readonly K[],
  apply: (value: K) => void,
  empty?: string,
) {
  return (
    <label>
      {label}
      <select value={value} onChange={(e) => apply(e.target.value as K)}>
        {choices.map((k) => (
          <option key={k} value={k}>
            {k ? k.replaceAll("_", " ") : empty}
          </option>
        ))}
      </select>
    </label>
  );
}
export default function AdvancedFields({
  c,
  change,
}: {
  c: Creature;
  change: (patch: Engine) => void;
}) {
  const {
    personality = {},
    rules = [],
    attacks = [],
    projectiles = [],
    phases = [],
  } = c.engine ?? {};
  return (
    <div className="advanced">
      <h4>Advanced behavior</h4>
      <small>
        Paper & Fabric · 20 ticks per second. Standalone Bedrock uses basic
        melee and temperament.
      </small>
      <details>
        <summary>Personality</summary>
        {traits.map((t) => {
          const value =
            personality[t] ??
            (t === "courage"
              ? 1
              : t === "aggression" && c.temperament === "Hostile"
                ? 0.75
                : 0);
          return (
            <label key={t}>
              {t[0].toUpperCase() + t.slice(1)} · {Math.round(value * 100)}%
              <input
                type="range"
                min="0"
                max="100"
                value={Math.round(value * 100)}
                onChange={(e) =>
                  change({
                    personality: {
                      ...personality,
                      [t]: e.target.valueAsNumber / 100,
                    },
                  })
                }
              />
            </label>
          );
        })}
        <button onClick={() => change({ personality: undefined })}>
          Reset traits
        </button>
      </details>
      <details>
        <summary>Conditional rules · {rules.length}</summary>
        <small>
          Highest priority wins. Equal priorities use list order. Higher
          priorities can interrupt a hold.
        </small>
        {rules.map((r, i) => {
          const edit = (patch: Partial<typeof r>) =>
            change({
              rules: rules.map((x) => (x === r ? { ...r, ...patch } : x)),
            });
          return (
            <details key={i}>
              <summary>
                {i + 1}. {r.when.replaceAll("_", " ")} → {r.action}
              </summary>
              {pick("When", r.when, conditions, (when) =>
                edit({
                  when,
                  tamed: when === "tamed" ? undefined : r.tamed,
                  belowHealth: when === "health_below" ? 0.3 : undefined,
                  item: when === "player_holds" ? "carrot" : undefined,
                }),
              )}
              {r.when === "health_below" &&
                number(
                  "Health below (%)",
                  r.belowHealth! * 100,
                  1,
                  100,
                  (v) => edit({ belowHealth: v / 100 }),
                  0.01,
                )}
              {r.item && text("Held item ID", r.item, (item) => edit({ item }))}
              {[
                "player_holds",
                "player_near",
                "hostile_near",
                "approaching",
              ].includes(r.when) &&
                number(
                  "Within (blocks)",
                  r.distance ?? 12,
                  0.5,
                  32,
                  (distance) => edit({ distance }),
                  0.1,
                )}
              {r.when !== "tamed" &&
                pick(
                  "Applies to",
                  r.tamed === undefined ? "Any" : r.tamed ? "Tamed" : "Wild",
                  ["Any", "Tamed", "Wild"],
                  (v) =>
                    edit({ tamed: v === "Any" ? undefined : v === "Tamed" }),
                )}
              {pick("Action", r.action, decisions, (action) =>
                edit({ action }),
              )}
              {number("Priority", r.priority ?? 0, 0, 100, (priority) =>
                edit({ priority }),
              )}
              <div className="row">
                {number("Hold (ticks)", r.duration ?? 10, 1, 200, (duration) =>
                  edit({ duration }),
                )}
                {number("Cooldown", r.cooldown ?? 0, 0, 1200, (cooldown) =>
                  edit({ cooldown }),
                )}
              </div>
              <button
                onClick={() => change({ rules: rules.filter((x) => x !== r) })}
              >
                Remove rule
              </button>
            </details>
          );
        })}
        {rules.length < 16 && (
          <button
            onClick={() =>
              change({
                rules: [
                  ...rules,
                  {
                    when: "health_below",
                    belowHealth: 0.3,
                    action: "flee",
                    priority: 50,
                  },
                ],
              })
            }
          >
            Add rule
          </button>
        )}
      </details>
      <details>
        <summary>Projectiles · {projectiles.length}</summary>
        <small>Create a projectile here, then select it in an attack.</small>
        {projectiles.map((p, i) => {
          const edit = (patch: Partial<typeof p>) =>
            change({
              projectiles: projectiles.map((x) =>
                x === p ? { ...p, ...patch } : x,
              ),
              ...(patch.id
                ? {
                    attacks: attacks.map((a) =>
                      a.projectile === p.id
                        ? { ...a, projectile: patch.id }
                        : a,
                    ),
                  }
                : {}),
            });
          const used = attacks.some((a) => a.projectile === p.id);
          return (
            <details key={i}>
              <summary>
                {p.id} · {p.trajectory}
              </summary>
              {text("Projectile ID", p.id, (id) => edit({ id }))}
              {pick(
                "Trajectory",
                p.trajectory,
                ["straight", "ballistic", "homing"] as const,
                (trajectory) => edit({ trajectory }),
              )}
              <div className="row">
                {number(
                  "Blocks/s",
                  p.speed,
                  1,
                  60,
                  (speed) => edit({ speed }),
                  0.1,
                )}
                {number("Life (ticks)", p.lifetime, 1, 200, (lifetime) =>
                  edit({ lifetime }),
                )}
              </div>
              {p.trajectory === "ballistic" &&
                number(
                  "Gravity (blocks/s²)",
                  p.gravity ?? 10,
                  0,
                  40,
                  (gravity) => edit({ gravity }),
                  0.1,
                )}
              {pick(
                "Launch part",
                p.origin ?? "",
                ["", ...c.parts.map((x) => x.id)],
                (origin) => edit({ origin: origin || undefined }),
                "Eyes",
              )}
              {pick(
                "Appearance",
                p.appearance ?? "snow",
                ["snow", "fire", "crystal"] as const,
                (appearance) => edit({ appearance }),
              )}
              {pick(
                "Trail",
                p.trail ?? "none",
                ["none", "snow", "smoke", "cloud"] as const,
                (trail) => edit({ trail }),
              )}
              {pick(
                "Launch sound",
                p.sound ?? "",
                ["", "chime", "pop", "jump"] as const,
                (sound) => edit({ sound: sound || undefined }),
                "None",
              )}
              {used ? (
                <small>Unlink attacks before removing.</small>
              ) : (
                <button
                  onClick={() =>
                    change({ projectiles: projectiles.filter((x) => x !== p) })
                  }
                >
                  Remove projectile
                </button>
              )}
            </details>
          );
        })}
        {projectiles.length < 8 && (
          <button
            onClick={() =>
              change({
                projectiles: [
                  ...projectiles,
                  {
                    id: nextId("bolt_", projectiles),
                    trajectory: "straight",
                    speed: 16,
                    lifetime: 60,
                  },
                ],
              })
            }
          >
            Add projectile
          </button>
        )}
      </details>
      <details>
        <summary>Attacks · {attacks.length}</summary>
        <small>
          {c.temperament === "Passive"
            ? "Passive creatures never attack. "
            : ""}
          A moveset replaces basic melee. Damage is per attack. Wind-up ends at
          impact or launch.
        </small>
        {attacks.map((a, i) => {
          const edit = (patch: Partial<typeof a>) =>
            change({
              attacks: attacks.map((x) => (x === a ? { ...a, ...patch } : x)),
            });
          return (
            <details key={i}>
              <summary>
                {a.id} · {a.projectile ?? "melee"}
              </summary>
              {text("Attack ID", a.id, (id) => edit({ id }))}
              {pick(
                "Projectile",
                a.projectile ?? "",
                ["", ...projectiles.map((x) => x.id)],
                (projectile) => edit({ projectile: projectile || undefined }),
                "Melee",
              )}
              {pick(
                "Animation",
                a.animation ?? "",
                [
                  "",
                  ...(c.animations ?? [])
                    .map((x) => x.trigger)
                    .filter(reaction),
                ],
                (v) =>
                  edit({ animation: (v || undefined) as typeof a.animation }),
                "Default attack",
              )}
              {pick(
                "Target",
                a.target ?? "any",
                ["any", "player", "monster"] as const,
                (target) => edit({ target }),
              )}
              {pick(
                "Health phase",
                a.phase?.toString() ?? "",
                ["", "0", ...phases.map((_, j) => String(j + 1))],
                (v) => edit({ phase: v === "" ? undefined : Number(v) }),
                "Any (0 = base)",
              )}
              <div className="row">
                {number("Priority", a.priority ?? 0, 0, 100, (priority) =>
                  edit({ priority }),
                )}
                {number(
                  "Damage",
                  a.damage,
                  0,
                  100,
                  (damage) => edit({ damage }),
                  0.1,
                )}
              </div>
              <div className="row">
                {number(
                  "Min range",
                  a.minRange ?? 0,
                  0,
                  32,
                  (minRange) => edit({ minRange }),
                  0.1,
                )}
                {number(
                  "Range",
                  a.range,
                  0.5,
                  32,
                  (range) => edit({ range }),
                  0.1,
                )}
              </div>
              <div className="row">
                {number("Wind-up", a.windup, 0, 200, (windup) =>
                  edit({ windup }),
                )}
                {number("Recovery", a.recovery, 0, 200, (recovery) =>
                  edit({ recovery }),
                )}
              </div>
              {number("Cooldown (ticks)", a.cooldown, 1, 1200, (cooldown) =>
                edit({ cooldown }),
              )}
              <div className="row">
                {number(
                  "Knockback",
                  a.knockback ?? 0,
                  0,
                  3,
                  (knockback) => edit({ knockback }),
                  0.1,
                )}
                {number(
                  "Splash radius",
                  a.radius ?? 0,
                  0,
                  6,
                  (radius) => edit({ radius }),
                  0.1,
                )}
              </div>
              {pick(
                "Effect",
                a.effect ?? "",
                ["", "slow", "poison", "weakness"] as const,
                (effect) =>
                  edit({
                    effect: effect || undefined,
                    effectTicks: effect ? a.effectTicks : undefined,
                  }),
                "None",
              )}
              {a.effect &&
                number(
                  "Effect (ticks)",
                  a.effectTicks ?? 60,
                  1,
                  400,
                  (effectTicks) => edit({ effectTicks }),
                )}
              <button
                onClick={() =>
                  change({ attacks: attacks.filter((x) => x !== a) })
                }
              >
                Remove attack
              </button>
            </details>
          );
        })}
        {attacks.length < 12 && (
          <button
            onClick={() =>
              change({
                attacks: [
                  ...attacks,
                  {
                    id: nextId("strike_", attacks),
                    range: 2,
                    damage: c.engine?.combat?.damage ?? 3,
                    windup: 5,
                    cooldown: 20,
                    recovery: 7,
                  },
                ],
              })
            }
          >
            Add attack
          </button>
        )}
      </details>
    </div>
  );
}
