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


if __name__ == "__main__":
    unittest.main()
