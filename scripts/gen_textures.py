#!/usr/bin/env python3
"""Generate every PNG asset of the Long-Nose Monkey mod from code (stdlib only).

Outputs (relative to the repository root):
  src/main/resources/assets/longnosemonkey/textures/entity/long_nose_monkey.png        64x64 mob skin
  src/main/resources/assets/longnosemonkey/textures/entity/long_nose_monkey_collar.png 64x64 collar overlay (white, tinted by dye)
  src/main/resources/assets/longnosemonkey/textures/item/long_nose_monkey_spawn_egg.png 16x16 spawn egg
  src/main/resources/assets/longnosemonkey/icon.png                                    64x64 mod icon
  docs/previews/*.png                                                                  enlarged previews

The UV layout must match LongNoseMonkeyModel.createBodyLayer() (Java). Each box uses the
vanilla cube layout for a box of size (w, h, d) at texture offset (u, v):
  top    = (u+d,     v,   w, d)   front edge is the BOTTOM row
  bottom = (u+d+w,   v,   w, d)   front edge is the BOTTOM row
  west   = (u,       v+d, d, h)   front edge is the RIGHT column
  front  = (u+d,     v+d, w, h)
  east   = (u+d+w,   v+d, d, h)   front edge is the LEFT column
  back   = (u+2d+w,  v+d, w, h)
Colours were sampled from the user's reference picture of a proboscis monkey.
"""

from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from pngkit import Image, checkerboard, hash_noise, mix, rgb, shade  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/longnosemonkey"
PREVIEWS = ROOT / "docs/previews"

# --- palette (sampled from the reference image) -------------------------------------------
HAIR = rgb("#93431a")        # rusty orange-red crown
HAIR_DARK = rgb("#7a3512")
ORANGE = rgb("#c8662a")      # back / shoulders
ORANGE_LIGHT = rgb("#de7b33")
ORANGE_DARK = rgb("#a4521f")
CREAM = rgb("#e2bd93")       # face, chest, belly
CREAM_LIGHT = rgb("#f0d5b0")
CREAM_DARK = rgb("#c9a179")
NOSE = rgb("#f08a5c")        # salmon-orange proboscis
NOSE_LIGHT = rgb("#fba478")
NOSE_DARK = rgb("#d46a40")
NOSTRIL = rgb("#8e3b22")
GREY = rgb("#8f776a")        # limbs
GREY_LIGHT = rgb("#a58c7d")
GREY_DARK = rgb("#6b5a50")
PALM = rgb("#4a3b34")
RUMP = rgb("#cfc3b6")        # pale rump
EYE = rgb("#1c1210")
EYE_SHINE = rgb("#5a4038")
MOUTH = rgb("#7c3826")


class Box:
    """UV helper for one cube of the model."""

    def __init__(self, u: int, v: int, w: int, h: int, d: int):
        self.u, self.v, self.w, self.h, self.d = u, v, w, h, d

    def rects(self) -> dict[str, tuple[int, int, int, int]]:
        u, v, w, h, d = self.u, self.v, self.w, self.h, self.d
        return {
            "top": (u + d, v, w, d),
            "bottom": (u + d + w, v, w, d),
            "west": (u, v + d, d, h),
            "front": (u + d, v + d, w, h),
            "east": (u + d + w, v + d, d, h),
            "back": (u + 2 * d + w, v + d, w, h),
        }


# Must mirror LongNoseMonkeyModel (texOffs + box size).
HEAD = Box(0, 0, 7, 7, 6)
NOSE_BRIDGE = Box(26, 0, 2, 2, 2)
NOSE_BULB = Box(34, 0, 3, 4, 3)
BODY = Box(0, 14, 8, 7, 11)
ARM = Box(0, 33, 3, 12, 3)
LEG = Box(12, 33, 3, 8, 3)
TAIL = Box(24, 33, 2, 9, 2)
TAIL_TIP = Box(32, 33, 2, 7, 2)
ALL_BOXES = {
    "head": HEAD, "nose": NOSE_BRIDGE, "nose_tip": NOSE_BULB, "body": BODY,
    "arm": ARM, "hind_leg": LEG, "tail": TAIL, "tail_tip": TAIL_TIP,
}
COLLAR_DEPTH = 2  # how many pixels of the body's front edge form the collar band


