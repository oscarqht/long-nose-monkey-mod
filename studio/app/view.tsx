import { useEffect, useRef, useState } from "react";
import * as T from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";
import { Creature, pixels, sampleRotation, surfaceOffsets } from "../src/model";
import { Grid2x2, Sun, Focus, Play, Pause } from "lucide-react";
export default function View({ c }: { c: Creature }) {
  const ref = useRef<HTMLDivElement>(null),
    [mode, set] = useState("Idle"),
    [baby, age] = useState(false),
    [playing, play] = useState(true),
    [grid, toggle] = useState(true),
    [bright, light] = useState(true),
    reset = useRef(() => {}),
    state = useRef({ mode, baby, playing, grid, bright });
  const previous = useRef(c.animations);
  useEffect(() => {
    const changed = c.animations?.find(
      (a) =>
        JSON.stringify(a) !==
        JSON.stringify(previous.current?.find((x) => x.trigger === a.trigger)),
    );
    if (changed) {
      set(changed.trigger[0].toUpperCase() + changed.trigger.slice(1));
      play(true);
    }
    previous.current = c.animations;
  }, [c.animations]);
  const active = c.animations?.find((a) => a.trigger === mode.toLowerCase());
  const actions = [
    "Idle",
    "Walk",
    "Sit",
    ...(c.parts.some((p) => p.motion === "wing") ? ["Fly"] : []),
  ];
  useEffect(() => {
    state.current = {
      mode: actions.includes(mode) ? mode : "Idle",
      baby: baby && c.breed !== "none",
      playing,
      grid,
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
    controls.minDistance = 8;
    controls.maxDistance = 540;
    const size = new ResizeObserver(() => {
      renderer.setSize(el.clientWidth, el.clientHeight);
      camera.aspect = el.clientWidth / el.clientHeight;
      camera.updateProjectionMatrix();
      reset.current();
    });
    size.observe(el);
    const sun = new T.DirectionalLight(0xfff4da, 2),
      floor = new T.GridHelper(320, 40, 0x7c948e, 0x879c99),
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
      const m = new T.Mesh(g, mat),
        parent = c.parts.find((q) => q.id === p.parent);
      m.position.set(...p.at);
      if (parent) m.position.sub(new T.Vector3(...parent.at));
      (nodes.get(p.parent ?? "") ?? root).add(m);
      nodes.set(p.id, m);
    }
    const box = new T.Box3().setFromObject(root),
      center = box.getCenter(new T.Vector3()),
      span = box.getSize(new T.Vector3());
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
    let t = 0,
      last = performance.now();
    renderer.setAnimationLoop((now) => {
      const { mode, baby, playing, bright, grid } = state.current;
      if (playing) t += T.MathUtils.clamp(now - last, 0, 100) * 0.001 * c.tempo;
      last = now;
      floor.visible = grid;
      sun.intensity = bright ? 2 : 0.3;
      const fly = mode === "Fly",
        sit = mode === "Sit",
        scale = baby ? 0.55 : 1;
      root.scale.setScalar(scale);
      shadow.visible = !baby;
      const clip = c.animations?.find((a) => a.trigger === mode.toLowerCase());
      root.position.y = clip
        ? 0
        : scale *
          (fly ? 6 + Math.sin(t * 4) : sit ? -2 : Math.sin(t * 2) * 0.28);
      const swing = (Math.sin(t * 7) * c.swing * Math.PI) / 180;
      for (const p of c.parts) {
        const m = nodes.get(p.id)!;
        m.rotation.set(0, 0, 0);
        if (clip) {
          const track = clip.tracks.find((x) => x.part === p.id);
          if (track) {
            const [x, y, z] = sampleRotation(
              track.frames,
              t / clip.seconds,
            ).map(T.MathUtils.degToRad);
            m.rotation.set(x, y, z, "ZYX");
          }
          continue;
        }
        switch (p.motion) {
          case "head":
            m.rotation.y = Math.sin(t * 1.6) * 0.12;
            break;
          case "tail":
            m.rotation.y = Math.sin(t * 3) * 0.25;
            break;
          case "wing":
            m.rotation.z =
              Math.sign(p.at[0]) *
              (fly ? swing : 0.15 + 0.06 * Math.sin(t * 2));
            break;
          case "leg":
            m.rotation.x = sit
              ? -1.25
              : mode === "Walk"
                ? swing * Math.sign(p.at[0] * p.at[2])
                : 0;
        }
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
      floor.dispose();
      shadow.geometry.dispose();
      shadow.material.dispose();
      renderer.dispose();
      renderer.domElement.remove();
    };
  }, [c]);
  return (
    <section className="viewport">
      <div ref={ref} className="scene" />
      <div className="info">
        <h1>{c.name}</h1>
        <small>
          {c.parts.length} cuboids　/　{c.width} × {c.height} blocks
        </small>
        {active && (
          <p className="clip-name">
            {active.name} ·{" "}
            {active.tracks.every((t) => t.frames.length === 1)
              ? "Held pose"
              : `${+(active.seconds / c.tempo).toFixed(2)}s loop`}{" "}
            · {mode}
          </p>
        )}
      </div>
      <div className="tools panel">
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
            {a}
            {c.animations?.some((x) => x.trigger === a.toLowerCase()) && (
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
