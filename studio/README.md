# Minecraft Creature Studio

A separate Next.js app. Neither Gradle build needs Node. From the repository root with a current Node release (tested on Node 26) and npm:

```sh
cd studio
npm ci --include=dev
npm run dev
```

Open the local address Next prints. For production use `npm run build` then `npm start` on a trusted host. Use HTTPS outside localhost. The Node route is required; static hosting is insufficient. Restrict access to trusted users and avoid logging request bodies at proxies.

The chat uses the paired `@bro-harness/core` and `@bro-harness/react` archives in `vendor/`. When updating, use both outputs from the same `bro-harness` `npm run test:packed` run as Bro and update the npm lockfile. Studio owns the interview, explicit plan confirmation and server save; the chat component only displays turns and sends drafts.

## Create a pack

Start with Mosswing, Ember Fox and Frostfin. Select a creature or use **+** for a new starter. Chat replaces only the selected entry. Try “Turn this into a purple forest glider with a forked tail” then “Give it 32 health and make it tameable with apples.” Shift+Enter inserts a newline. **New chat** starts a separate thread without changing the creature. Use **Shared chat history** beside AI chat to reopen an earlier thread. Duplicate before experimenting. Removing a creature or deleting a pack asks for confirmation.

Tell the assistant which platform you want. The interview and generation prompts use [one capability catalog](src/capabilities.ts). Review each feature’s **Supported**, **Partially supported** or **Engine extension required** label. If all features require an extension, revise the request; for mixed plans, only the feasible changes are proposed. Answering questions does not apply the plan. Choose **Confirm plan** after reviewing it. Editing the pack invalidates the old review.

### Shared server storage

Use Node 22.13+ with built-in SQLite (tested on Node 26). Studio initializes Woodland Pack once, then saves to `.studio-data/packs.sqlite` under the Studio working directory. Set `STUDIO_DATA_DIR` to an absolute, writable directory on persistent local disk to override it. Mount that directory across container replacements; stop Studio and back up the directory before migration. A fresh directory starts a separate library. Everyone with server access can read, change and delete every pack without signing in. Keep the server on a trusted network.

Choose **New pack** for an empty pack, use the header selector to switch, and **Manage packs** to rename, delete or refresh. Use **Move to another pack** to transfer a creature atomically; a full destination (16) or matching spawn ID blocks the move. Empty packs accept a starter or a first chat generation, but cannot export. Export includes only the selected pack.

Wait for **Saved · Shared** before leaving. Refresh to see others’ changes. Saves check each changed pack’s revision; a conflict stops saving without replacing the newer server data. Export local work before reloading the server copy and reapplying changes. Retry temporary storage failures. Anyone with pack access can reopen submitted messages, images, questions, plan reviews, job status, results and errors from another browser. Select the same pack and creature; in an empty pack, the thread follows the first generated creature. These records live in the same SQLite file as packs. Unsent drafts stay in memory; older transient chats cannot be recovered.

Run one Studio server per data directory. After Studio accepts a job you can close the browser. Reopening reads its status without submitting again. A server restart marks unfinished jobs **interrupted** when accessed. Use **Retry job** explicitly, or request a fresh plan if the pack changed. An edit during generation saves the generated creature in a separate recovered pack rather than overwriting the edit.

If this browser has a valid `studio-v1` library, **Manage packs → Import browser pack → Import and share** explicitly copies it to a new shared pack, leaving the browser original and other packs unchanged.

The viewer opens in **Single** mode. Choose **Pack** to line up the entire pack in order at in-game scale, with each adult on the left and its baby on the right. The height column shows both model heights in blocks, not collision height. The lineup starts at rest. Choose an animation to play it across the pack, or press **Play** to start Idle. Pause and resume all creatures together. Only actions available to every creature appear, matched by trigger rather than clip name. Each creature keeps its own motion and tempo; shorter one-shot reactions return to Idle while the others finish.

Scroll over a small creature to zoom in, or use **Reset camera** to fit the lineup again. Choose **Single** to return to your selection, or select a name in the lineup to edit and animate that creature. Preview mode is not saved or exported.

