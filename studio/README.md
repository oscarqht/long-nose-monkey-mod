# Minecraft Creature Studio

A separate Next.js app. Neither Gradle build needs Node. From the repository root with a current Node release (tested on Node 26) and npm:

```sh
cd studio
npm ci --include=dev
npm run dev
```

Open the local address Next prints. For production use `npm run build` then `npm start` on a trusted host. Use HTTPS outside localhost. The Node route is required; static hosting is insufficient. Restrict access to trusted users and avoid logging request bodies at proxies.

## Create a pack

Start with Mosswing, Ember Fox and Frostfin. Select a creature or use **+** for a new starter. Chat replaces only the selected entry. Try “Turn this into a purple forest glider with a forked tail” then “Give it 32 health and make it tameable with apples.” Shift+Enter inserts a newline. New chat clears that creature’s messages, not the model. Duplicate before experimenting. Removing a creature or deleting a pack asks for confirmation.

### Shared server storage

Use Node 22.13+ with built-in SQLite (tested on Node 26). Studio initializes Woodland Pack once, then saves to `.studio-data/packs.sqlite` under the Studio working directory. Set `STUDIO_DATA_DIR` to an absolute, writable directory on persistent local disk to override it. Mount that directory across container replacements; stop Studio and back up the directory before migration. A fresh directory starts a separate library. Everyone with server access can read, change and delete every pack without signing in. Keep the server on a trusted network.

Choose **New pack** for an empty pack, use the header selector to switch, and **Manage packs** to rename, delete or refresh. Use **Move to another pack** to transfer a creature atomically; a full destination (16) or matching spawn ID blocks the move. Empty packs accept a starter or a first chat generation, but cannot export. Export includes only the selected pack.

Wait for **Saved · Shared** before leaving. Refresh to see others’ changes. Saves check each changed pack’s revision; a conflict stops saving without replacing the newer server data. Export local work before reloading the server copy and reapplying changes. Retry temporary storage failures. Chats and reference images are transient. If this browser has a valid `studio-v1` library, **Manage packs → Import browser pack → Import and share** explicitly copies it to a new shared pack, leaving the browser original and other packs unchanged.


**Basics** shows the stable spawn ID. Rename changes the display name, not this ID. Change numeric fields and press Tab or click away to apply. Width and height describe collision, not visual size. **Parts** edits a cuboid’s size, center, palette slot and motion. Positions are absolute pixel centers (16 pixels/block, +Y up, +Z forward); animation inherits the parent transform. Ask chat to add or reparent parts. **Behavior** selects food, temperament, natural spawning and a single drop. `manual` disables natural spawning and `none` disables the corresponding item action. Drag to orbit, right-drag to pan, scroll to zoom and use the focus icon to reset. The playback bar includes baby scale when breeding is enabled and Fly when wing parts exist.

**Fast walk** plays `run` when present, otherwise the existing Walk clip or a more energetic preset. Attached parts rotate around their overlap with their parent. Keep adjoining faces touching or slightly overlapping and parent each paw to its leg. Separate decorations keep their center pivot. Existing clips use these joints automatically, so older poses may look different.

## Custom poses and loops

Select a creature, then try these in chat:

- “While idle, slowly tilt the head left and right in a two-second loop.”
- “Keep that idle loop. Give it a strut when walking, swinging opposite legs together.”
- “When sitting, fold the wings and hold a deep bow.” Enable taming for sitting.

The editor previews a changed clip or switches to Walk for a new physical hop. Diamonds mark customized states. **Basics → Animation** controls Tempo, Swing (presets only) and clip removal. The seven triggers are `idle`, `walk`, `run`, `sit`, `airborne`, `attack` and `hurt`. Sitting overrides locomotion. Attack and hurt play once in Studio and on Java, with hurt taking priority; they do not cause damage. Fabric uses swings and damage events, while Paper reacts to successful damaging hits.

