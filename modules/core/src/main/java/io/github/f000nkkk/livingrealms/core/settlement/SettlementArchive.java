package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Detached authoritative territory and exact founding point in one save payload. */
public record SettlementArchive(Revision revision, List<Entry> entries) {
    public SettlementArchive {
        requireNonNull(revision);
        entries = List.copyOf(entries);
    }

    public record Entry(SpatialZone zone, BlockPoint anchor, SettlementNames names) {
        public Entry(SpatialZone zone, BlockPoint anchor) {
            this(zone, anchor, SettlementNames.EMPTY);
        }

        public Entry {
            requireNonNull(zone);
            requireNonNull(anchor);
            requireNonNull(names);
        }
    }
}