**Basics** shows the stable spawn ID. Rename changes the display name, not this ID. Change numeric fields and press Tab or click away to apply. Width and height describe collision, not visual size. **Parts** edits a cuboid’s size, center, palette slot and motion. Positions are absolute pixel centers (16 pixels/block, +Y up, +Z forward); animation inherits the parent transform. Ask chat to add or reparent parts. **Behavior** selects food, temperament, natural spawning and a single drop. `manual` disables natural spawning and `none` disables the corresponding item action. Drag to orbit, right-drag to pan, scroll to zoom and use the focus icon to reset. The playback bar switches between Adult and Baby in the single-creature preview and offers Fly when wing parts exist.

**Parts → Baby** initially previews the adult geometry at 55% scale. Choose **Copy adult parts to baby** to start an independently editable model. Both forms share the same spawn ID, palette, creature scale and gameplay settings. Baby parts are rendered at the existing 55% age scale; adjust part proportions as desired. Clips reuse matching part IDs, with translation and scale channels applied only when the matching part is still the root. Packs without `babyParts` need no migration; the lineup shows a scaled-down adult as the baby.

In **AI chat**, specify which form to edit, for example “Make the adult eyes small horizontal rectangles, keeping the baby’s big eyes.” Check the **Model** line before confirming. An adult-only edit automatically saves the original geometry for a linked baby; a baby-only edit leaves the adult untouched. Ask to change both forms explicitly if you want two new looks. No second creature is needed.

For custom baby models, download a new bundled Fabric JAR, or update the split Fabric loader, definitions and resource pack together. On Paper, update the loader and re-export `creatures.json`, `studio-java.zip`, and (for Geyser) `studio-geyser.zip` from the same export. For standalone Bedrock, import the new add-on with both packs. None of these steps registers a separate baby creature.

**Fast walk** plays `run` when present, otherwise the existing Walk clip or a more energetic preset. Attached parts rotate around their overlap with their parent. Keep adjoining faces touching or slightly overlapping and parent each paw to its leg. Separate decorations keep their center pivot. Existing clips use these joints automatically, so older poses may look different.

## Custom poses and loops

Select a creature, then try these in chat:

- “While idle, slowly tilt the head left and right in a two-second loop.”
- “Keep that idle loop. Give it a strut when walking, swinging opposite legs together.”
- “When sitting, fold the wings and hold a deep bow.” Enable taming for sitting.

The editor previews a changed clip or switches to Walk for a new physical hop. Diamonds mark customized states. **Basics → Animation** controls Tempo, Swing (presets only) and clip removal. Loop triggers are `idle`, `walk`, `run`, `sit`, `airborne`, `fly`, `swim` and `climb`. Flight and hover use `fly`, then `airborne`, then `idle`. Missing `run`, `swim` and `climb` clips fall back to `walk`. Sitting overrides locomotion. Event clips play once; an active `hurt` takes priority over other reactions except `death`. Animations alone do not cause damage. There are up to 32 unique clip triggers per creature.

Each trigger accepts one named clip (0.4–12 seconds before Tempo), with up to 12 distinct part tracks of 1–16 local XYZ rotations in degrees. A single frame holds. By default, evenly spaced frames interpolate linearly back to the start; `times` can specify normalized positions starting at 0 and increasing by at least 0.001 up to 0.999. Use `interpolation: "step"` to hold until the next key. Root-only `offsets` (XYZ model pixels) and `scales` (uniform factors) transform the entire model around its pivot, not collision. Each extra channel needs one value per frame. By default a clip replaces the preset; use `overlay: true` to keep preset motion on untracked parts.

## Physical movement and gameplay

Choose **Behavior → Movement**. **Walk** uses native movement. **Walk + hop** (`hop`) preserves v1 walking between jumps. **Hop only** (`hop_only`) uses native paths for direction, but launches the entity and hitbox together and brakes on landing. There is no walking gait or self-powered ground travel between hops. Gravity, collisions, swimming and external impulses still apply.

### Spatial profiles

| Movement | Java behavior | Try it in the [five-creature fixture](../shared/test/spatial.json) |
| --- | --- | --- |
| `fly` | Steers above terrain and water; default cruise height 3 blocks. | Summon `glider` outside, then under a low roof. |
| `hover` | Adjusts altitude more slowly; default 1 block. | `sentinel` walks until it has a combat target. Check takeoff, target loss and landing. |
| `swim` | Breathes and steers in water, without walking AI on land. | Place `minnow` underwater in a river. |
| `amphibious` | Swims in water, resumes ground paths on land. | Lead `skipper` across a shallow shore. |
| `climb` | Adds upward movement when a route meets a wall with headroom. | Put a wall between `gecko` and its target, then try an overhang. |

