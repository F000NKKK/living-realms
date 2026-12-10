package io.github.f000nkkk.livingrealms.core.settlement;

import java.nio.ByteBuffer;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Immutable event; the child's UUID is stable across retries and checkpoints. */
public record CitizenBirthEvent(UUID id, UUID settlement, UUID mother, UUID father,
        long conceivedDay, long dueDay) {

    public static final int GESTATION_DAYS = 280;
    private static final long ID_DOMAIN = 0x4c52424952544831L;

    public CitizenBirthEvent {
        requireNonNull(id);
        requireNonNull(settlement);
        requireNonNull(mother);
        requireNonNull(father);
        if (mother.equals(father) || id.equals(mother) || id.equals(father)) {
            throw new IllegalArgumentException("Invalid birth identities");
        }
        if (conceivedDay < 0 || dueDay != Math.addExact(conceivedDay, GESTATION_DAYS)) {
            throw new IllegalArgumentException("Invalid birth interval");
        }
    }

    public static CitizenBirthEvent schedule(UUID settlement, UUID mother, UUID father, long day) {
        requireNonNull(settlement);
        requireNonNull(mother);
        requireNonNull(father);
        var bytes = ByteBuffer.allocate(8 * Long.BYTES);
        bytes.putLong(ID_DOMAIN);
        bytes.putLong(settlement.getMostSignificantBits()).putLong(settlement.getLeastSignificantBits());
        bytes.putLong(mother.getMostSignificantBits()).putLong(mother.getLeastSignificantBits());
        bytes.putLong(father.getMostSignificantBits()).putLong(father.getLeastSignificantBits());
        bytes.putLong(day);
        return new CitizenBirthEvent(UUID.nameUUIDFromBytes(bytes.array()), settlement, mother, father,
                day, Math.addExact(day, GESTATION_DAYS));
    }

    public boolean isDue(long day) {
        return day >= dueDay;
    }
}
