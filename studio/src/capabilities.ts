import { z } from "zod";
import { triggers, events } from "./engine";

// Keep platform judgments out of provider output. Paper includes Geyser clients.
const supported = "Supported";
const partial = "Partially supported";
const extension = "Engine extension required";
const full = [supported, supported, supported] as const;
const javaOnly = [supported, supported, extension] as const;
const approximate = [supported, supported, partial] as const;
const catalog = {
  appearance: full,
  resize: full,
  stats: full,
  taming: full,
  loot: full,
  habitat: approximate,
  followOwner: full,
  wander: full,
  breeding: full,
  walking: full,
  wallClimbing: approximate,
  flight: approximate,
  swimming: approximate,
  hopping: approximate,
  collision: [supported, partial, partial],
  animation: approximate,
  visualHop: full,
  healthPhases: full,
  eventRules: javaOnly,
  personality: approximate,
  decisionRules: approximate,
  combat: approximate,
  treeSeeking: javaOnly,
  carryOffspring: javaOnly,
  branchTravel: [extension, extension, extension],
  other: [extension, extension, extension],
} as const;

const ids = Object.keys(catalog) as (keyof typeof catalog)[];
const targets = { Fabric: 0, Paper: 1, Bedrock: 2 } as const;
const names = ["Fabric", "Paper/Geyser", "standalone Bedrock"];
export const feature = z.strictObject({
  id: z.enum(ids),
  request: z.string().trim().min(1).max(120),
  target: z.enum(["Fabric", "Paper", "Bedrock"]).optional(),
});
type Feature = Pick<z.infer<typeof feature>, "id" | "target">;
export function assessment({ id, target }: Feature) {
  const support = catalog[id];
  if (target) {
    const index = targets[target];
    return `${support[index]} on ${names[index]}`;
  }
  const [fabric, paper, bedrock] = support;
  return fabric === paper && paper === bedrock
    ? fabric
    : `${fabric} on Fabric${paper === fabric ? " and Paper/Geyser" : `; ${paper} on Paper/Geyser`}; ${bedrock} on standalone Bedrock`;
}
export function needsExtension({ id, target }: Feature) {
  return target
    ? catalog[id][targets[target]] === extension
    : catalog[id].every((status) => status === extension);
}