Use e.g. `"movement":{"type":"hover","altitude":1.5,"combatOnly":true}` inside `engine`. Only `fly` and `hover` accept **Cruise height** (`altitude`, 0.5–12 blocks) and **Fly only in combat** (`combatOnly`, default false). Passive creatures do not acquire combat targets. Omit `movement` to walk. Do not add hop parameters or visual locomotion lifts to spatial profiles. Use `river` or `ocean` for underwater spawning; an amphibian with a land habitat spawns on land. `manual` disables natural spawning.

The Java loaders steer by velocity and check local clearance, not a global 3D path. Complex mazes, steep banks and low roofs can stop a creature. Wings alone do not grant flight. The 3D preview shows the chosen mode even without a combat target; **Show collision box** distinguishes physical lift from animated root offsets and scales. Neither the preview nor the fixed-dummy arena runs world navigation or simulates a shoreline.

If present, `engine.physics` requires `fallDamage` (boolean). Optional `stepHeight` is 0–2 blocks on Java. **Fit Paper collision** (`fitCollision`) defaults on for spatial profiles and off for walking and hopping. Width and height are multiplied by model scale and clamped to 0.05–128 blocks. The preview, Fabric collision box and Paper interaction box use 55% dimensions for babies.

**Spatial samples:** [Fabric JAR](../outputs/spatial/Spatial-Fabric.jar) · [Paper + Geyser ZIP](../outputs/spatial/Spatial-Paper.zip) · [Bedrock add-on](../outputs/spatial/Spatial-Bedrock.mcaddon). Use the installation steps below with the corresponding sample substituted for Woodland.

### Trees and offspring

Choose **Behavior → Movement → Walk**, then **Seek trees**. This is different from wall climbing: adults look for a continuous trunk with leaves, approach it, climb on a clear side, rest against the trunk and descend. Sitting or losing the canopy interrupts the sequence. The preview shows the Climb pose, not terrain or a family simulation.

For example, put this in `engine.behavior` on a creature with a breeding food:

```json
{ "treeSeeking": "both", "maxClimbHeight": 16, "canopyTicks": 160, "carryOffspring": true }
```

- `treeSeeking`: `idle`, `danger` or `both`. Omit `engine.movement`. The optional integer settings `maxClimbHeight` (2–24 blocks, default 16) and `canopyTicks` (20–1200 ticks, default 160) require tree seeking. Search covers loaded terrain up to eight blocks along each axis at the creature’s base level. Clearance checks reject bodies over four blocks wide or eight high, counting the rider.
- **Carry offspring** (`carryOffspring`, optional boolean) works independently of tree seeking. Set `breed` to a food other than `none` first. Both behaviors are off by default for Studio creatures. One bred baby at a time can ride either available recorded parent. It keeps growing as a passenger and waits for safe ground to dismount once half grown. A nearby adult cannot adopt an unrelated baby.
- **Fabric and Paper/Geyser** share these behaviors with the original monkey. Install the current loader and re-export your pack. **Standalone Bedrock** retains native breeding but omits tree seeking and carrying; wall climbing is not a substitute.

### Hopping

For a Frostbun-style jump try **Hop only**, height **3** and distance **2**. Select **Walk** to preview the preparation, airborne and landing poses on a clear, level path at 20 ticks per second. Automatic hops require ground contact and a route; sitting and swimming suspend them. Height and timing are independent of model scale and Tempo. The interval limits how soon another hop can start, not its airtime. Terrain, friction and ceilings affect actual travel. Disabling **Fall damage** for high jumps also protects against ordinary falls.

Existing v1 packs do not opt in automatically. Legacy `hopHeight` (0–64 model pixels, 16 per block at 1×) is a visual arc only. It can use `tracks: []` for a positive lift, but not root offsets in the same clip. **Convert visual hops** replaces locomotion clip lifts with one physical profile. It uses the Walk lift when available, otherwise the first movement lift, converts scale and Tempo to blocks and seconds, and clamps to the supported ranges. It preserves joint tracks and other clips, removing movement clips with nothing but lift. Re-export after editing.

