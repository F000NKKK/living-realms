package io.github.f000nkkk.livingrealms.foundation.identity;

import java.util.Objects;
import java.util.regex.Pattern;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Canonical, case-sensitive resource identity independent of Minecraft. */
public record NamespacedId(String namespace, String path) implements Comparable<NamespacedId> {

    private static final String NAMESPACE_PATTERN = "[a-z0-9_.-]+";
    private static final String PATH_PATTERN = "[a-z0-9_./-]+";
    private static final String SEPARATOR = ":";
    private static final int NAMESPACE_GROUP = 1;
    private static final int PATH_GROUP = 2;
    private static final Pattern NAMESPACE = Pattern.compile(NAMESPACE_PATTERN);
    private static final Pattern PATH = Pattern.compile(PATH_PATTERN);
    private static final Pattern FULL = Pattern.compile("(" + NAMESPACE_PATTERN + ")" + SEPARATOR
            + "(" + PATH_PATTERN + ")");

    public NamespacedId {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(path, "path");
        if (!NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Invalid trusted namespace");
        }
        if (!PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid trusted path");
        }
    }

    public static boolean isValid(String value) {
        return value != null && FULL.matcher(value).matches();
    }

    public static Result<NamespacedId, InvalidNamespacedId> parse(String value) {
        if (value == null) {
            return err(new InvalidNamespacedId(fromNullable(value)));
        }
        var matcher = FULL.matcher(value);
        if (!matcher.matches()) {
            return err(new InvalidNamespacedId(fromNullable(value)));
        }
        return ok(new NamespacedId(matcher.group(NAMESPACE_GROUP), matcher.group(PATH_GROUP)));
    }

    @Override
    public String toString() {
        return namespace + SEPARATOR + path;
    }

    @Override
    public int compareTo(NamespacedId other) {
        int comparison = namespace.compareTo(other.namespace);
        return comparison == 0 ? path.compareTo(other.path) : comparison;
    }
}
