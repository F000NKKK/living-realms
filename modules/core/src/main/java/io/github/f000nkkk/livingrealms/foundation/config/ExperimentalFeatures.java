package io.github.f000nkkk.livingrealms.foundation.config;

/** Legacy runtime switches. Standard clients and servers run with the features enabled. */
public final class ExperimentalFeatures {
    public static final String PROPERTY = "livingrealms.experimental";
    public static final String SURVEY_GPU_PROPERTY = "livingrealms.experimental.surveyGpu";

    private ExperimentalFeatures() {}

    /** The old master flag is retained as a compatibility opt-out. */
    public static boolean enabled() {
        return enabledByDefault(PROPERTY);
    }

    /** The GPU path can still be disabled separately on a driver that needs the fallback. */
    public static boolean surveyGpuEnabled() {
        return enabled() && enabledByDefault(SURVEY_GPU_PROPERTY);
    }

    private static boolean enabledByDefault(String key) {
        String value = System.getProperty(key);
        return value == null || Boolean.parseBoolean(value);
    }
}
