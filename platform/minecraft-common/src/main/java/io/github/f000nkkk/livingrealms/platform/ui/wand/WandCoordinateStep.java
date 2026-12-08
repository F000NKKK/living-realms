package io.github.f000nkkk.livingrealms.platform.ui.wand;

/** Session-local movement increments. Ctrl accelerates the chosen increment tenfold. */
public enum WandCoordinateStep {
    ONE(1), FIVE(5), TEN(10), CHUNK(16), TWO_CHUNKS(32), FOUR_CHUNKS(64);

    private static final WandCoordinateStep[] STEPS = values();
    private static final int FAST_MULTIPLIER = 10;
    private final int blocks;

    WandCoordinateStep(int blocks) {
        this.blocks = blocks;
    }

    public int blocks() {
        return blocks;
    }

    public int amount(boolean fast) {
        return fast ? blocks * FAST_MULTIPLIER : blocks;
    }

    public WandCoordinateStep cycle(boolean forward) {
        return STEPS[Math.floorMod(ordinal() + (forward ? 1 : -1), STEPS.length)];
    }
}
