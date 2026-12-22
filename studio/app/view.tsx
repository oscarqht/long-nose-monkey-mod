import { reaction } from "../src/engine";
import {
  BABY_PREVIEW_SCALE,
  previewActions,
  previewClip,
  previewLabel,
  previewMovement,
  previewTrigger,
  creatureModel,
  framePack,
  groundShadow,
  packLineup,
} from "../src/preview";
import type { SharedPack } from "../src/packs";
import { useEffect, useMemo, useRef, useState } from "react";
import * as T from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import { Creature, collision, dimensions, modelForAge } from "../src/model";
import {
  Box,
  Boxes,
  PersonStanding,
  Grid2x2,
  Sun,
  Focus,
  Play,
  Pause,
} from "lucide-react";
export default function View({
  c: creature,
  cue,
  baby = false,
  onAgeChange,
  pack,
  onPackChange,
}: {
  pack?: SharedPack;
  onPackChange?: (active: boolean) => void;
  c: Creature;
  baby?: boolean;
  onAgeChange?: (baby: boolean) => void;
  cue?: { trigger: string };
}) {
  const c = useMemo(
    () => modelForAge(creature, baby && !pack),
    [creature, baby, pack],
  );
  const ref = useRef<HTMLDivElement>(null),
    [mode, set] = useState("Idle"),
    [playing, play] = useState(true),
    [packMode, setPackMode] = useState("Idle"),
    [packPlaying, playPack] = useState(false),
    packLoop = useRef<(playing: boolean) => void>(() => {}),
    [hitbox, showHitbox] = useState(false),
    [compare, showPlayer] = useState(false),
    [grid, toggle] = useState(true),
    [bright, light] = useState(true),
    reset = useRef(() => {}),
    redraw = useRef(() => {}),
    state = useRef({ mode, baby, playing, grid, bright, hitbox });
  const restart = useRef(false);
  const previous = useRef(c.animations);
  const movement = c.engine?.movement;
  const motionKey = JSON.stringify([movement, c.engine?.behavior?.treeSeeking]);
  const motion = useRef(motionKey);
  const { altitude, preview } = previewMovement(c);
  useEffect(() => {
    const changed = c.animations?.find(
      (a) =>
        JSON.stringify(a) !==
        JSON.stringify(previous.current?.find((x) => x.trigger === a.trigger)),
    );
    const motionChanged = motionKey !== motion.current;
    if (motionChanged || changed) {
      set(motionChanged ? preview : previewLabel(changed!.trigger));
      play(true);
    }
    previous.current = c.animations;
    motion.current = motionKey;
  }, [c.animations, motionKey]);
  useEffect(() => {
    if (cue && c.animations?.some((a) => a.trigger === cue.trigger)) {
      restart.current = true;
      set(previewLabel(cue.trigger));
      play(true);
    }
  }, [cue]);
  const active = previewClip(c, mode);
  const creatures = pack?.creatures ?? [c];
  const actions = previewActions(creatures);
  const requested = pack ? packMode : mode;
  const selected = actions.includes(requested) ? requested : "Idle";
  const isPlaying = pack ? packPlaying : playing;
  useEffect(() => {
    state.current = {
      mode: selected,
      baby: baby && !pack,
      playing,
      grid,
      hitbox,
      bright,
    };
  });
  useEffect(() => {
    redraw.current();
  }, [bright, grid]);
  useEffect(() => {
    const el = ref.current!,
      scene = new T.Scene(),
      lineup = pack && packLineup(pack.creatures),
      camera = lineup
        ? new T.OrthographicCamera()
        : new T.PerspectiveCamera(34, 1, 0.1, 800),
      renderer = new T.WebGLRenderer({ alpha: true, antialias: true }),
      controls = new OrbitControls(camera, renderer.domElement);
    el.append(renderer.domElement);
    renderer.setPixelRatio(Math.min(2, devicePixelRatio));
    const size = new ResizeObserver(() => {
      if (!el.clientWidth || !el.clientHeight) return;
      renderer.setSize(el.clientWidth, el.clientHeight);
      if (camera instanceof T.PerspectiveCamera) {
        camera.aspect = el.clientWidth / el.clientHeight;
        camera.updateProjectionMatrix();
      }
      reset.current();
    });
    size.observe(el);
    // Single works in unscaled model pixels; Pack applies scale to each root.
    const block = lineup ? 16 : 16 / (c.scale ?? 1);
    const extent = lineup
      ? lineup.bounds.getSize(new T.Vector3()).length() * 2
      : 120;
    const divisions = Math.max(
      40,
      Math.min(lineup ? 256 : 1024, 2 * Math.ceil(extent / block)),
    );
    // Thin the pack grid in whole blocks for very large lineups.
    const step = lineup
      ? Math.ceil((extent * 2) / (block * divisions)) * block
      : block;
    const sun = new T.DirectionalLight(0xfff4da, 2),
      floor = new T.GridHelper(step * divisions, divisions, 0x7c948e, 0x879c99);
    floor.material.transparent = true;
    floor.material.opacity = 0.23;
    sun.position.set(30, 50, 25);
    scene.add(sun, new T.HemisphereLight(0xffffff, 0xe4cdec, 1.65), floor);
    const dispose = () => {
      size.disconnect();
      controls.dispose();
      floor.dispose();
      renderer.dispose();
      renderer.domElement.remove();
    };
    if (lineup && camera instanceof T.OrthographicCamera) {
      scene.add(lineup.group);
      controls.zoomToCursor = true;
      let autoFrame = true;
      const manual = () => {
        autoFrame = false;
      };
      controls.addEventListener("start", manual);
      const draw = () => {
        floor.visible = state.current.grid;
        sun.intensity = state.current.bright ? 2 : 0.3;
        renderer.render(scene, camera);
      };
      redraw.current = draw;
      controls.addEventListener("change", draw);
      reset.current = () => {
        autoFrame = true;
        controls.target.copy(
          framePack(camera, lineup.bounds, el.clientWidth, el.clientHeight),
        );
        controls.update();
        draw();
      };
      // One clock starts every creature together. Paused packs only draw on interaction.
      let action = "",
        elapsed = 0;
      packLoop.current = (playing) => {
        if (!playing) {
          renderer.setAnimationLoop(null);
          return;
        }
        let last = performance.now();
        renderer.setAnimationLoop((now) => {
          const { mode } = state.current;
          if (mode !== action || restart.current) {
            restart.current = false;
            action = mode;
            elapsed = 0;
          } else elapsed += T.MathUtils.clamp(now - last, 0, 100) * 0.001;
          last = now;
          const { changed, finished } = lineup.animate(action, elapsed);
          if (finished) setPackMode("Idle");
          if (changed && autoFrame) reset.current();
          else draw();
        });
      };
      return () => {
        renderer.setAnimationLoop(null);
        packLoop.current = () => {};
        redraw.current = () => {};
        controls.removeEventListener("start", manual);
        controls.removeEventListener("change", draw);
        lineup.dispose();
        dispose();
      };
    }
    controls.enableDamping = true;
    const model = creatureModel(c);
    const { root, nodes, body, rest, hops } = model;
    const shadow = groundShadow();
    scene.add(root, shadow);
    const { width, height: bodyHeight } = collision(c);
    // Keep this outside the animated hierarchy: offsets and joint scale are visual only.
    const outline = new T.Box3Helper(
      new T.Box3(
        new T.Vector3(-width / 2, 0, -width / 2),
        new T.Vector3(width / 2, bodyHeight, width / 2),
      ),
      0x13bfb2,
    );
    const physical = new T.Group();
    physical.add(outline);
    scene.add(physical);
    const startPosition = rest.clone();
    let startScale = 1;
    const box = new T.Box3().setFromObject(root);
    const bounds = box.clone();
    for (const clip of c.animations ?? []) {
      const track = clip.tracks.find((t) => t.part === c.parts[0].id);
      if (!track?.offsets && !track?.scales) continue;
      for (let i = 0; i < track.frames.length; i++) {
        for (const edge of [bounds.min, bounds.max]) {
          const point = edge
            .clone()
            .sub(rest)
            .multiplyScalar(track.scales?.[i] ?? 1)
            .add(rest);
          if (track.offsets) point.add(new T.Vector3(...track.offsets[i]));
          box.expandByPoint(point);
        }
      }
    }
    // The authored body can extend beyond the mesh. Frame both at rest and at cruise.
    for (const edge of [outline.box.min, outline.box.max])
      box.expandByPoint(edge.clone().multiplyScalar(block));
    box.max.y += Math.max(
      block *
        (movement && "jumpHeight" in movement
          ? movement.jumpHeight
          : altitude || (preview === "Climb" ? 1 : 0)),
      ...(c.animations ?? []).map(
        (a) => (a.hopHeight ?? 0) + block * (hops.get(a.trigger)?.peak ?? 0),
      ),
    );
    const player = new T.Group();
    const silhouette = new T.MeshBasicMaterial({
      color: 0x648b90,
      transparent: true,
      opacity: 0.7,
    });
    if (compare) {
      for (const [w, h, d, y] of [
        [0.46, 0.46, 0.46, 1.57],
        [0.6, 0.68, 0.32, 1],
        [0.4, 0.66, 0.29, 0.33],
      ]) {
        const piece = new T.Mesh(new T.BoxGeometry(w, h, d), silhouette);
        piece.position.y = y;
        player.add(piece);
      }
      player.scale.setScalar(block);
      player.position.set(
        box.min.x - Math.max(block * 0.6, (box.max.x - box.min.x) * 0.15),
        0,
        (box.min.z + box.max.z) / 2,
      );
      scene.add(player);
      box.expandByObject(player);
    }
    const center = box.getCenter(new T.Vector3()),
      span = box.getSize(new T.Vector3());
    controls.minDistance = 0.2;
    controls.maxDistance = Math.max(540, span.length() * 12);
    camera.far = controls.maxDistance * 2;
    // A fixed close-up near plane loses the 1/64-unit surface gaps at
    // normal viewing distances. Scale depth precision with orbit zoom.
    controls.addEventListener("change", () => {
      camera.near = Math.max(0.01, controls.getDistance() / 20);
      camera.updateProjectionMatrix();
    });
    reset.current = () => {
      controls.target.copy(center);
      camera.position
        .copy(center)
        .add(
          new T.Vector3(0.65, 0.34, 1)
            .normalize()
            .multiplyScalar(
              Math.max(span.y, span.x * 0.86, span.z * 0.86) *
                2.68 *
                Math.max(1, (0.91 * el.clientHeight) / el.clientWidth),
            ),
        );
      controls.update();
    };
    reset.current();
    const starts = new Map<string, T.Quaternion>();
    let previousMode = "",
      blend = 1,
      startY = 0,
      startLift = 0,
      phase = 0;
    let elapsed = 0,
      last = performance.now();
    renderer.setAnimationLoop((now) => {
      const { mode, baby, playing, bright, grid } = state.current;
      const dt = T.MathUtils.clamp(now - last, 0, 100) * 0.001;
      const fast = mode === "Fast walk";
      if (playing) {
        elapsed += dt;
        phase += dt * c.tempo * 7 * (fast ? 1.45 : 1);
      }
      if (mode !== previousMode || restart.current) {
        restart.current = false;
        blend = previousMode && playing ? 0 : 1;
        previousMode = mode;
        startY = root.position.y;
        startLift = physical.position.y;
        startPosition.copy(body.position);
        startScale = body.scale.x;
        elapsed = 0;
        if (reaction(previewTrigger(c, mode))) blend = 1;
        for (const [id, node] of nodes) starts.set(id, node.quaternion.clone());
      }
      if (playing) blend = Math.min(1, blend + dt / 0.24);
      const weight = T.MathUtils.smoothstep(blend, 0, 1);
      last = now;
      floor.visible = grid;
      sun.intensity = bright ? 2 : 0.3;
      const scale = baby ? BABY_PREVIEW_SCALE : 1;
      root.scale.setScalar(scale);
      shadow.visible = !baby;
      const pose = model.pose(mode, elapsed, phase);
      if (!pose) {
        set("Idle");
        return;
      }
      physical.visible = state.current.hitbox;
      physical.scale.setScalar(block * scale);
      physical.position.y = T.MathUtils.lerp(startLift, pose.lift, weight);
      root.position.y = T.MathUtils.lerp(
        startY,
        pose.lift + scale * pose.height,
        weight,
      );
      if (weight < 1) {
        // Blend local rotations only; interpolating world centers tears joints apart.
        for (const [id, node] of nodes)
          node.quaternion.slerp(starts.get(id)!, 1 - weight);
        body.position.lerp(startPosition, 1 - weight);
        body.scale.setScalar(
          T.MathUtils.lerp(startScale, body.scale.x, weight),
        );
      }
      controls.update();
      renderer.render(scene, camera);
    });
    return () => {
      renderer.setAnimationLoop(null);
      model.dispose();
      player.children.forEach((piece) => (piece as T.Mesh).geometry.dispose());
      silhouette.dispose();
      outline.dispose();
      shadow.geometry.dispose();
      shadow.material.dispose();
      dispose();
    };
  }, [c, compare, pack]);
  useEffect(() => {
    if (pack) packLoop.current(packPlaying);
    else {
      setPackMode("Idle");
      playPack(false);
    }
  }, [pack, packPlaying]);
  const dims = dimensions(
    c,
    (c.scale ?? 1) * (baby && !pack ? BABY_PREVIEW_SCALE : 1),
  );
  return (
    <section className={pack ? "viewport packView" : "viewport"}>
      <div ref={ref} className="scene" />
      {onPackChange && (
        <div className="viewMode panel" role="group" aria-label="Preview mode">
          <button aria-pressed={!pack} onClick={() => onPackChange(false)}>
            <Box /> Single
          </button>
          <button aria-pressed={!!pack} onClick={() => onPackChange(true)}>
            <Boxes /> Pack
          </button>
        </div>
      )}
      {pack ? (
        <div className="info">
          <h1 title={pack.name}>{pack.name}</h1>
          <small>
            {pack.creatures.length}{" "}
            {pack.creatures.length === 1 ? "creature" : "creatures"} · True
            scale
          </small>
        </div>
      ) : (
        <div className="info">
          <h1>{c.name}</h1>
          <small>
            {c.parts.length} cuboids　/　
            {[dims.width, dims.height, dims.length]
              .map((n) => +n.toFixed(3))
              .join(" × ")}{" "}
            blocks (W/H/L)
          </small>
          {mode === "Fly" && (
            <p className="clip-name">
              {altitude
                ? `${movement?.type === "hover" ? "Hover" : "Fly"} · ${altitude} blocks`
                : "Wing preview only"}
            </p>
          )}
          {movement &&
            "jumpHeight" in movement &&
            (mode === "Walk" || mode === "Fast walk") && (
              <p className="clip-name">
                {movement.type === "hop_only" ? "Hop only" : "Walk + hop"} ·{" "}
                {movement.jumpHeight} blocks
              </p>
            )}
          {active && (
            <p className="clip-name">
              {active.name} ·{" "}
              {reaction(active.trigger)
                ? "One shot"
                : !active.hopHeight &&
                    active.tracks.every((t) => t.frames.length === 1)
                  ? "Held pose"
                  : `${+(active.seconds / c.tempo).toFixed(2)}s loop`}{" "}
              · {mode.replaceAll("_", " ")}
            </p>
          )}
        </div>
      )}
      <div className="tools panel">
        {!pack && (
          <>
            <button
              title="Compare with a 1.8-block player"
              aria-pressed={compare}
              onClick={() => showPlayer(!compare)}
            >
              <PersonStanding />
            </button>
            <button
              title="Show collision box"
              aria-pressed={hitbox}
              onClick={() => showHitbox(!hitbox)}
            >
              <Box />
            </button>
          </>
        )}
        <button title="Reset camera" onClick={() => reset.current()}>
          <Focus />
        </button>
        <button
          title="Lighting"
          aria-pressed={bright}
          onClick={() => light(!bright)}
        >
          <Sun />
        </button>
        <button
          title="Ground grid"
          aria-pressed={grid}
          onClick={() => toggle(!grid)}
        >
          <Grid2x2 />
        </button>
      </div>
      <div
        className="play panel"
        role="group"
        aria-label={pack ? "Shared animations" : "Animations"}
      >
        <button
          title="Playback"
          aria-label={isPlaying ? "Pause" : "Play"}
          onClick={() => (pack ? playPack(!packPlaying) : play(!playing))}
        >
          {isPlaying ? <Pause /> : <Play />}
        </button>
        {actions.map((a) => (
          <button
            key={a}
            aria-pressed={selected === a}
            onClick={() => {
              if (!pack) return set(a);
              restart.current = true;
              setPackMode(a);
              playPack(true);
            }}
          >
            {a.replaceAll("_", " ")}
            {creatures.every((x) => previewClip(x, a)) && (
              <span aria-hidden="true" style={{ color: "var(--accent)" }}>
                ◆
              </span>
            )}
          </button>
        ))}
        {!pack && onAgeChange && (
          <button className="age" onClick={() => onAgeChange(!baby)}>
            {baby ? "Baby" : "Adult"} ↕
          </button>
        )}
      </div>
      <small className="hint">
        Drag to orbit　 ·　 Right-drag to pan　 ·　 Scroll to zoom
      </small>
    </section>
  );
}