Under **Behavior**, toggle wandering or owner following (for tameable creatures). Disabling both does not disable all AI: other goals such as combat can still supply a path. Use **Add health phase** for up to four decreasing percentage thresholds. The lowest threshold strictly above current health wins; healing restores the previous band or base stats. These change speed and basic melee damage, not the damage values of custom attacks. Passive creatures never attack. Phase 0 is the base; phases 1–4 follow the displayed order. Remove an attack’s phase restriction before deleting that phase.

Compare [Walk + hop](../shared/test/hopper.json) and [Hop only](../shared/test/hop-only.json). `engine` is optional on v1 creatures. Only the two hopping profiles require `jumpHeight` (0.25–4 blocks) and `hopInterval` (0.2–10 seconds). For `hop_only`, `distance` defaults to 2 blocks (0.25–6), `preparation` to 0.15 s (0–3), `recovery` to 0.2 s (0–5), `airSteering` to 0 (fixed heading; 1 follows the path), and `avoidObstacles` to true (overhead clearance check, not custom pathfinding).

Other sections: `physics.fallDamage`, `behavior.followOwner`, `behavior.wander`, `combat.damage`, `phases` (requires combat; `belowHealth` is a fraction) and `events`. Chat edits can replace `animations` and/or `engine` without replacing the model. Omit unchanged sections. `[]` clears animations and `{}` resets the engine; remove references to deleted clips too.

### Advanced behavior and combat

**Behavior → Taming item** supports all 40 foods from Minecraft 26.3’s A Balanced Diet, plus cake, wheat and bone. Choose `none` to disable taming. Use `cookie` to tame by feeding cookies. A held-item lure and **Follow owner** are separate settings; breeding choices are unchanged. The editor, chat and Java loaders share [one item catalog](src/taming-items.json). Re-export Fabric mods or update the separate Fabric/Paper loader before using newly supported items.

**Dyeable collars:** Ask Studio to add separate collar geometry, or select an existing collar part under **Body part** and enable **Show as a dyeable collar when tamed**. Set a taming item first. Mark each collar part on the adult and on any separate baby model that should wear one. The editor shows the default red collar; in-game it is hidden until the creature is tamed. The owner can use any of the 16 dyes on the creature. Re-export the pack and update the Fabric or Paper loader where applicable.

Open **Behavior → Advanced behavior**. In a v1 definition, these four optional fields live under `engine`. Values are data, not executable scripts.

- **Personality** (`personality`): sliders store fractions from 0 to 1. Curiosity and sociability attract the creature to players and its own species. Aggression and territoriality set wild attack ranges around the creature and its home. Courage controls retreat, loyalty affects follow distance and owner defense, and playfulness adds bursts of movement. Rules override these defaults.
- **Conditional rules** (`rules`, up to 16): choose a condition, action and priority. For example, `player_holds` + `carrot` → `approach`, but `health_below` + `0.3` → `flee` at higher priority. Java scans nearby contacts within 32 blocks every five ticks. The highest eligible priority wins; equal priorities keep list order. A decision holds for `duration` (default 10 ticks) unless interrupted by higher priority or invalid focus. That rule becomes ready at start + duration + cooldown. These decisions differ from `events`, which react to an occurrence.
- **Attacks** (`attacks`, up to 12): a nonempty list replaces basic melee. Only attack or defense decisions start combat. The highest-priority ready move matching range, target, visibility and phase locks its target. At 20 ticks/second, `cooldown` starts immediately for that move. After `windup`, the engine rechecks eligibility and hits or launches. `recovery` prevents any new attack until windup + recovery have elapsed, even on a miss. Animation speed never decides damage. Without a moveset the shared engine uses phase-aware melee within two blocks (20-tick cooldown, 10-tick recovery).
- **Projectiles** (`projectiles`, up to 8): create one first, then choose it on an attack. Renaming updates linked attacks. Choose a part origin or eye position, straight, ballistic or homing travel, speed in blocks/second, lifetime in ticks and visual effects. Java simulates up to 16 shots in flight per creature, checking each segment against blocks and entities. Particles show the trajectory; the server applies damage, knockback, status and optional splash on impact. Shots are not persistent Minecraft entities.

