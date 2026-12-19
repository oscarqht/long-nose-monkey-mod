import type { Creature } from "./model";
import { hopArc } from "./engine";

type Engine = NonNullable<Creature["engine"]>;
type Attack = NonNullable<Engine["attacks"]>[number];
type Projectile = NonNullable<Engine["projectiles"]>[number];
export const arena = {
  hp: 100,
  distance: 2,
  obstacle: 0,
  kind: "player",
  item: "carrot",
  approaching: false,
  attacked: false,
  ownerAttacked: false,
  tamed: false,
  ownerDistance: 4,
};
type Arena = typeof arena;
type Point = { x: number; y: number };
type Shot = { p: Projectile; a: Attack; path: Point[]; vx: number; vy: number };
export function initial() {
  return {
    tick: 0,
    dummy: 100,
    log: [] as string[],
    ready: {} as Record<string, number>,
    free: 0,
    pending: null as null | {
      a: Attack;
      due: number;
      kind: string;
      manual: boolean;
    },
    shots: [] as Shot[],
    path: [] as Point[],
    active: -1,
    until: 0,
    ruleReady: [] as number[],
    reason: "",
    clip: "",
    sequence: 0,
  };
}
type State = ReturnType<typeof initial>;
export function inspectArena(c: Creature, env: Arena, s: State) {
  const { hp, distance, kind, tamed } = env;
  const {
    rules = [],
    phases = [],
    personality: t = {},
    attacks = [],
    behavior,
    combat,
  } = c.engine ?? {};
  const phase = phases.filter((p) => hp / 100 < p.belowHealth).length;
  const passive = c.temperament === "Passive",
    player = s.dummy > 0 && kind === "player",
    monster = s.dummy > 0 && kind === "monster",
    threat = player || monster,
    attacked = threat && env.attacked,
    defend = threat && tamed && env.ownerAttacked;
  // Holds survive a condition changing, but not an invalid focus or tame state.
  function usable(r: (typeof rules)[number]) {
    if (r.tamed !== undefined && r.tamed !== tamed) return false;
    if (r.action === "follow") return tamed;
    if (["attack", "defend"].includes(r.action) && passive) return false;
    if (r.action === "defend" && !tamed) return false;
    return threat || ["idle", "wander", "play"].includes(r.action);
  }
  let rule =
    s.tick < s.until && s.active >= 0 && usable(rules[s.active])
      ? s.active
      : -1;
  rules.forEach((r, i) => {
    if (
      (rule >= 0 && (rules[rule].priority ?? 0) >= (r.priority ?? 0)) ||
      (s.ruleReady[i] ?? 0) > s.tick ||
      !usable(r) ||
      (r.action === "defend" && !defend)
    )
      return;
    const close = distance <= (r.distance ?? 12);
    if (
      {
        health_below: hp / 100 < (r.belowHealth ?? 0),
        owner_attacked: defend,
        approaching: player && close && env.approaching,
        player_holds: player && close && env.item === r.item,
        hostile_near: monster && close,
        attacked,
        player_near: player && close,
        tamed,
        always: true,
      }[r.when]
    )
      rule = i;
  });
  const loyalty = t.loyalty ?? 0;
  function choose() {
    if (rule >= 0)
      return [
        rules[rule].action,
        `Rule ${rule + 1}: ${rules[rule].when} · priority ${rules[rule].priority ?? 0}`,
      ];
    if (
      (attacked || player || monster) &&
      hp / 100 < (1 - (t.courage ?? 1)) * 0.5
    )
      return ["flee", "Courage threshold"];
    if (!passive) {
      if (defend && loyalty >= 0.5) return ["defend", "Loyalty"];
      if (attacked) return ["attack", "Retaliation"];
      if (
        !tamed &&
        player &&
        distance <=
          (t.aggression ?? (c.temperament === "Hostile" ? 0.75 : 0)) * 16
      )
        return ["attack", "Aggression range"];
      if (!tamed && player && distance < (t.territoriality ?? 0) * 12)
        return ["attack", "Territory"];
    }
    if (
      tamed &&
      behavior?.followOwner !== false &&
      env.ownerDistance > 6 - 4 * loyalty
    )
      return ["follow", "Owner distance"];
    if (player && distance < 12 * (t.curiosity ?? 0))
      return ["approach", "Curiosity"];
    if (
      s.dummy > 0 &&
      kind === "friend" &&
      distance < 12 * (t.sociability ?? 0)
    )
      return ["approach", "Sociability"];
    if (s.tick % 100 < 40 * (t.playfulness ?? 0))
      return ["play", "Playfulness"];
    return [behavior?.wander === false ? "idle" : "wander", "Default behavior"];
  }
  const [action, reason] = choose();
  const moves: Attack[] = attacks.length
    ? attacks
    : [
        {
          id: "basic",
          damage: phases[phase - 1]?.damage ?? combat?.damage ?? 3,
          range: 2,
          windup: 0,
          recovery: 10,
          cooldown: 20,
        },
      ];
  function blocked(a: Attack) {
    if (passive) return "Passive";
    if (kind === "friend") return "Ally";
    if (!s.dummy) return "Dummy down";
    if (a.phase !== undefined && a.phase !== phase) return "Wrong phase";
    if (a.target && a.target !== "any" && a.target !== kind)
      return "Wrong target";
    if (distance < (a.minRange ?? 0) || distance > a.range)
      return "Out of range";
    if (!visible(c, env)) return "Sight blocked";
    if (s.free > s.tick) return `Busy · ${s.free - s.tick}t`;
    if (s.ready[a.id] > s.tick) return `Cooldown · ${s.ready[a.id] - s.tick}t`;
    return "";
  }
  const options = moves.map((a) => ({ a, blocked: blocked(a) }));
  const selected = options
    .filter((x) => !x.blocked)
    .sort((l, r) => (r.a.priority ?? 0) - (l.a.priority ?? 0))[0]?.a;
  return {
    phase,
    speed: phases[phase - 1]?.speed ?? c.speed,
    rule,
    action,
    reason,
    options,
    selected,
  };
}
function visible(c: Creature, env: Arena) {
  // Eye-to-eye sight at the midpoint of the test range (dummy eye height 1.6).
  return env.obstacle < (c.height * (c.scale ?? 1) * 0.8 + 1.6) / 2;
}

