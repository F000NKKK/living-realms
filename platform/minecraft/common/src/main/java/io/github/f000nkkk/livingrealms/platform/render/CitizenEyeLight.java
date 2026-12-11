package io.github.f000nkkk.livingrealms.platform.render;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.IntSupplier;

import static java.util.Objects.requireNonNull;

/** Small client-only exposure history for nearby rendered citizens. */
public final class CitizenEyeLight {
    private static final int CAPACITY = 128;
    private static final int RESPONSE_TICKS = 8;
    private static final int DIM_AT = 6;
    private static final int BRIGHT_AT = 9;

    private static final class Exposure {
        int tick;
        float light;
        boolean dilated;

        Exposure(int tick, int light) {
            this.tick = tick;
            this.light = light;
            dilated = light <= DIM_AT;
        }
    }

    private final LinkedHashMap<UUID, Exposure> nearby = new LinkedHashMap<>();

    /** Sample the world at most once per entity tick, never once per render frame. */
    public boolean dilated(UUID citizen, int tick, IntSupplier sampleLight) {
        requireNonNull(citizen);
        Exposure exposure = nearby.get(citizen);
        if (exposure != null && exposure.tick == tick) return exposure.dilated;
        int target = Math.clamp(sampleLight.getAsInt(), 0, 15);
        if (exposure == null || tick < exposure.tick) {
            exposure = new Exposure(tick, target);
        } else {
            float weight = Math.min((long) tick - exposure.tick, RESPONSE_TICKS) / (float) RESPONSE_TICKS;
            exposure.tick = tick;
            exposure.light += weight * (target - exposure.light);
            if (exposure.light <= DIM_AT) exposure.dilated = true;
            if (exposure.light >= BRIGHT_AT) exposure.dilated = false;
        }
        nearby.putLast(citizen, exposure);
        if (nearby.size() > CAPACITY) nearby.pollFirstEntry();
        return exposure.dilated;
    }

    public void clear() {
        nearby.clear();
    }
}
