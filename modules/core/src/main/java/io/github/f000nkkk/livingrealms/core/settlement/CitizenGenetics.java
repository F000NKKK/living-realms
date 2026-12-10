package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

/** Pure version-one genetic kernel; callers persist the resulting packed genome. */
public final class CitizenGenetics {

    public static final int VERSION = 1;
    public static final int LOCUS_COUNT = 8;
    public static final int ALLELE_BITS = 4;
    public static final int ALLELE_COUNT = 1 << ALLELE_BITS;
    private static final int ALLELE_MASK = ALLELE_COUNT - 1;
    private static final int LOCUS_BITS = 2 * ALLELE_BITS;
    private static final long GOLDEN_GAMMA = 0x9e3779b97f4a7c15L;
    private static final long FOUNDER_DOMAIN = 0x464f554e44455231L;
    private static final long CHILD_DOMAIN = 0x4348494c445f5631L;

    private CitizenGenetics() {}

    public enum Locus {
        SKIN, EYES, HAIR, FACE, NOSE, EYEBROWS, LIPS, HEIGHT
    }

    /** All 64 bits are meaningful: eight pairs of four-bit alleles. */
    public record Genome(long packed) {
        public int first(Locus locus) {
            return (int) (packed >>> (locus.ordinal() * LOCUS_BITS)) & ALLELE_MASK;
        }

        public int second(Locus locus) {
            return (int) (packed >>> (locus.ordinal() * LOCUS_BITS + ALLELE_BITS)) & ALLELE_MASK;
        }

        /** Provisional dominance ranking; independent of asset registry ordering. */
        public int phenotype(Locus locus) {
            return Math.max(first(locus), second(locus));
        }
    }

    public static Genome founder(long worldSeed, UUID citizen) {
        return new Genome(mix(seed(worldSeed, citizen) ^ FOUNDER_DOMAIN));
    }

    /** Parent order is significant; one allele from each parent at every locus. */
    public static Genome inherit(long worldSeed, UUID child, Genome firstParent, Genome secondParent) {
        long choices = mix(seed(worldSeed, child) ^ CHILD_DOMAIN);
        long packed = 0;
        for (Locus locus : Locus.values()) {
            int index = locus.ordinal();
            int first = ((choices >>> (index * 2)) & 1L) == 0
                    ? firstParent.first(locus) : firstParent.second(locus);
            int second = ((choices >>> (index * 2 + 1)) & 1L) == 0
                    ? secondParent.first(locus) : secondParent.second(locus);
            packed |= (long) (first | (second << ALLELE_BITS)) << (index * LOCUS_BITS);
        }
        return new Genome(packed);
    }

    private static long seed(long worldSeed, UUID citizen) {
        return mix(worldSeed ^ citizen.getMostSignificantBits())
                ^ mix(citizen.getLeastSignificantBits() + GOLDEN_GAMMA);
    }

    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
