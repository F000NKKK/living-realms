package io.github.f000nkkk.livingrealms.foundation.identity;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class IdentityPropertyTest {

    @Property(tries = 1000, seed = "20261214")
    void canonicalIdentityRoundTrips(@ForAll int namespace, @ForAll int path) {
        var id = new NamespacedId("realm-" + namespace, "zone/" + path);
        assertEquals(ok(id), NamespacedId.parse(id.toString()));
    }

    @Property(tries = 1000, seed = "20261215")
    void revisionIncrementsExactly(@ForAll @LongRange(min = 0, max = Long.MAX_VALUE - 1) long value) {
        assertEquals(ok(new Revision(value + 1)), new Revision(value).next());
    }

    @Property(tries = 1000, seed = "20261216")
    void packedHandlePreservesBothComponents(@ForAll @IntRange(min = 0) int index,
                                             @ForAll @IntRange(min = 0) int generation) {
        long packed = new EntityHandle(index, generation).packed();
        assertEquals(index, (int) packed);
        assertEquals(generation, (int) (packed >>> 32));
    }
}
