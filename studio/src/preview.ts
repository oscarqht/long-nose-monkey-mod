import * as T from "three";
import { Creature, pixels, surfaceOffsets } from "./model";
import { rig } from "./rig";

// Mesh vertices and pivots stay in authored pixels in both preview modes.
export function creatureModel(c: Creature) {
  const root = new T.Group();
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
  return {
    root,
    nodes,
    legs,
    drop,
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
  const models = creatures.map(creatureModel);
  const group = new T.Group();
  const bounds = new T.Box3();
  let cursor = 0,
    previousGap = 0;
  const shadows = models.map(({ root }, i) => {
    // One shared block is 16 pixels. Only the model's own scale applies.
    root.scale.setScalar(creatures[i].scale ?? 1);
    const box = new T.Box3().setFromObject(root);
    const span = box.getSize(new T.Vector3());
    const center = box.getCenter(new T.Vector3());
    const gap = Math.max(span.x, span.y * 0.5) * 0.22;
    if (i) cursor += Math.max(previousGap, gap);
    root.position.set(cursor - box.min.x, -box.min.y, -center.z);
    bounds.union(box.translate(root.position));
    const shadow = groundShadow();
    shadow.position.set(cursor + span.x / 2, 0.001 * span.y, 0);
    shadow.scale.set(span.x / 2, span.z / 2, 1);
    group.add(root, shadow);
    cursor += span.x;
    previousGap = gap;
    return shadow;
  });
  group.position.x = -cursor / 2;
  bounds.translate(group.position);
  return {
    group,
    bounds,
    dispose() {
      models.forEach((model) => model.dispose());
      for (const shadow of shadows) {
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
