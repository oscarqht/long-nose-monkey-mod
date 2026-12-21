# Creature Studio · Pack preview verification

**Passed:** 42 Studio tests, TypeScript, the production build and all 10 browser checks. The tests used the production app in Chromium with isolated fixture data, not a shared pack library. No live project preview is required to reproduce these test results.

[Watch the 17.8-second recording](pack-preview.mp4) · [Single](single.png) · [Woodland Pack](woodland.png) · [Empty pack](empty.png)

## Rendered lineup

The camera fits the whole lineup, not each individual model. It keeps all creatures in the same units (16 model pixels per block before the configured scale). An orthographic view avoids perspective size differences. The comparison is static, with editing and playback available in Single mode.

| Case | Viewport | Creatures | Measured left / right margins | Minimum clear gap |
| --- | --- | ---: | ---: | ---: |
| [Woodland Pack](woodland.png) | 1440 × 900 | 3 | 77 / 79 px | 72 px |
| [Narrow Woodland](narrow.png) | 390 × 844 | 3 | 27 / 27 px | 25 px |
| [Mixed sizes](mixed-size.png) | 1440 × 900 | 3 | 77 / 79 px | 23 px |
| [Extended wings and offset tail](wings-and-tails.png) | 1440 × 900 | 3 | 77 / 79 px | 44 px |
| [Single-member pack](one-creature.png) | 1440 × 900 | 1 | 402 / 403 px | — |
| [Full pack](full-pack.png) | 1720 × 1000 | 16 | 94 / 94 px | 11 px |
| [Full pack, narrow](full-narrow.png) | 320 × 700 | 16 | 22 / 22 px | 2 px |

Margins are relative to the 3D canvas, excluding the sidebar. An image check counted separated foreground silhouettes using the sample palettes, including pale paws and single-pixel wing edges. Gaps and heights are approximate due to antialiasing. The mixed-size fixtures used 0.25×, 1× and 2.75× scale; their projected heights were 43, 171 and 470 pixels. This matches the expected 11:1 largest-to-smallest ratio to within one pixel of the smaller silhouette. The unit tests also checked the configured scale limits (0.005× and 128×), negative model offsets, retained source data, separation and projected bounds.

**Interaction checks.** Drag to orbit, right-drag to pan and wheel to zoom all changed the rendered scene. Reset returned a pixel-identical canvas. Resizing from desktop to narrow and back restored framing after zoom. Lighting and grid switches changed and restored the image. Switching packs refit the camera. The empty pack showed the existing first-creature action with no viewer. Selecting Ember Fox from the lineup opened it in Single mode and preserved selection through a mode round trip.

## Test environment and output

Run from `studio/` with dependencies installed. The repository browser suite used an isolated Next.js server and test database with `CHROMIUM` set to the installed Chromium shell, and separate screenshot and video destinations. For the additional screenshots, recording and pixel checks, Playwright loaded the same compiled Next.js page and static assets with schema-validated in-memory pack responses, and rejected any write request. The recording includes a pointer highlight for visibility. The MP4 was decoded successfully (H.264, 1440 × 900, 445 frames). Physical devices and other browser engines were not tested.

`git diff --check` passed. Prettier reported only the two existing differences in `app/page.tsx`, confirmed against HEAD; the other modified TypeScript and CSS files passed.

### Studio tests · npm test (exit 0)

