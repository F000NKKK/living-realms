package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Revision and read lease captured together at publication admission. */
public record VersionedIntLease(Revision revision, SharedIntLease lease) implements AutoCloseable {

    public VersionedIntLease {
        requireNonNull(revision);
        requireNonNull(lease);
    }

    @Override
    public void close() {
        lease.close();
    }
}
