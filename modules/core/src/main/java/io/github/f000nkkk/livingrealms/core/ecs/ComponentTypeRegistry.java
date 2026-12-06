package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.registry.RegistryBuilder;
import io.github.f000nkkk.livingrealms.foundation.registry.RegistryEntry;
import io.github.f000nkkk.livingrealms.foundation.registry.RegistryError;
import io.github.f000nkkk.livingrealms.foundation.registry.RegistrySnapshot;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;

/** Immutable startup catalog. Ordinals are deterministic for the same set of schema IDs. */
public final class ComponentTypeRegistry {

    private final Revision revision;
    private final List<ComponentType> types;
    private final Map<NamespacedId, ComponentType> byId;

    private ComponentTypeRegistry(RegistrySnapshot<ComponentSchema> snapshot) {
        revision = snapshot.revision();
        var ordered = new ArrayList<ComponentType>();
        var indexed = new HashMap<NamespacedId, ComponentType>();
        for (var entry : snapshot.entries()) {
            var type = new ComponentType(ordered.size(), entry.value());
            ordered.add(type);
            indexed.put(entry.id(), type);
        }
        types = List.copyOf(ordered);
        byId = Map.copyOf(indexed);
    }

    public Revision revision() {
        return revision;
    }

    public int size() {
        return types.size();
    }

    public List<ComponentType> types() {
        return types;
    }

    public ComponentType at(int ordinal) {
        return types.get(ordinal);
    }

    public Option<ComponentType> find(NamespacedId id) {
        return fromNullable(byId.get(requireNonNull(id)));
    }

    /** Owner-confined staging; each build is an independent immutable catalog. */
    public static final class Builder {

        private final RegistryBuilder<ComponentSchema> schemas = new RegistryBuilder<>();

        public Result<Unit, RegistryError> register(ComponentSchema schema) {
            requireNonNull(schema);
            return schemas.register(new RegistryEntry<>(schema.id(), schema));
        }

        public ComponentTypeRegistry build(Revision revision) {
            return new ComponentTypeRegistry(schemas.build(revision));
        }
    }
}
