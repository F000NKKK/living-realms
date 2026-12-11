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
                       for layer in ("skin", "eyes", "face", "nose", "eyebrows", "lips", "shirt", "trousers", "boots", "coat", "apron", "age_marks", "beard")
                       for variant in range(3)) + ("layers/eyes/half", "layers/eyes/closed") + tuple(
                           f"layers/eyes/{direction}-{variant}"
                           for direction in ("left", "right") for variant in range(3)) + tuple(
                           f"layers/eyes/dim-{direction}{variant}"
                           for direction in ("", "left-", "right-") for variant in range(3))
CITIZEN_LAYERS += ("layers/hair/voxels",)


def png_header(size):
    return b"\x89PNG\r\n\x1a\n" + struct.pack(">I4sIIBBBBB", 13, b"IHDR", size, size, 8, 6, 0, 0, 0)


SKIN_HEADER = png_header(64)
OPEN_EYE_SIZE = 256
BLINK_SIZE = 128
EYE_PIXELS = frozenset((x, y) for x in (*range(18, 22), *range(26, 30)) for y in (22, 23))


BLINK_FRAMES = ("layers/eyes/half", "layers/eyes/closed")
OPEN_EYE_PIXELS = frozenset((x, y) for x in (*range(36, 44), *range(52, 60)) for y in range(44, 48))


def texture_size(variant):
    if variant in BLINK_FRAMES or variant.startswith("layers/lips/"):
        return BLINK_SIZE
    return OPEN_EYE_SIZE if variant.startswith("layers/eyes/") else 64


# Generated bundled layers use noninterlaced RGBA and filter 0. Resource-pack
# overrides are handled by Minecraft and are not restricted by this build audit.
MAX_LAYER_PNG_BYTES = 128 * 1024
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
TINTED_LAYERS = frozenset(("face", "nose", "eyebrows", "lips", "hair", "age_marks", "beard"))
# Complete eye aperture in both primary and outer head UVs.
FACE_PUPIL_UV = tuple((x, 11) for x in (9, 10, 13, 14, 41, 42, 45, 46))


def decode_layer_png(data, variant):
    size = texture_size(variant)
    row_bytes = size * 4 + 1
    raw_bytes = size * row_bytes
    if not data.startswith(png_header(size)) or len(data) > MAX_LAYER_PNG_BYTES:
        raise ValueError(f"invalid {size}x{size} RGBA citizen layer header or size")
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
        raw = decoder.decompress(b"".join(chunks), raw_bytes + 1)
    except zlib.error as error:
        raise ValueError("invalid layer compressed pixels") from error
    if (len(raw) != raw_bytes or not decoder.eof or decoder.unused_data
            or decoder.unconsumed_tail):
        raise ValueError("invalid layer decoded size")
    pixels = bytearray()
    for row in range(size):
        start = row * row_bytes
        if raw[start] != 0:
            raise ValueError("unexpected generated layer row filter")
        pixels.extend(raw[start + 1:start + row_bytes])
    return size, bytes(pixels)


def eye_shift(variant):
    frame = variant.rsplit("/", 1)[-1].removeprefix("dim-")
    return -1 if frame.startswith("left-") else 1 if frame.startswith("right-") else 0


def eye_row(pixels, x, y):
    offset = (y * OPEN_EYE_SIZE + x) * 4
    return tuple(pixels[offset + dx * 4:offset + dx * 4 + 3] for dx in range(8))


def verify_eye_translation(center_data, shifted_data, shifted_path):
    _, center = decode_layer_png(center_data, "layers/eyes/0")
    _, shifted = decode_layer_png(shifted_data, shifted_path)
    shift = eye_shift(shifted_path)
    for x in (36, 52):
        for y in range(44, 48):
            original = eye_row(center, x, y)
            expected = [original[0]] * 8
            expected[2 + shift:6 + shift] = original[2:6]
            if eye_row(shifted, x, y) != tuple(expected):
                raise ValueError("gaze must translate iris and pupil without blending or altering the sclera")


def verify_eye_dilation(bright_data, dim_data, frame):
    _, bright = decode_layer_png(bright_data, frame)
    _, dim = decode_layer_png(dim_data, frame)
    shift = eye_shift(frame)
    changed = set()
    for x, y in OPEN_EYE_PIXELS:
        offset = (y * OPEN_EYE_SIZE + x) * 4
        before = bright[offset:offset + 3]
        after = dim[offset:offset + 3]
        if before != after:
            if any(a > b for a, b in zip(after, before)):
                raise ValueError("dilation cannot lighten the pupil")
            changed.add((x, y))
    expected = {(start + 2 + shift + column, 44 + row)
                for start in (36, 52) for row in range(4) for column in range(4)
                if (column in (1, 2)) != (row in (1, 2))}
    if changed != expected:
        raise ValueError("dilation must only enlarge the same centered pupil in both eyes")


