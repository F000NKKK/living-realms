package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.LinkedHashMap;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import static java.util.Objects.requireNonNull;

/** Recent committed route headings for recreating native projections during a world session. */
public final class CitizenArrivalFacing {
    private static final int CAPACITY = 128;

    private record Arrival(UUID settlement, BlockPoint cell, float yaw) {}

    private final LinkedHashMap<UUID, Arrival> recent = new LinkedHashMap<>();

    /** A cancelled step or a vanilla teleport must never publish an arrival. */
    public void remember(UUID citizen, UUID settlement, BlockPoint cell, float yaw) {
        requireNonNull(citizen);
        requireNonNull(settlement);
        requireNonNull(cell);
        if (!Float.isFinite(yaw)) return;
        recent.putLast(citizen, new Arrival(settlement, cell, yaw));
        if (recent.size() > CAPACITY) recent.pollFirstEntry();
    }

    /** Do not apply a heading associated with a different logical position or settlement. */
    public float yawAt(UUID citizen, UUID settlement, BlockPoint cell) {
        var arrival = recent.get(citizen);
        return arrival != null && arrival.settlement().equals(settlement) && arrival.cell().equals(cell)
                ? arrival.yaw() : 0.0F;
    }

    public void clear() {
        recent.clear();
    }
}