Each trigger accepts one named clip (0.4–12 seconds before Tempo), with up to 12 distinct part tracks of 1–16 local XYZ rotations in degrees. A single frame holds. By default, evenly spaced frames interpolate linearly back to the start; `times` can specify normalized positions starting at 0 and increasing by at least 0.001 up to 0.999. Use `interpolation: "step"` to hold until the next key. Root-only `offsets` (XYZ model pixels) and `scales` (uniform factors) transform the entire model around its pivot, not collision. Each extra channel needs one value per frame. By default a clip replaces the preset; use `overlay: true` to keep preset motion on untracked parts.

## Physical movement and gameplay

For a Frostbun-style jump, choose **Behavior → Movement → Physical hop**. Try **2.5 blocks** and **0.8 seconds**, then select Walk. Studio models a clear, level path at 20 ticks per second. In Java the entity jumps when grounded and navigating, not while sitting or swimming. Native navigation still moves it between jumps. Height is independent of model scale and Tempo; the interval is a minimum between launches, not airtime. Low ceilings and terrain can affect the jump. Consider disabling **Fall damage** for jumps over three blocks; this also protects against ordinary falls.

Existing v1 packs do not opt in automatically. Legacy `hopHeight` (0–64 model pixels, 16 per block at 1×) is a visual arc only. It can use `tracks: []` for a positive lift, but not root offsets in the same clip. **Convert visual hops** replaces Walk, Run and Airborne lifts with one physical profile. It uses the Walk lift when available, otherwise the first movement lift, converts scale and Tempo to blocks and seconds, and clamps to the supported ranges. It preserves joint tracks and other clips, removing movement clips with nothing but lift. Re-export after editing.

Under **Behavior**, toggle wandering or owner following (for tameable creatures). Disabling both does not disable all AI: other goals such as combat can still supply a path. For non-passive creatures set **Melee damage** (0–100), then **Add health phase** to change speed and damage below a health percentage. Use up to four decreasing thresholds. The lowest applicable threshold wins, and healing restores the earlier stats. Studio previews animation and jump timing, not combat, AI or a simulated world.

See [Hopper](../shared/test/hopper.json) for a complete example. `engine` is optional on v1 creatures. `movement` accepts `type: "hop"`, `jumpHeight` (0.25–4 blocks) and `hopInterval` (0.2–10 seconds). Other optional sections are `physics.fallDamage`, `behavior.followOwner`, `behavior.wander`, `combat.damage` and `phases` (requires combat; `belowHealth` is a fraction). Chat edits can replace `animations` and/or `engine` without replacing the model. Omit an unchanged section; `[]` clears animations and `{}` resets the engine.

- **Fabric:** native Studio entity and collision. Install the updated exported JAR.
- **Paper:** use the updated plugin. A hidden wolf supplies navigation and physical collision. Hopping rigs synchronize their displays and interaction box every server tick. This is not a custom collision shape. Geyser uses the Paper server’s gameplay, but omits attack/hurt visuals.
- **Standalone Bedrock:** native jumps approximate height and timing. Health phases and attack/hurt clips are omitted; base damage and speed still apply. Bedrock and Geyser detect running and airborne states from native movement, so transitions can differ.

Export again and install the updated loader and matching pack files below. No in-world chat, API key or manual playback command is needed. The samples give Mosswing a curious head tilt when still, a strut while moving and a held bow when sitting. Tame with an apple and interact empty-handed to toggle sitting.

## Provider settings

Set both variables in the server environment or in `studio/.env.local` (ignored by Git), then restart the studio:

```dotenv
VOXELUME_API_ENDPOINT=https://ai.alpha.insea.io/openai/v1
VOXELUME_API_KEY=replace-with-your-key
```

Use a trusted Chat Completions base or full URL. The browser sends only `messages` and an optional `model` to `POST /api/generate`. Click **Model** to override the model. Anyone with access to the studio can use the server’s quota, so restrict access. Each request includes prior messages and references for the selected creature.

- Use a model supporting high reasoning and, for references, image input. A blank override uses the Voxelume defaults and retries the provider-qualified model ID once for Alpha or Custom on a model/ambiguous 404. Set `VOXELUME_ALPHA_MODEL`, `VOXELUME_OPENAI_MODEL` or `VOXELUME_CUSTOM_MODEL` to pin a model; an explicit UI override wins. Private providers require the exact `VOXELUME_PRIVATE_ENDPOINT` on the server (except the default Alpha endpoint). HTTP is limited to loopback.
- Up to 10 PNG/JPEG/WebP references per chat, 8 MiB each, 24 MiB total JSON request including base64 overhead. Resize images or start a new chat if needed. Streaming requests accept NDJSON progress; a provider explicitly rejecting streaming gets a non-stream retry. There is a 240-second provider deadline. Failed or invalid output leaves the last valid model in place. Edit the prompt or settings and send again.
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

