import unittest
from audit_block_taxonomy import audit


class BlockTaxonomyTest(unittest.TestCase):
    def test_exact_coverage(self):
        blocks = {"minecraft:stone": {}, "minecraft:poppy": {}, "example:machine": {}}
        tags = {"livingrealms:category/classified": ["minecraft:stone", "minecraft:poppy", "example:machine"]}
        result = audit(blocks, tags)
        self.assertEqual(2, result["vanilla_count"])
        self.assertEqual(2, result["classified_vanilla_count"])
        self.assertEqual([], result["missing"])
        self.assertEqual([], result["unknown"])

    def test_missing_unknown_and_hazard(self):
        blocks = {"minecraft:stone": {}, "minecraft:cactus": {}, "minecraft:poppy": {}}
        tags = {"livingrealms:category/classified": ["minecraft:stone", "minecraft:cactus", "minecraft:typo"],
                "livingrealms:hazard/damaging": ["minecraft:cactus"],
                "livingrealms:construction/wall": ["minecraft:stone", "minecraft:cactus"]}
        result = audit(blocks, tags)
        self.assertEqual(["minecraft:poppy"], result["missing"])
        self.assertEqual(["minecraft:typo"], result["unknown"])
        self.assertEqual({"livingrealms:construction/wall": ["minecraft:cactus"]},
                         result["dangerous_construction_members"])

    def test_structural_material_families_must_be_unambiguous(self):
        blocks = dict.fromkeys(("minecraft:stone", "minecraft:andesite", "minecraft:oak_planks",
                                "minecraft:glass", "minecraft:unknown", "example:hybrid"))
        tags = {"livingrealms:category/classified": list(blocks),
                "livingrealms:construction/wall": list(blocks),
                "livingrealms:material/mineral": ["minecraft:stone", "minecraft:andesite", "example:hybrid"],
                "livingrealms:material/wood": ["minecraft:oak_planks", "example:hybrid"],
                "livingrealms:material/glass": ["minecraft:glass"]}
        self.assertEqual({"example:hybrid": ["livingrealms:material/mineral", "livingrealms:material/wood"],
                          "minecraft:unknown": []},
                         audit(blocks, tags)["structural_material_issues"])
        tags["livingrealms:construction/wall"] = list(blocks)[:4]
        self.assertEqual({}, audit(blocks, tags)["structural_material_issues"])

    def test_processing_is_independent_of_material(self):
        blocks = dict.fromkeys(("minecraft:oak_slab", "minecraft:stone_slab",
                                "minecraft:oak_trapdoor", "minecraft:iron_trapdoor",
                                "minecraft:stone_stairs", "example:unknown_stairs"))
        tags = {"livingrealms:category/classified": list(blocks),
                "livingrealms:processing/slabs": ["minecraft:oak_slab", "minecraft:stone_slab"],
                "livingrealms:processing/trapdoors": ["minecraft:oak_trapdoor", "minecraft:iron_trapdoor"],
                "livingrealms:processing/stairs": ["minecraft:stone_stairs", "example:unknown_stairs"],
                "livingrealms:material/wood": ["minecraft:oak_slab", "minecraft:oak_trapdoor"],
                "livingrealms:material/mineral": ["minecraft:stone_slab", "minecraft:stone_stairs"],
                "livingrealms:material/metal": ["minecraft:iron_trapdoor"]}
        self.assertEqual({"example:unknown_stairs": []}, audit(blocks, tags)["processing_material_issues"])
        tags["livingrealms:material/mineral"].append("example:unknown_stairs")
        self.assertEqual({}, audit(blocks, tags)["processing_material_issues"])
        tags["livingrealms:material/wood"].append("minecraft:stone_slab")
        self.assertEqual({"minecraft:stone_slab": ["livingrealms:material/mineral", "livingrealms:material/wood"]},
                         audit(blocks, tags)["processing_material_issues"])


if __name__ == "__main__":
    unittest.main()