### Simulate

Use **Run**, **Pause** or **Step 1t** and inspect the winning rule, phase, cooldowns, trajectory and recent combat events. Click an eligible attack to test it without waiting for an AI attack decision. **Reset** clears the timeline and dummy damage, keeping the environment controls. The arena uses a fixed dummy and raw damage. Inputs change immediately; held-item and attacker flags stand in for sensing and memory. It treats the starting position as home for territoriality and approximates launch position, sight and hop clearance. It does not run pathfinding, armor, invulnerability, secondary targets, or the full `engine.events` timeline. Use Minecraft for those checks.

**Frostbun test pack**: [Fabric JAR](../outputs/frostbun/Frostbun-Fabric.jar) · [Paper + Geyser ZIP](../outputs/frostbun/Frostbun-Paper.zip) · [Bedrock add-on](../outputs/frostbun/Frostbun-Bedrock.mcaddon) · [v1 source](../shared/test/frostbun.json). This is a small test rig, not a saved user model. Install **instead of** the Woodland sample using the steps below, substituting `frostbun` for `mosswing`. On Java, stand still with a carrot, approach quickly, or bring a hostile mob within eight blocks. Trigger retaliation at one block for a kick or eight blocks for a traveling frostball. At 30–59% health a close burst takes priority when ready; below 30% retreat interrupts retaliation.

### Events & actions

In **Behavior → Events & actions**, add a named action `bounce`, select `sound: chime` and set Delay to 2. Add a `landing` rule, keep `particle: snow`, then add a second step `action: custom_bounce`. A matching clip plays automatically, even without an explicit animation step. You can also ask chat: “Keep my other settings. On landing, release snow and call custom_bounce. Give it a tail flick and a chime two ticks later.” Preview the clip with its playback button; use a game server to check effects and timing.

For a **one-shot jump**, give the clip a matching event rule such as `{"on":"custom_fright","actions":[{"type":"hop"}]}`. Select **Custom fright** to preview takeoff and landing on level ground. **Show collision box** follows the physical jump. The jump uses the configured hopping profile or, with normal walking, the Java default (about 1.25 blocks). Tempo changes the pose, not the flight time. A clip name, a jump sound or an `airborne` pose alone does not request a launch. For a model-only arc, use `hopHeight` instead.

- Movement: `prepare`, `takeoff`, `landing`, `turn`, `run_start`.
- Combat and health: `attack`, `hit`, `miss`, `recovery` (after windup + recovery for custom moves, 10 ticks after basic melee), `hurt`, `low_health` (below 30%), `healed`, `death`. The shared engine fires `attack` at windup and `hit` or `miss` on resolution. Losing the target, failing the release check or expiring in flight can cause a miss. Projectile impact may occur after recovery. Death cancels older pending effects; new steps only run while the entity exists.
- Interaction: `fed`, `tamed`, `petted`, `commanded`. Sneak and interact empty-handed as the owner to pet a creature with a `petted` rule or clip. Otherwise empty-hand interaction still toggles sitting.
- Surroundings: `enemy_spotted`, `owner_nearby`, `target_lost`, `enter_water`, `night`, `rain`. State triggers fire on entry, not every tick.

`engine.events` holds at most 32 unique `{on, actions, cooldown?}` rules. Each has 1–8 steps; each entity can have 64 pending steps. Use `animation` with an existing reaction trigger, `sound` (`chime`, `pop`, `jump`), `particle` (`snow`, `heart`, `smoke`, `cloud`), or `action` with a defined `custom_` name as `value`. Names after the prefix start with a lowercase letter and contain up to 24 lowercase letters, digits or underscores. Named actions cannot call other actions. `pause` holds movement for `ticks` (1–200); `hop` requests a physical jump, in place when there is no path. Hop requests coalesce during cooldown or recovery; sitting, riding or swimming cancels them. No scripts or commands run.

Use server ticks (20/s): `cooldown` (0–1200) gates the rule and its matching clip; each step’s `delay` (0–200) is relative to its event or named invocation, **not** the previous step. Both default to 0.

### Export differences

