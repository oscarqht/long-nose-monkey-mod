# Long-Nose Monkey for Paper (server-side, no client mods)

A Paper plugin port of the Fabric mod in this repository. Unmodded **Java** and **Bedrock (Geyser)**
players see and play with the Long-Nose Monkey; nobody installs anything.

| | How it works |
|---|---|
| Gameplay | Each monkey is a vanilla **wolf** tagged `longnosemonkey:monkey` (PDC). The plugin uses native wolf movement, age and passenger links. It records both parent UUIDs at birth and runs the same tree and family logic as Fabric. Ordinary wolves are untouched. |
| Bedrock | Geyser's entity API spawns tagged wolves as the custom entity `longnosemonkey:long_nose_monkey`, using a Bedrock pack that is built from the same model table and registered with Geyser automatically. |
| Java | Players who loaded the monkey resource pack get an animated display-entity model plus a clickable hitbox, and the wolf is hidden for them. A separate display anchor carries the model and hitbox, leaving the wolf’s seat free for the baby. The plugin serves the pack itself over HTTP. |
| Clients without the pack | MCAI bots/camera on loopback, or anyone before the pack loads, see a plain wolf (never untextured boxes). |

## Creature Studio spawn eggs

Use `/creature give Alex Wrinkler 3` from the console or with `longnosemonkey.spawn`.
Tab completes online players and loaded species. Use an ID or a unique display name
(case-insensitive, spaces allowed without quotes). IDs take precedence. Count defaults
to 1 and must be 1–64. For names ending in a number, use the ID to avoid confusion
with the count. Offline players, unknown or ambiguous names, invalid counts and
insufficient space are reported without giving a partial stack or dropping items.

Any player can right-click a block with a Studio egg. Only the commands require
`longnosemonkey.spawn`; holding an egg grants no command permissions. A successful
spawn consumes one egg unless the player is in Creative mode.
Eggs remember the species ID, not the label; if the pack is missing,
the egg stays in hand and nothing spawns. Dispensers cannot use Studio eggs.
`/creature <id>` still spawns directly at the player.

## Gameplay (matches the Fabric mod)

