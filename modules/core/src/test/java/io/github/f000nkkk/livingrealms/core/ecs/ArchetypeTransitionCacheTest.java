package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ArchetypeTransitionCacheTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeLayout layout(ComponentTypeRegistry catalog, NamespacedId... ids) {
        return new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(ids)));
    }

    @Test
    void toggleCacheIsKeyedByComponentAndCatalogQualifiedSignature() {
        var catalog = catalog();
        var cache = new ArchetypeTransitionCache();
        var data = layout(catalog, DATA);
        var both = cache.toggledLayout(data.signature(), 1);
        assertEquals(layout(catalog, DATA, TAG).signature(), both.signature());
        assertSame(both, cache.toggledLayout(layout(catalog, DATA).signature(), 1));
        var empty = cache.toggledLayout(data.signature(), 0);
        assertEquals(layout(catalog).signature(), empty.signature());
        assertSame(empty, cache.toggledLayout(data.signature(), 0));
        var tag = cache.toggledLayout(both.signature(), 0);
        assertEquals(layout(catalog, TAG).signature(), tag.signature());
        var withoutTag = cache.toggledLayout(both.signature(), 1);
        assertEquals(data.signature(), withoutTag.signature());
        var foreign = catalog();
        var foreignData = cache.toggledLayout(layout(foreign, DATA, TAG).signature(), 1);
        assertSame(foreign, foreignData.signature().catalog());
        assertNotSame(withoutTag, foreignData);
    }

    @Test
    void planCacheReusesEqualLayoutsAndRejectsCrossCatalogTransfers() {
        var catalog = catalog();
        var cache = new ArchetypeTransitionCache();
        var data = layout(catalog, DATA);
        var both = layout(catalog, DATA, TAG);
        var first = cache.plan(data, both);
        assertEquals(List.of(0), first.retained());
        assertEquals(List.of(1), first.added());
        assertSame(first, cache.plan(layout(catalog, DATA), layout(catalog, DATA, TAG)));
        var identity = cache.plan(data, data);
        assertNotSame(first, identity);
        assertEquals(List.of(), identity.added());
        var reverse = cache.plan(both, data);
        assertNotSame(identity, reverse);
        assertEquals(List.of(1), reverse.removed());
        assertSame(reverse, cache.plan(both, data));
        var foreign = layout(catalog(), DATA);
        assertThrows(IllegalArgumentException.class, () -> cache.plan(both, foreign));
        assertSame(reverse, cache.plan(both, data));
    }
}
