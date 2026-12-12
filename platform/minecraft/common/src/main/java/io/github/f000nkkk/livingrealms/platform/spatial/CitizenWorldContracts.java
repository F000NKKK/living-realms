package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;

/** World-level citizen values independent of ECS layout and archive ownership. */
public final class CitizenWorldContracts {
    public static final int INITIAL_CREW = CitizenLifeProfile.FOUNDER_COUNT;
    public static final long BIRTH_COOLDOWN_DAYS = 365;
    private static final String INITIAL_ID_PREFIX = "livingrealms:initial_citizen:v1:";

    private CitizenWorldContracts() {}

    public static UUID initialIdentity(UUID settlement, int index) {
        return UUID.nameUUIDFromBytes((INITIAL_ID_PREFIX + settlement + ":" + index).getBytes(StandardCharsets.UTF_8));
    }

    public record ResourceObservation(boolean verified, long foodUnits, int beds) {
        public ResourceObservation {
            if (foodUnits < 0 || beds < 0) throw new IllegalArgumentException("Negative supply");
        }
    }

    public record PopulationStatus(int placed, int waiting) {
        public static final PopulationStatus EMPTY = new PopulationStatus(0, 0);

        public int total() {
            return placed + waiting;
        }

        public PopulationStatus plus(PopulationStatus other) {
            return new PopulationStatus(placed + other.placed, waiting + other.waiting);
        }
    }

    public record PlacementReport(int placed, int remaining) {}
}
