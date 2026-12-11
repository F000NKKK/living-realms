package io.github.f000nkkk.livingrealms.platform.ui.render;

/** Default-on backdrop policy. Diagnostic overrides are independent of experimental mode. */
public record UiBackdropOptions(boolean enabled, boolean flipV) {
    public static final String DISABLE_PROPERTY = "livingrealms.backdrop.disabled";
    public static final String FLIP_PROPERTY = "livingrealms.backdrop.flipV";

    public static UiBackdropOptions fromProperties(String disabled, String flipOverride) {
        return new UiBackdropOptions(!Boolean.parseBoolean(disabled),
                !"false".equalsIgnoreCase(flipOverride));
    }

    /** GUI coordinates are top-down; the scene texture is sampled bottom-up by default. */
    public float textureV(float screenV) {
        return flipV ? 1f - screenV : screenV;
    }
}
