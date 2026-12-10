package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CitizenGeneticsTest {

    @Test
    void allPackedLociDecodeIndependently() {
        var genome = new CitizenGenetics.Genome(0xfedcba9876543210L);
        for (var locus : CitizenGenetics.Locus.values()) {
            int index = locus.ordinal();
            assertEquals(index * 2, genome.first(locus));
            assertEquals(index * 2 + 1, genome.second(locus));
            assertEquals(index * 2 + 1, genome.phenotype(locus));
        }
        var reverse = new CitizenGenetics.Genome(0x0f0f0f0f0f0f0f0fL);
        for (var locus : CitizenGenetics.Locus.values()) {
            assertEquals(15, reverse.phenotype(locus));
        }
    }

    @Test
    void foundersAreDeterministicAndSeedSensitive() {
        var citizen = new UUID(12, 34);
        var genome = CitizenGenetics.founder(42, citizen);
        assertEquals(genome, CitizenGenetics.founder(42, citizen));
        assertNotEquals(genome, CitizenGenetics.founder(43, citizen));
        assertNotEquals(genome, CitizenGenetics.founder(42, new UUID(13, 34)));
        assertNotEquals(genome, CitizenGenetics.founder(42, new UUID(12, 35)));
    }

    @Test
    void childrenInheritOneAlleleFromEachParent() {
        var first = new CitizenGenetics.Genome(0x2121212121212121L);
        var second = new CitizenGenetics.Genome(0x4343434343434343L);
        int[] firstCounts = new int[2];
        int[] secondCounts = new int[2];
        for (int i = 0; i < 256; i++) {
            var id = new UUID(19, i);
            var child = CitizenGenetics.inherit(42, id, first, second);
            assertEquals(child, CitizenGenetics.inherit(42, id, first, second));
            for (var locus : CitizenGenetics.Locus.values()) {
                int a = child.first(locus);
                int b = child.second(locus);
                assertTrue(a == 1 || a == 2);
                assertTrue(b == 3 || b == 4);
                firstCounts[a - 1]++;
                secondCounts[b - 3]++;
                assertEquals(b, child.phenotype(locus));
            }
        }
        for (int count : firstCounts) assertTrue(count > 0);
        for (int count : secondCounts) assertTrue(count > 0);
    }

    @Test
    void versionOneGenomesRemainCompatibleWithPersistedReferenceVectors() {
        assertEquals(1, CitizenGenetics.VERSION);
        var first = new CitizenGenetics.Genome(0xfedcba9876543210L);
        var second = new CitizenGenetics.Genome(0x0123456789abcdefL);
        // Fixed unsigned 64-bit reference vectors, including signed seed boundaries.
        long[][] vectors = {
                {42L, 12L, 34L, 0x8fb487c819688311L, 0x0e3d5b7997a5c2f1L},
                {-1L, -2L, -3L, 0xa9ec5453a48f171dL, 0x0e2c4a6886b4c2f0L},
                {0L, 0L, 0L, 0xf410799101f1511fL, 0x0e3d4a7887b4c2e1L},
                {42L, 19L, 7L, 0xda81f382c4da32c1L, 0x0f2c4b7997b4c3e0L}
        };
        for (long[] vector : vectors) {
            var id = new UUID(vector[1], vector[2]);
            assertEquals(vector[3], CitizenGenetics.founder(vector[0], id).packed());
            assertEquals(vector[4], CitizenGenetics.inherit(vector[0], id, first, second).packed());
        }
    }

    @Test
    void homozygousParentsTransmitFixedAlleles() {
        var first = new CitizenGenetics.Genome(0x1111111111111111L);
        var second = new CitizenGenetics.Genome(0xeeeeeeeeeeeeeeeeL);
        var id = new UUID(1, 2);
        assertEquals(0xe1e1e1e1e1e1e1e1L,
                CitizenGenetics.inherit(0, id, first, second).packed());
        assertEquals(0x1e1e1e1e1e1e1e1eL,
                CitizenGenetics.inherit(0, id, second, first).packed());
    }
}
