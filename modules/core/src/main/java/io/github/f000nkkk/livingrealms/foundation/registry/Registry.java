package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.Map;
import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Lock-free readers; writers stage snapshots before a short serialized publication. */
public final class Registry<T> {

    private volatile RegistrySnapshot<T> current;

    public Registry() {
        this(new RegistrySnapshot<>(Revision.INITIAL, Map.of()));
    }

    Registry(RegistrySnapshot<T> initial) {
        current = Objects.requireNonNull(initial, "initial");
    }

    public RegistrySnapshot<T> snapshot() {
        return current;
    }

    public Result<RegistrySnapshot<T>, RegistryError> replace(Revision expected, RegistryBuilder<T> replacement) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(replacement, "replacement");
        return expected.next()
                .<RegistryError>mapErr(error -> new RegistryRevisionExhausted(error.revision()))
                .andThen(next -> publish(expected, replacement.build(next)));
    }

    private synchronized Result<RegistrySnapshot<T>, RegistryError> publish(
            Revision expected, RegistrySnapshot<T> after) {
        if (!current.revision().equals(expected)) {
            return err(new RegistryRevisionConflict(expected, current.revision()));
        }
        current = after;
        return ok(after);
    }
}
