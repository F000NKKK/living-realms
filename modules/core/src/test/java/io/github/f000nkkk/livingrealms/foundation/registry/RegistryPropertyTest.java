package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class RegistryPropertyTest {

    @Property(tries = 1000, seed = "20261218")
    void insertionOrderDoesNotChangeSnapshot(@ForAll int value, @ForAll boolean reverse) {
        var a = new RegistryEntry<>(new NamespacedId("test", "a"), value);
        var b = new RegistryEntry<>(new NamespacedId("test", "b"), value);
        var builder = new RegistryBuilder<Integer>();
        for (var entry : reverse ? List.of(b, a) : List.of(a, b)) {
            builder.register(entry);
        }
        assertEquals(List.of(a, b), builder.build(Revision.INITIAL).entries());
    }
}
