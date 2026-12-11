package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenMotionReservationsTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");

    private static UUID citizen(int id) {
        return new UUID(0, id);
    }

    private static CitizenStepMotion motion(int x, int y, int z, int dx, int dz) {
        return CitizenStepMotion.between(new BlockPoint(x, y, z),
                new BlockPoint(x + dx, y, z + dz)).ok().toOptional().orElseThrow();
    }

    @Test
    void recoveryRespectsBothCorridorEndsAndAdjacentHeights() {
        var table = new CitizenMotionReservations();
        var step = motion(0, 64, 0, 1, 0);
        var lease = table.acquire(citizen(1), WORLD, step).ok().toOptional().orElseThrow();
        assertTrue(table.covers(WORLD, step.start()));
        assertTrue(table.covers(WORLD, new BlockPoint(1, 65, 0)));
        assertFalse(table.covers(WORLD, new BlockPoint(1, 66, 0)));
        assertFalse(table.covers(OTHER, step.start()));
        assertTrue(table.release(lease));
        assertFalse(table.covers(WORLD, step.end()));
    }

    @Test
    void rejectsAllSharedEndpointsAndOppositeDirectionButAllowsSeparateCorridors() {
        var table = new CitizenMotionReservations();
        var original = motion(0, 64, 0, 1, 0);
        var lease = table.acquire(citizen(1), WORLD, original).ok().toOptional().orElseThrow();
        for (var conflicting : java.util.List.of(motion(0, 64, 0, 0, 1),
                motion(0, 64, -1, 0, 1), motion(1, 64, 0, 0, 1),
                motion(1, 64, -1, 0, 1), motion(1, 64, 0, -1, 0))) {
            assertEquals(CitizenMotionReservations.Failure.CORRIDOR_OCCUPIED,
                    table.acquire(citizen(2), WORLD, conflicting).err().toOptional().orElseThrow());
        }
        for (int y : new int[]{63, 65}) {
            assertEquals(CitizenMotionReservations.Failure.CORRIDOR_OCCUPIED,
                    table.acquire(citizen(2), WORLD, motion(0, y, 0, 1, 0)).err().toOptional().orElseThrow());
        }
        for (var separate : java.util.List.of(motion(0, 66, 0, 1, 0),
                motion(0, 62, 0, 1, 0), motion(0, 64, 1, 1, 0), motion(2, 64, 0, 1, 0))) {
            var other = table.acquire(citizen(2), WORLD, separate).ok().toOptional().orElseThrow();
            assertTrue(table.release(other));
        }
        var crossDimension = table.acquire(citizen(2), OTHER, original).ok().toOptional().orElseThrow();
        assertTrue(table.release(crossDimension));
        assertEquals(CitizenMotionReservations.Failure.DUPLICATE_CITIZEN,
                table.acquire(citizen(1), OTHER, original).err().toOptional().orElseThrow());
        assertTrue(table.release(lease));
    }

    @Test
    void exactCapacityAndStaleLeasesNeverReleaseReusedSlot() {
        var table = new CitizenMotionReservations();
        var leases = new CitizenMotionReservations.Lease[CitizenMotionReservations.CAPACITY];
        for (int index = 0; index < leases.length; index++) {
            leases[index] = table.acquire(citizen(index), WORLD, motion(index * 3, 64, 0, 1, 0))
                    .ok().toOptional().orElseThrow();
        }
        var extra = motion(100, 64, 0, 1, 0);
        assertEquals(CitizenMotionReservations.Failure.CAPACITY,
                table.acquire(citizen(100), WORLD, extra).err().toOptional().orElseThrow());
        var old = leases[0];
        assertFalse(table.release(new CitizenMotionReservations.Lease(old.citizen(), old.dimension(), old.motion())));
        assertTrue(table.release(old));
        assertFalse(table.release(old));
        var replacement = table.acquire(old.citizen(), old.dimension(), old.motion()).ok().toOptional().orElseThrow();
        assertNotSame(old, replacement);
        assertFalse(table.release(old));
        assertEquals(CitizenMotionReservations.Failure.CAPACITY,
                table.acquire(citizen(100), WORLD, extra).err().toOptional().orElseThrow());
        assertTrue(table.release(replacement));
        for (int index = 1; index < leases.length; index++) {
            assertTrue(table.release(leases[index]));
        }
        assertFalse(table.release(old));
    }

    @Test
    void extremeVerticalCoordinatesDoNotOverflowAndNullContractsReject() {
        var table = new CitizenMotionReservations();
        var low = motion(0, Integer.MIN_VALUE, 0, 1, 0);
        var high = motion(0, Integer.MAX_VALUE, 0, 1, 0);
        assertTrue(table.acquire(citizen(1), WORLD, low).isOk());
        assertTrue(table.acquire(citizen(2), WORLD, high).isOk());
        assertThrows(NullPointerException.class, () -> table.acquire(null, WORLD, low));
        assertThrows(NullPointerException.class, () -> table.acquire(citizen(3), null, low));
        assertThrows(NullPointerException.class, () -> table.acquire(citizen(3), WORLD, null));
        assertThrows(NullPointerException.class, () -> table.release(null));
    }
}
