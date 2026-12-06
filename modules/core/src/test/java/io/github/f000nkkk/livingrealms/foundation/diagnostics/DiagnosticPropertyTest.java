package io.github.f000nkkk.livingrealms.foundation.diagnostics;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class DiagnosticPropertyTest {

    @Property(tries = 1000, seed = "20261217")
    void descendantsPreserveRootCorrelation(@ForAll long rootValue, @ForAll long childValue,
                                            @ForAll long leafValue) {
        var scope = new NamespacedId("test", "scope");
        var rootId = new UUID(0, rootValue);
        var childId = new UUID(1, childValue);
        var leafId = new UUID(2, leafValue);
        var root = DiagnosticContext.root(rootId, scope);
        var leaf = root.child(childId, scope).child(leafId, scope);
        assertEquals(rootId, leaf.correlationId());
        assertEquals(leafId, leaf.operationId());
        assertEquals(some(childId), leaf.parentOperationId());
    }
}
