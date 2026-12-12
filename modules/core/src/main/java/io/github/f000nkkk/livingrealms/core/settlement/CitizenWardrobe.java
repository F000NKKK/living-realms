package io.github.f000nkkk.livingrealms.core.settlement;

import static java.util.Objects.requireNonNull;

/** Pure wardrobe policy. Context is supplied by the authoritative simulation/host,
 * never inferred from genetics or from an arbitrary inventory. */
public final class CitizenWardrobe {
    public static final float COLD_THRESHOLD = 0.15F;
    public static final float HOT_THRESHOLD = 1.0F;
    public static final int NONE = 0;
    public static final int LIGHT = 1;
    public static final int HEAVY = 2;

    private CitizenWardrobe() {}

    public enum Climate { UNKNOWN, COLD, TEMPERATE, HOT }
    public enum Occupation { UNASSIGNED, BUILDER, FARMER, CRAFTER, WOODWORKER, MINER }
    public enum Means { UNKNOWN, BASIC, COMFORTABLE }

    public record Context(Climate climate, Occupation occupation, Means means) {
        public static final Context UNKNOWN = new Context(Climate.UNKNOWN, Occupation.UNASSIGNED, Means.UNKNOWN);
        public Context {
            requireNonNull(climate);
            requireNonNull(occupation);
            requireNonNull(means);
        }
    }

    public record Outfit(int coat, int apron) {}

    /** Classify the host's biome base temperature, not body temperature or weather. */
    public static Climate climate(float temperature) {
        if (!Float.isFinite(temperature)) return Climate.UNKNOWN;
        if (temperature <= COLD_THRESHOLD) return Climate.COLD;
        if (temperature >= HOT_THRESHOLD) return Climate.HOT;
        return Climate.TEMPERATE;
    }

    public static Outfit select(Context context, CitizenLifeProfile.Stage stage) {
        requireNonNull(context);
        requireNonNull(stage);
        int coat = NONE;
        if (context.climate() == Climate.COLD) {
            coat = context.means() == Means.COMFORTABLE ? HEAVY : LIGHT;
        } else if (context.climate() == Climate.TEMPERATE
                && (stage == CitizenLifeProfile.Stage.INFANT || stage == CitizenLifeProfile.Stage.ELDER)) {
            coat = LIGHT;
        }
        // Only adults have occupational clothing. Unknown work does not imply a job.
        int apron = NONE;
        if (stage == CitizenLifeProfile.Stage.ADULT) {
            apron = switch (context.occupation()) {
                case UNASSIGNED -> NONE;
                case FARMER, WOODWORKER -> LIGHT;
                case BUILDER, CRAFTER, MINER -> HEAVY;
            };
        }
        return new Outfit(coat, apron);
    }
}
