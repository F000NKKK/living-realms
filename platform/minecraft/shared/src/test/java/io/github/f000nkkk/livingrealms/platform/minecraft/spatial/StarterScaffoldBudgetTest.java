package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import org.junit.jupiter.api.Test;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarterScaffoldBudgetTest {
    @Test
    void firstProofCanBeAdmittedEvenWhenOrdinaryWorldLimitIsSmallerAndFullyOccupied() {
        long ordinary = 64L * 1024 * 1024;
        long proof = 96L * 1024 * 1024;
        var budgets = MinecraftRealmZones.WorldBudgets.partition(ordinary, new MemoryBudget(ordinary + proof));
        try (var world = budgets.ordinary().reserve(ordinary).ok().toOptional().orElseThrow()) {
            assertEquals(0, budgets.ordinary().availableBytes());
            try (var saving = budgets.scaffoldProof().reserve(proof).ok().toOptional().orElseThrow()) {
                assertTrue(budgets.scaffoldProof().reserve(1).isErr());
            }
            assertEquals(proof, budgets.scaffoldProof().availableBytes());
        }
        try (var saving = budgets.scaffoldProof().reserve(proof).ok().toOptional().orElseThrow()) {
            assertEquals(ordinary, budgets.ordinary().availableBytes());
        }
    }
}
