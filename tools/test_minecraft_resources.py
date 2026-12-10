import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from verify_minecraft_resources import ASSETS, DATA, ITEMS, MARKERS, MIXINS, CITIZEN_SKINS, CITIZEN_LAYERS, SKIN_HEADER, verify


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
    for variant in CITIZEN_SKINS + CITIZEN_LAYERS:
        files[ASSETS + f"textures/entity/citizen/{variant}.png"] = SKIN_HEADER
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

    def test_missing_translation_and_bad_tag(self):
        files = fixture()
        files[ASSETS + "lang/ru_ru.json"] = "{}"
        self.check(files, "missing translation")
        files = fixture()
        files["data/minecraft/tags/block/mineable/pickaxe.json"] = '{"replace":true,"values":[]}'
        self.check(files, "incorrect mining tag")


if __name__ == "__main__":
    unittest.main()
