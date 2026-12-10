#!/usr/bin/env python3
"""Check packaged Living Realms resource links without launching Minecraft."""
import argparse
from collections import Counter
import json
from pathlib import Path
import struct
import zlib
from zipfile import ZipFile

ASSETS = "assets/livingrealms/"
DATA = "data/livingrealms/"
ITEMS = ("capital_block", "settlement_block", "realm_wand")
MARKERS = ITEMS[:2]
MAX_JSON_BYTES = 1024 * 1024
MIXINS = "livingrealms.client.mixins.json"
CITIZEN_SKINS = ("green", "blue", "ochre")
CITIZEN_LAYERS = tuple(f"layers/{layer}/{variant}"
                       for layer in ("skin", "eyes", "face", "nose", "eyebrows", "lips", "hair", "shirt", "trousers", "boots", "coat", "apron", "age_marks", "beard")
                       for variant in range(3))
SKIN_HEADER = b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sIIBBBBB", 13, b"IHDR", 64, 64, 8, 6, 0, 0, 0)


# Generated bundled layers use noninterlaced RGBA and filter 0. Resource-pack
# overrides are handled by Minecraft and are not restricted by this build audit.
LAYER_ROW_BYTES = 64 * 4 + 1
LAYER_RAW_BYTES = 64 * LAYER_ROW_BYTES
MAX_LAYER_PNG_BYTES = 64 * 1024
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
TINTED_LAYERS = frozenset(("face", "nose", "eyebrows", "lips", "hair", "age_marks", "beard"))
# Base head and outer-head UVs corresponding to the two centered pupils.
HAIR_PUPIL_UV = ((9, 11), (14, 11), (41, 11), (46, 11))


def verify_layer_png(data, variant):
    if not data.startswith(SKIN_HEADER) or len(data) > MAX_LAYER_PNG_BYTES:
        raise ValueError("invalid 64x64 RGBA citizen layer header or size")
    cursor = len(PNG_SIGNATURE)
    chunks = []
    kinds = []
    while cursor < len(data):
        if len(data) - cursor < 12:
            raise ValueError("truncated layer chunk")
        length, kind = struct.unpack_from(">I4s", data, cursor)
        end = cursor + 12 + length
        if end > len(data):
            raise ValueError("truncated layer chunk")
        payload = data[cursor + 8:end - 4]
        expected = struct.unpack_from(">I", data, end - 4)[0]
        if zlib.crc32(kind + payload) != expected:
            raise ValueError("invalid layer chunk CRC")
        kinds.append(kind)
        if kind == b"IDAT":
            chunks.append(payload)
        if kind == b"IEND" and length != 0:
            raise ValueError("invalid layer IEND")
        cursor = end
    if len(kinds) < 3 or kinds[0] != b"IHDR" or kinds[-1] != b"IEND" or any(
            kind != b"IDAT" for kind in kinds[1:-1]):
        raise ValueError("unexpected generated layer chunk ordering")
    try:
        decoder = zlib.decompressobj()
        raw = decoder.decompress(b"".join(chunks), LAYER_RAW_BYTES + 1)
    except zlib.error as error:
        raise ValueError("invalid layer compressed pixels") from error
    if (len(raw) != LAYER_RAW_BYTES or not decoder.eof or decoder.unused_data
            or decoder.unconsumed_tail):
        raise ValueError("invalid layer decoded size")
    alpha = []
    for row in range(64):
        start = row * LAYER_ROW_BYTES
        if raw[start] != 0:
            raise ValueError("unexpected generated layer row filter")
        alpha.extend(raw[start + 4:start + LAYER_ROW_BYTES:4])
    layer = variant.split("/")[1]
    if layer in TINTED_LAYERS:
        for y in range(64):
            start = y * LAYER_ROW_BYTES + 1
            for x in range(64):
                red, green, blue, opacity = raw[start + 4*x:start + 4*x + 4]
                if opacity and not red == green == blue:
                    raise ValueError("tinted citizen layer must use neutral grayscale")
    if layer == "hair" and any(alpha[y * 64 + x] for x, y in HAIR_PUPIL_UV):
        raise ValueError("hair layer obscures a pupil")
    if any(value not in (0, 255) for value in alpha):
        raise ValueError("generated layer must use binary alpha")
    empty = variant in ("layers/coat/0", "layers/apron/0", "layers/age_marks/0", "layers/beard/0")
    if empty:
        if any(alpha):
            raise ValueError("absent wardrobe layer must be transparent")
    elif not any(alpha) or all(alpha):
        raise ValueError("generated layer must contain opaque and transparent pixels")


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
        for variant in CITIZEN_LAYERS:
            name = ASSETS + f"textures/entity/citizen/{variant}.png"
            if jar.getinfo(name).file_size > MAX_LAYER_PNG_BYTES:
                raise ValueError(f"{path}: oversized citizen layer {name}")
            try:
                verify_layer_png(jar.read(name), variant)
            except ValueError as error:
                raise ValueError(f"{path}: {name}: {error}") from error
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
