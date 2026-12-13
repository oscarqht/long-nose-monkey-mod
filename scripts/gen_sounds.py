#!/usr/bin/env python3
"""Synthesize the Long-Nose Monkey's calls from code and write them as Minecraft sounds.

Pipeline (Python standard library only):
  1. additive "glottal" source + formant resonators + breath noise  ->  float PCM
  2. PCM is written as 16-bit WAV to build/generated-sounds/ (for listening / inspection)
  3. PCM is encoded to MONO Ogg Vorbis with scripts/vorbis_mono.py and stored in
     src/main/resources/assets/longnosemonkey/sounds/entity/long_nose_monkey/
  4. sounds.json (with subtitles) is written next to it
  5. if ffprobe/ffmpeg are on PATH, every .ogg is decoded once as an independent check

Why not `ffmpeg -c:a vorbis`? ffmpeg's native Vorbis encoder only supports stereo, and
Minecraft only attenuates/pans MONO sounds by distance. See scripts/vorbis_mono.py.
Randomness comes from fixed seeds, so re-running produces byte-identical files.
"""

from __future__ import annotations

import json
import math
import random
import shutil
import struct
import subprocess
import sys
import wave
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import vorbis_mono  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/longnosemonkey"
OGG_DIR = ASSETS / "sounds/entity/long_nose_monkey"
WAV_DIR = ROOT / "build/generated-sounds"
RATE = 22050


# ----------------------------------------------------------------------------- DSP helpers


def envelope(n: int, attack: float, release: float) -> list[float]:
    a, r = max(1, int(attack * RATE)), max(1, int(release * RATE))
    out = []
    for i in range(n):
        g = 1.0
        if i < a:
            g = 0.5 - 0.5 * math.cos(math.pi * i / a)
        if i > n - r:
            g *= 0.5 - 0.5 * math.cos(math.pi * (n - i) / r)
        out.append(g)
    return out


class Resonator:
    """2-pole band-pass resonator (formant filter)."""

    def __init__(self, freq: float, bandwidth: float):
        r = math.exp(-math.pi * bandwidth / RATE)
        self.a1 = 2 * r * math.cos(2 * math.pi * freq / RATE)
        self.a2 = -r * r
        self.g = 1 - r
        self.y1 = self.y2 = 0.0

    def __call__(self, x: float) -> float:
        y = self.g * x + self.a1 * self.y1 + self.a2 * self.y2
        self.y2, self.y1 = self.y1, y
        return y


def voice(duration: float, f0, formants, seed: int, breath: float = 0.08, vibrato=(5.5, 0.02),
          attack: float = 0.03, release: float = 0.12, brightness: float = 1.0) -> list[float]:
    """Nasal mammal call: band-limited sawtooth-ish source through formant resonators.

    f0: function t(0..1) -> Hz. formants: [(freq, bandwidth, gain), ...]
    """
    rng = random.Random(seed)
    n = int(duration * RATE)
    env = envelope(n, attack, release)
    res = [(Resonator(f, bw), g) for f, bw, g in formants]
    phase = 0.0
    vib_rate, vib_depth = vibrato
    out = []
    for i in range(n):
        t = i / n
        f = f0(t) * (1 + vib_depth * math.sin(2 * math.pi * vib_rate * i / RATE))
        phase += f / RATE
        # band-limited source: harmonics up to ~Nyquist with 1/k^brightness roll-off
        src = 0.0
        kmax = max(1, int((RATE / 2 - 200) / f))
        for k in range(1, min(kmax, 40) + 1):
            src += math.sin(2 * math.pi * k * phase) / (k ** brightness)
        src = src * 0.35 + breath * (rng.random() * 2 - 1)
        y = sum(r(src) * g for r, g in res)
        out.append(y * env[i])
    return out


def noise_burst(duration: float, seed: int, lowpass_hz: float, attack=0.004, release=0.05) -> list[float]:
    rng = random.Random(seed)
    n = int(duration * RATE)
    env = envelope(n, attack, release)
    alpha = 1 - math.exp(-2 * math.pi * lowpass_hz / RATE)
    y = 0.0
    out = []
    for i in range(n):
        y += alpha * ((rng.random() * 2 - 1) - y)
        out.append(y * env[i])
    return out


def silence(seconds: float) -> list[float]:
    return [0.0] * int(seconds * RATE)


def normalize(samples: list[float], peak: float = 0.85) -> list[float]:
    m = max(abs(s) for s in samples) or 1.0
    return [s * peak / m for s in samples]


def glide(a: float, b: float, curve: float = 1.0):
    return lambda t: a + (b - a) * (t ** curve)


def arch(a: float, peak: float, b: float, at: float = 0.35):
    def f(t):
        if t < at:
            return a + (peak - a) * math.sin(0.5 * math.pi * t / at)
        return peak + (b - peak) * ((t - at) / (1 - at)) ** 1.3
    return f


