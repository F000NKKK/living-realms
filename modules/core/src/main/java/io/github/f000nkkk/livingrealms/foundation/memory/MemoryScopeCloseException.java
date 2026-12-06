package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;

/** Unexpected cleanup failures, retaining all independently reported causes. */
public final class MemoryScopeCloseException extends RuntimeException {

    MemoryScopeCloseException(List<Throwable> failures) {
        super("Memory scope cleanup failed");
        failures.forEach(this::addSuppressed);
    }
}
