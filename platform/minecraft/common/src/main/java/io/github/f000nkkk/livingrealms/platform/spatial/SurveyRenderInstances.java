package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;

/** CPU instance format: signed block X/Y/Z and opaque ARGB, four ints per unit cube. */
public final class SurveyRenderInstances {

    public static final int INTS_PER_INSTANCE = 4;
    public static final int BATCH_LIMIT = 128;
    public static final int PLACEMENT_ARGB = 0xff000000 | ZoneOverlay.PLACEMENT_COLOR;
    public static final int CLEARANCE_ARGB = 0xff000000 | ZoneOverlay.CONFLICT_COLOR;
    public static final int OTHER_ARGB = 0xffff963c;
    public static final int UNAVAILABLE_ARGB = 0xffa0a0a0;

    public enum Error { NO_CACHE, CURSOR, BUFFER }

    /** The caller consumes only next - start records; the rest of the buffer is unchanged. */
    public record Batch(int start, int next, int total) {}

    private SurveyRenderInstances() {}

    static int argb(Observation observation) {
        return switch (observation) {
            case MATCHING -> 0;
            case PLACEMENT -> PLACEMENT_ARGB;
            case CLEARANCE_CONFLICT -> CLEARANCE_ARGB;
            case OTHER_MISMATCH -> OTHER_ARGB;
            case UNAVAILABLE -> UNAVAILABLE_ARGB;
        };
    }
}
