#!/usr/bin/env python3
"""Regenerate every code-generated asset of the mod (textures, sounds, JSON data).

Usage:  python3 scripts/generate_all.py
Requires only Python 3.10+ (standard library). ffmpeg/ffprobe are optional and only used
to independently verify the generated .ogg files.
"""

import runpy
from pathlib import Path

HERE = Path(__file__).resolve().parent
for script in ("gen_textures.py", "gen_sounds.py", "gen_data.py"):
    print(f"== {script}")
    runpy.run_path(str(HERE / script), run_name="__main__")
