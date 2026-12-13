import json
import struct
import zlib
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from preview_citizen_faces import composite_face, renderer_palette, contact_sheet, ORDER
from verify_minecraft_resources import ASSETS, DATA, ITEMS, MARKERS, MIXINS, CITIZEN_SKINS, CITIZEN_LAYERS, SKIN_HEADER, decode_layer_png, png_header, texture_size, verify, verify_eye_dilation, verify_eye_translation, verify_layer_png


def layer_png(opaque=True, pixel=(0, 0), color=(96, 96, 96, 255), size=64, eyes=False, lid=None, gaze="center", mismatched=False, dilated=False, hair_palette=False):
    def chunk(kind, payload):
        return struct.pack(">I", len(payload)) + kind + payload + struct.pack(">I", zlib.crc32(kind + payload))
    row_bytes = size * 4 + 1
    rows = bytearray(size * row_bytes)
    if hair_palette:
        for y in range(64):
            start = y * row_bytes + 1
            rows[start:start + 64 * 4] = bytes(color) * 64
    elif eyes or lid:
        if lid:
            for x in (18, 26):
                for y in ((23,) if lid == "closed" else (22, 23)):
                    for dx in range(4):
                        value = 220 if dx in (0, 3) else 70
                        offset = y * row_bytes + 1 + (x + dx) * 4
                        rows[offset:offset + 4] = bytes((value, value, value, 255))
        else:
            for x in (36, 52):
                shift = {"center": 0, "left": -1, "right": 1}[
                    "right" if mismatched and x == 52 else gaze]
                for y in range(44, 48):
                    for dx in range(8):
                        iris_x = dx - 2 - shift
                        center_column = iris_x in (1, 2)
                        center_row = y in (45, 46)
                        pupil = center_column or center_row if dilated else center_column and center_row
                        value = (35 if pupil else 70) if 0 <= iris_x < 4 else 220
                        offset = y * row_bytes + 1 + (x + dx) * 4
                        rows[offset:offset + 4] = bytes((value, value, value, 255))
    elif opaque:
        x, y = pixel
        start = y * row_bytes + 1 + x * 4
        rows[start:start + 4] = bytes(color)
    header = png_header(size)
    return (header + struct.pack(">I", zlib.crc32(header[12:]))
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
        labels = {("block" if item in MARKERS else "item") + ".livingrealms." + item: item for item in ITEMS}
        labels.update({"tooltip.livingrealms.founding." + suffix: suffix
                       for suffix in (*MARKERS, "preview", "confirm")})
        add(ASSETS + f"lang/{lang}.json", labels)
    for variant in CITIZEN_SKINS:
        files[ASSETS + f"textures/entity/citizen/{variant}.png"] = SKIN_HEADER
    for variant in CITIZEN_LAYERS:
        files[ASSETS + f"textures/entity/citizen/{variant}.png"] = layer_png(
            variant not in ("layers/coat/0", "layers/apron/0", "layers/age_marks/0", "layers/beard/0"),
            size=texture_size(variant), eyes=variant.startswith("layers/eyes/"),
            lid=variant.rsplit("/", 1)[-1] if variant in ("layers/eyes/half", "layers/eyes/closed") else None,
            gaze=next((d for d in ("left", "right") if f"{d}-" in variant), "center"),
            dilated="eyes/dim-" in variant, hair_palette=variant == "layers/hair/voxels")
    add(MIXINS, {"package": "example", "client": ["ClientMixin"]})
    files["example/ClientMixin.class"] = b"fixture"
    return files


class ResourceTest(unittest.TestCase):
    def test_fabric_client_bootstrap_is_not_registered_on_a_physical_server(self):
        root = Path(__file__).resolve().parents[1]
        manifest = json.loads((root / "platform/launchers/fabric/src/main/resources/fabric.mod.json").read_text())
        entrypoints = manifest["entrypoints"]
        self.assertTrue(all(".client." not in entry for entry in entrypoints["main"]))
        self.assertTrue(all(".client." in entry for entry in entrypoints["client"]))
        self.assertNotIn(MIXINS, manifest["mixins"])
        self.assertIn({"config": MIXINS, "environment": "client"}, manifest["mixins"])
        config = json.loads((root / "platform/minecraft/shared/src/main/resources" / MIXINS).read_text())
        self.assertTrue(config["client"])
        self.assertFalse(config.get("mixins"))
        self.assertFalse(config.get("server"))

    def test_existing_skins_do_not_leave_two_mismatched_rear_texture_seams(self):
        root = (Path(__file__).resolve().parents[1] / "platform/minecraft/shared/src/main/resources"
                / ASSETS / "textures/entity/citizen")
        variants = [*(root.glob("*.png")), *((root / "layers/skin").glob("*.png"))]
        self.assertEqual(len(variants), 6)
        for atlas in variants:
            size, pixels = decode_layer_png(atlas.read_bytes(), "layers/skin/0")
            def rgba(x, y):
                index = 4 * (y * size + x)
                return pixels[index:index+4]
            for y in range(8, 16):
                with self.subTest(atlas=atlas.name, row=y):
                    self.assertEqual(rgba(0, y), rgba(31, y))
                    self.assertEqual(rgba(23, y), rgba(24, y))

    def test_authored_cuffs_and_ears_keep_the_original_atlas_regions(self):
        root = Path(__file__).resolve().parents[1] / "platform/minecraft/shared/src/main/resources" / ASSETS
        atlas = root / "textures/entity/citizen/layers"

        def rectangle(x, y, w, h):
            return {(px, py) for py in range(y, y + h) for px in range(x, x + w)}

        def faces(part, visible_height=None, bottom=True):
            u, v, w, h, d = part
            result = rectangle(u, v + d, 2 * w + 2 * d, h if visible_height is None else visible_height)
            result |= rectangle(u + d, v, w, d)
            if bottom:
                result |= rectangle(u + d + w, v, w, d)
            return result

        head, torso = (0, 0, 8, 8, 8), (16, 16, 8, 12, 4)
        arms = ((40, 16, 4, 12, 4), (32, 48, 4, 12, 4))
        legs = ((0, 16, 4, 12, 4), (16, 48, 4, 12, 4))
        for index in range(3):
            for layer in ("skin", "shirt"):
                with self.subTest(variant=index, layer=layer):
                    message = f"layers/{layer}/{index}"
                    data = (atlas / layer / f"{index}.png").read_bytes()
                    verify_layer_png(data, message)
                    size, rgba = decode_layer_png(data, message)
                    expected = faces(torso)
                    if layer == "skin":
                        expected |= faces(head)
                        for part in (*arms, *legs):
                            expected |= faces(part)
                    else:
                        for part in arms:
                            expected |= faces(part, visible_height=8, bottom=False)
                    actual = {(i % size, i // size) for i, alpha in enumerate(rgba[3::4]) if alpha}
                    self.assertEqual(expected, actual)

                    def light(x, y):
                        return sum(rgba[(y * size + x) * 4:(y * size + x) * 4 + 3]) / 3

                    hem = 7 if layer == "skin" else 8
                    for u, v, width, _, depth in arms:
                        y = v + depth + hem - 1
                        # Cuffs wrap continuously from face to face, above a darker stitch.
                        self.assertLess(max(light(x, y) for x in range(u, u + 2 * width + 2 * depth))
                                        - min(light(x, y) for x in range(u, u + 2 * width + 2 * depth)), 20)
                        for x in range(u, u + 2 * width + 2 * depth):
                            self.assertGreater(light(x, y) - light(x, y - 1), 18)
                    if layer == "skin":
                        self.assertGreater(light(3, 12) - light(3, 13), 28)
                        self.assertGreater(light(20, 12) - light(20, 13), 28)

    def test_blink_frames_keep_the_same_eye_apertures_and_are_required(self):
        for frame in ("half", "closed"):
            verify_layer_png(layer_png(size=128, lid=frame), f"layers/eyes/{frame}")
        with self.assertRaisesRegex(ValueError, "inside both eye apertures"):
            verify_layer_png(layer_png(size=128, lid="half"), "layers/eyes/closed")
        files = fixture()
        name = ASSETS + "textures/entity/citizen/layers/eyes/closed.png"
        del files[name]
        self.check(files, "missing or duplicate")

    def test_open_glances_keep_both_sockets_and_cannot_cross_the_eyes(self):
        for direction in ("left", "right"):
            verify_layer_png(layer_png(size=256, eyes=True, gaze=direction), f"layers/eyes/{direction}-0")
        with self.assertRaisesRegex(ValueError, "same local gaze"):
            verify_layer_png(layer_png(size=256, eyes=True, gaze="left", mismatched=True), "layers/eyes/left-0")
        with self.assertRaisesRegex(ValueError, "hard-edged integer texel offset"):
            verify_layer_png(layer_png(size=256, eyes=True), "layers/eyes/right-0")

    def test_glance_frames_are_exact_translations_not_blended_positions(self):
        center = layer_png(size=256, eyes=True)
        for direction in ("left", "right"):
            frame = f"layers/eyes/{direction}-0"
            verify_eye_translation(center, layer_png(size=256, eyes=True, gaze=direction), frame)
            with self.assertRaisesRegex(ValueError, "without blending"):
                verify_eye_translation(center, center, frame)

    def test_dim_frames_enlarge_only_the_pupil_at_each_gaze_offset(self):
        for direction in ("center", "left", "right"):
            frame = "layers/eyes/" + ("0" if direction == "center" else f"{direction}-0")
            bright = layer_png(size=256, eyes=True, gaze=direction)
            dim = layer_png(size=256, eyes=True, gaze=direction, dilated=True)
            verify_eye_dilation(bright, dim, frame)
            with self.assertRaisesRegex(ValueError, "only enlarge"):
                verify_eye_dilation(bright, bright, frame)

    def test_double_resolution_mouth_uses_the_same_eye_clearance(self):
        verify_layer_png(layer_png(size=128, pixel=(23, 28)), "layers/lips/0")
        for pixel in ((19, 23), (29, 22), (83, 23), (93, 22)):
            with self.subTest(pixel=pixel), self.assertRaisesRegex(ValueError, "lips layer obscures a pupil"):
                verify_layer_png(layer_png(size=128, pixel=pixel), "layers/lips/0")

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
            header = png_header(texture_size(variant))
            for bad in (b"", b"not a PNG", header[:19] + b"\x20" + header[20:]):
                files = fixture()
                files[name] = bad
                self.check(files, f"invalid {texture_size(variant)}x{texture_size(variant)} RGBA citizen skin header")

    def test_generated_layer_payload_and_absent_overlay(self):
        valid = layer_png()
        verify_layer_png(valid, "layers/shirt/0")
        verify_layer_png(layer_png(False), "layers/coat/0")
        corrupt = bytearray(valid)
        corrupt[40] ^= 1
        for data, error in ((valid[:-1], "truncated layer chunk"),
                            (bytes(corrupt), "invalid layer chunk CRC"),
                            (layer_png(False), "opaque and transparent")):
            with self.subTest(error=error):
                with self.assertRaisesRegex(ValueError, error):
                    verify_layer_png(data, "layers/shirt/0")
        with self.assertRaisesRegex(ValueError, "must be transparent"):
            verify_layer_png(valid, "layers/apron/0")
        files = fixture()
        files[ASSETS + "textures/entity/citizen/layers/shirt/0.png"] = bytes(corrupt)
        self.check(files, "invalid layer chunk CRC")

    def test_rejects_packaged_legacy_hair_textures(self):
        files = fixture()
        files[ASSETS + "textures/entity/citizen/layers/hair/0.png"] = layer_png()
        self.check(files, "must not package retired flat textures")

    def test_face_tints_and_voxel_palette_coverage(self):
        for layer in ("face", "nose", "eyebrows", "lips", "hair", "age_marks", "beard"):
            with self.subTest(layer=layer):
                with self.assertRaisesRegex(ValueError, "neutral grayscale"):
                    variant = "layers/hair/voxels" if layer == "hair" else f"layers/{layer}/1"
                    verify_layer_png(layer_png(color=(100, 80, 60, 255), size=texture_size(variant)), variant)
        # Eye pigments are intentionally colored, unlike the tinted masks.
        verify_layer_png(layer_png(color=(100, 80, 60, 255)), "layers/shirt/1")
        with self.assertRaisesRegex(ValueError, "opaque material palette"):
            verify_layer_png(layer_png(), "layers/hair/voxels")
        verify_layer_png(layer_png(hair_palette=True), "layers/hair/voxels")

    def test_eyes_have_symmetric_apertures_and_centered_iris(self):
        verify_layer_png(layer_png(size=256, eyes=True), "layers/eyes/0")
        with self.assertRaisesRegex(ValueError, "256x256"):
            verify_layer_png(layer_png(), "layers/eyes/0")
        with self.assertRaisesRegex(ValueError, "symmetric centered apertures"):
            verify_layer_png(layer_png(size=256, pixel=(36, 44)), "layers/eyes/0")

    def test_all_face_layers_must_leave_eye_apertures_clear(self):
        for layer in ("face", "nose", "eyebrows", "lips", "age_marks", "beard"):
            for pixel in ((9, 11), (46, 11)):
                with self.subTest(layer=layer, pixel=pixel):
                    with self.assertRaisesRegex(ValueError, "obscures a pupil"):
                        variant = f"layers/{layer}/1"
                        size = texture_size(variant)
                        pixel_at_size = tuple(value * (size // 64) for value in pixel)
                        verify_layer_png(layer_png(pixel=pixel_at_size, size=size), variant)

    def test_flat_face_proof_uses_normalized_uv_and_renderer_tints(self):
        source = """
        SKIN_TINT = {0xffe6b58c, 0xffb17a55, 0xff6b4835};
        LIP_TINT = {0xffb77d70, 0xff90584b, 0xff633b32};
        HAIR_TINT = {0xff493328, 0xff925c37, 0xffc7a263};
        GREY_HAIR = 0xffaaa69c;
        """
        palette = renderer_palette(source)
        assets = {}
        for layer in ORDER:
            for index in range(3):
                size = texture_size(f"layers/{layer}/{index}")
                pixels = bytearray(size * size * 4)
                if layer == "skin":
                    pixels[:] = bytes((230, 181, 140, 255)) * (size * size)
                if layer == "eyes":
                    pixels[(44 * size + 38) * 4:(44 * size + 38) * 4 + 4] = bytes((20, 40, 60, 255))
                assets[layer, index] = size, pixels
        indices = dict.fromkeys(ORDER, 0)
        face = composite_face(assets, palette, indices, 1)
        self.assertEqual(bytes((230, 181, 140, 255)), face[:4])
        self.assertEqual(bytes((20, 40, 60, 255)), face[(12 * 32 + 6) * 4:(12 * 32 + 7) * 4])
        self.assertTrue(contact_sheet(assets, palette, 1).startswith(b"\x89PNG\r\n\x1a\n"))
        with self.assertRaises(ValueError):
            contact_sheet(assets, palette, 0)

    def test_founding_preview_refusals_have_standalone_translations(self):
        languages = (Path(__file__).resolve().parents[1] / "platform/minecraft/shared/src/main/resources"
                     / ASSETS / "lang")
        reasons = ("overlap", "existing_capital", "needs_capital", "bounds", "dimension",
                   "protected", "population_capacity", "settlement_capacity")
        for language in ("en_us", "ru_ru"):
            translations = json.loads((languages / (language + ".json")).read_text(encoding="utf-8"))
            messages = set()
            for reason in reasons:
                with self.subTest(language=language, reason=reason):
                    message = translations["message.livingrealms.realm.settlement_preview_" + reason]
                    self.assertTrue(message.strip())
                    self.assertNotIn("%", message)
                    messages.add(message)
            self.assertEqual(len(reasons), len(messages))

    def test_missing_founding_tooltip_fails_packaged_resource_check(self):
        files = fixture()
        path = ASSETS + "lang/ru_ru.json"
        labels = json.loads(files[path])
        del labels["tooltip.livingrealms.founding.confirm"]
        files[path] = json.dumps(labels)
        self.check(files, "missing translation ru_ru:tooltip.livingrealms.founding.confirm")

    def test_missing_translation_and_bad_tag(self):
        files = fixture()
        files[ASSETS + "lang/ru_ru.json"] = "{}"
        self.check(files, "missing translation")
        files = fixture()
        files["data/minecraft/tags/block/mineable/pickaxe.json"] = '{"replace":true,"values":[]}'
        self.check(files, "incorrect mining tag")


if __name__ == "__main__":
    unittest.main()
