package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlayerZoneAccessTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID STRANGER = new UUID(0, 200);
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);
    private static final UUID MISSING = new UUID(0, 4);
    private static final Cuboid WORLD_BOUNDS = new Cuboid(new BlockPoint(-100, -64, -100),
            new BlockPoint(100, 319, 100));
    private static final Cuboid SMALL = new Cuboid(new BlockPoint(-1, 0, -1), new BlockPoint(1, 1, 1));
    private static final Cuboid EDITED = new Cuboid(new BlockPoint(2, 0, 2), new BlockPoint(3, 1, 3));

    private static SpatialZone value(Result<SpatialZone, ZoneMutationError> result) {
        return result.unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void hidden(PlayerZoneAccess access, UUID id, Revision revision) {
        assertTrue(access.inspect(id).isNone());
        assertTrue(access.edit(id, revision, TYPE, EDITED).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(access.refresh(id, revision).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(access.remove(id, revision).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
    }

    @Test
    void requestScopeRestrictsReadsAndMutationsToOwnerAndCurrentDimension() {
        var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS, OTHER, WORLD_BOUNDS),
                Map.of(TYPE, new ZoneType(TYPE, false)), 4, 1000);
        var owner = new PlayerZoneAccess(registry, OWNER, WORLD);
        var stranger = new PlayerZoneAccess(registry, STRANGER, WORLD);
        var other = new PlayerZoneAccess(registry, OWNER, OTHER);
        var a = value(owner.create(A, TYPE, SMALL));
        var b = value(stranger.create(B, TYPE, SMALL));
        var c = value(other.create(C, TYPE, SMALL));
        assertEquals(OWNER, a.owner());
        assertEquals(STRANGER, b.owner());
        assertEquals(OTHER, c.definition().dimension());
        assertEquals(List.of(a), owner.intersecting(SMALL));
        assertEquals(List.of(b), stranger.intersecting(SMALL));
        assertEquals(List.of(c), other.intersecting(SMALL));
        var visited = new java.util.ArrayList<SpatialZone>();
        owner.visitIntersecting(SMALL, visited::add);
        assertEquals(List.of(a), visited);
        visited.clear();
        stranger.visitIntersecting(SMALL, visited::add);
        assertEquals(List.of(b), visited);
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> owner.visitIntersecting(SMALL, null));
        hidden(stranger, A, a.revision());
        hidden(other, A, a.revision());
        hidden(owner, C, c.revision());
        hidden(owner, MISSING, Revision.INITIAL);
        assertEquals(new Revision(3), registry.revision());
        assertTrue(owner.inspect(A).isSomeAnd(a::equals));
        assertTrue(owner.edit(A, Revision.INITIAL, TYPE, EDITED).isErrAnd(ZoneMutationError.STALE_REVISION::equals));
        var edited = value(owner.edit(A, a.revision(), TYPE, EDITED));
        assertEquals(EDITED, edited.definition().bounds());
        assertEquals(WORLD, edited.definition().dimension());
        assertEquals(OWNER, edited.owner());
        assertEquals(List.of(), owner.intersecting(SMALL));
        assertEquals(List.of(edited), owner.intersecting(EDITED));
        var refreshed = value(owner.refresh(A, edited.revision()));
        assertEquals(edited.geometryRevision(), refreshed.geometryRevision());
        assertEquals(refreshed.revision(), refreshed.contentRevision());
        assertTrue(owner.remove(A, edited.revision()).isErrAnd(ZoneMutationError.STALE_REVISION::equals));
        assertEquals(refreshed, value(owner.remove(A, refreshed.revision())));
        assertTrue(owner.inspect(A).isNone());
        assertEquals(List.of(b, c), registry.snapshot());
    }
}