// Side elevation of a fixed dummy. World pathfinding, armor and invulnerability are not simulated.
export function advance(
  c: Creature,
  env: Arena,
  prev: State,
  request?: string,
): State {
  const s = {
    ...prev,
    tick: prev.tick + 1,
    ready: { ...prev.ready },
    ruleReady: [...prev.ruleReady],
    shots: [] as Shot[],
  };
  const log = (msg: string) => {
    s.log = [`${s.tick}t · ${msg}`, ...s.log].slice(0, 16);
  };
  const info = inspectArena(c, env, s);
  if (info.rule >= 0 && (info.rule !== s.active || s.tick >= s.until)) {
    const r = c.engine!.rules![info.rule];
    s.until = s.tick + (r.duration ?? 10);
    s.ruleReady[info.rule] = s.until + (r.cooldown ?? 0);
  }
  s.active = info.rule;
  if (s.reason !== info.reason) {
    s.reason = info.reason;
    log(`${info.action} · ${info.reason}`);
  }
  const hit = (a: Attack) => {
    s.dummy = Math.max(0, s.dummy - a.damage);
    log(
      `${a.id} hit · ${a.damage} damage${a.effect ? ` · ${a.effect} ${a.effectTicks ?? 60}t` : ""}`,
    );
  };
  for (const shot of prev.shots) {
    const { a, p, path } = shot,
      last = path.at(-1)!;
    let { vx, vy } = shot;
    if (p.trajectory === "homing" && env.kind !== "friend" && s.dummy) {
      const angle = Math.atan2(1 - last.y, env.distance - last.x);
      vx = (Math.cos(angle) * p.speed) / 20;
      vy = (Math.sin(angle) * p.speed) / 20;
    }
    const next = { x: last.x + vx, y: last.y + vy };
    s.path = [...path, next];
    const at = (x: number) => {
      const k = (x - last.x) / vx;
      return k >= 0 && k <= 1 ? last.y + vy * k : Infinity;
    };
    const obstacle = env.obstacle > 0 && at(env.distance / 2) <= env.obstacle;
    const y = at(env.distance);
    if (obstacle || next.y < 0) log(`${a.id} blocked`);
    else if (y >= 0 && y <= 2 && env.kind !== "friend" && s.dummy) hit(a);
    else if (path.length >= p.lifetime) log(`${a.id} expired`);
    else
      s.shots.push({
        p,
        a,
        path: s.path,
        vx,
        vy: vy - (p.trajectory === "ballistic" ? (p.gravity ?? 10) / 400 : 0),
      });
  }
  const fights = ["attack", "defend"].includes(info.action);
  const attack = request
    ? info.options.find((x) => x.a.id === request && !x.blocked)?.a
    : fights
      ? info.selected
      : undefined;
  if (attack && !s.pending && s.dummy > 0) {
    // As in beginAttack, finish the old recovery before replacing its deadline.
    if (s.tick === s.free) log("Recovery complete");
    s.pending = {
      a: attack,
      due: s.tick + attack.windup,
      kind: env.kind,
      manual: !!request,
    };
    s.free = s.pending.due + attack.recovery;
    s.ready[attack.id] = s.tick + attack.cooldown;
    s.clip = attack.animation ?? "attack";
    s.sequence++;
    log(`${attack.id} wind-up · ${attack.windup}t`);
  }
  if (s.pending) {
    const { a, due, kind, manual } = s.pending;
    if ((!manual && !fights) || kind !== env.kind || !s.dummy) {
      s.pending = null;
      log(`${a.id} interrupted`);
    } else if (s.tick >= due) {
      s.pending = null;
      const p = c.engine?.projectiles?.find((x) => x.id === a.projectile);
      if (
        !visible(c, env) ||
        env.distance > a.range ||
        env.distance < (a.minRange ?? 0) ||
        (a.phase !== undefined && a.phase !== info.phase)
      )
        log(`${a.id} missed`);
      else if (!p) hit(a);
      else if (s.shots.length >= 16) log(`${a.id} missed · projectile limit`);
      else {
        const origin = c.parts.find((part) => part.id === p.origin)?.at;
        const scale = c.scale ?? 1;
        const start = {
          x: origin ? (origin[2] * scale) / 16 : 0,
          y: origin ? (origin[1] * scale) / 16 : c.height * scale * 0.8,
        };
        const dx = env.distance - start.x,
          dy = 1 - start.y,
          flight = Math.max(0.001, (Math.hypot(dx, dy) * 20) / p.speed);
        const extra =
          p.trajectory === "ballistic"
            ? ((p.gravity ?? 10) * Math.max(0, flight - 1)) / 800
            : 0;
        s.path = [start];
        s.shots.push({
          p,
          a,
          path: s.path,
          vx: dx / flight,
          vy: dy / flight + extra,
        });
        log(`Launch ${p.id} · ${p.trajectory}`);
      }
    }
  }
  if (s.tick === s.free) log("Recovery complete");
  return s;
}
export function hopTest(c: Creature, obstacle: number) {
  const m = c.engine?.movement,
    arc = hopArc(m);
  if (!arc || !m) return;
  const start =
    m.type === "hop_only" ? Math.ceil((m.preparation ?? 0.15) * 20) : 0;
  const path = [0];
  for (let i = 1; i <= 60; i++) {
    const y = arc.height((start + i) / 20);
    path.push(y);
    if (!y) break;
  }
  const distance =
    m.type === "hop_only" ? (m.distance ?? 2) : c.speed * (path.length - 1);
  return {
    path,
    distance,
    clears: path[Math.floor(path.length / 2)] >= obstacle,
  };
}
