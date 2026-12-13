package io.github.f000nkkk.livingrealms.core.settlement;

/** Initial balancing policy for confirmed work units. Not a work receipt or replay ledger. */
public enum CitizenWorkExperience {
    SHELTER(CitizenSkills.Trade.BUILDER, 2),
    TRAIL(CitizenSkills.Trade.BUILDER, 2),
    TIMBER(CitizenSkills.Trade.WOODWORKER, 3),
    CRAFT(CitizenSkills.Trade.CRAFTER, 8),
    STONE(CitizenSkills.Trade.MINER, 6),
    HARVEST(CitizenSkills.Trade.FARMER, 3),
    PLANT(CitizenSkills.Trade.FARMER, 2);

    private final CitizenSkills.Trade trade;
    private final int perUnit;

    CitizenWorkExperience(CitizenSkills.Trade trade, int perUnit) {
        this.trade = trade;
        this.perUnit = perUnit;
    }

    public CitizenSkills.Trade trade() {
        return trade;
    }

    /** Zero confirmed units earn nothing. Saturation prevents unbounded or overflowing awards. */
    public int experience(int confirmedUnits) {
        if (confirmedUnits < 0) throw new IllegalArgumentException("Negative completed work");
        return (int) Math.min(CitizenSkills.MAX_EXPERIENCE, (long) confirmedUnits * perUnit);
    }
}
