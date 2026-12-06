package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.HashMap;
import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Mutable, single-owner staging area; build copies membership. */
public final class RegistryBuilder<T> {

    private final Map<NamespacedId, T> values = new HashMap<>();

    public Result<Unit, RegistryError> register(RegistryEntry<T> entry) {
        requireNonNull(entry);
        if (values.putIfAbsent(entry.id(), entry.value()) != null) {
            return err(new DuplicateRegistryEntry(entry.id()));
        }
        return ok();
    }

    public RegistrySnapshot<T> build(Revision revision) {
        return new RegistrySnapshot<>(revision, values);
    }
}
