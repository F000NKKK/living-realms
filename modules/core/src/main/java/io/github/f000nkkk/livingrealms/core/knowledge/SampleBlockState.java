package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Stable block state identity; never a loader-specific runtime registry index. */
public record SampleBlockState(NamespacedId block, Map<String, String> properties) {

    public static final int MAX_IDENTIFIER_LENGTH = 256;
    public static final int MAX_PROPERTIES = 32;
    public static final int MAX_PROPERTY_LENGTH = 128;

    public SampleBlockState {
        requireNonNull(block);
        properties = Map.copyOf(properties);
    }

    /** Bounded UTF-16 metadata; storage codecs must separately enforce their encoded byte limits. */
    public boolean fitsMetadata() {
        if (block.namespace().length() > MAX_IDENTIFIER_LENGTH
                || block.path().length() > MAX_IDENTIFIER_LENGTH
                || properties.size() > MAX_PROPERTIES) {
            return false;
        }
        for (var entry : properties.entrySet()) {
            if (entry.getKey().length() > MAX_PROPERTY_LENGTH || entry.getValue().length() > MAX_PROPERTY_LENGTH) {
                return false;
            }
        }
        return true;
    }
}