# proboscis monkeys produce deep, nasal "honks"; the huge nose acts as a resonator
NASAL = [(320, 90, 1.0), (1150, 180, 0.55), (2500, 260, 0.25), (3600, 400, 0.12)]
SQUEAL = [(900, 160, 1.0), (1900, 240, 0.6), (3100, 380, 0.3)]
WAIL = [(600, 130, 1.0), (1500, 220, 0.5), (2700, 300, 0.25)]


def ambient1():  # double honk
    h1 = voice(0.32, arch(150, 185, 140), NASAL, seed=101)
    h2 = voice(0.38, arch(155, 195, 130), NASAL, seed=102)
    return normalize(h1 + silence(0.09) + h2)


def ambient2():  # rising "kee-honk"
    kee = voice(0.16, glide(260, 330), SQUEAL, seed=201, release=0.05, brightness=1.2)
    honk = voice(0.45, arch(170, 205, 135), NASAL, seed=202)
    return normalize(kee + silence(0.03) + honk)


def ambient3():  # low grumbling honk with a nasal snort at the end
    grumble = voice(0.55, glide(125, 105), NASAL, seed=301, breath=0.14, vibrato=(9.0, 0.04))
    snort = noise_burst(0.12, 302, 1800)
    return normalize(grumble + silence(0.04) + [s * 0.5 for s in snort])


def hurt1():
    return normalize(voice(0.28, arch(420, 720, 380, at=0.25), SQUEAL, seed=401, breath=0.18, release=0.08))


def hurt2():
    return normalize(voice(0.24, arch(480, 760, 450, at=0.2), SQUEAL, seed=402, breath=0.2, vibrato=(14.0, 0.05), release=0.07))


def death():
    return normalize(voice(1.05, glide(560, 140, 0.8), WAIL, seed=501, breath=0.12, vibrato=(6.5, 0.05), release=0.45))


def eat(seed: int):
    out: list[float] = []
    rng = random.Random(seed)
    for _ in range(4):
        out += [s * 0.9 for s in noise_burst(0.05 + rng.random() * 0.03, rng.randrange(1 << 30), 2400 + rng.random() * 900)]
        out += silence(0.04 + rng.random() * 0.05)
    return normalize(out, 0.7)


SOUNDS = {
    "ambient": (["ambient1", "ambient2", "ambient3"], "Long-Nose Monkey honks"),
    "hurt": (["hurt1", "hurt2"], "Long-Nose Monkey hurts"),
    "death": (["death"], "Long-Nose Monkey dies"),
    "eat": (["eat1", "eat2"], "Long-Nose Monkey eats"),
}
GENERATORS = {
    "ambient1": ambient1, "ambient2": ambient2, "ambient3": ambient3,
    "hurt1": hurt1, "hurt2": hurt2, "death": death,
    "eat1": lambda: eat(601), "eat2": lambda: eat(602),
}


def write_wav(path: Path, samples: list[float]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, s)) * 32767)) for s in samples))


def verify_with_ffmpeg(paths: list[Path]) -> None:
    if not (shutil.which("ffprobe") and shutil.which("ffmpeg")):
        print("ffmpeg/ffprobe not found - skipping independent decode check")
        return
    print("\nIndependent check with ffprobe/ffmpeg:")
    for p in paths:
        probe = subprocess.run(
            ["ffprobe", "-v", "error", "-show_entries", "stream=codec_name,channels,sample_rate,duration",
             "-of", "default=nw=1:nk=0", str(p)], capture_output=True, text=True, check=True).stdout
        info = dict(line.split("=", 1) for line in probe.split())
        dec = subprocess.run(["ffmpeg", "-v", "error", "-i", str(p), "-f", "null", "-"], capture_output=True, text=True)
        if info.get("codec_name") != "vorbis" or info.get("channels") != "1" or dec.returncode or dec.stderr.strip():
            raise SystemExit(f"verification failed for {p}: {info} {dec.stderr}")
        print(f"  {p.name:14s} codec={info['codec_name']} channels={info['channels']} "
              f"rate={info['sample_rate']} duration={float(info['duration']):.3f}s size={p.stat().st_size}B  decode=OK")


def main() -> None:
    written = []
    for name, gen in GENERATORS.items():
        pcm = gen()
        write_wav(WAV_DIR / f"{name}.wav", pcm)
        ogg = OGG_DIR / f"{name}.ogg"
        vorbis_mono.write_ogg(ogg, pcm, RATE)
        written.append(ogg)
        print(f"wrote {ogg.relative_to(ROOT)}  ({len(pcm) / RATE:.2f}s, {ogg.stat().st_size} bytes)")

    sounds_json = {}
    for event, (files, subtitle) in SOUNDS.items():
        sounds_json[f"entity.long_nose_monkey.{event}"] = {
            "subtitle": f"subtitles.longnosemonkey.entity.long_nose_monkey.{event}",
            "sounds": [f"longnosemonkey:entity/long_nose_monkey/{f}" for f in files],
        }
    (ASSETS / "sounds.json").write_text(json.dumps(sounds_json, indent=2) + "\n")
    print(f"wrote {(ASSETS / 'sounds.json').relative_to(ROOT)}")
    verify_with_ffmpeg(written)


if __name__ == "__main__":
    main()