- **Fabric:** native Studio entity and collision. Spatial profiles, nonempty personality, rules or attacks enable the shared Java controllers. Sit and breed goals remain; floating depends on movement mode. Other creatures keep legacy Fabric goals. Re-export and install the updated JAR.
- **Paper + Geyser:** when fitted, the hidden wolf scales uniformly to fit both authored axes, subject to vanilla limits. An additional swept body check can stop moves through terrain. Paths and entity contacts still use the wolf, not the clickable box. Narrow or diagonal gaps may be conservative. Paper updates the interaction box and animated rig at tick end. Geyser renders Paper’s state, including repeated one-shots and interruptions; it does not run a second gameplay engine. Use the updated loader and the matching `studio-geyser.zip` from the same export. Clip IDs are one-based in `creatures.json` order. Changing the order requires re-exporting.
- **Standalone Bedrock:** uses native movement and navigation without scripts. Flight height, jumping, wall climbing and water transitions are approximations. Tree seeking, canopy rest and carrying offspring are omitted. Combat flight and health use separate controllers so changing a health band does not ground a flyer. Native goals approximate aggression, curiosity, owner following and simple item lures, not Java decision rules or owner defense.

With an authored moveset, standalone Bedrock selects at most one unrestricted melee and one straight or ballistic shot per health band, by priority then author order. Unsupported-only bands have no attack. Shots use native aim, a fixed launch origin, direct impact damage and timed expiry. Homing, target-specific moves, areas, status effects, custom attack timing and event actions are not reproduced. Only successful melee and hurt trigger one-shots; shots do not fire the melee clip. Without a moveset, native basic melee and health-band damage apply to non-passive creatures.

Export again and install the updated loader and matching pack files below. No in-world chat, API key or manual playback command is needed. The samples give Mosswing a curious head tilt when still, a strut while moving and a held bow when sitting. Tame with an apple and interact empty-handed to toggle sitting.

## Provider settings

Set both variables in the server environment or in `studio/.env.local` (ignored by Git), then restart the studio:

```dotenv
VOXELUME_API_ENDPOINT=https://ai.alpha.insea.io/openai/v1
VOXELUME_API_KEY=replace-with-your-key
```

Use a trusted Chat Completions base or full URL. The browser submits a versioned action to `POST /api/chats`. Studio assembles the provider request from saved turns and the current pack; only **Confirm plan** authorizes generation. The server validates the proposal, recalculates support for its feature IDs and targets, and requires the matching review and explicit confirmation. Plan text alone cannot authorize a save. Click **Model** to override the model. Anyone with access to the studio can use the server’s quota, so restrict access. Each request includes prior messages and references for the selected creature.

- Use a model supporting high reasoning and, for references, image input. A blank override uses the Voxelume defaults and retries the provider-qualified model ID once for Alpha or Custom on a model/ambiguous 404. Set `VOXELUME_ALPHA_MODEL`, `VOXELUME_OPENAI_MODEL` or `VOXELUME_CUSTOM_MODEL` to pin a model; an explicit UI override wins. Private providers require the exact `VOXELUME_PRIVATE_ENDPOINT` on the server (except the default Alpha endpoint). HTTP is limited to loopback.
- Up to 10 PNG/JPEG/WebP references per chat, 8 MiB each, 23 MiB stored conversation limit, 24 MiB total JSON request including base64 overhead. Resize images or start a new chat if needed. Streaming requests accept NDJSON progress; a provider explicitly rejecting streaming gets a non-stream retry. There is a 240-second provider deadline. Failed or invalid output leaves the last valid model in place. Edit the prompt or settings and send again.
- [Schema](src/model.ts): v1, 1–16 unique species, 1–48 ordered cuboids each, six palette slots. AI replies are JSON with `message` and a complete `creature`; the app validates before committing and preserves the selected ID. Textures use deterministic pixel variation, not arbitrary painted skins. No scripts are loaded from a definition.

## Install one whole pack

Back up worlds first. Use one active studio pack per installation. Stop the game/server before replacing definitions, keep resource and definition files together, and restart. Removing registered species can lose existing entities. Both Java loaders include the original monkey: **replace**, do not install alongside another copy of the same mod/plugin. With no definitions the studio loaders are inactive.

### Fabric — Java 26.3, Java runtime 25

