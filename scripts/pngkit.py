"""Tiny, dependency-free RGBA image + PNG writer used by the asset generators.

Only the Python standard library is used (zlib + struct), so the generators run on a
plain Python 3 install. Output is byte-for-byte deterministic for a given input.
"""

from __future__ import annotations

import struct
import zlib
from pathlib import Path

RGBA = tuple[int, int, int, int]
TRANSPARENT: RGBA = (0, 0, 0, 0)


def rgb(hex_or_tuple, alpha: int = 255) -> RGBA:
    """Accept '#rrggbb' or an (r, g, b) tuple and return an RGBA tuple."""
    if isinstance(hex_or_tuple, str):
        h = hex_or_tuple.lstrip("#")
        return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), alpha)
    r, g, b = hex_or_tuple[:3]
    return (r, g, b, alpha)


def shade(color: RGBA, delta: int) -> RGBA:
    """Brighten (positive) or darken (negative) a colour, keeping alpha."""
    r, g, b, a = color
    clamp = lambda v: max(0, min(255, v))
    return (clamp(r + delta), clamp(g + delta), clamp(b + delta), a)


def mix(c1: RGBA, c2: RGBA, t: float) -> RGBA:
    return tuple(int(round(a + (b - a) * t)) for a, b in zip(c1, c2))  # type: ignore[return-value]


def hash_noise(x: int, y: int, seed: int) -> int:
    """Deterministic integer hash in [-1, 1] range buckets (returns -1, 0 or 1 mostly)."""
    n = (x * 374761393 + y * 668265263 + seed * 2147483647) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n ^= n >> 16
    return (n % 5) - 2  # -2..2


class Image:
    def __init__(self, width: int, height: int, fill: RGBA = TRANSPARENT):
        self.width = width
        self.height = height
        self.px: list[list[RGBA]] = [[fill for _ in range(width)] for _ in range(height)]

    def set(self, x: int, y: int, color: RGBA) -> None:
        if 0 <= x < self.width and 0 <= y < self.height:
            self.px[y][x] = color

    def get(self, x: int, y: int) -> RGBA:
        return self.px[y][x]

    def fill_rect(self, x: int, y: int, w: int, h: int, color: RGBA) -> None:
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                self.set(xx, yy, color)

    def scaled(self, factor: int) -> "Image":
        out = Image(self.width * factor, self.height * factor)
        for y in range(self.height):
            row = self.px[y]
            for x in range(self.width):
                c = row[x]
                for dy in range(factor):
                    orow = out.px[y * factor + dy]
                    for dx in range(factor):
                        orow[x * factor + dx] = c
        return out

    def paste(self, other: "Image", ox: int, oy: int, alpha_blend: bool = True) -> None:
        for y in range(other.height):
            for x in range(other.width):
                src = other.px[y][x]
                if not alpha_blend:
                    self.set(ox + x, oy + y, src)
                    continue
                a = src[3] / 255.0
                if a <= 0:
                    continue
                if not (0 <= ox + x < self.width and 0 <= oy + y < self.height):
                    continue
                dst = self.px[oy + y][ox + x]
                out_a = a + dst[3] / 255.0 * (1 - a)
                if out_a <= 0:
                    continue
                blended = tuple(
                    int(round((src[i] * a + dst[i] * (dst[3] / 255.0) * (1 - a)) / out_a)) for i in range(3)
                )
                self.px[oy + y][ox + x] = (*blended, int(round(out_a * 255)))

    def write_png(self, path: Path) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        raw = bytearray()
        for row in self.px:
            raw.append(0)  # filter type: None
            for r, g, b, a in row:
                raw += bytes((r, g, b, a))

        def chunk(tag: bytes, data: bytes) -> bytes:
            return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

        png = b"\x89PNG\r\n\x1a\n"
        png += chunk(b"IHDR", struct.pack(">IIBBBBB", self.width, self.height, 8, 6, 0, 0, 0))
        png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
        png += chunk(b"IEND", b"")
        path.write_bytes(png)


def checkerboard(width: int, height: int, cell: int = 8) -> Image:
    img = Image(width, height)
    light, dark = rgb("#d9d9d9"), rgb("#bdbdbd")
    for y in range(height):
        for x in range(width):
            img.px[y][x] = light if ((x // cell) + (y // cell)) % 2 == 0 else dark
    return img