def verify_layer_png(data, variant):
    size, pixels = decode_layer_png(data, variant)
    alpha = pixels[3::4]
    layer = variant.split("/")[1]
    is_lid = variant in BLINK_FRAMES
    if is_lid:
        expected = EYE_PIXELS if variant.endswith("/half") else {point for point in EYE_PIXELS if point[1] == 23}
        actual = {(i % size, i // size) for i, opacity in enumerate(alpha) if opacity}
        if actual != expected:
            raise ValueError("blink frame must stay inside both eye apertures")
        for x, y in actual:
            offset = (y * size + x) * 4
            red, green, blue = pixels[offset:offset + 3]
            if not red == green == blue:
                raise ValueError("blink frame must be a neutral grayscale tint mask")
    if layer == "eyes" and not is_lid:
        actual = frozenset((i % size, i // size) for i, opacity in enumerate(alpha) if opacity)
        if actual != OPEN_EYE_PIXELS:
            raise ValueError("eyes must use two symmetric centered apertures")
        shift = eye_shift(variant)
        for y in range(44, 48):
            colors = eye_row(pixels, 36, y)
            if colors != eye_row(pixels, 52, y):
                raise ValueError("both eyes must use the same local gaze, not a mirrored offset")
            brightest = max(map(sum, colors))
            dark = tuple(index for index, rgb in enumerate(colors) if sum(rgb) < brightest)
            if dark != tuple(range(2 + shift, 6 + shift)):
                raise ValueError("iris must use a hard-edged integer texel offset")
    if layer in TINTED_LAYERS:
        for y in range(size):
            start = y * size * 4
            for x in range(size):
                red, green, blue, opacity = pixels[start + 4*x:start + 4*x + 4]
                if opacity and not red == green == blue:
                    raise ValueError("tinted citizen layer must use neutral grayscale")
    if variant == "layers/hair/voxels":
        if alpha != bytes(64 * 16) + bytes([255]) * (64 * 48):
            raise ValueError("voxel hair atlas requires an opaque material palette")
        return
    scale = size // 64
    if layer in TINTED_LAYERS and any(
            alpha[(y * scale + dy) * size + x * scale + dx]
            for x, y in FACE_PUPIL_UV for dx in range(scale) for dy in range(scale)):
        raise ValueError(f"{layer} layer obscures a pupil")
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
        hair_dir = ASSETS + "textures/entity/citizen/layers/hair/"
        if {name for name in counts if name.startswith(hair_dir) and name.endswith(".png")} - {
                hair_dir + "voxels.png"}:
            raise ValueError(f"{path}: voxel hair must not package retired flat textures")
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
                size = texture_size(variant)
                header = png_header(size)
                if stream.read(len(header)) != header:
                    raise ValueError(f"{path}: invalid {size}x{size} RGBA citizen skin header: {name}")
        for variant in CITIZEN_LAYERS:
            name = ASSETS + f"textures/entity/citizen/{variant}.png"
            if jar.getinfo(name).file_size > MAX_LAYER_PNG_BYTES:
                raise ValueError(f"{path}: oversized citizen layer {name}")
            try:
                verify_layer_png(jar.read(name), variant)
            except ValueError as error:
                raise ValueError(f"{path}: {name}: {error}") from error
        eye_path = ASSETS + "textures/entity/citizen/layers/eyes/"
        for variant in range(3):
            center = jar.read(eye_path + f"{variant}.png")
            dim_center = jar.read(eye_path + f"dim-{variant}.png")
            verify_eye_dilation(center, dim_center, f"layers/eyes/{variant}")
            for direction in ("left", "right"):
                frame = f"{direction}-{variant}"
                shifted = jar.read(eye_path + f"{frame}.png")
                dim = jar.read(eye_path + f"dim-{frame}.png")
                verify_eye_translation(center, shifted, f"layers/eyes/{frame}")
                verify_eye_translation(dim_center, dim, f"layers/eyes/dim-{frame}")
                verify_eye_dilation(shifted, dim, f"layers/eyes/{frame}")
        for language in ("en_us", "ru_ru"):
            translations = document(ASSETS + "lang/" + language + ".json")
            for item in ITEMS:
                prefix = "block" if item in MARKERS else "item"
                key = f"{prefix}.livingrealms.{item}"
                if not isinstance(translations.get(key), str) or not translations[key].strip():
                    raise ValueError(f"{path}: missing translation {language}:{key}")
            for suffix in (*MARKERS, "preview", "confirm"):
                key = "tooltip.livingrealms.founding." + suffix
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