1. Use Fabric Loader 0.20.1+ with Fabric API 0.169.0+26.3. Stop Minecraft. In the studio, select **Export pack → Fabric** to download `woodland-Fabric.jar` for your creatures. The [sample mod](../outputs/woodland-Fabric.jar) is for testing the three example creatures only.
2. Put the **JAR directly in the instance’s Mods list**. Do not unzip it or put it in a world folder. The mod includes definitions, resources, spawn eggs and the original Long-Nose Monkey. Keep only one enabled copy: disable separate Long-Nose Monkey, Fabric-loader and previous Studio mods (same ID `longnosemonkey`). For multiplayer use the identical JAR on the server and every client.
3. Fully restart Minecraft. Open **Creative → Spawn Eggs** or search for the creature’s display name. Right-click the ground with its egg. For the sample, `/give @s studio:mosswing_spawn_egg` and `/summon studio:mosswing` also work with cheats enabled. Ground navigation only.

**Updating from ZIP:** Keep your file as a backup outside Mods. A `woodland-Fabric.zip` entry marked “Unknown Mod” is data, not a mod; renaming it will not work. Re-export the saved collection from the same browser and studio address. Disable the old `studio-java.zip` resource pack to avoid overriding new assets. Embedded definitions take precedence over `config/creatures.json`.

**Separate loader (alternative only):** [Fabric-loader.jar](../outputs/Fabric-loader.jar) still reads `config/creatures.json` on both sides. Extract the [split sample](../outputs/Fabric.zip) outside Mods and enable its `studio-java.zip` under client Resource Packs. Older resource ZIPs lack egg names and icons; use freshly generated resources. Do not combine this installation with a bundled JAR.

### Paper — Java 26.3 build 277, Java runtime 25

Re-export the Java and Geyser resource packs when upgrading the loader. Older Java packs may combine all limbs into one item; saved Studio creatures do not need conversion.

1. Stop Paper in MCAI. In **Export pack**, download **Paper plugin JAR** and upload it once, replacing any older LongNoseMonkey version. For Bedrock, install Geyser-Spigot with custom entity support; see [plugin setup](../paper-plugin/README.md).
2. Upload each intact **Paper + Geyser** ZIP (up to 32 MiB) under **Plugin settings → Creature packs**. On startup the loader reads `plugins/LongNoseMonkey/packs/`, registers Bedrock packs and includes Java assets in the monkey pack. Keep the pack host reachable by Java clients. Legacy `creatures.json` and `studio-geyser.zip` still work. Legacy definitions win, then the first filename in case-sensitive order; duplicate IDs are logged. Replace or remove ZIPs while stopped.
3. Restart and run `/creature mosswing` as an operator (`longnosemonkey.spawn`). `/creature` lists IDs. Use the main hand to tame; feed two nearby same-species adults to breed. The plugin uses tagged wolves for movement, world collision and persistence. Natural spawning samples matching animal or fish spawns, not Fabric biome weights. Studio silences its proxies and removes native goals except mode-appropriate floating. The shared engine chooses targets, paths and combat every tick. Ordinary wolves are unchanged. Java uses grouped item displays updated every tick for movement, clips or rules (every two ticks for plain presets) and a separate interaction box; Geyser uses the animated resource geometry and server properties. Bedrock interaction prompts, size and poses may differ.

**Building Studio:** Keep the repository checkout available at build time. Next.js builds the Paper JAR via the Gradle wrapper (Java 25 toolchain, provisioned by Foojay if needed). Production builds try Gradle offline first, then retry online if the offline build fails. A cold cache still needs network access; set `GRADLE_OFFLINE=1 npm run build` to disable the online retry. Deploy `public/` alongside `.next/`; the versioned loader in `public/paper-loader/` is generated, not checked in.

### Standalone Bedrock

Open the [Bedrock sample](../outputs/Bedrock.mcaddon) in Minecraft Bedrock (manifest minimum 1.21.0). Activate the imported behavior and resource packs together in a test world, and use a creative spawn egg or `/summon studio:mosswing`. No plugin or Geyser required. Biome tags, breeding, taming, AI and loot use native Bedrock components. Do not combine copies with overlapping IDs. Check the content log if import fails.

