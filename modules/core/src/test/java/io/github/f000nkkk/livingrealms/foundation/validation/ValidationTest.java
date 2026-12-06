package io.github.f000nkkk.livingrealms.foundation.validation;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ValidationTest {

    private record OutOfRange(int actual) implements StructuredError {
        @Override
        public ErrorDescriptor descriptor() {
            return new ErrorDescriptor(new ErrorCode("test:range"), ErrorCategory.VALIDATION, "range");
        }
    }

    @Test
    void pathsAreImmutableAndPreserveLiteralSegments() {
        var input = new ArrayList<>(List.of("a.b"));
        var path = new ValidationPath(input);
        input.clear();
        assertEquals(List.of("a.b"), path.segments());
        assertEquals(List.of("a.b", "0"), path.child("0").segments());
        assertEquals(List.of(), ValidationPath.root().segments());
        assertThrows(UnsupportedOperationException.class, () -> path.segments().clear());
        assertThrows(NullPointerException.class, () -> new ValidationPath(null));
        assertThrows(NullPointerException.class, () -> path.child(null));
    }

    @Test
    void accumulatesTypedViolationsInOrder() {
        var first = new ValidationError<>(ValidationPath.root().child("x"), new OutOfRange(-1));
        var second = new ValidationError<>(ValidationPath.root().child("y"), new OutOfRange(-2));
        var valid = ValidationResult.<OutOfRange>valid();
        var invalid = valid.add(first);
        var combined = invalid.combine(valid.add(second));
        assertTrue(valid.isValid());
        assertEquals(ok(), valid.toResult());
        assertFalse(invalid.isValid());
        assertEquals(List.of(first), invalid.violations());
        assertEquals(List.of(first, second), combined.violations());
        assertEquals(err(List.of(first, second)), combined.toResult());
        assertEquals(combined, combined.combine(valid));
        assertEquals(first.path(), ValidationPath.root().child("x"));
        assertEquals(-1, first.error().actual());
        assertEquals(ErrorCategory.VALIDATION, first.error().descriptor().category());
        var mutable = new ArrayList<>(List.of(first));
        var copied = new ValidationResult<>(mutable);
        mutable.clear();
        assertEquals(invalid, copied);
        assertThrows(UnsupportedOperationException.class, () -> copied.violations().clear());
        assertThrows(NullPointerException.class, () -> new ValidationError<OutOfRange>(null, first.error()));
        assertThrows(NullPointerException.class, () -> new ValidationError<OutOfRange>(first.path(), null));
        assertThrows(NullPointerException.class, () -> new ValidationResult<OutOfRange>(null));
        assertThrows(NullPointerException.class, () -> valid.add(null));
    }
}
