package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;

/** Immutable membership and deterministic key order; payload immutability is a caller contract. */
public final class RegistrySnapshot<T> implements RegistryView<T> {

    private final Revision revision;
    private final Map<NamespacedId, T> values;
    private final List<RegistryEntry<T>> entries;

    RegistrySnapshot(Revision revision, Map<NamespacedId, T> values) {
        this.revision = Objects.requireNonNull(revision, "revision");
        var sorted = new TreeMap<>(values);
        this.values = Map.copyOf(sorted);
        this.entries = sorted.entrySet().stream()
                .map(entry -> new RegistryEntry<>(entry.getKey(), entry.getValue()))
                .toList();
    }

    @Override
    public Revision revision() {
        return revision;
    }

    @Override
    public Option<T> find(NamespacedId id) {
        return fromNullable(values.get(Objects.requireNonNull(id, "id")));
    }

    @Override
    public List<RegistryEntry<T>> entries() {
        return entries;
    }
}