For a standalone check, summon Frostbun (40 HP). Test both gradual damage and a direct drop from 40 to 8 HP, then heal through both thresholds. Compare speed and selected melee damage (kick 4, burst 9, kick 4), check the ranged frostball (6 direct damage, no slow) and check the content log after reloading the world. At exactly 12 HP expect the middle band; at 24 HP expect base stats. Check repeated successful melee and hurt clips, hurt interruption, late joining, and suppression of fall reactions when fall damage is off. Automated tests check generated files and transitions, not the Bedrock client or content log.

For the spatial pack, check the five scenarios above and reload during a health or flight transition. Animation curves, lighting, AI and pixel UV sampling are approximations across engines. Test in a disposable world before use on a live server.

## Reproduce verification

From `studio/`: `npm run check`, `npm test`, `npm run build`. `SAMPLES=1 npm test` rewrites the Woodland, Frostbun and Spatial archives and installable Fabric JARs in `../outputs/`. Run `npx playwright install chromium` then `npm run browser` (or set `CHROMIUM` to the installed executable). It starts isolated loopback servers on 34982/34983 using an OpenAI-compatible fixture, writes screenshots and records `../build/workflow.webm` (override with `STUDIO_VIDEO`). It does not use a real API key. Set `STUDIO_SHOTS` to a fresh directory with a trailing slash to avoid replacing sample screenshots. `STUDIO_REOPEN=../outputs/shared-chat npm run browser` runs the two-context reconnect scenario instead, recording both browser segments in `../build/`. The [older recording](../outputs/workflow.mp4) predates advanced behavior and simulation.

From the repo root with Java 25, run `./gradlew build compileGametestJava` and `./gradlew -p paper-plugin test build`. Changes under `shared/java` require **both** builds. Copy the non-sources Fabric JAR from `build/libs/` to both `studio/public/Fabric-loader.jar` and `outputs/Fabric-loader.jar`, and the plugin JAR from `paper-plugin/build/libs/` to `outputs/Paper-loader.jar`. Compare each copy with its build using `cmp` and rerun the Studio tests. Fabric export rejects a loader missing the tree or family engine.

For the source-based sample game test, extract the split Fabric sample as above under `build/run/clientGameTest/` (config and resourcepacks), enable `file/studio-java.zip` in that test profile’s options and set `pauseOnLostFocus:false` and `enableVsync:false` if macOS stalls on focus loss or buffer swap. Run `./gradlew runClientGameTest -x deleteGameTestRunDir` so Gradle does not erase the fixture. Look for three **Studio: construct** entries in the report; a normal clean game test without that config checks the monkey only. The added checks instantiate mobs with their health and offspring type and check adult and baby model rotations at each exported custom keyframe; they do not verify every behavior or appearance.

To cover both families in the Fabric test, set Ember Fox’s `engine.behavior` to `{"treeSeeking":"both","carryOffspring":true}` before bundling. To exercise the AI driver alongside family navigation, also set `engine.personality` to `{"curiosity":0.25}`. Check that both the original monkey and Ember Fox reach the canopy with a growing passenger, defer release in midair and dismount on the ground after interruption.

For the engine game test add [Hopper](../shared/test/hopper.json), [Hop only](../shared/test/hop-only.json), [Frostbun](../shared/test/frostbun.json) and all five [spatial fixtures](../shared/test/spatial.json) to the three samples **before** calling `bundle("Fabric", creatures)`. The first two fixtures use `hopper`; rename only the second copy to `hop_only` in the combined pack. Use a fresh profile with the matching config and Java pack. Confirm eleven **Studio: construct** entries and eleven **native adult/baby collision and step height** results. Check Frostbun target lock, delayed frostball damage with Slowness, low-health interruption, physical apexes of 2.5 and 3 blocks, two-block exclusive travel, no post-landing drift, a named landing reaction and a second forward hop on the same route. Also check five **movement and gravity** results, both **resumes native ground physics** results and two **underwater spawn checks**. These measure server entities and spawn predicates, not render offsets or natural spawn rates. See [Paper regression setup](../paper-plugin/README.md#studio-regression-server) for disposable gameplay and multiplayer tests.

To check the Studio age transition in the Fabric client, install a split export containing a custom baby into the same test profile and run `STUDIO_BABY_TEST=1 ./gradlew runClientGameTest -x deleteGameTestRunDir`. The focused test checks the renderer’s baby and adult submissions for the same entity at birth and after age advances to zero.
