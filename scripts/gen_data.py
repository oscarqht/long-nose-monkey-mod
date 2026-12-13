#!/usr/bin/env python3
"""Generate the JSON resources of the Long-Nose Monkey mod (lang, item model/definition, tags)."""

from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources"
MOD_ID = "longnosemonkey"
ASSETS = RES / "assets" / MOD_ID
DATA = RES / "data" / MOD_ID

LANG_EN_US = {
    "entity.longnosemonkey.long_nose_monkey": "Long-Nose Monkey",
    "item.longnosemonkey.long_nose_monkey_spawn_egg": "Long-Nose Monkey Spawn Egg",
    "subtitles.longnosemonkey.entity.long_nose_monkey.ambient": "Long-Nose Monkey honks",
    "subtitles.longnosemonkey.entity.long_nose_monkey.hurt": "Long-Nose Monkey hurts",
    "subtitles.longnosemonkey.entity.long_nose_monkey.death": "Long-Nose Monkey dies",
    "subtitles.longnosemonkey.entity.long_nose_monkey.eat": "Long-Nose Monkey eats",
    # item tag names (shown by recipe viewers; Fabric warns when they are missing)
    "tag.item.longnosemonkey.long_nose_monkey_food": "Long-Nose Monkey Food",
    "tag.item.longnosemonkey.long_nose_monkey_breeding_food": "Long-Nose Monkey Breeding Food",
    "tag.item.longnosemonkey.long_nose_monkey_taming_food": "Long-Nose Monkey Taming Food",
}

FILES = {
    ASSETS / "lang/en_us.json": LANG_EN_US,
    # 1.21.4+ item model definition -> model -> generated texture
    ASSETS / "items/long_nose_monkey_spawn_egg.json": {
        "model": {"type": "minecraft:model", "model": f"{MOD_ID}:item/long_nose_monkey_spawn_egg"}
    },
    ASSETS / "models/item/long_nose_monkey_spawn_egg.json": {
        "parent": "minecraft:item/generated",
        "textures": {"layer0": f"{MOD_ID}:item/long_nose_monkey_spawn_egg"},
    },
    # what the monkey eats (breeding/healing) and what tames it; data-driven so packs can extend them
    DATA / "tags/item/long_nose_monkey_food.json": {"replace": False, "values": ["minecraft:melon_slice", "minecraft:apple"]},
    DATA / "tags/item/long_nose_monkey_breeding_food.json": {"replace": False, "values": ["minecraft:melon_slice"]},
    DATA / "tags/item/long_nose_monkey_taming_food.json": {"replace": False, "values": ["minecraft:apple"]},
    # blocks it may naturally spawn on (jungle floor + mangrove swamp floor)
    DATA / "tags/block/long_nose_monkey_spawnable_on.json": {
        "replace": False,
        "values": ["#minecraft:animals_spawnable_on", "minecraft:mud",
                   "minecraft:muddy_mangrove_roots", "minecraft:mangrove_roots", "minecraft:podzol",
                   "minecraft:coarse_dirt", "minecraft:moss_block"],
    },
}


def main() -> None:
    for path, payload in FILES.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(payload, indent=2) + "\n")
        print(f"wrote {path.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
