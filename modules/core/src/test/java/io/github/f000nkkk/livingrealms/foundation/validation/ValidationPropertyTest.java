package io.github.f000nkkk.livingrealms.foundation.validation;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ValidationPropertyTest {

    private record Violation(int value) implements StructuredError {
        @Override
        public ErrorDescriptor descriptor() {
            return new ErrorDescriptor(new ErrorCode("test:violation"), ErrorCategory.VALIDATION, "violation");
        }
    }

    @Property(tries = 1000, seed = "20261211")
    void accumulationIsAssociative(@ForAll int a, @ForAll int b, @ForAll int c) {
        var x = single(a);
        var y = single(b);
        var z = single(c);
        assertEquals(x.combine(y).combine(z), x.combine(y.combine(z)));
        assertEquals(x, x.combine(ValidationResult.valid()));
        assertEquals(x, ValidationResult.<Violation>valid().combine(x));
    }

    private static ValidationResult<Violation> single(int value) {
        return ValidationResult.<Violation>valid().add(
                new ValidationError<>(ValidationPath.root(), new Violation(value)));
    }
}