- **Wild:** 10 HP, skittish (flees players who sprint or walk at it unless they hold an apple or melon slice), tempted by apples and melon slices, panics when hit and never fights back.
- **Taming:** apples, 1 in 3 per apple; hearts on success, smoke on failure. A tamed monkey sits down, gets 30 HP, follows its owner, teleports back when 12+ blocks away, and defends its owner.
- **Owner interactions:** right-click toggles sit/stand. Apples (+8 HP) and melon slices (+4 HP) heal. Any dye recolours the collar (default red).
- **Breeding:** melon slices, wild or tame. The baby is tamed only when both parents are; babies grow up, and feeding them melon speeds that up.
- **Trees and families:** adults can climb leafy trunks when idle or threatened, rest by the canopy and descend. A bred baby rides one of its recorded parents until half grown and dismounts on safe ground. The actual wolf proxies form the passenger pair. [Studio creatures](../studio/README.md#trees-and-offspring) can opt in to the same Java behavior. Geyser synchronizes it; standalone Bedrock does not run it.
- **Sounds:** monkey ambient, hurt, death and eat sounds with subtitles, plus block step sounds. The underlying wolf is silent.
- **Natural spawning:** jungle, sparse jungle, bamboo jungle and mangrove swamp, in groups of 2-4 on the ground (never on the leaf canopy). This happens in newly generated chunks and occasionally (capped) around players.
- **On-demand spawning (operators or anyone in Creative):** `/monkey spawn [wild|baby|tamed] [count] [spawn | x y z [world]]`, `/monkey egg [count]` (the spawn egg also works in dispensers and on a monkey to get a baby).

Other commands: `/monkey pack` re-sends the Java pack; `/monkey count` (operators) shows the status, Geyser registration and pack URL/SHA-1.

## Build

```sh
./gradlew -p paper-plugin build      # plugin jar: paper-plugin/build/libs/long-nose-monkey-paper-<version>.jar
```

The build generates both packs (`generatePacks`) from `MonkeyModel` and the Fabric assets in
`src/main/resources/assets/longnosemonkey`, embeds them in the jar, and runs the unit tests. It is a
standalone Gradle build, so the root Fabric build and its release workflow are unchanged.
Requires Java 25 (provisioned by Gradle) and Paper **26.3** (built against 26.3 build 277).

## Install

1. Stop the server and copy the jar into `plugins/`.
2. Geyser (`plugins/Geyser-Spigot/config.yml`): set `gameplay.enable-custom-content: true`. Keep
   `force-resource-packs: true`. Nothing needs to be copied into `packs/`: the plugin registers its
   Bedrock pack with Geyser on startup.
3. Start the server. The log should show:
   - `[LongNoseMonkey] Serving Java resource pack (...) as http://<tailscale-ip>:25599/longnosemonkey-<sha1>.zip`
   - `[LongNoseMonkey] Registered Bedrock custom entity longnosemonkey:long_nose_monkey` and `[Geyser-Spigot] Registered 1 custom entities`
4. Java players are asked to accept the pack on join. It is **required**: declining it kicks the
   player. If the download fails, the player stays connected, sees wolves, and can retry with `/monkey pack`.

## Configuration (`plugins/LongNoseMonkey/config.yml`)

- `resource-pack.port` (25599): the HTTP port for the Java pack.
- `bind-addresses` (`[tailscale, 127.0.0.1]`): where the pack is served. `tailscale` means this machine's 100.64.0.0/10 address.
- `public-host`: the host put into the pack URL.
- `send-to-loopback-players: false`: keeps the pack away from local MCAI bots and the camera.
- `required` and `kick-on-decline`: control whether the pack is mandatory and what happens when a player declines it.
- `natural-spawning.*`: biomes, group size, new-chunk chance and the periodic spawning cap.
- `java-rig.animation-interval-ticks` (2): how often animation frames are sent (the client interpolates between them).
- `bedrock.feed-by-attack: true`: Geyser shows no "Interact" button for apples or melon on a wolf on touch screens, so a Bedrock player who *hits* a monkey while holding its food (or a dye) feeds it instead.

## Known limitations

- Java players see no leash rope and no custom name tag on the monkey model (the wolf carrying them is hidden from them). Leads and name tags still work.
- On Bedrock the monkey's hitbox is the wolf's (0.6 x 0.85 instead of 0.7 x 1.0).
- Monkeys carry no custom name, so Bedrock shows no label when you look at one (since 1.0.1; older monkeys are cleaned up when they load). A name tag you apply yourself is shown as usual. Death messages still say "Long-Nose Monkey": the name is set only for the tick in which a monkey, or something it kills, dies.
- Geyser's entity API is marked experimental; it is tested against Geyser 2.12.2 build 1333.

## End-to-end tests (`e2e/`)

- `setup-sandbox.sh <live-paper-dir> <sandbox-dir> <plugin-jar>`: builds a throwaway server. It copies only the Paper, Geyser and Floodgate JARs; worlds and keys are never copied.
- `sandbox-ctl.sh <dir> start|stop|cmd|log`: controls the sandbox server.
- `bedrock-check.mjs`: a headless Bedrock client (bedrock-protocol). It downloads the monkey pack and checks its SHA-256, checks that the entity identifier and collar property are registered, and logs `AddEntity` packets.
- `java-harness/`: an unmodded 26.3 client (Fabric Loader/API only, used as the test driver) that joins the sandbox, accepts the pack and takes screenshots:
  `./gradlew -p paper-plugin/e2e/java-harness runClientGameTest -Plnm.server=<tailscale-ip>:25570 -Plnm.jungle="x z"`.
- Habitat photos (`HabitatScenario`, results in `docs/screenshots/habitat/`): `-Plnm.scenario=habitat -Plnm.habitats="x z jungle;x z mangrove_swamp"` (find spots with `/locate biome`). For each spot it picks a patch of forest floor with clear sight lines and spawns a wild family (two adults, two babies) with `/monkey spawn`. A hidden slowness effect keeps the family in place. It then takes a family shot, a parent-and-baby close-up and a wide shot, with the HUD hidden. Each camera pose is also photographed empty first (`plate_*`), and the screen rectangle of every monkey is logged, so a script can check that each monkey actually appears in each photo.

## Studio regression server

For Studio creatures, use the [Studio installation instructions](../studio/README.md#paper--java-263-build-277-java-runtime-25). Put `creatures.json` and its matching unexpanded `studio-geyser.zip` in `plugins/LongNoseMonkey/`. Give Java clients the matching `studio-java.zip` separately. For Bedrock viewers enable custom content on Geyser-Spigot 2.12.2 (tested build 1333). Paper publishes `studio:action`, `studio:action_sequence`, `studio:action_ticks`, `studio:movement_state`, `studio:health_phase` and `studio:airborne` per creature. The sequence restarts identical clips, and elapsed ticks let a new viewer resume an action. This is not the standalone Bedrock add-on.

Use the [Spatial pack](../outputs/spatial/Spatial-Paper.zip) to test movement. `studio:movement_state` uses 0 idle, 1 walk, 2 run, 3 sit, 4 airborne, 5 fly/hover, 6 swim and 7 climb. Tree ascent and descent use 7; a canopy rest uses idle with `studio:airborne` set to 0. Keep the plugin and resource packs in sync. Try `/creature glider`, `sentinel`, `minnow`, `skipper` and `gecko` using the [movement scenarios](../studio/README.md#spatial-profiles). Compare Java and Bedrock viewers during takeoff, damage, recovery and target loss.

**Fit Paper collision** scales the wolf by `min(width / 0.6, height / 0.85)` using world dimensions, limited to 0.0625–16. Movement checks sweep the authored box vertically and horizontally, allowing steps and escape from an existing obstruction. This is not an arbitrary native collision shape: diagonal sweeps can be conservative, wolf paths and entity contacts can differ, and the separate interaction box handles clicks. Check a low roof, a narrow doorway, a step and a baby before publishing. The regression server below covers hopping, Frostbun and tree-climbing families, not every spatial profile.

Run from the repository root with a JDK 25 on `PATH`, Python 3 and the Studio npm dependencies installed. Set `CACHE` to an existing **test** installation with an accepted `eula.txt`, Paper 26.3 build 277 as `paper.jar`, `cache/mojang_26.3.jar` and its `libraries/`. The launcher copies these inputs into a temporary directory, exports the hop-only, Frostbun and climber fixtures, builds a test-only probe and starts a fresh loopback server. It never needs live worlds or credentials. Do not use the disposable offline settings on a public server.

```sh
./gradlew -p paper-plugin test build
JAR=paper-plugin/build/libs/long-nose-monkey-paper-1.0.2.jar
python3 paper-plugin/e2e/studio-check.py "$CACHE" "$JAR"

# Optional: also provide $CACHE/plugins/Geyser-Spigot.jar and a working native RakNet transport.
npm install --prefix build/p0-clients --no-save bedrock-protocol@3.62.0
NODE_PATH="$PWD/build/p0-clients/node_modules" python3 paper-plugin/e2e/studio-check.py "$CACHE" "$JAR" --geyser
```

The viewer test uses `raknet-native` 1.2.3. It may require CMake, a C++ compiler and matching Node headers. On macOS arm64 with Node 26, the optimized native transport crashed; the tested local CMake build used `CMAKE_POLICY_VERSION_MINIMUM=3.5` and `CMAKE_CXX_FLAGS_RELEASE=-O0 -DNDEBUG`. This is a test dependency, not a loader dependency.

The probe spawns two monkeys with `/monkey spawn wild` and sets them in love mode. With `--geyser`, it also triggers a Studio birth by feeding both climbers sweet berries through player interaction events; without players the Studio case starts from saved parent IDs. Both check a five-block ascent, continued growth and grounded release after interruption. The Studio case also checks the rider and parent hitboxes and displays at the canopy. All three Geyser viewers check linked parents, canopy height, return and release for both families, plus the Studio parent’s climb and non-airborne idle states.

`PROBE_PASS` checks repeated physical hops, the shared hip pivot during rotation, hitbox/display alignment, resting drift, damage, healing and cleanup. It then checks that Frostbun’s eight-block frostball does not hit immediately, deals six damage once and applies Slowness. With `--geyser`, also require `INTERACTION_PASS` and `VIEWERS_PASS`. Two initial viewers receive landing effects. A third connects during petting. All download and compare the exported pack and check the repeated attack sequences, hurt interruption and idle reset. One viewer also loses and regains tracking mid-attack. Interactions use Bukkit events dispatched with a connected player (tame, feed, sit, stand and pet). This verifies protocol data and server transforms, not graphical rendering or real client clicks.
