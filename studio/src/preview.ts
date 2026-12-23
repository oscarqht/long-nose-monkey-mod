import * as T from "three";
import {
  eventHops,
  hopArc,
  loopTrigger,
  reaction,
  sampleTrack,
} from "./engine";
import {
  Creature,
  modelForAge,
  pixels,
  sampleHop,
  surfaceOffsets,
} from "./model";
import { rig } from "./rig";
import { collarDyes, redDye, textureRow } from "./collar";

export const BABY_PREVIEW_SCALE = 0.55;

export function previewMovement(c: Creature) {
  const movement = c.engine?.movement;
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
  return { altitude, preview };
}

export const previewLabel = (trigger: string) =>
  trigger === "run" ? "Fast walk" : trigger[0].toUpperCase() + trigger.slice(1);

export const previewTrigger = (c: Creature, action: string) =>
  loopTrigger(
    c.animations,
    action === "Fast walk" ? "run" : action.toLowerCase(),
  );

export const previewClip = (c: Creature, action: string) => {
  if (
    c.engine?.movement?.type === "hop_only" &&
    (action === "Walk" || action === "Fast walk")
  )
    return;
  const trigger = previewTrigger(c, action);
  return c.animations?.find((a) => a.trigger === trigger);
};

function creatureActions(c: Creature) {
  const { preview } = previewMovement(c);
  return [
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
        .map((a) => previewLabel(a.trigger)),
      ...(c.parts.some((p) => p.motion === "wing") ? ["Fly"] : []),
      preview,
    ]),
  ];
}

// Match the actions Single can play, not the display names of authored clips.
export function previewActions(creatures: Creature[]) {
  const [first, ...others] = creatures.map(creatureActions);
  return (
    first?.filter((action) => others.every((list) => list.includes(action))) ??
    []
  );
}

// Mesh vertices and pivots stay in authored pixels in both preview modes.
export function creatureModel(c: Creature) {
  const root = new T.Group();
  const map = new T.DataTexture(pixels(c, collarDyes[redDye][1]), 256, 512);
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
        (textureRow(p) * 64 + uv.getY(i) * p.size[1]) / 512,
      );
    const pivot = pivots.get(p.id)!;
    g.translate(p.at[0] - pivot[0], p.at[1] - pivot[1], p.at[2] - pivot[2]);
    const m = new T.Mesh(g, mat);
    m.position.set(...pivot);
    if (p.parent) m.position.sub(new T.Vector3(...pivots.get(p.parent)!));
    (nodes.get(p.parent ?? "") ?? root).add(m);
    nodes.set(p.id, m);
  }
  const body = nodes.get(c.parts[0].id)!;
  const rest = body.position.clone();
  const { altitude } = previewMovement(c);
  const arc = hopArc(c.engine?.movement);
  const hops = eventHops(c, arc);
  const block = 16 / (c.scale ?? 1);

  // Sample in model pixels. The caller owns the root placement and scale.
  function pose(mode: string, elapsed: number, phase?: number) {
    const t = elapsed * c.tempo;
    const fast = mode === "Fast walk";
    const fly = mode === "Fly",
      sit = mode === "Sit";
    const moving = mode === "Walk" || fast;
    const only = moving && c.engine?.movement?.type === "hop_only";
    const walking = (moving && !only) || mode === "Climb" || mode === "Swim";
    const action = previewTrigger(c, mode);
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
    const cycle = only ? arc?.phase(elapsed) : undefined;
    const poseTrigger =
      cycle?.trigger ?? (moving && lift > 0 ? "airborne" : action);
    const timed = c.animations?.find(
      (a) =>
        a.trigger === poseTrigger &&
        (!cycle || !reaction(a.trigger) || cycle.time * c.tempo < a.seconds),
    );
    let clip =
      timed ??
      c.animations?.find((a) => a.trigger === (only ? "idle" : action));
    const clipTime = cycle && timed ? cycle.time * c.tempo : t;
    if (!cycle && clip && reaction(clip.trigger) && t >= clip.seconds) {
      if (!jump || elapsed >= jump.duration) return;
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
    const stride = Math.sin(phase ?? t * 7 * (fast ? 1.45 : 1));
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
    }
    return { height, lift };
  }
  return {
    root,
    nodes,
    body,
    rest,
    hops,
    pose,
    dispose() {
      nodes.forEach((m) => m.geometry.dispose());
      map.dispose();
      mat.dispose();
    },
  };
}

export function groundShadow() {
  const shadow = new T.Mesh(
    new T.CircleGeometry(1, 48),
    new T.MeshBasicMaterial({
      color: 0x203338,
      transparent: true,
      opacity: 0.14,
    }),
  );
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.y = 0.05;
  shadow.scale.set(13 * 0.8, 13, 1);
  return shadow;
}

