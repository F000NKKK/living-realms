package io.github.f000nkkk.livingrealms.foundation.validation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Immutable path of literal field names or index labels, not a parsed dotted string. */
public record ValidationPath(List<String> segments) {

    public ValidationPath {
        segments = List.copyOf(segments);
    }

    public static ValidationPath root() {
        return new ValidationPath(List.of());
    }

    public ValidationPath child(String segment) {
        Objects.requireNonNull(segment, "segment");
        var copy = new ArrayList<>(segments);
        copy.add(segment);
        return new ValidationPath(copy);
    }
}
