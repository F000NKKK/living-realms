package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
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
