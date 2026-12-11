package io.github.f000nkkk.livingrealms.platform.ui.wand;

/** Client-local movement increments. Ctrl accelerates the chosen increment tenfold. */
public enum WandCoordinateStep {
    ONE(1), FIVE(5), TEN(10), CHUNK(16), TWO_CHUNKS(32), FOUR_CHUNKS(64);

    public static final String CONFIG_KEY = "coordinates.step";
    private static final WandCoordinateStep[] STEPS = values();
    private static final int FAST_MULTIPLIER = 10;
    private final int blocks;

    WandCoordinateStep(int blocks) {
        this.blocks = blocks;
    }

    /** Stable numeric property, not the enum's declaration order; malformed values fall back safely. */
    public static WandCoordinateStep fromProperties(java.util.Properties properties) {
        String raw = properties.getProperty(CONFIG_KEY, "").strip();
        for (var step : STEPS) {
            if (Integer.toString(step.blocks).equals(raw)) {
                return step;
            }
        }
        return ONE;
    }

    public java.util.Properties toProperties() {
        var properties = new java.util.Properties();
        properties.setProperty(CONFIG_KEY, Integer.toString(blocks));
        return properties;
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
