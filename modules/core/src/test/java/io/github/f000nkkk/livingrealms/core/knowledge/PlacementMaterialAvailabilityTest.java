package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class PlacementMaterialAvailabilityTest {

    private static final NamespacedId A = new NamespacedId("minecraft", "bricks");
    private static final NamespacedId B = new NamespacedId("minecraft", "stone");
    private static final NamespacedId C = new NamespacedId("minecraft", "stone_slab");

    private static PlacementMaterialDemand.ItemCount count(NamespacedId item, int amount) {
        return new PlacementMaterialDemand.ItemCount(item, amount);
    }

    @Test
    void comparesShortageZeroExactAndSurplusWithoutRetainingInput() {
        var input = new ArrayList<>(List.of(count(A, 5), count(B, 3), count(C, 7)));
        var calls = new ArrayList<NamespacedId>();
        var report = PlacementMaterialAvailability.compare(input, item -> {
            calls.add(item);
            input.clear();
            return some(item.equals(A) ? 0 : item.equals(B) ? 3 : 4);
        }).ok().toOptional().orElseThrow();
        assertEquals(List.of(A, B, C), calls);
        assertEquals(List.of(new PlacementMaterialAvailability.Line(A, 5, 0, 5),
                new PlacementMaterialAvailability.Line(B, 3, 3, 0),
                new PlacementMaterialAvailability.Line(C, 7, 4, 3)), report);
        assertThrows(UnsupportedOperationException.class, report::clear);
        assertEquals(List.of(new PlacementMaterialAvailability.Line(A, 1, Integer.MAX_VALUE, 0)),
                PlacementMaterialAvailability.compare(List.of(count(A, 1)), ignored -> some(Integer.MAX_VALUE))
                        .ok().toOptional().orElseThrow());
        assertEquals(List.of(new PlacementMaterialAvailability.Line(A,
                        PlacementMaterialAvailability.MAX_TOTAL_DEMAND, 0,
                        PlacementMaterialAvailability.MAX_TOTAL_DEMAND)),
                PlacementMaterialAvailability.compare(List.of(count(A, PlacementMaterialAvailability.MAX_TOTAL_DEMAND)),
                        ignored -> some(0)).ok().toOptional().orElseThrow());
    }

    @Test
    void rejectsMalformedDemandBeforeReadingAnyStock() {
        PlacementMaterialAvailability.Reader forbidden = item -> fail("unexpected stock read");
        assertEquals(List.of(), PlacementMaterialAvailability.compare(List.of(), forbidden)
                .ok().toOptional().orElseThrow());
        assertTrue(PlacementMaterialAvailability.compare(Collections.nCopies(SampleArchiveCodec.MAX_PALETTE + 1,
                count(A, 1)), forbidden).isErrAnd(PlacementMaterialAvailability.Admission.LIMIT::equals));
        for (int invalid : new int[]{-1, 0, PlacementMaterialAvailability.MAX_TOTAL_DEMAND + 1}) {
            assertTrue(PlacementMaterialAvailability.compare(List.of(count(A, invalid)), forbidden)
                    .isErrAnd(PlacementMaterialAvailability.Admission.COUNT::equals));
        }
        assertTrue(PlacementMaterialAvailability.compare(
                List.of(count(A, PlacementMaterialAvailability.MAX_TOTAL_DEMAND), count(B, 1)), forbidden)
                .isErrAnd(PlacementMaterialAvailability.Admission.COUNT::equals));
        String longId = "a".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH + 1);
        for (var item : List.of(new NamespacedId(longId, "stone"), new NamespacedId("minecraft", longId))) {
            assertTrue(PlacementMaterialAvailability.compare(List.of(count(item, 1)), forbidden)
                    .isErrAnd(PlacementMaterialAvailability.Admission.METADATA::equals));
        }
        for (var input : List.of(List.of(count(A, 1), count(A, 1)), List.of(count(B, 1), count(A, 1)))) {
            assertTrue(PlacementMaterialAvailability.compare(input, forbidden)
                    .isErrAnd(PlacementMaterialAvailability.Admission.ORDER::equals));
        }
        assertThrows(NullPointerException.class, () -> PlacementMaterialAvailability.compare(null, forbidden));
        assertThrows(NullPointerException.class, () -> PlacementMaterialAvailability.compare(List.of(), null));
        assertThrows(NullPointerException.class, () -> PlacementMaterialAvailability.compare(
                List.of(count(null, 1)), forbidden));
    }

    @Test
    void exactPaletteAndIdentifierLimitsRemainAdmitted() {
        var input = new ArrayList<PlacementMaterialDemand.ItemCount>();
        String namespace = "n".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH);
        int limit = SampleArchiveCodec.MAX_PALETTE;
        for (int i = 0; i < limit; i++) {
            var id = new NamespacedId(namespace, "p".repeat(SampleBlockState.MAX_IDENTIFIER_LENGTH - 4)
                    + String.format(java.util.Locale.ROOT, "%04d", i));
            input.add(count(id, 1));
        }
        var result = PlacementMaterialAvailability.compare(input, ignored -> some(0))
                .ok().toOptional().orElseThrow();
        assertEquals(limit, result.size());
        for (int i = 0; i < limit; i++) {
            assertEquals(new PlacementMaterialAvailability.Line(input.get(i).item(), 1, 0, 1), result.get(i));
        }
    }

    @Test
    void unknownOrNegativeStockRefusesEntireReportAndStopsReading() {
        var input = List.of(count(A, 1), count(B, 2), count(C, 3));
        assertEquals(new PlacementMaterialAvailability.Unavailable(B),
                PlacementMaterialAvailability.compare(input, item -> {
                    assertNotEquals(C, item);
                    return item.equals(A) ? some(1) : none();
                }).err().toOptional().orElseThrow());
        assertEquals(new PlacementMaterialAvailability.InvalidStock(B),
                PlacementMaterialAvailability.compare(input, item -> {
                    assertNotEquals(C, item);
                    return some(item.equals(A) ? 1 : -1);
                }).err().toOptional().orElseThrow());
        assertThrows(NullPointerException.class, () -> PlacementMaterialAvailability.compare(input, ignored -> null));
        var failure = new IllegalStateException("reader");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                PlacementMaterialAvailability.compare(input, ignored -> { throw failure; })));
    }
}