def textured(img: Image, rect, base, seed: int, amount: int = 1) -> None:
    """Fill a rectangle with a fur-like deterministic noise around a base colour."""
    x0, y0, w, h = rect
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            n = hash_noise(x, y, seed)
            img.set(x, y, shade(base, n * 6 * amount))


def vgradient(img: Image, rect, top, bottom, seed: int, split: float | None = None) -> None:
    """Vertical blend from `top` to `bottom` colour (hard split if `split` is given)."""
    x0, y0, w, h = rect
    for j in range(h):
        t = j / max(1, h - 1)
        if split is not None:
            c = top if t < split else bottom
        else:
            c = mix(top, bottom, t)
        for x in range(x0, x0 + w):
            img.set(x, y0 + j, shade(c, hash_noise(x, y0 + j, seed) * 5))


def paint_head(img: Image) -> None:
    r = HEAD.rects()
    textured(img, r["top"], HAIR, 11)
    # darker parting line across the crown
    x, y, w, h = r["top"]
    for i in range(w):
        img.set(x + i, y + 1, shade(HAIR_DARK, hash_noise(i, 1, 3) * 4))
    textured(img, r["bottom"], CREAM_DARK, 12)
    textured(img, r["back"], HAIR, 13)
    # sides: rusty fur on top / back, cream cheeks toward the face
    for side, front_col in (("west", lambda x0, w: x0 + w - 1), ("east", lambda x0, w: x0)):
        x0, y0, w, h = r[side]
        for j in range(h):
            for i in range(w):
                xx, yy = x0 + i, y0 + j
                dist_front = abs(xx - front_col(x0, w))
                cheek = j >= 2 and dist_front <= 2 + (j - 2) // 2
                base = CREAM if cheek else (HAIR if j < 3 else ORANGE_DARK)
                img.set(xx, yy, shade(base, hash_noise(xx, yy, 14) * 5))
    # face (7 x 7): crown, cream mask, eyes, mouth hidden under the nose
    x0, y0, w, h = r["front"]
    for j in range(h):
        for i in range(w):
            xx, yy = x0 + i, y0 + j
            if j <= 1:
                c = HAIR if j == 0 else HAIR_DARK
            elif i in (0, w - 1) and j <= 3:
                c = ORANGE_DARK  # fur framing the face
            else:
                c = CREAM_LIGHT if j == 2 else CREAM
            img.set(xx, yy, shade(c, hash_noise(xx, yy, 15) * 3))
    # eyes: deep-set, with a dark brow above
    for ex in (1, 5):
        img.set(x0 + ex, y0 + 2, CREAM_DARK)
        img.set(x0 + ex, y0 + 3, EYE)
    img.set(x0 + 2, y0 + 3, EYE_SHINE)
    img.set(x0 + 4, y0 + 3, EYE_SHINE)
    # pinkish muzzle + mouth line (mostly covered by the nose)
    img.fill_rect(x0 + 2, y0 + 5, 3, 1, mix(CREAM, NOSE, 0.35))
    img.fill_rect(x0 + 2, y0 + 6, 3, 1, MOUTH)


def paint_nose(img: Image) -> None:
    for name, rect in NOSE_BRIDGE.rects().items():
        textured(img, rect, NOSE_DARK if name == "bottom" else NOSE, 21)
    r = NOSE_BULB.rects()
    for name, rect in r.items():
        base = {"top": NOSE_LIGHT, "bottom": NOSE_DARK}.get(name, NOSE)
        vgradient(img, rect, NOSE_LIGHT if name != "bottom" else base, base if name in ("top", "bottom") else NOSE_DARK, 22)
    # nostrils on the underside, near the front edge
    x, y, w, h = r["bottom"]
    img.set(x, y + h - 1, NOSTRIL)
    img.set(x + w - 1, y + h - 1, NOSTRIL)
    # a highlight on the front of the bulb
    x, y, w, h = r["front"]
    img.set(x + 1, y + 1, shade(NOSE_LIGHT, 18))


