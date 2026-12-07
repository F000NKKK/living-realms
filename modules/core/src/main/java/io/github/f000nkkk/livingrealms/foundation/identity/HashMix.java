package io.github.f000nkkk.livingrealms.foundation.identity;

/** Deterministic non-cryptographic mixing for in-memory hash tables. */
public final class HashMix {

    private static final int MIX_SHIFT = 33;
    private static final long MIX_FIRST = 0xff51afd7ed558ccdL;
    private static final long MIX_SECOND = 0xc4ceb9fe1a85ec53L;

    private HashMix() {}

    /** Mix all 64 input bits before narrowing to the low 32 hash bits. */
    public static int longToInt(long key) {
        long mixed = key;
        mixed ^= mixed >>> MIX_SHIFT;
        mixed *= MIX_FIRST;
        mixed ^= mixed >>> MIX_SHIFT;
        mixed *= MIX_SECOND;
        mixed ^= mixed >>> MIX_SHIFT;
        return (int) mixed;
    }
}