export const capabilityCatalog = `Creature Studio feature catalog, not a vanilla Minecraft limit:
Use the current tame choices even if earlier chat said otherwise. Cookies are supported on every target: set "tame":"cookie" for feeding to tame, not breed. A held-item lure is a separate player_holds → approach rule. For following the owner without food after taming, set engine.behavior.followOwner=true when requested.
${ids.map((id) => `${id}: ${assessment({ id })}`).join("\n")}
Appearance (id appearance): one creature ID supports independent adult parts and optional babyParts on every target. The baby uses babyParts at 55% scale (otherwise scaled adult parts) and automatically switches to parts at maturity. Eye shapes, proportions and other cuboids may differ. Each array follows the same part rules; reuse matching IDs for animation. The palette, overall scale, collision and gameplay are shared. Never propose a second creature or an engine extension for different looks by age, even if earlier chat suggested that.
A tame-only dyeable collar is supported on all export targets: add separate, fitted model parts with collar:true; use an enabled taming item. Collar parts start red and the owner can use any Minecraft dye. Do not paint a permanent collar onto the body.
Classify each request by its actual physical effect. Distinguish full support, partial approximations (describe what differs), and missing engine functionality (describe the gap, not a Minecraft impossibility). Never silently replace physical behavior with a pose. Do not promise unsupported features or invent fields. Use visualHop only for model-only lift, hopping for physical jumps, wallClimbing for generic walls, treeSeeking for leafy trees, and carryOffspring for actual parent passengers. Do not combine mutually exclusive locomotion profiles. Split mixed requests into separate supported actions and missing mechanics. Unknown mechanics use other. Branch jumps, grabbing, pouches and arbitrary attachment points require an extension.
Fabric and Paper/Geyser: optional engine.behavior={"treeSeeking":"both","maxClimbHeight":16,"canopyTicks":160,"carryOffspring":true}. Adults on ordinary walking movement (omit engine.movement) seek leafy log trunks when idle, in danger or both (treeSeeking: idle/danger/both), climb, rest gripping the trunk at the canopy and descend. Optional maxClimbHeight 2..24 and canopyTicks 20..1200, integers, require treeSeeking. Independent carryOffspring needs a breeding food; a bred baby rides one recorded parent until half grown, one baby per parent, waiting for safe ground. Paper uses the proxy seat. Standalone Bedrock omits tree and family sequences.
One named clip per trigger: ${triggers.join(", ")}. Sit requires taming. Run falls back to walk. The poses idle/walk/sit/run/airborne/fly/swim/climb loop. All other triggers are one-shot events on Fabric and Paper (including Geyser); standalone Bedrock supports only attack and hurt one-shots. Clips alone never cause damage. Up to 32 clips, including custom_name triggers.
Physical locomotion: engine.movement={"type":"fly","altitude":3,"combatOnly":false} or hover (slower height adjustment). Optional altitude .5-12 blocks above terrain; combatOnly walks until a target is acquired. Use {"type":"swim"} for water-only, {"type":"amphibious"} for automatic walk/swim, {"type":"climb"} for wall climbing. Do not add hop fields. Wing parts alone do not grant flight. Optional engine.physics={"fallDamage":true,"stepHeight":0.6,"fitCollision":true}: stepHeight 0-2 Java blocks; fitted Paper terrain checks, approximate native contacts. Standalone Bedrock approximates movement with native goals.
For exclusive hopping use movement {"type":"hop_only","jumpHeight":3,"hopInterval":1,"distance":2,"preparation":0.15,"recovery":0.2,"airSteering":0,"avoidObstacles":true}. Distance .25-6 blocks, preparation 0-3s, recovery 0-5s, steering 0-1, obstacle check for overhead clearance. Author prepare, airborne and landing clips; no visual walk lift. Standalone Bedrock approximates jumping, not exclusive motion.
engine.events is a list of up to 32 unique rules. Example [{"on":"landing","actions":[{"type":"particle","value":"snow"},{"type":"action","value":"custom_cheer"}]},{"on":"custom_cheer","cooldown":20,"actions":[{"type":"sound","value":"chime","delay":2}]}]. Built-ins: ${events.join(", ")}. low_health below 30%, petted = sneak empty-hand owner interaction. Matching clips play automatically. Up to 8 steps per rule: particle snow/heart/smoke/cloud, sound jump/chime/pop, animation value = existing event clip trigger, hop (uses the current route or jumps in place), pause with ticks 1-200, action value = defined custom_[a-z][a-z0-9_]{0,23} rule (no nested calls). Optional delay 0-200 ticks from event, cooldown 0-1200 ticks on rule. 20 ticks/sec. No event rules on standalone Bedrock. Seconds 0.4-12 at tempo 1. Use overlay:true to retain preset motion on untracked parts; otherwise replaces pose. 1-12 distinct existing part tracks, 1-16 local integer XYZ degree frames (-180..180) about joints. Place adjoining parts touching or overlapping, parent paws to legs. One frame holds. Default evenly spaced linear loop returning to frame 0; optional interpolation:"step", times:[0,0.2,0.8] normalized strictly increasing 0..0.999. Root track alone allows offsets (XYZ model pixels -64..64) and scales (uniform 0.25..4); all arrays match frame count.
For an explicitly requested one-shot physical jump on Java, pair the reaction clip with a matching event rule, e.g. {"on":"hurt","actions":[{"type":"hop"}]}. No hopping movement profile or extra visual lift is needed. Rotations, a jump sound or an airborne pose alone never launch a creature. Keep ordinary poses grounded.
For walking between physical hops use engine.movement={"type":"hop","jumpHeight":2.5,"hopInterval":0.8}, height 0.25-4 blocks, minimum interval 0.2-10 seconds, native navigation between jumps. Remove walk/run/airborne hopHeight when doing this. Bedrock timing/height approximate. Only for visual hops use clip hopHeight (0..64 model pixels, 16/block at scale 1, allows tracks:[]); this does NOT move collision. Other optional engine sections: physics:{fallDamage:false}, combat:{damage:6} (0..100 melee; Passive does not attack), behavior:{followOwner:true,wander:false}, phases:[{belowHealth:0.3,speed:0.4,damage:9}] (requires combat; up to 4 descending thresholds 0.01..0.99; native Bedrock too). Paper uses a silent proxy for collision and paths, not wolf goals.
Fabric/Paper (Bedrock approximates aggression, loyalty, curiosity, item lures and one unrestricted melee plus one straight/ballistic shot per health band): optional engine.personality object with curiosity, aggression, courage, loyalty, sociability, playfulness, territoriality each 0..1. engine.rules up to 16, e.g. [{"when":"health_below","belowHealth":0.3,"action":"flee","priority":90},{"when":"player_holds","item":"carrot","action":"approach","tamed":false}]. Other when: owner_attacked, approaching, hostile_near, attacked, player_near, tamed, always. Actions flee/defend/approach/attack/follow/wander/play/idle. Optional distance 0.5..32, tamed boolean, cooldown 0..1200 ticks, duration 1..200 ticks, priority 0..100 (higher interrupts). Passive never attacks.
engine.attacks up to 12, replaces basic attack: [{"id":"kick","damage":4,"range":2,"cooldown":20,"windup":5,"recovery":7},{"id":"frost","damage":6,"range":16,"minRange":2,"cooldown":60,"windup":8,"recovery":10,"projectile":"ice","effect":"slow"}]. Unique snake_case ids. Required damage 0..100, range .5..32, cooldown 1..1200, windup and recovery 0..200 ticks. Optional priority 0..100 (highest ready first), phase (0 base, 1..4 existing phase), target any/player/monster, animation existing one-shot trigger, knockback 0..3, radius 0..6 splash, effect slow/poison/weakness, effectTicks 1..400. engine.projectiles up to 8: [{"id":"ice","trajectory":"ballistic","speed":18,"gravity":8,"lifetime":60,"origin":"head","appearance":"snow","trail":"cloud","sound":"chime"}]. Required id, trajectory straight/ballistic/homing, speed 1..60 blocks/s, lifetime 1..200 ticks. Optional gravity 0..40 blocks/s² for ballistic, origin existing part id, appearance snow/fire/crystal particles, trail snow/smoke/cloud/none, sound chime/pop/jump. No scripts, arbitrary commands or other mechanics. Explain unsupported requests instead of inventing fields.`;