1. Put [Paper-loader.jar](../outputs/Paper-loader.jar) in `plugins/`. For Bedrock clients install Geyser-Spigot 2.12.2 with the custom entity API (repo target build 1333); configure Floodgate as appropriate. See [plugin setup](../paper-plugin/README.md).
2. Extract the outer [Paper sample](../outputs/Paper.zip). Put `creatures.json` and **unexpanded** `studio-geyser.zip` in `plugins/LongNoseMonkey/`. Geyser registers the latter at server load. Java players must separately enable `studio-java.zip` in `resourcepacks/` or receive it via server resource-pack distribution. The existing monkey pack alone does not include studio species. No Java client mod is needed.
3. Restart and run `/creature mosswing` as an operator (`longnosemonkey.spawn`). `/creature` lists IDs. Use the main hand to tame; feed two nearby same-species adults to breed. The plugin uses tagged wolves for movement, world collision and persistence. Natural spawning samples matching animal spawns, not Fabric biome weights. Wolves retain sounds and some instincts; hostile targeting focuses on nearby survival players. Java uses grouped item displays updated every two ticks for presets and custom clips and a separate interaction box; Geyser uses the animated resource geometry and wolf metadata. Bedrock interaction prompts, size and poses may differ.

### Standalone Bedrock

Open the [Bedrock sample](../outputs/Bedrock.mcaddon) in Minecraft Bedrock (manifest minimum 1.21.0). Activate the imported behavior and resource packs together in a test world, and use a creative spawn egg or `/summon studio:mosswing`. No plugin or Geyser required. Biome tags, breeding, taming, AI and loot use native Bedrock components. Do not combine copies with overlapping IDs. Check the content log if import fails.

All three targets use ground navigation. Flight is a winged preview, not aerial pathfinding. Animation curves, lighting, AI and pixel UV sampling are approximations across engines. Test in a disposable world before use on a live server.

## Reproduce verification

From `studio/`: `npm run check`, `npm test`, `npm run build`. `SAMPLES=1 npm test` rewrites the sample archives and installable Fabric JAR in `../outputs/`. Run `npx playwright install chromium` then `npm run browser` (or set `CHROMIUM` to the installed executable). It starts isolated loopback servers on 34982/34983 using an OpenAI-compatible fixture, writes screenshots and records `../build/workflow.webm`. It does not use a real API key. The [recording](../outputs/workflow.mp4) is an MP4 conversion of that browser run.

From the repo root: `./gradlew build`, `./gradlew -p paper-plugin test build`. After changing Fabric code, copy the built non-sources JAR into both `studio/public/Fabric-loader.jar` and `outputs/Fabric-loader.jar` before regenerating samples. For the source-based sample game test, extract the split Fabric sample as above under `build/run/clientGameTest/` (config and resourcepacks), enable `file/studio-java.zip` in that test profile’s options and set `enableVsync:false` if macOS stalls on buffer swap. Run `./gradlew runClientGameTest -x deleteGameTestRunDir` so Gradle does not erase the fixture. Look for three **Studio: construct** entries in the report; a normal clean game test without that config checks the monkey only. The added checks instantiate mobs with their health and offspring type and check adult and baby model rotations at each exported custom keyframe; they do not verify every behavior or appearance.

To run the engine checks, include [Hopper](../shared/test/hopper.json) in the split test pack alongside the three sample creatures and regenerate the matching `studio-java.zip` with `bundle("Fabric", creatures)`. Use an isolated test profile. Confirm four **Studio: construct** entries and the **physical hop apex** line; this measures the server bounding box, not a render offset. The Hopper fixture disables wandering and following to make navigation tests deterministic. The Studio and Paper unit suites also load this same fixture.
