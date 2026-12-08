package io.github.f000nkkk.livingrealms.foundation.config;

/** Process-wide opt-in for unfinished features. Read once during feature initialization. */
public final class ExperimentalFeatures {
    public static final String PROPERTY = "livingrealms.experimental";

    private ExperimentalFeatures() {}

    /** Only the explicit case-insensitive value true enables experimental mode. */
    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }
}
