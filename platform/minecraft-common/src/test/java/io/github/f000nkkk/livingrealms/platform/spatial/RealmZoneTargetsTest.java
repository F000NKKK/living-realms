package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RealmZoneTargetsTest {

    private static final UUID OWNER = new UUID(1, 0);
    private static final UUID OTHER = new UUID(2, 0);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ELSEWHERE = new NamespacedId("test", "elsewhere");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final BlockPoint POINT = new BlockPoint(0, 0, 0);
    private static final Cuboid SMALL = new Cuboid(POINT, POINT);
    private static final Cuboid LARGE = Cuboid.between(new BlockPoint(-2, -2, -2), new BlockPoint(2, 2, 2));

    private static PlayerZoneAccess access(SpatialZoneRegistry registry, UUID owner, NamespacedId dimension) {
        return new PlayerZoneAccess(registry, owner, dimension);
    }

    private static SpatialZoneRegistry registry() {
        return new SpatialZoneRegistry(Map.of(WORLD, LARGE, ELSEWHERE, LARGE),
                Map.of(TYPE, new ZoneType(TYPE, false)), 16, 1000);
    }

    private static SpatialZone create(PlayerZoneAccess access, int id, Cuboid bounds) {
        return access.create(new UUID(0, id), TYPE, bounds)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void picksSmallestThenUuidAndNeverForeignOrHidden() {
        var registry = registry();
        var own = access(registry, OWNER, WORLD);
        create(access(registry, OTHER, WORLD), 0, SMALL);
        create(access(registry, OWNER, ELSEWHERE), 1, SMALL);
        var large = create(own, 2, LARGE);
        var first = create(own, 3, SMALL);
        var second = create(own, 4, SMALL);
        assertTrue(RealmZoneTargets.pick(own, POINT, zone -> true).isSomeAnd(first::equals));
        assertTrue(RealmZoneTargets.pick(own, POINT, zone -> !zone.equals(first)).isSomeAnd(second::equals));
        assertTrue(RealmZoneTargets.pick(own, POINT, large::equals).isSomeAnd(large::equals));
        assertTrue(RealmZoneTargets.pick(own, POINT, zone -> false).isNone());
        assertTrue(RealmZoneTargets.pick(own, new BlockPoint(3, 0, 0), zone -> true).isNone());
    }

    @Test
    void streamingPickIsOrderIndependentAndNeverVisitsUnauthorizedOrNonIntersectingZones() {
        try (var registry = registry()) {
            var own = access(registry, OWNER, WORLD);
            var low = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
            var high = new UUID(Long.MAX_VALUE, Long.MIN_VALUE);
            var first = own.create(low, TYPE, SMALL).unwrapOrElse(error -> { throw new AssertionError(error); });
            var last = own.create(high, TYPE, SMALL).unwrapOrElse(error -> { throw new AssertionError(error); });
            var large = create(own, 5, LARGE);
            create(access(registry, OTHER, WORLD), 6, SMALL);
            create(access(registry, OWNER, ELSEWHERE), 7, SMALL);
            create(own, 8, new Cuboid(new BlockPoint(0, 1, 0), new BlockPoint(0, 1, 0)));
            var seen = new java.util.HashSet<SpatialZone>();
            assertTrue(RealmZoneTargets.pick(own, POINT, candidate -> {
                assertTrue(seen.add(candidate));
                return true;
            }).isSomeAnd(first::equals));
            assertEquals(Set.of(first, last, large), seen);
            assertTrue(own.remove(low, first.revision()).isOk());
            var reinserted = own.create(low, TYPE, SMALL).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(RealmZoneTargets.pick(own, POINT, candidate -> true).isSomeAnd(reinserted::equals));
            assertThrows(NullPointerException.class, () -> RealmZoneTargets.pick(own, POINT, null));
            assertThrows(IllegalStateException.class, () -> RealmZoneTargets.pick(own, POINT, candidate -> {
                registry.snapshot();
                return true;
            }));
            assertTrue(RealmZoneTargets.pick(own, POINT, candidate -> true).isSomeAnd(reinserted::equals));
        }
    }

    @Test
    void boundsStateAndCapturesOriginalRevision() {
        var registry = registry();
        var own = access(registry, OWNER, WORLD);
        var first = create(own, 1, SMALL);
        var second = create(own, 2, LARGE);
        var foreign = create(access(registry, OTHER, WORLD), 3, SMALL);
        var state = new RealmZoneTargets(1);
        assertTrue(state.get(OWNER, WORLD).isNone());
        assertFalse(state.set(OWNER, foreign));
        assertTrue(state.set(OWNER, first));
        assertFalse(state.set(OTHER, foreign));
        var target = new RealmZoneTargets.Target(first.id(), WORLD, first.revision());
        assertTrue(own.refresh(first.id(), first.revision()).isOk());
        assertTrue(state.get(OWNER, WORLD).isSomeAnd(target::equals));
        assertTrue(state.set(OWNER, second));
        assertTrue(state.get(OWNER, WORLD).isSomeAnd(t -> t.id().equals(second.id())));
        assertTrue(state.get(OWNER, ELSEWHERE).isNone());
        assertTrue(state.get(OWNER, WORLD).isNone());
        assertTrue(state.set(OTHER, foreign));
        state.clear(OTHER);
        assertTrue(state.get(OTHER, WORLD).isNone());
    }

    @Test
    void draftTypeIsBoundToTargetAndDoesNotAdvanceRevision() {
        var registry = registry();
        var own = access(registry, OWNER, WORLD);
        var zone = create(own, 1, SMALL);
        var foreign = create(access(registry, OTHER, WORLD), 2, SMALL);
        var state = new RealmZoneTargets(2);
        var alternative = new NamespacedId("test", "alternative");
        var catalog = Set.of(TYPE, alternative);
        assertTrue(state.draftType(OWNER, WORLD).isNone());
        assertFalse(state.setDraftType(OWNER, WORLD, alternative, catalog));
        assertTrue(state.set(OWNER, zone));
        assertTrue(state.set(OTHER, foreign));
        assertTrue(state.draftType(OWNER, WORLD).isSomeAnd(TYPE::equals));
        assertFalse(state.setDraftType(OWNER, WORLD, new NamespacedId("test", "unknown"), catalog));
        assertTrue(state.draftType(OWNER, WORLD).isSomeAnd(TYPE::equals));
        assertTrue(state.setDraftType(OWNER, WORLD, alternative, catalog));
        assertTrue(state.draftType(OWNER, WORLD).isSomeAnd(alternative::equals));
        assertTrue(state.draftType(OTHER, WORLD).isSomeAnd(TYPE::equals));
        assertTrue(state.get(OWNER, WORLD).isSomeAnd(target -> target.revision().equals(zone.revision())));
        assertTrue(own.inspect(zone.id()).isSomeAnd(zone::equals));
        assertTrue(state.set(OWNER, zone));
        assertTrue(state.draftType(OWNER, WORLD).isSomeAnd(TYPE::equals));
        assertFalse(state.setDraftType(OWNER, ELSEWHERE, alternative, catalog));
        assertTrue(state.draftType(OWNER, WORLD).isNone());
        assertTrue(state.set(OWNER, zone));
        state.clear(OWNER);
        assertTrue(state.draftType(OWNER, WORLD).isNone());
    }

    @Test
    void confirmsGeometryAndTypeTogetherWithoutPublishingRejectedDrafts() {
        var alternative = new NamespacedId("test", "residential");
        var registry = new SpatialZoneRegistry(Map.of(WORLD, LARGE, ELSEWHERE, LARGE),
                Map.of(TYPE, new ZoneType(TYPE, false), alternative, new ZoneType(alternative, true)), 16, 1000);
        var own = access(registry, OWNER, WORLD);
        var foreign = access(registry, OTHER, WORLD);
        var zone = create(own, 1, SMALL);
        var blocked = new Cuboid(new BlockPoint(2, 2, 2), new BlockPoint(2, 2, 2));
        assertTrue(foreign.create(new UUID(0, 2), alternative, blocked).isOk());
        var state = new RealmZoneTargets(1);
        assertTrue(state.confirm(OWNER, WORLD, own, LARGE, z -> true).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(state.set(OWNER, zone));
        assertTrue(state.setDraftType(OWNER, WORLD, alternative, Set.of(TYPE, alternative)));
        assertTrue(state.confirm(OWNER, WORLD, foreign, LARGE, z -> true).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(state.confirm(OWNER, WORLD, own, LARGE, z -> false).isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        var previousRevision = registry.revision();
        assertTrue(state.confirm(OWNER, WORLD, own, LARGE, z -> true).isErrAnd(ZoneMutationError.OVERLAP::equals));
        assertEquals(previousRevision, registry.revision());
        assertTrue(own.inspect(zone.id()).isSomeAnd(zone::equals));
        assertTrue(state.get(OWNER, WORLD).isSomeAnd(t -> t.revision().equals(zone.revision())));
        assertTrue(state.draftType(OWNER, WORLD).isSomeAnd(alternative::equals));
        var editedBounds = Cuboid.between(POINT, new BlockPoint(1, 1, 1));
        var edited = state.confirm(OWNER, WORLD, own, editedBounds, z -> true)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(zone.id(), edited.id());
        assertEquals(OWNER, edited.owner());
        assertEquals(alternative, edited.definition().type());
        assertEquals(editedBounds, edited.definition().bounds());
        assertEquals(edited.revision(), edited.geometryRevision());
        assertEquals(zone.contentRevision(), edited.contentRevision());
        assertTrue(state.get(OWNER, WORLD).isSomeAnd(t -> t.revision().equals(edited.revision())));
        assertTrue(state.draftType(OWNER, WORLD).isSomeAnd(alternative::equals));
        assertTrue(own.refresh(edited.id(), edited.revision()).isOk());
        assertTrue(state.confirm(OWNER, WORLD, own, SMALL, z -> true).isErrAnd(ZoneMutationError.STALE_REVISION::equals));
        assertTrue(state.get(OWNER, WORLD).isSomeAnd(t -> t.revision().equals(edited.revision())));
    }

    @Test
    void targetActionsRequireExactSelectionAndRevision() {
        var registry = registry();
        var own = access(registry, OWNER, WORLD);
        var foreign = access(registry, OTHER, WORLD);
        var first = create(own, 1, SMALL);
        var second = create(own, 2, LARGE);
        var state = new RealmZoneTargets(1);
        var expected = new RealmZoneTargets.Target(first.id(), WORLD, first.revision());
        assertTrue(state.mutate(OWNER, WORLD, own, expected, z -> true, true)
                .isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(state.set(OWNER, second));
        assertTrue(state.mutate(OWNER, WORLD, own, expected, z -> true, true)
                .isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(state.set(OWNER, first));
        assertTrue(state.mutate(OWNER, WORLD, foreign, expected, z -> true, true)
                .isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(state.mutate(OWNER, WORLD, own, expected, z -> false, false)
                .isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(own.inspect(first.id()).isSomeAnd(first::equals));
        var refreshed = state.mutate(OWNER, WORLD, own, expected, z -> true, false)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(first.definition(), refreshed.definition());
        assertEquals(first.geometryRevision(), refreshed.geometryRevision());
        assertEquals(refreshed.revision(), refreshed.contentRevision());
        var updated = new RealmZoneTargets.Target(first.id(), WORLD, refreshed.revision());
        assertTrue(state.get(OWNER, WORLD).isSomeAnd(updated::equals));
        assertTrue(state.mutate(OWNER, WORLD, own, expected, z -> true, true)
                .isErrAnd(ZoneMutationError.NOT_FOUND::equals));
        assertTrue(own.refresh(first.id(), refreshed.revision()).isOk());
        assertTrue(state.mutate(OWNER, WORLD, own, updated, z -> true, true)
                .isErrAnd(ZoneMutationError.STALE_REVISION::equals));
        var current = own.inspect(first.id()).unwrapOrElse(() -> { throw new AssertionError(); });
        assertTrue(state.set(OWNER, current));
        var latest = new RealmZoneTargets.Target(current.id(), WORLD, current.revision());
        assertTrue(state.mutate(OWNER, WORLD, own, latest, z -> true, true).isOkAnd(current::equals));
        assertTrue(state.get(OWNER, WORLD).isNone());
        assertTrue(own.inspect(first.id()).isNone());
        assertTrue(own.inspect(second.id()).isSomeAnd(second::equals));
    }

    @Test
    void prunesDisconnectedPlayers() {
        var registry = registry();
        var first = create(access(registry, OWNER, WORLD), 1, SMALL);
        var second = create(access(registry, OTHER, WORLD), 2, SMALL);
        var state = new RealmZoneTargets(2);
        assertTrue(state.set(OWNER, first));
        assertTrue(state.set(OTHER, second));
        state.retain(OWNER::equals);
        assertTrue(state.get(OWNER, WORLD).isSome());
        assertTrue(state.get(OTHER, WORLD).isNone());
        state.retain(player -> false);
        assertTrue(state.get(OWNER, WORLD).isNone());
    }

    @Test
    void validatesArgumentsAndOwnerThread() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new RealmZoneTargets(0));
        assertThrows(IllegalArgumentException.class, () -> new RealmZoneTargets(-1));
        var state = new RealmZoneTargets(1);
        var zone = create(access(registry(), OWNER, WORLD), 1, SMALL);
        assertTrue(state.set(OWNER, zone));
        assertThrows(NullPointerException.class, () -> state.set(null, zone));
        assertThrows(NullPointerException.class, () -> state.set(OWNER, null));
        assertThrows(NullPointerException.class, () -> state.get(null, WORLD));
        assertThrows(NullPointerException.class, () -> state.get(OWNER, null));
        assertThrows(NullPointerException.class, () -> state.clear(null));
        assertThrows(NullPointerException.class, () -> state.retain(null));
        assertThrows(NullPointerException.class, () -> state.setDraftType(OWNER, WORLD, null, Set.of(TYPE)));
        assertThrows(NullPointerException.class, () -> state.setDraftType(OWNER, WORLD, TYPE, null));
        var own = access(registry(), OWNER, WORLD);
        assertThrows(NullPointerException.class, () -> state.confirm(OWNER, WORLD, null, SMALL, z -> true));
        assertThrows(NullPointerException.class, () -> state.confirm(OWNER, WORLD, own, null, z -> true));
        assertThrows(NullPointerException.class, () -> state.confirm(OWNER, WORLD, own, SMALL, null));
        assertWrongThread(() -> state.confirm(OWNER, WORLD, own, SMALL, z -> true));
        var expected = new RealmZoneTargets.Target(zone.id(), WORLD, zone.revision());
        assertThrows(NullPointerException.class, () -> state.mutate(OWNER, WORLD, null, expected, z -> true, false));
        assertThrows(NullPointerException.class, () -> state.mutate(OWNER, WORLD, own, null, z -> true, false));
        assertThrows(NullPointerException.class, () -> state.mutate(OWNER, WORLD, own, expected, null, false));
        assertWrongThread(() -> state.mutate(OWNER, WORLD, own, expected, z -> true, false));
        assertWrongThread(() -> state.draftType(OWNER, WORLD));
        assertWrongThread(() -> state.setDraftType(OWNER, WORLD, TYPE, Set.of(TYPE)));
        assertWrongThread(() -> state.set(OWNER, zone));
        assertWrongThread(() -> state.get(OWNER, WORLD));
        assertWrongThread(() -> state.clear(OWNER));
        assertWrongThread(() -> state.retain(player -> false));
        assertEquals(new RealmZoneTargets.Target(zone.id(), WORLD, zone.revision()),
                state.get(OWNER, WORLD).unwrapOrElse(() -> { throw new AssertionError(); }));
    }

    private static void assertWrongThread(Runnable action) throws InterruptedException {
        var task = new FutureTask<Void>(action, null);
        Thread.ofVirtual().start(task).join();
        var failure = assertThrows(ExecutionException.class, task::get);
        assertInstanceOf(IllegalStateException.class, failure.getCause());
    }
}
