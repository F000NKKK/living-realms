package io.github.f000nkkk.livingrealms.platform.spatial;

import static java.util.Objects.requireNonNull;

/**
 * Identity of the borrowed render target and live world. Not a frame identity:
 * a generation can accept successive authorized snapshots in this scope.
 * Only the render owner compares and retains these opaque identities.
 */
public record SurveyRenderScope(Object connection, Object world, Object target,
        Object colorView, Object depthView, int width, int height) {

    public SurveyRenderScope {
        requireNonNull(connection);
        requireNonNull(world);
        requireNonNull(target);
        requireNonNull(colorView);
        requireNonNull(depthView);
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid trusted render target dimensions");
        }
    }

    /** Value-equal replacement objects are not the same foreign resource. */
    public boolean matches(SurveyRenderScope other) {
        requireNonNull(other);
        return connection == other.connection && world == other.world
                && target == other.target && colorView == other.colorView
                && depthView == other.depthView && width == other.width && height == other.height;
    }
}
