package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Daily allocation of confirmed food items across a stable, sorted resident roster.
 * Missing membership is unknown, not hunger. No simulated inventory or persistent entity handles.
 */
public final class CitizenRationAllocation {
    private CitizenRationAllocation() {}

    public static boolean validRoster(List<UUID> roster) {
        UUID previous = null;
        for (var id : roster) {
            if (id == null || (previous != null && previous.compareTo(id) >= 0)) return false;
            previous = id;
        }
        return true;
    }

    /** -1 means no recorded allocation for this citizen. The remainder rotates daily. */
    public static int units(List<UUID> sortedRoster, long day, int consumed, UUID citizen) {
        if (day < 0 || consumed < 0 || sortedRoster.isEmpty()
                || consumed > (long) sortedRoster.size() * CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN) return -1;
        int index = Collections.binarySearch(sortedRoster, citizen);
        if (index < 0) return -1;
        int size = sortedRoster.size();
        int base = consumed / size;
        int extra = consumed % size;
        int offset = (int) Math.floorMod(day, (long) size);
        return base + (Math.floorMod(index - offset, size) < extra ? 1 : 0);
    }

    /** Up to 50% longer work intervals; no starvation death or work exclusion. */
    public static long workTicks(long normal, int units) {
        if (normal <= 0 || units < 0 || units >= CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN) return normal;
        int missing = CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN - units;
        long extra = (normal / 6) * missing + ((normal % 6) * missing + 5) / 6;
        return normal > Long.MAX_VALUE - extra ? Long.MAX_VALUE : normal + extra;
    }
}