def paint_body(img: Image) -> None:
    r = BODY.rects()
    textured(img, r["top"], ORANGE, 31)
    x, y, w, h = r["top"]
    # darker dorsal stripe and pale rump toward the back edge (top row)
    for j in range(h):
        img.set(x + w // 2 - 1, y + j, shade(ORANGE_DARK, hash_noise(1, j, 32) * 4))
        img.set(x + w // 2, y + j, shade(ORANGE_DARK, hash_noise(2, j, 32) * 4))
    for j in range(2):
        for i in range(w):
            img.set(x + i, y + j, shade(mix(RUMP, ORANGE, 0.35 * j), hash_noise(i, j, 33) * 4))
    textured(img, r["bottom"], CREAM, 34)
    # flanks: orange shoulders/back fading to a cream belly, pale toward the rump
    for side, front_is_right in (("west", True), ("east", False)):
        x0, y0, w, h = r[side]
        for j in range(h):
            for i in range(w):
                along = (w - 1 - i) if front_is_right else i  # 0 at the chest, w-1 at the rump
                if j <= 2:
                    c = ORANGE_LIGHT if j == 0 else ORANGE
                elif j <= 3:
                    c = mix(ORANGE, CREAM, 0.5)
                else:
                    c = CREAM
                if along >= w - 3:
                    c = mix(c, RUMP, 0.65)
                img.set(x0 + i, y0 + j, shade(c, hash_noise(x0 + i, y0 + j, 35) * 5))
    # chest: orange shoulder ruff over a cream chest
    vgradient(img, r["front"], ORANGE, CREAM, 36, split=0.3)
    # rump: pale grey-white with an orange top row
    vgradient(img, r["back"], ORANGE, RUMP, 37, split=0.2)


def paint_limb(img: Image, box: Box, seed: int, shoulder_rows: int) -> None:
    r = box.rects()
    textured(img, r["top"], ORANGE, seed)
    textured(img, r["bottom"], PALM, seed + 1)
    for name in ("west", "front", "east", "back"):
        x0, y0, w, h = r[name]
        for j in range(h):
            if j < shoulder_rows:
                c = mix(ORANGE, GREY, j / max(1, shoulder_rows))
            elif j >= h - 1:
                c = GREY_DARK
            else:
                c = GREY if name != "back" else GREY_LIGHT
            for i in range(w):
                img.set(x0 + i, y0 + j, shade(c, hash_noise(x0 + i, y0 + j, seed + 2) * 5))


def paint_tail(img: Image) -> None:
    for name, rect in TAIL.rects().items():
        textured(img, rect, RUMP if name in ("top", "bottom") else mix(RUMP, GREY, 0.45), 51)
    for name, rect in TAIL_TIP.rects().items():
        if name == "bottom":
            textured(img, rect, GREY_DARK, 52)
        else:
            vgradient(img, rect, mix(RUMP, GREY, 0.45), GREY_DARK, 53)


def make_skin() -> Image:
    img = Image(64, 64)
    paint_head(img)
    paint_nose(img)
    paint_body(img)
    paint_limb(img, ARM, 41, shoulder_rows=4)
    paint_limb(img, LEG, 45, shoulder_rows=2)
    paint_tail(img)
    return img


def make_collar() -> Image:
    """White collar band around the front (neck end) of the body; tinted by DyeColor at runtime."""
    img = Image(64, 64)
    band = rgb("#f2f2f2")
    band_shadow = rgb("#c4c4c4")
    r = BODY.rects()
    n = COLLAR_DEPTH
    for name in ("top", "bottom"):
        x, y, w, h = r[name]
        for i in range(w):
            img.set(x + i, y + h - n, band_shadow)  # edge facing the rump
            for j in range(1, n):
                img.set(x + i, y + h - n + j, band)
    x, y, w, h = r["west"]
    for j in range(h):
        img.set(x + w - n, y + j, band_shadow)
        for k in range(1, n):
            img.set(x + w - n + k, y + j, band)
    x, y, w, h = r["east"]
    for j in range(h):
        for k in range(n - 1):
            img.set(x + k, y + j, band)
        img.set(x + n - 1, y + j, band_shadow)
    # small tag on the chest
    x, y, w, h = r["front"]
    img.fill_rect(x + w // 2 - 1, y + 3, 2, 2, rgb("#d8d8d8"))
    img.set(x + w // 2 - 1, y + 3, rgb("#ffffff"))
    return img


def make_spawn_egg() -> Image:
    """16x16 egg: orange shell, cream speckles and a salmon 'nose' spot (spawn-egg style)."""
    img = Image(16, 16)
    outline = rgb("#5a2a10")
    # egg silhouette per row: (start, end) inclusive, rows 1..15
    rows = {1: (6, 9), 2: (5, 10), 3: (4, 11), 4: (4, 11), 5: (3, 12), 6: (3, 12), 7: (3, 12), 8: (2, 13),
            9: (2, 13), 10: (2, 13), 11: (2, 13), 12: (3, 12), 13: (3, 12), 14: (4, 11), 15: (6, 9)}
    for y, (a, b) in rows.items():
        for x in range(a, b + 1):
            light = (x - a) / max(1, b - a)
            c = ORANGE_LIGHT if light < 0.3 else (ORANGE if light < 0.75 else ORANGE_DARK)
            if y <= 3:
                c = shade(c, 12)
            img.set(x, y, c)
    # outline
    for y, (a, b) in rows.items():
        img.set(a - 1, y, outline)
        img.set(b + 1, y, outline)
    for x in range(6, 10):
        img.set(x, 0, outline)
    img.set(5, 1, outline); img.set(10, 1, outline)
    img.set(4, 2, outline); img.set(11, 2, outline)
    img.set(5, 15, outline); img.set(10, 15, outline)
    img.set(4, 14, outline); img.set(11, 14, outline)
    # cream speckles (lower belly band) and a salmon nose blob
    for (x, y) in ((5, 4), (9, 3), (11, 7), (4, 9), (6, 12), (10, 12), (12, 10), (8, 14)):
        img.set(x, y, CREAM_LIGHT)
    for (x, y) in ((7, 7), (8, 7), (7, 8), (8, 8), (7, 9), (8, 9), (6, 9), (9, 9), (7, 10), (8, 10)):
        img.set(x, y, NOSE)
    img.set(7, 7, NOSE_LIGHT)
    img.set(6, 10, NOSE_DARK); img.set(9, 10, NOSE_DARK)
    # tiny eyes above the nose
    img.set(6, 6, EYE); img.set(9, 6, EYE)
    # highlight
    img.set(6, 2, shade(ORANGE_LIGHT, 40)); img.set(5, 3, shade(ORANGE_LIGHT, 30))
    return img


def tint(img: Image, color) -> Image:
    out = Image(img.width, img.height)
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = img.get(x, y)
            if a:
                out.set(x, y, (r * color[0] // 255, g * color[1] // 255, b * color[2] // 255, a))
    return out


def outline_boxes(img: Image) -> Image:
    """Copy of the skin with every face rectangle outlined (UV guide preview)."""
    out = Image(img.width, img.height)
    out.paste(img, 0, 0, alpha_blend=False)
    edge = rgb("#000000", 110)
    for box in ALL_BOXES.values():
        for (x, y, w, h) in box.rects().values():
            for i in range(w):
                for yy in (y, y + h - 1):
                    c = out.get(x + i, yy)
                    out.set(x + i, yy, mix(c, (0, 0, 0, 255), 0.35) if c[3] else edge)
            for j in range(h):
                for xx in (x, x + w - 1):
                    c = out.get(xx, y + j)
                    out.set(xx, y + j, mix(c, (0, 0, 0, 255), 0.35) if c[3] else edge)
    return out


def on_checker(img: Image, scale: int) -> Image:
    big = img.scaled(scale)
    bg = checkerboard(big.width, big.height, cell=scale * 2)
    bg.paste(big, 0, 0)
    return bg


def main() -> None:
    skin = make_skin()
    collar = make_collar()
    egg = make_spawn_egg()

    skin.write_png(ASSETS / "textures/entity/long_nose_monkey.png")
    collar.write_png(ASSETS / "textures/entity/long_nose_monkey_collar.png")
    egg.write_png(ASSETS / "textures/item/long_nose_monkey_spawn_egg.png")
    egg.scaled(4).write_png(ASSETS / "icon.png")

    # ---- previews (not shipped in the jar) ----
    on_checker(skin, 8).write_png(PREVIEWS / "entity_texture_x8.png")
    on_checker(outline_boxes(skin), 8).write_png(PREVIEWS / "entity_texture_uv_guide_x8.png")
    red = (0xB0, 0x2E, 0x26)  # DyeColor.RED texture diffuse colour
    on_checker(tint(collar, red), 8).write_png(PREVIEWS / "collar_overlay_red_x8.png")
    combined = Image(64, 64)
    combined.paste(skin, 0, 0, alpha_blend=False)
    combined.paste(tint(collar, red), 0, 0)
    on_checker(combined, 8).write_png(PREVIEWS / "entity_with_red_collar_x8.png")
    on_checker(egg, 16).write_png(PREVIEWS / "spawn_egg_x16.png")

    for p in sorted([*ASSETS.rglob("*.png"), *PREVIEWS.glob("*.png")]):
        print(f"wrote {p.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
