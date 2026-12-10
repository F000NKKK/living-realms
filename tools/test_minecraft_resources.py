import json
import struct
import zlib
from itertools import product
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from verify_minecraft_resources import ASSETS, DATA, ITEMS, MARKERS, MIXINS, CITIZEN_SKINS, CITIZEN_LAYERS, SKIN_HEADER, verify, verify_layer_png

from verify_minecraft_resources import LAYER_ROW_BYTES, PNG_SIGNATURE


def layer_png(opaque=True):
    def chunk(kind, payload):
        return struct.pack(">I", len(payload)) + kind + payload + struct.pack(">I", zlib.crc32(kind + payload))
    rows = bytearray(64 * (64 * 4 + 1))
    if opaque:
        rows[1:5] = bytes((12, 34, 56, 255))
    return (SKIN_HEADER + struct.pack(">I", zlib.crc32(SKIN_HEADER[12:]))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def fixture():
    files = {}

    def add(name, value):
        files[name] = json.dumps(value)

    for item in ITEMS:
        category = "building" if item in MARKERS else "equipment"
        add(DATA + f"recipe/{item}.json", {"result": {"id": "livingrealms:" + item, "count": 1}})
        add(DATA + f"advancement/recipes/{category}/{item}.json",
            {"rewards": {"recipes": ["livingrealms:" + item]},
             "criteria": {"has_the_recipe": {"trigger": "minecraft:recipe_unlocked",
                                             "conditions": {"recipes": "livingrealms:" + item}},
                          "has_material": {"trigger": "minecraft:inventory_changed"}},
             "requirements": [["has_material", "has_the_recipe"]]})
        add(ASSETS + f"items/{item}.json",
            {"model": {"model": "livingrealms:item/" + item}})
        add(ASSETS + f"models/item/{item}.json",
            {"textures": {"layer0": "livingrealms:item/" + item}})
        files[ASSETS + f"textures/item/{item}.png"] = b"fixture"
    for marker in MARKERS:
        add(ASSETS + f"blockstates/{marker}.json", {"variants": {"": {"model": "livingrealms:block/" + marker}}})
        add(ASSETS + f"models/block/{marker}.json", {"parent": "minecraft:block/cube_all"})
        add(DATA + f"loot_table/blocks/{marker}.json",
            {"pools": [{"entries": [{"type": "minecraft:item", "name": "livingrealms:" + marker}]}]})
    add("data/minecraft/tags/block/mineable/pickaxe.json",
        {"replace": False, "values": ["livingrealms:" + marker for marker in MARKERS]})
    for lang in ("en_us", "ru_ru"):
        add(ASSETS + f"lang/{lang}.json",
            {("block" if item in MARKERS else "item") + ".livingrealms." + item: item for item in ITEMS})
    for variant in CITIZEN_SKINS:
        files[ASSETS + f"textures/entity/citizen/{variant}.png"] = SKIN_HEADER
    for variant in CITIZEN_LAYERS:
        files[ASSETS + f"textures/entity/citizen/{variant}.png"] = layer_png(
            variant not in ("layers/coat/0", "layers/apron/0", "layers/age_marks/0", "layers/beard/0"))
    add(MIXINS, {"package": "example", "client": ["ClientMixin"]})
    files["example/ClientMixin.class"] = b"fixture"
    return files


class ResourceTest(unittest.TestCase):
    def check(self, files, error=None):
        with TemporaryDirectory() as directory:
            path = Path(directory) / "mod.jar"
            with ZipFile(path, "w") as jar:
                for name, value in files.items():
                    jar.writestr(name, value)
            if error is None:
                verify(path)
            else:
                with self.assertRaisesRegex(ValueError, error):
                    verify(path)

    def test_complete(self):
        self.check(fixture())

    def test_missing_packaged_links(self):
        for name in (ASSETS + "textures/item/realm_wand.png",
                     DATA + "recipe/capital_block.json", "example/ClientMixin.class",
                     ASSETS + "models/block/settlement_block.json"):
            with self.subTest(name=name):
                files = fixture()
                del files[name]
                self.check(files, "missing or duplicate")

    def test_invalid_json_and_output(self):
        name = DATA + "recipe/capital_block.json"
        for value, error in (("{", "recipe/capital_block"),
                             ('{"result": {}, "result": {}}', "duplicate JSON key"),
                             ('{"result": {"id":"livingrealms:realm_wand","count":1}}', "wrong recipe output")):
            with self.subTest(value=value):
                files = fixture()
                files[name] = value
                self.check(files, error)

    def test_recipe_unlock_26_3_and_requirements(self):
        for item in ITEMS:
            category = "building" if item in MARKERS else "equipment"
            name = DATA + f"advancement/recipes/{category}/{item}.json"
            files = fixture()
            document = json.loads(files[name])
            conditions = document["criteria"]["has_the_recipe"]["conditions"]
            conditions["recipe"] = conditions.pop("recipes")
            files[name] = json.dumps(document)
            self.check(files, "invalid 26.3 recipe_unlocked")
            conditions["recipes"] = conditions.pop("recipe")
            document["requirements"] = [["has_material", "unknown"]]
            files[name] = json.dumps(document)
            self.check(files, "criteria/requirements mismatch")
            document["requirements"] = [["has_material", "has_the_recipe"]]
            conditions["recipes"] = ["livingrealms:" + item]
            files[name] = json.dumps(document)
            self.check(files)

    def test_citizen_skin_packaging_and_header(self):
        for variant in CITIZEN_SKINS + CITIZEN_LAYERS:
            name = ASSETS + f"textures/entity/citizen/{variant}.png"
            files = fixture()
            del files[name]
            self.check(files, "missing or duplicate")
            for bad in (b"", b"not a PNG", SKIN_HEADER[:19] + b"\x20" + SKIN_HEADER[20:]):
                files = fixture()
                files[name] = bad
                self.check(files, "invalid 64x64 RGBA citizen skin header")

    def test_generated_layer_payload_and_absent_overlay(self):
        valid = layer_png()
        verify_layer_png(valid, "layers/eyes/0")
        verify_layer_png(layer_png(False), "layers/coat/0")
        corrupt = bytearray(valid)
        corrupt[40] ^= 1
        for data, error in ((valid[:-1], "truncated layer chunk"),
                            (bytes(corrupt), "invalid layer chunk CRC"),
                            (layer_png(False), "opaque and transparent")):
            with self.subTest(error=error):
                with self.assertRaisesRegex(ValueError, error):
                    verify_layer_png(data, "layers/eyes/0")
        with self.assertRaisesRegex(ValueError, "must be transparent"):
            verify_layer_png(valid, "layers/apron/0")
        files = fixture()
        files[ASSETS + "textures/entity/citizen/layers/eyes/0.png"] = bytes(corrupt)
        self.check(files, "invalid layer chunk CRC")

    def test_missing_translation_and_bad_tag(self):
        files = fixture()
        files[ASSETS + "lang/ru_ru.json"] = "{}"
        self.check(files, "missing translation")
        files = fixture()
        files["data/minecraft/tags/block/mineable/pickaxe.json"] = '{"replace":true,"values":[]}'
        self.check(files, "incorrect mining tag")


ART_LAYERS = Path(__file__).resolve().parents[1] / (
    "modules/core/src/main/resources/assets/livingrealms/textures/entity/citizen/layers")
ART_VARIANTS = range(3)


def alpha_mask(layer, variant):
    data = (ART_LAYERS / layer / f"{variant}.png").read_bytes()
    verify_layer_png(data, f"layers/{layer}/{variant}")
    cursor = len(PNG_SIGNATURE)
    compressed = []
    while cursor < len(data):
        size, kind = struct.unpack_from(">I4s", data, cursor)
        if kind == b"IDAT":
            compressed.append(data[cursor + 8:cursor + 8 + size])
        cursor += size + 12
    raw = zlib.decompress(b"".join(compressed))
    return {(x, y) for y in range(64) for x in range(64)
            if raw[y * LAYER_ROW_BYTES + x * 4 + 4]}


class CitizenLayerArtTest(unittest.TestCase):
    def test_face_details_stay_on_the_front_face(self):
        front = set(product(range(8, 16), range(8, 16)))
        for layer, variant in product(("eyes", "face", "nose", "eyebrows", "lips"), ART_VARIANTS):
            with self.subTest(layer=layer, variant=variant):
                self.assertLessEqual(alpha_mask(layer, variant), front)

    def test_no_hair_or_face_feature_covers_an_eye(self):
        for eye in ART_VARIANTS:
            eyes = alpha_mask("eyes", eye)
            for layer, variant in product(("hair", "face", "nose", "eyebrows", "lips", "age_marks", "beard"), ART_VARIANTS):
                with self.subTest(eye=eye, layer=layer, variant=variant):
                    mask = alpha_mask(layer, variant)
                    # The raised front shell occupies x=40..47 instead of 8..15.
                    if layer == "hair":
                        mask |= {(x - 32, y) for x, y in mask if 40 <= x < 48 and 8 <= y < 16}
                    self.assertFalse(eyes & mask, f"overlap at {sorted(eyes & mask)}")


if __name__ == "__main__":
    unittest.main()
