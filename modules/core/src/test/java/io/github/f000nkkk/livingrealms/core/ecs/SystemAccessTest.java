package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SystemAccessTest {

    private static final int COMPONENTS = 3;
    private static final int MASKS = 1 << COMPONENTS;
    private static final NamespacedId FIRST = new NamespacedId("livingrealms", "first");
    private static final NamespacedId SECOND = new NamespacedId("livingrealms", "second");

    private static NamespacedId id(int index) {
        return new NamespacedId("livingrealms", "tag" + index);
    }

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        for (int i = 0; i < COMPONENTS; i++) {
            builder.register(new ComponentSchema(id(i), 1, List.of()));
        }
        return builder.build(Revision.INITIAL);
    }

    private static ArchetypeSignature signature(ComponentTypeRegistry catalog, int mask) {
        var ids = new ArrayList<NamespacedId>();
        for (int i = 0; i < COMPONENTS; i++) {
            if ((mask & (1 << i)) != 0) {
                ids.add(id(i));
            }
        }
        return ArchetypeSignature.of(catalog, ids);
    }

    @Test
    void allReadWriteCombinationsMatchIndependentBitMasks() {
        var catalog = catalog();
        var signatures = new ArchetypeSignature[MASKS];
        for (int mask = 0; mask < MASKS; mask++) {
            signatures[mask] = signature(catalog, mask);
        }
        var accesses = new SystemAccess[MASKS][MASKS];
        for (int reads = 0; reads < MASKS; reads++) {
            for (int writes = 0; writes < MASKS; writes++) {
                var access = new SystemAccess(signatures[reads], signatures[writes]);
                accesses[reads][writes] = access;
                assertSame(catalog, access.catalog());
                assertSame(signatures[reads], access.reads());
                assertSame(signatures[writes], access.writes());
                for (int component = 0; component < COMPONENTS; component++) {
                    int bit = 1 << component;
                    assertEquals(((reads | writes) & bit) != 0, access.canRead(component));
                    assertEquals((writes & bit) != 0, access.canWrite(component));
                }
            }
        }
        for (int r1 = 0; r1 < MASKS; r1++) {
            for (int w1 = 0; w1 < MASKS; w1++) {
                for (int r2 = 0; r2 < MASKS; r2++) {
                    for (int w2 = 0; w2 < MASKS; w2++) {
                        boolean expected = (w1 & (r2 | w2)) != 0 || (r1 & w2) != 0;
                        assertEquals(expected, accesses[r1][w1].conflictsWith(accesses[r2][w2]));
                    }
                }
            }
        }
    }

    @Test
    void invalidCatalogsAndOrdinalsReject() {
        var catalog = catalog();
        var empty = signature(catalog, 0);
        var foreign = signature(catalog(), 0);
        var access = new SystemAccess(empty, empty);
        assertThrows(NullPointerException.class, () -> new SystemAccess(null, empty));
        assertThrows(NullPointerException.class, () -> new SystemAccess(empty, null));
        assertThrows(IllegalArgumentException.class, () -> new SystemAccess(empty, foreign));
        assertThrows(NullPointerException.class, () -> access.conflictsWith(null));
        assertThrows(IllegalArgumentException.class, () -> access.conflictsWith(new SystemAccess(foreign, foreign)));
        assertThrows(IndexOutOfBoundsException.class, () -> access.canRead(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> access.canWrite(COMPONENTS));
        assertFalse(access.conflictsWith(access));
    }

    @Test
    void descriptorCopiesDependenciesAndRejectsSelfReference() {
        var empty = signature(catalog(), 0);
        var access = new SystemAccess(empty, empty);
        var mutable = new HashSet<>(Set.of(SECOND));
        var descriptor = new SystemDescriptor(FIRST, access, mutable);
        mutable.clear();
        assertSame(FIRST, descriptor.id());
        assertSame(access, descriptor.access());
        assertEquals(Set.of(SECOND), descriptor.after());
        assertThrows(UnsupportedOperationException.class, () -> descriptor.after().clear());
        assertTrue(new SystemDescriptor(FIRST, access, Set.of()).after().isEmpty());
        assertThrows(NullPointerException.class, () -> new SystemDescriptor(null, access, Set.of()));
        assertThrows(NullPointerException.class, () -> new SystemDescriptor(FIRST, null, Set.of()));
        assertThrows(NullPointerException.class, () -> new SystemDescriptor(FIRST, access, null));
        assertThrows(IllegalArgumentException.class, () -> new SystemDescriptor(FIRST, access, Set.of(FIRST)));
    }
}
