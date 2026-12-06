package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class QuerySpecificationTest {

    private static final int COMPONENT_COUNT = 4;
    private static final int MASK_COUNT = 1 << COMPONENT_COUNT;

    private static NamespacedId id(int ordinal) {
        return new NamespacedId("livingrealms", "tag" + ordinal);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        for (int i = 0; i < COMPONENT_COUNT; i++) {
            builder.register(new ComponentSchema(id(i), 1, List.of()));
        }
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeSignature signature(ComponentTypeRegistry catalog, int mask) {
        var ids = new ArrayList<NamespacedId>();
        for (int i = 0; i < COMPONENT_COUNT; i++) {
            if ((mask & (1 << i)) != 0) {
                ids.add(id(i));
            }
        }
        return ArchetypeSignature.of(catalog, ids);
    }

    @Test
    void exhaustiveFiltersMatchIndependentBitMaskModel() {
        var catalog = catalog();
        var signatures = new ArchetypeSignature[MASK_COUNT];
        for (int mask = 0; mask < MASK_COUNT; mask++) {
            signatures[mask] = signature(catalog, mask);
        }
        for (int required = 0; required < MASK_COUNT; required++) {
            for (int any = 0; any < MASK_COUNT; any++) {
                for (int excluded = 0; excluded < MASK_COUNT; excluded++) {
                    var all = signatures[required];
                    var one = signatures[any];
                    var none = signatures[excluded];
                    if ((required & excluded) != 0 || (any != 0 && (any & ~excluded) == 0)) {
                        assertThrows(IllegalArgumentException.class, () -> new QuerySpecification(all, one, none));
                        continue;
                    }
                    var query = new QuerySpecification(all, one, none);
                    for (int actual = 0; actual < MASK_COUNT; actual++) {
                        boolean expected = (actual & required) == required
                                && (actual & excluded) == 0
                                && (any == 0 || (actual & any) != 0);
                        assertEquals(expected, query.matches(signatures[actual]));
                    }
                }
            }
        }
    }

    @Test
    void catalogIdentityAndImmutableInputsArePreserved() {
        var catalog = catalog();
        var empty = signature(catalog, 0);
        var required = signature(catalog, 1);
        var any = signature(catalog, 6);
        var excluded = signature(catalog, 8);
        var query = new QuerySpecification(required, any, excluded);
        assertSame(catalog, query.catalog());
        assertSame(required, query.required());
        assertSame(any, query.any());
        assertSame(excluded, query.excluded());
        assertTrue(query.matches(signature(catalog, 3)));
        var foreign = signature(catalog(), 3);
        assertFalse(query.matches(foreign));
        assertThrows(IllegalArgumentException.class, () -> new QuerySpecification(foreign, empty, empty));
        assertThrows(IllegalArgumentException.class, () -> new QuerySpecification(empty, empty, foreign));
        assertThrows(NullPointerException.class, () -> new QuerySpecification(null, empty, empty));
        assertThrows(NullPointerException.class, () -> new QuerySpecification(empty, null, empty));
        assertThrows(NullPointerException.class, () -> new QuerySpecification(empty, empty, null));
        assertThrows(NullPointerException.class, () -> query.matches(null));
    }
}