```text
> test
> tsx --test test.ts

(node:72867) [THREE_CJS_DEPRECATED] DeprecationWarning: `require("three")` is deprecated and will be removed.
Replace `const THREE = require("three")` with `import * as THREE from "three"`.
(Use `node --trace-deprecation ...` to show where the warning was created)
✔ reject duplicate IDs, broken hierarchy, executable fields and invalid bounds (3.750583ms)
✔ correct an out-of-bounds tall creature without relaxing validation (3.489167ms)
✔ failed correction preserves the last creature and never retries transport errors (1.186792ms)
✔ split UTF8 and incomplete stream (0.987625ms)
✔ Bedrock multi-creature roundtrip (124.670917ms)
✔ Fabric multi-creature roundtrip (74.82825ms)
✔ Paper multi-creature roundtrip (105.3155ms)
✔ pose patches preserve non-animation data and reject invalid tracks (81.655292ms)
✔ state driven Bedrock and Geyser clips and Paper rigid child groups (113.036916ms)
✔ Bedrock manifests use distinct v4 IDs without crypto.randomUUID (17.198916ms)
✔ Fabric JAR contains the mod entrypoints, embedded pack and named spawn eggs (83.245708ms)
✔ separate ear and paw surfaces without moving pivots or touching neighbors (0.532208ms)
✔ pack preview grounds real meshes in order without normalizing scale (38.049ms)
✔ pack camera refits a single model and a full lineup after zoom and resize (102.947916ms)
✔ resize patches preserve the rig and propagate to every export (163.036334ms)
✔ shared packs: empty lifecycle, validation, atomic conflict rollback and isolated export (67.474875ms)
✔ seal generation: interrupted save, stale revision and reload after lost acknowledgement (8.063041ms)
✔ generation commits after disconnect and preserves concurrent changes (46.159833ms)
✔ flush leg contact survives full multi-axis loops without changing rest data (2.293333ms)
✔ Paper presets split limbs even without custom clips and keep paws rigid (25.107666ms)
✔ converting an old visual hop preserves limb tracks and unrelated settings (6.177667ms)
✔ engine patches preserve the rig and reject invalid profiles and double hops (2.149084ms)
✔ only explicit event hops lift a one-shot, even without a movement profile (1.054209ms)
✔ event hops include named delays, pauses and preparation without repeating locomotion (0.22625ms)
✔ timed root motion, holds and physical hop height stay independent of tempo (0.380167ms)
✔ Java preserves the profile; Bedrock and Geyser select only supported channels (81.287ms)
✔ Behavior renders the movement profile, reaction choices and named dependencies (5.177416ms)
✔ hop-only movement, named rules and delayed steps survive AI patches (6.237416ms)
✔ Geyser keeps one-based clip IDs, interruption states and the server clock (36.543292ms)
✔ spatial modes round-trip through AI edits and never enter hop calculations (6.9765ms)
✔ spatial exports keep one active navigator, independent flight/phase groups and synchronized loops (313.676083ms)
✔ native combat resolves phase priorities, projectile assets, expiry and unsupported-only bands (73.988792ms)
✔ passive Bedrock creatures acquire no targets and emit no combat goals or shots (17.306ms)
✔ movesets survive AI replies and Java export; invalid references fail closed (92.81275ms)
✔ arena resolves interruptions, attack priority and projectile contact, not animation hits (1.167125ms)
✔ zero recovery follows contact, even on a previous move’s recovery tick (0.368083ms)
✔ arena releases invalid holds and matches Java recovery boundaries (0.507292ms)
✔ plans and generation share physical capabilities, not output instructions (0.642791ms)
✔ tree and family behavior round-trips through generation, editor and Java exports (120.313666ms)
✔ new creatures have no sample mechanics or animated parts (15.540583ms)
✔ grilling allows a direct proposal but requires separate confirmation (1.002959ms)
✔ interview repairs invalid plans once without relaxing validation (0.429125ms)
ℹ tests 42
ℹ suites 0
ℹ pass 42
ℹ fail 0
ℹ cancelled 0
ℹ skipped 0
ℹ todo 0
ℹ duration_ms 2322.765125
```

### Type checking · npm run check (exit 0)

```text
> check
> tsc --noEmit
```

### Production build · npm run build (exit 0)

```text
> build
> next build --webpack

▲ Next.js 16.5.2 (webpack)
✓ Running next.config took 9ms

  Creating an optimized production build ...
✓ Compiled successfully in 1751ms
  Running TypeScript ...
  Finished TypeScript in 422ms ...
  Collecting page data using 6 workers ...
  Generating static pages using 6 workers (0/5) ...
  Generating static pages using 6 workers (1/5) 
  Generating static pages using 6 workers (2/5) 
  Generating static pages using 6 workers (3/5) 
✓ Generating static pages using 6 workers (5/5) in 132ms
  Finalizing page optimization ...
  Collecting build traces ...

Route (app)
┌ ○ /
├ ○ /_not-found
├ ƒ /api/generate
└ ƒ /api/packs


○  (Static)   prerendered as static content
ƒ  (Dynamic)  server-rendered on demand
```

### Browser regression suite · npm run browser (exit 0)

```text
PASS pack preview, zoom, camera reset and Single selection
PASS multi-image paste, draft preservation, removal, type, size and count limits
PASS real Next route, fixture model fallback, image, SSE, non-stream refinement and history
PASS animation patch, moving idle loop and held sit pose
PASS rendered event takeoff, landing and grounded attack
PASS camera orbit, zoom, reset, grid, lighting, playback and variants
PASS OS themes on load, live changes, retained edits and no theme button
PASS spatial profiles, return to walking, hover altitude and adult/baby collision display
PASS saved rules and projectile links, phase remapping, narrow panels, flight and repeated attack cues
PASS invalid output, retry, editing, isolation, collection, both themes and three downloads
```

### Additional browser measurements (exit 0)

```text
Chromium 159.0.8154.6 - Next.js production page, isolated browser-only pack data
woodland | 1110x836 canvas | 3 silhouettes | margins L/R/T/B 77/79/311/280 px | min gap 72 px | heights 245,245,245 px
PASS orbit, pan, zoom, lighting, grid and pixel-identical reset
narrow | 390x549 canvas | 3 silhouettes | margins L/R/T/B 27/27/237/225 px | min gap 25 px | heights 86,87,87 px
PASS resize refit in both directions
mixed-size | 1110x836 canvas | 3 silhouettes | margins L/R/T/B 77/79/214/152 px | min gap 23 px | heights 43,171,470 px
wings-and-tails | 1110x836 canvas | 3 silhouettes | margins L/R/T/B 77/79/350/334 px | min gap 44 px | heights 149,148,149 px
one-creature | 1110x836 canvas | 1 silhouettes | margins L/R/T/B 402/403/202/138 px | min gap - px | heights 496 px
full-pack | 1350x936 canvas | 16 silhouettes | margins L/R/T/B 94/94/441/432 px | min gap 11 px | heights 50,62,42,55,50,63,42,55,50,62,42,55,50,63,42,55 px
full-narrow | 320x455 canvas | 16 silhouettes | margins L/R/T/B 22/22/221/219 px | min gap 2 px | heights 13,15,11,14,13,14,11,14,12,15,11,13,13,15,11,14 px
PASS pack switches, empty state, roster selection and mode round trip
PASS no pack writes or browser errors
```
