package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Stable block state identity; never a loader-specific runtime registry index. */
public record SampleBlockState(NamespacedId block, Map<String, String> properties) {

    public SampleBlockState {
        requireNonNull(block);
        properties = Map.copyOf(properties);
    }
}
