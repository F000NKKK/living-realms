package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Learned skills, independent of biological identity. The upper four bits are reserved. */
public record CitizenSkills(long packed) {
    public static final int MAX_EXPERIENCE = 4095;
    public static final CitizenSkills EMPTY = new CitizenSkills(0);
    private static final long USED_BITS = (1L << 60) - 1;

    public CitizenSkills {
        if ((packed & ~USED_BITS) != 0) throw new IllegalArgumentException("Invalid packed skills");
    }

    /** Explicit stable field offsets; enum reordering must not change the stored layout. */
    public enum Trade {
        BUILDER(0), FARMER(12), CRAFTER(24), WOODWORKER(36), MINER(48);

        private final int shift;
        Trade(int shift) { this.shift = shift; }
    }

    public int experience(Trade trade) {
        return (int) ((packed >>> requireNonNull(trade).shift) & MAX_EXPERIENCE);
    }

    public CitizenSkills gain(Trade trade, int amount) {
        requireNonNull(trade);
        if (amount <= 0) throw new IllegalArgumentException("Experience gain must be positive");
        long next = Math.min(MAX_EXPERIENCE, (long) experience(trade) + amount);
        long mask = (long) MAX_EXPERIENCE << trade.shift;
        return new CitizenSkills((packed & ~mask) | (next << trade.shift));
    }

    public enum Rank { NOVICE, APPRENTICE, JOURNEYMAN, EXPERT, MASTER }

    public Rank rank(Trade trade) {
        int xp = experience(trade);
        if (xp < 100) return Rank.NOVICE;
        if (xp < 500) return Rank.APPRENTICE;
        if (xp < 1500) return Rank.JOURNEYMAN;
        if (xp < 3000) return Rank.EXPERT;
        return Rank.MASTER;
    }

    /** No specialization before the first apprenticeship threshold.
     * Equal experience selects the lower stable field offset. */
    public Option<Trade> specialization() {
        Trade best = null;
        // Score the stored field offset as a secondary key. Six low bits
        // suffice for all offsets, so one XP always outranks any tie-break.
        int highest = (99 << 6) | 63;
        for (var trade : Trade.values()) {
            int score = (experience(trade) << 6) | (63 - trade.shift);
            if (score > highest) {
                best = trade;
                highest = score;
            }
        }
        return best == null ? none() : some(best);
    }
}
