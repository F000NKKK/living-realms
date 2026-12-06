package io.github.f000nkkk.livingrealms.foundation.errors;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StructuredErrorsTest {

    private static final ErrorCode CODE = new ErrorCode("livingrealms:spatial/conflict");
    private static final ErrorDescriptor DESCRIPTOR =
            new ErrorDescriptor(CODE, ErrorCategory.CONFLICT, "error.conflict");

    @Test
    void parsesTrustedAndUntrustedCodes() {
        assertEquals("livingrealms:spatial/conflict", CODE.value());
        assertEquals(ok(CODE), ErrorCode.parse(CODE.value()));
        for (String invalid : List.of("", "missing", ":path", "a:", "A:b", "a:b c", "a:b:c")) {
            assertEquals(err(new InvalidErrorCode(some(invalid))), ErrorCode.parse(invalid));
            assertThrows(IllegalArgumentException.class, () -> new ErrorCode(invalid));
        }
        assertEquals(err(new InvalidErrorCode(none())), ErrorCode.parse(null));
        assertThrows(NullPointerException.class, () -> new ErrorCode(null));
        assertThrows(NullPointerException.class, () -> new InvalidErrorCode(null));
    }

    @Test
    void validatesDescriptorsAndDuplicateData() {
        assertEquals(CODE, DESCRIPTOR.code());
        assertEquals(ErrorCategory.CONFLICT, DESCRIPTOR.category());
        assertEquals("error.conflict", DESCRIPTOR.messageKey());
        assertThrows(NullPointerException.class, () -> new ErrorDescriptor(null, ErrorCategory.CONFLICT, "key"));
        assertThrows(NullPointerException.class, () -> new ErrorDescriptor(CODE, null, "key"));
        assertThrows(NullPointerException.class, () -> new ErrorDescriptor(CODE, ErrorCategory.CONFLICT, null));
        assertThrows(IllegalArgumentException.class, () -> new ErrorDescriptor(CODE, ErrorCategory.CONFLICT, " "));
        assertThrows(NullPointerException.class, () -> new DuplicateErrorCode(null));
        assertEquals(CODE, new DuplicateErrorCode(CODE).code());
    }

    @Test
    void registersWithoutMutatingExistingSnapshots() {
        var empty = ErrorRegistry.empty();
        var registered = empty.register(DESCRIPTOR).unwrapOrElse(error -> {
            throw new AssertionError(error);
        });
        assertEquals(0, empty.size());
        assertEquals(none(), empty.find(CODE));
        assertEquals(1, registered.size());
        assertEquals(some(DESCRIPTOR), registered.find(CODE));
        assertEquals(err(new DuplicateErrorCode(CODE)), registered.register(DESCRIPTOR));
        var another = new ErrorDescriptor(new ErrorCode("addon:other"), ErrorCategory.INTERNAL, "other");
        var expanded = registered.register(another).unwrapOrElse(error -> {
            throw new AssertionError(error);
        });
        assertEquals(2, expanded.size());
        assertEquals(some(DESCRIPTOR), expanded.find(CODE));
        assertEquals(some(another), expanded.find(another.code()));
        assertEquals(none(), registered.find(another.code()));
        assertThrows(NullPointerException.class, () -> empty.find(null));
        assertThrows(NullPointerException.class, () -> empty.register(null));
    }

    @Test
    @Timeout(20)
    void immutableRegistryCanBeReadConcurrently() throws Exception {
        var snapshot = ErrorRegistry.empty().register(DESCRIPTOR).unwrapOrElse(error -> {
            throw new AssertionError(error);
        });
        var pool = Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 8; i++) {
                tasks.add(pool.submit(() -> {
                    for (int j = 0; j < 1000; j++) {
                        assertEquals(some(DESCRIPTOR), snapshot.find(CODE));
                        assertEquals(1, snapshot.size());
                    }
                }));
            }
            for (var task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
