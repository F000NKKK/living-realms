#!/usr/bin/env python3
"""Check packaged Living Realms resource links without launching Minecraft."""
import argparse
from collections import Counter
import json
from pathlib import Path
import struct
from zipfile import ZipFile

ASSETS = "assets/livingrealms/"
DATA = "data/livingrealms/"
ITEMS = ("capital_block", "settlement_block", "realm_wand")
MARKERS = ITEMS[:2]
MAX_JSON_BYTES = 1024 * 1024
MIXINS = "livingrealms.client.mixins.json"
CITIZEN_SKINS = ("green", "blue", "ochre")
CITIZEN_LAYERS = tuple(f"layers/{layer}/{variant}"
                       for layer in ("skin", "eyes", "face", "nose", "eyebrows", "lips", "hair", "shirt", "trousers", "boots", "coat", "apron")
                       for variant in range(3))
SKIN_HEADER = b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sIIBBBBB", 13, b"IHDR", 64, 64, 8, 6, 0, 0, 0)


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"duplicate JSON key {key!r}")
        result[key] = value
    return result


def verify(path):
    with ZipFile(path) as jar:
        counts = Counter(jar.namelist())
        relevant = {name for name in counts if name.startswith((ASSETS, DATA))
                    or name == MIXINS or name == "data/minecraft/tags/block/mineable/pickaxe.json"}
        for name in sorted(relevant):
            if counts[name] != 1:
                raise ValueError(f"{path}: duplicate resource {name}")

        def require(name):
            if counts[name] != 1:
                raise ValueError(f"{path}: missing or duplicate {name}")

        documents = {}
        for name in sorted(relevant):
            if not name.endswith(".json"):
                continue
            try:
                if jar.getinfo(name).file_size > MAX_JSON_BYTES:
                    raise ValueError("JSON too large")
                document = json.loads(jar.read(name).decode("utf-8"), object_pairs_hook=unique_object)
                if not isinstance(document, dict):
                    raise ValueError("expected JSON object")
                documents[name] = document
            except (UnicodeError, ValueError) as error:
                raise ValueError(f"{path}: {name}: {error}") from error

        def document(name):
            require(name)
            return documents[name]

        def link(value, folder, extension):
            if not isinstance(value, str):
                raise ValueError(f"{path}: invalid resource identifier {value!r}")
            if value.startswith("livingrealms:"):
                require(ASSETS + folder + "/" + value.split(":", 1)[1] + extension)

        for item in ITEMS:
            recipe = document(DATA + "recipe/" + item + ".json")
            if recipe.get("result") != {"id": "livingrealms:" + item, "count": 1}:
                raise ValueError(f"{path}: wrong recipe output for {item}")
            category = "building" if item in MARKERS else "equipment"
            advancement = document(DATA + "advancement/recipes/" + category + "/" + item + ".json")
            recipe_id = "livingrealms:" + item
            if recipe_id not in advancement.get("rewards", {}).get("recipes", []):
                raise ValueError(f"{path}: missing recipe unlock reward for {item}")
            # 26.3 changed recipe_unlocked from recipe to recipes (ID or ID list).
            criteria = advancement.get("criteria", {})
            unlocked = criteria.get("has_the_recipe", {})
            conditions = unlocked.get("conditions", {})
            recipes = conditions.get("recipes")
            if (unlocked.get("trigger") != "minecraft:recipe_unlocked"
                    or "recipe" in conditions
                    or not (recipes == recipe_id or recipes == [recipe_id])):
                raise ValueError(f"{path}: invalid 26.3 recipe_unlocked condition for {item}")
            requirements = advancement.get("requirements", [])
            if (not requirements or any(not group for group in requirements)
                    or {key for group in requirements for key in group} != set(criteria)):
                raise ValueError(f"{path}: advancement criteria/requirements mismatch for {item}")
            item_def = document(ASSETS + "items/" + item + ".json")
            model = item_def.get("model", {}).get("model")
            if model != "livingrealms:item/" + item:
                raise ValueError(f"{path}: wrong item model for {item}")
            link(model, "models", ".json")
        for marker in MARKERS:
            block = document(ASSETS + "blockstates/" + marker + ".json")
            model = block.get("variants", {}).get("", {}).get("model")
            if model != "livingrealms:block/" + marker:
                raise ValueError(f"{path}: wrong block model for {marker}")
            link(model, "models", ".json")
            loot = document(DATA + "loot_table/blocks/" + marker + ".json")
            entries = [entry for pool in loot.get("pools", []) for entry in pool.get("entries", [])]
            if not any(entry.get("type") == "minecraft:item"
                       and entry.get("name") == "livingrealms:" + marker for entry in entries):
                raise ValueError(f"{path}: missing self-drop for {marker}")
        mining = document("data/minecraft/tags/block/mineable/pickaxe.json")
        if mining.get("replace") is not False or not all("livingrealms:" + marker in mining.get("values", [])
                                                       for marker in MARKERS):
            raise ValueError(f"{path}: incorrect mining tag")
        for name, model in documents.items():
            if name.startswith(ASSETS + "models/"):
                if "parent" in model:
                    link(model["parent"], "models", ".json")
                for texture in model.get("textures", {}).values():
                    link(texture, "textures", ".png")
        for variant in CITIZEN_SKINS + CITIZEN_LAYERS:
            name = ASSETS + f"textures/entity/citizen/{variant}.png"
            require(name)
            with jar.open(name) as stream:
                if stream.read(len(SKIN_HEADER)) != SKIN_HEADER:
                    raise ValueError(f"{path}: invalid 64x64 RGBA citizen skin header: {name}")
        for language in ("en_us", "ru_ru"):
            translations = document(ASSETS + "lang/" + language + ".json")
            for item in ITEMS:
                prefix = "block" if item in MARKERS else "item"
                key = f"{prefix}.livingrealms.{item}"
                if not isinstance(translations.get(key), str) or not translations[key].strip():
                    raise ValueError(f"{path}: missing translation {language}:{key}")
        config = document(MIXINS)
        package = config["package"].replace(".", "/") + "/"
        if not config.get("client"):
            raise ValueError(f"{path}: empty client mixin list")
        for name in config["client"]:
            require(package + name.replace(".", "/") + ".class")
    print(f"Verified packaged Living Realms resource links: {path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    args = parser.parse_args()
    jars = sorted(path for path in args.directory.glob("*.jar")
                  if not path.name.endswith(("-sources.jar", "-javadoc.jar")))
    if not jars:
        raise ValueError(f"No loader artifacts in {args.directory}")
    for path in jars:
        verify(path)


if __name__ == "__main__":
    main()
