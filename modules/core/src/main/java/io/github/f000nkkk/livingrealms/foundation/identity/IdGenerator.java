package io.github.f000nkkk.livingrealms.foundation.identity;

import java.util.UUID;

/** Injectable source of persistent UUIDs; implementations document their concurrency policy. */
@FunctionalInterface
public interface IdGenerator {

    UUID next();

    static IdGenerator random() {
        return UUID::randomUUID;
    }
}
