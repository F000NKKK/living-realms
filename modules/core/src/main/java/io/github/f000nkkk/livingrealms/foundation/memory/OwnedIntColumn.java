package io.github.f000nkkk.livingrealms.foundation.memory;

/** Internal ownership contract. Consumers receive only IntColumn. */
interface OwnedIntColumn extends IntColumn, AutoCloseable {

    @Override
    void close();
}