export function packLineup(creatures: Creature[]) {
  const group = new T.Group();
  const bounds = new T.Box3();
  const slots = creatures.flatMap((creature) => [
    makeSlot(creature, false),
    makeSlot(modelForAge(creature, true), true),
  ]);
  function makeSlot(c: Creature, baby: boolean) {
    const model = creatureModel(c);
    const { root } = model;
    const baseScale = c.scale ?? 1;
    // One shared block is 16 pixels; preserve both creature scale and age scale.
    root.scale.setScalar(baseScale * (baby ? BABY_PREVIEW_SCALE : 1));
    const rest = new T.Box3().setFromObject(root);
    const span = rest.getSize(new T.Vector3());
    const center = rest.getCenter(new T.Vector3());
    const gap = Math.max(span.x, span.y * 0.5) * 0.22;
    const origin = new T.Vector3(0, -rest.min.y, -center.z);
    const shadow = groundShadow();
    shadow.position.y = 0.001 * span.y;
    shadow.scale.set(span.x / 2, span.z / 2, 1);
    group.add(root, shadow);
    return {
      c,
      baby,
      baseScale,
      model,
      rest,
      range: rest.clone(),
      origin,
      center,
      gap,
      shadow,
    };
  }

  // Keep the feet and shadow anchored to the resting model, even mid-jump.
  function layout() {
    bounds.makeEmpty();
    let cursor = 0;
    for (const [i, { baby, origin, range, gap }] of slots.entries()) {
      // Leave extra space between pairs.
      if (i) cursor += Math.max(slots[i - 1].gap, gap) * (baby ? 1 : 1.8);
      origin.x = cursor - range.min.x;
      cursor = origin.x + range.max.x;
    }
    for (const { origin, range, center, shadow } of slots) {
      origin.x -= cursor / 2;
      shadow.position.x = origin.x + center.x;
      bounds.union(range.clone().translate(origin));
    }
  }
  layout();
  for (const { model, origin } of slots) model.root.position.copy(origin);

  const box = new T.Box3();
  let previous = "";
  function animate(mode: string, elapsed: number) {
    let changed = previous !== mode,
      finished = true;
    for (const { c, baseScale, model, range, rest, gap } of slots) {
      const { root } = model;
      // Reserve a cycle up front so a swinging limb doesn't shuffle the row.
      // Check actual frames too: timed keys and physical hops can fall between samples.
      function sample(time: number) {
        const active = model.pose(mode, time);
        const pose = active ?? model.pose("Idle", time)!;
        // Physical movement stays in blocks; only the model's motion is age-scaled.
        root.position.set(
          0,
          pose.lift * baseScale + pose.height * root.scale.y,
          0,
        );
        box.setFromObject(root);
        if (!range.containsBox(box)) {
          // A little slack prevents subpixel changes from continually refitting the camera.
          range.union(box.expandByScalar(gap * 0.05));
          changed = true;
        }
        return active;
      }
      if (previous !== mode) {
        range.copy(rest).expandByScalar(gap * 0.05);
        const duration = (previewClip(c, mode)?.seconds ?? Math.PI) / c.tempo;
        for (let i = 0; i < 32; i++) sample((i / 32) * duration);
      }
      if (sample(elapsed)) finished = false;
    }
    previous = mode;
    if (changed) layout();
    for (const { model, origin } of slots) model.root.position.add(origin);
    return { changed, finished };
  }
  return {
    group,
    bounds,
    animate,
    dispose() {
      for (const { model, shadow } of slots) {
        model.dispose();
        shadow.geometry.dispose();
        shadow.material.dispose();
      }
    },
  };
}

// Keep equal sizes equal on screen. The slight downward angle reveals depth
// without projecting a long tail into the next creature's horizontal space.
export function framePack(
  camera: T.OrthographicCamera,
  bounds: T.Box3,
  width: number,
  height: number,
) {
  const center = bounds.getCenter(new T.Vector3());
  const span = bounds.getSize(new T.Vector3());
  const distance = span.length() * 4;
  camera.position
    .set(0, 0.25, 1)
    .normalize()
    .multiplyScalar(distance)
    .add(center);
  camera.lookAt(center);
  camera.updateMatrixWorld();
  const projected = bounds
    .clone()
    .applyMatrix4(camera.matrixWorldInverse)
    .getSize(new T.Vector3());
  // Leave room for the viewer header, which wraps on narrow screens.
  const padding = Math.min(height * 0.32, width < 680 ? 145 : 96);
  const unitsPerPixel = Math.max(
    projected.x / (0.86 * width),
    projected.y / Math.min(height * 0.8, height - 2 * padding),
  );
  camera.right = (width * unitsPerPixel) / 2;
  camera.left = -camera.right;
  camera.top = (height * unitsPerPixel) / 2;
  camera.bottom = -camera.top;
  camera.near = 0;
  camera.far = distance * 2;
  camera.zoom = 1;
  camera.updateProjectionMatrix();
  return center;
}
