package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashSet;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;

import static java.util.Objects.requireNonNull;

/** Immutable ordered schema. Field order is part of the layout contract. */
public record ComponentSchema(NamespacedId id, int version, List<ComponentField> fields) {

    public ComponentSchema {
        requireNonNull(id);
        if (version <= 0) {
            throw new IllegalArgumentException("Schema version must be positive");
        }
        fields = List.copyOf(fields);
        var ids = new HashSet<NamespacedId>();
        for (var field : fields) {
            if (!ids.add(field.id())) {
                throw new IllegalArgumentException("Duplicate component field");
            }
        }
    }

    /** Empty schemas represent tags. */
    public long rowBytes() {
        long bytes = 0;
        for (var field : fields) {
            bytes += field.type().elementBytes();
        }
        return bytes;
    }

    public List<ArenaColumnType> columnTypes() {
        return fields.stream().map(ComponentField::type).toList();
    }

    /** Exact compatibility only; schema evolution requires an explicit migration. */
    public boolean isCompatibleWith(ComponentSchema other) {
        return equals(requireNonNull(other));
    }
}
