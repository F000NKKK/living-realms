package io.github.f000nkkk.livingrealms.core.settlement;

import static java.util.Objects.requireNonNull;

/** Immutable render-only proportions relative to the vanilla humanoid mesh.
 * Collision and movement remain authoritative on the server. */
public record CitizenBodyShape(float headScale, float shoulderWidth, float limbWidth,
        float torsoLength, float legLength, float armLength) {

    public static final CitizenBodyShape NEUTRAL = new CitizenBodyShape(1, 1, 1, 1, 1, 1);
    private static final CitizenBodyShape INFANT = new CitizenBodyShape(1.20F, 0.82F, 0.85F, 0.78F, 0.76F, 0.80F);
    private static final CitizenBodyShape CHILD = new CitizenBodyShape(1.13F, 0.88F, 0.90F, 0.88F, 0.86F, 0.88F);
    private static final CitizenBodyShape ADOLESCENT = new CitizenBodyShape(1.04F, 0.94F, 0.95F, 0.96F, 0.96F, 0.96F);
    private static final CitizenBodyShape ADULT_FEMALE = new CitizenBodyShape(1, 0.94F, 0.93F, 1, 1, 1);
    private static final CitizenBodyShape ELDER = new CitizenBodyShape(1.02F, 0.95F, 0.94F, 0.96F, 0.98F, 0.98F);

    /** No new geometry allocation for any of the life stages. */
    public static CitizenBodyShape forLife(CitizenLifeProfile.Sex sex, CitizenLifeProfile.Stage stage) {
        requireNonNull(sex);
        return switch (requireNonNull(stage)) {
            case INFANT -> INFANT;
            case CHILD -> CHILD;
            case ADOLESCENT -> ADOLESCENT;
            case ADULT -> sex == CitizenLifeProfile.Sex.FEMALE ? ADULT_FEMALE : NEUTRAL;
            case ELDER -> ELDER;
        };
    }

    /** Vanilla limb and torso lengths are twelve model pixels.
     * Moving the pivot down compensates shortening and keeps feet planted. */
    public static final float VANILLA_SEGMENT_PIXELS = 12F;

    public static final float VANILLA_LIMB_WIDTH_PIXELS = 4;
    public static final float OUTER_LIMB_GROW_PIXELS = .25F;
    public static final float BOOT_LAYER_GROW_PIXELS = .13F;
    private static final double LEG_PIVOT_PIXELS = 1.9;
    private static final double PIXELS_PER_BLOCK = 16;

    /** Closed stance envelope, not the swept envelope of a tilted boot. */
    public StandingBoots standingBoots(float entityScale) {
        double unit = entityScale / PIXELS_PER_BLOCK;
        double shell = VANILLA_LIMB_WIDTH_PIXELS / 2.0 + OUTER_LIMB_GROW_PIXELS + BOOT_LAYER_GROW_PIXELS;
        return new StandingBoots(LEG_PIVOT_PIXELS * shoulderWidth * unit,
                shell * limbWidth * unit, shell * Math.max(limbWidth, legLength) * unit);
    }

    /** Lateral spacing and each boot's two half dimensions in blocks. */
    public record StandingBoots(double lateral, double halfWidth, double halfDepth) {}

    public float legOffset() {
        return VANILLA_SEGMENT_PIXELS * (1F - legLength);
    }

    public float upperBodyOffset() {
        return legOffset() + VANILLA_SEGMENT_PIXELS * (1F - torsoLength);
    }
}
