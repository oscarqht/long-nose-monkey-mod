import {
  eventHops,
  hopArc,
  loopTrigger,
  reaction,
  sampleTrack,
} from "../src/engine";
import { rig } from "../src/rig";
import { useEffect, useRef, useState } from "react";
import * as T from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import {
  Creature,
  collision,
  dimensions,
  pixels,
  sampleHop,
  surfaceOffsets,
} from "../src/model";
import {
  Box,
  PersonStanding,
  Grid2x2,
  Sun,
  Focus,
  Play,
  Pause,
} from "lucide-react";
export default function View({
  c,
  cue,
}: {
  c: Creature;
  cue?: { trigger: string };
}) {
  const ref = useRef<HTMLDivElement>(null),
    [mode, set] = useState("Idle"),
    [baby, age] = useState(false),
    [playing, play] = useState(true),
    [hitbox, showHitbox] = useState(false),
    [compare, showPlayer] = useState(false),
    [grid, toggle] = useState(true),
    [bright, light] = useState(true),
    reset = useRef(() => {}),
    state = useRef({ mode, baby, playing, grid, bright, hitbox });
  const restart = useRef(false);
  const previous = useRef(c.animations);
  const movement = c.engine?.movement;
  const motionKey = JSON.stringify([movement, c.engine?.behavior?.treeSeeking]);
  const motion = useRef(motionKey);
  const altitude =
    movement?.type === "fly" || movement?.type === "hover"
      ? (movement.altitude ?? (movement.type === "fly" ? 3 : 1))
      : 0;
  const preview = altitude
    ? "Fly"
    : movement?.type === "climb" || c.engine?.behavior?.treeSeeking
      ? "Climb"
      : movement?.type === "swim" || movement?.type === "amphibious"
        ? "Swim"
        : "Walk";
  const label = (trigger: string) =>
    trigger === "run"
      ? "Fast walk"
      : trigger[0].toUpperCase() + trigger.slice(1);
  useEffect(() => {
    const changed = c.animations?.find(
      (a) =>
        JSON.stringify(a) !==
        JSON.stringify(previous.current?.find((x) => x.trigger === a.trigger)),
    );
    const motionChanged = motionKey !== motion.current;
    if (motionChanged || changed) {
      set(motionChanged ? preview : label(changed!.trigger));
      play(true);
    }
    previous.current = c.animations;
    motion.current = motionKey;
  }, [c.animations, motionKey]);
  useEffect(() => {
    if (cue && c.animations?.some((a) => a.trigger === cue.trigger)) {
      restart.current = true;
      set(label(cue.trigger));
      play(true);
    }
  }, [cue]);
  const trigger = (action: string) =>
    loopTrigger(
      c.animations,
      action === "Fast walk" ? "run" : action.toLowerCase(),
    );
  const previewClip = (action: string) => {
    if (
      c.engine?.movement?.type === "hop_only" &&
      (action === "Walk" || action === "Fast walk")
    )
      return;
    return c.animations?.find((a) => a.trigger === trigger(action));
  };
  const active = previewClip(mode);
  const actions = [
    ...new Set([
      "Idle",
      "Walk",
      "Fast walk",
      "Sit",
      ...(c.animations ?? [])
        .filter(
          (a) =>
            ["airborne", "fly", "swim", "climb"].includes(a.trigger) ||
            reaction(a.trigger),
        )
        .map((a) => label(a.trigger)),
      ...(c.parts.some((p) => p.motion === "wing") ? ["Fly"] : []),
      preview,
    ]),
  ];
  useEffect(() => {
    state.current = {
      mode: actions.includes(mode) ? mode : "Idle",
      baby: baby && c.breed !== "none",
      playing,
      grid,
      hitbox,
      bright,
    };
  });
  useEffect(() => {
    const el = ref.current!,
      scene = new T.Scene(),
      camera = new T.PerspectiveCamera(34, 1, 0.1, 800),
      renderer = new T.WebGLRenderer({ alpha: true, antialias: true }),
      controls = new OrbitControls(camera, renderer.domElement);
    el.append(renderer.domElement);
    renderer.setPixelRatio(Math.min(2, devicePixelRatio));
    controls.enableDamping = true;
    const size = new ResizeObserver(() => {
      renderer.setSize(el.clientWidth, el.clientHeight);
      camera.aspect = el.clientWidth / el.clientHeight;
      camera.updateProjectionMatrix();
      reset.current();
    });
    size.observe(el);
    // Keep the camera in model units; one world block is 16 / scale units.
    const block = 16 / (c.scale ?? 1);
    const divisions = Math.max(40, Math.min(1024, 2 * Math.ceil(120 / block)));
    const sun = new T.DirectionalLight(0xfff4da, 2),
      floor = new T.GridHelper(
        block * divisions,
        divisions,
        0x7c948e,
        0x879c99,
      ),
      root = new T.Group();
    floor.material.transparent = true;
    floor.material.opacity = 0.23;
    sun.position.set(30, 50, 25);
    scene.add(
      sun,
      new T.HemisphereLight(0xffffff, 0xe4cdec, 1.65),
      floor,
      root,
    );
    const shadow = new T.Mesh(
      new T.CircleGeometry(13, 48),
      new T.MeshBasicMaterial({
        color: 0x203338,
        transparent: true,
        opacity: 0.14,
      }),
    );
    shadow.rotation.x = -Math.PI / 2;
    shadow.position.y = 0.05;
    shadow.scale.x = 0.8;
    scene.add(shadow);
    const map = new T.DataTexture(pixels(c), 256, 512);
    map.colorSpace = T.SRGBColorSpace;
    map.needsUpdate = true;
    const { pivots, legs, drop } = rig(c.parts);
    const mat = new T.MeshLambertMaterial({ map }),
      nodes = new Map<string, T.Mesh>();
    for (const [p, offset] of surfaceOffsets(c.parts)) {
      const g = new T.BoxGeometry(...p.size.map((d) => d + 2 * offset)),
        uv = g.attributes.uv;
      for (let i = 0; i < uv.count; i++)
        uv.setXY(
          i,
          (uv.getX(i) * p.size[0]) / 256,
          (p.color * 64 + uv.getY(i) * p.size[1]) / 512,
        );
      const pivot = pivots.get(p.id)!;
      g.translate(p.at[0] - pivot[0], p.at[1] - pivot[1], p.at[2] - pivot[2]);
      const m = new T.Mesh(g, mat);
      m.position.set(...pivot);
      if (p.parent) m.position.sub(new T.Vector3(...pivots.get(p.parent)!));
      (nodes.get(p.parent ?? "") ?? root).add(m);
      nodes.set(p.id, m);
    }
    const arc = hopArc(movement);
    const hops = eventHops(c, arc);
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
    const body = nodes.get(c.parts[0].id)!;
    const rest = body.position.clone(),
      startPosition = rest.clone();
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
    let t = 0,
      last = performance.now();
    renderer.setAnimationLoop((now) => {
      const { mode, baby, playing, bright, grid } = state.current;
      const dt = T.MathUtils.clamp(now - last, 0, 100) * 0.001;
      const fast = mode === "Fast walk";
      if (playing) {
        t += dt * c.tempo;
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
        t = 0;
        if (reaction(trigger(mode))) blend = 1;
        for (const [id, node] of nodes) starts.set(id, node.quaternion.clone());
      }
      if (playing) blend = Math.min(1, blend + dt / 0.24);
      const weight = T.MathUtils.smoothstep(blend, 0, 1);
      last = now;
      floor.visible = grid;
      sun.intensity = bright ? 2 : 0.3;
      const fly = mode === "Fly",
        sit = mode === "Sit",
        scale = baby ? 0.55 : 1;
      root.scale.setScalar(scale);
      shadow.visible = !baby;
      const moving = mode === "Walk" || fast;
      const only = moving && c.engine?.movement?.type === "hop_only";
      const walking = (moving && !only) || mode === "Climb" || mode === "Swim";
      const elapsed = t / c.tempo;
      const action = trigger(mode);
      const jump = hops.get(action);
      const lift =
        block *
        (moving && arc
          ? arc.height(elapsed)
          : fly
            ? altitude
            : mode === "Climb"
              ? elapsed % 1
              : (jump?.height(elapsed) ?? 0));
      physical.visible = state.current.hitbox;
      physical.scale.setScalar(block * scale);
      physical.position.y = T.MathUtils.lerp(startLift, lift, weight);
      const cycle = only ? arc?.phase(elapsed) : undefined;
      const pose = cycle?.trigger ?? (moving && lift > 0 ? "airborne" : action);
      const timed = c.animations?.find(
        (a) =>
          a.trigger === pose &&
          (!cycle || !reaction(a.trigger) || cycle.time * c.tempo < a.seconds),
      );
      let clip =
        timed ??
        c.animations?.find((a) => a.trigger === (only ? "idle" : action));
      const clipTime = cycle && timed ? cycle.time * c.tempo : t;
      if (!cycle && clip && reaction(clip.trigger) && t >= clip.seconds) {
        if (!jump || elapsed >= jump.duration) set("Idle");
        if (!jump) return;
        // A short or fast pose must not cancel a delayed launch or cut off descent.
        clip =
          (lift > 0
            ? c.animations?.find((a) => a.trigger === "airborne")
            : undefined) ?? c.animations?.find((a) => a.trigger === "idle");
      }
      const procedural =
        !clip ||
        (clip.overlay &&
          !clip.hopHeight &&
          !clip.tracks.some((track) => track.offsets));
      const stride = Math.sin(phase);
      const height =
        clip && !procedural
          ? sampleHop(clip, clipTime / clip.seconds)
          : fly
            ? altitude
              ? Math.sin(t * 2) * 0.08
              : 6 + Math.sin(t * 4)
            : sit
              ? -drop
              : walking
                ? (fast ? 0.48 : 0.28) * stride * stride
                : Math.sin(t * 2) * 0.08;
      root.position.y = T.MathUtils.lerp(startY, lift + scale * height, weight);
      const swing = T.MathUtils.degToRad(
        stride * Math.min(85, c.swing * (fast ? 1.3 : 1)),
      );
      for (const p of c.parts) {
        const m = nodes.get(p.id)!;
        m.rotation.set(0, 0, 0);
        const track = clip?.tracks.find((x) => x.part === p.id);
        if (m === body) {
          body.position.copy(rest);
          body.scale.setScalar(1);
        }
        if (clip && track) {
          const pose = sampleTrack(track, clipTime / clip.seconds);
          const [x, y, z] = pose.rotation.map(T.MathUtils.degToRad);
          m.rotation.set(x, y, z, "ZYX");
          if (pose.offset) {
            m.position.x += pose.offset[0];
            m.position.y += pose.offset[1];
            m.position.z += pose.offset[2];
          }
          m.scale.setScalar(pose.scale);
        } else if (!clip || clip.overlay)
          switch (p.motion) {
            case "head":
              m.rotation.y = Math.sin(t * 1.6) * 0.12;
              break;
            case "tail":
              m.rotation.y = mode === "Swim" ? swing : Math.sin(t * 3) * 0.25;
              break;
            case "wing":
              m.rotation.z =
                Math.sign(p.at[0]) *
                (fly ? swing : 0.15 + 0.06 * Math.sin(t * 2));
              break;
            case "leg":
              const leg = legs.get(p.id);
              if (leg)
                m.rotation.x = sit
                  ? T.MathUtils.degToRad(leg.tuck)
                  : walking
                    ? swing * leg.stride
                    : 0;
          }
        // Blend local rotations only; interpolating world centers tears joints apart.
        if (weight < 1) m.quaternion.slerp(starts.get(p.id)!, 1 - weight);
      }
      if (weight < 1) {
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
      size.disconnect();
      controls.dispose();
      nodes.forEach((m) => m.geometry.dispose());
      map.dispose();
      mat.dispose();
      player.children.forEach((piece) => (piece as T.Mesh).geometry.dispose());
      silhouette.dispose();
      outline.dispose();
      floor.dispose();
      shadow.geometry.dispose();
      shadow.material.dispose();
      renderer.dispose();
      renderer.domElement.remove();
    };
  }, [c, compare]);
  const dims = dimensions(
    c,
    (c.scale ?? 1) * (baby && c.breed !== "none" ? 0.55 : 1),
  );
  return (
    <section className="viewport">
      <div ref={ref} className="scene" />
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
      <div className="tools panel">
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
      <div className="play panel">
        <button title="Playback" onClick={() => play(!playing)}>
          {playing ? <Pause /> : <Play />}
        </button>
        {actions.map((a) => (
          <button
            key={a}
            aria-pressed={(actions.includes(mode) ? mode : "Idle") === a}
            onClick={() => set(a)}
          >
            {a.replaceAll("_", " ")}
            {previewClip(a) && (
              <span aria-hidden="true" style={{ color: "var(--accent)" }}>
                ◆
              </span>
            )}
          </button>
        ))}
        {c.breed !== "none" && (
          <button className="age" onClick={() => age(!baby)}>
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
