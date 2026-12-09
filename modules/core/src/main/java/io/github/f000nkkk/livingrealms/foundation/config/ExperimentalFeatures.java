package io.github.f000nkkk.livingrealms.foundation.config;

/** Process-wide opt-in for unfinished features. Read once during feature initialization. */
public final class ExperimentalFeatures {
    public static final String PROPERTY = "livingrealms.experimental";
    public static final String SURVEY_GPU_PROPERTY = "livingrealms.experimental.surveyGpu";

    private ExperimentalFeatures() {}

    /** Only the explicit case-insensitive value true enables experimental mode. */
    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    /** Unvalidated graphics path requires independent opt-in; gameplay experiments do not need it. */
    public static boolean surveyGpuEnabled() {
        return enabled() && Boolean.getBoolean(SURVEY_GPU_PROPERTY);
    }
}
