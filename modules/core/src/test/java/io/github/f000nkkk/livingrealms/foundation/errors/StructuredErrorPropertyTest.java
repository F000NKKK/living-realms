package io.github.f000nkkk.livingrealms.foundation.errors;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.AlphaChars;
import net.jqwik.api.constraints.StringLength;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class StructuredErrorPropertyTest {

    @Property(tries = 1000, seed = "20261210")
    void canonicalCodesRoundTrip(@ForAll @AlphaChars @StringLength(min = 1, max = 40) String part) {
        String code = "test:" + part.toLowerCase(java.util.Locale.ROOT);
        assertEquals(ok(new ErrorCode(code)), ErrorCode.parse(code));
        assertTrue(ErrorCode.parse(code + ":invalid").isErr());
    }
}
