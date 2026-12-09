package io.github.f000nkkk.livingrealms.platform.ui.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SettlementRosterPageTest {

    @Test
    void emptyAndSinglePageHaveNoNavigation() {
        var empty = SettlementRosterPage.of(List.<Integer>of(), Integer.MAX_VALUE);
        assertEquals(new SettlementRosterPage<>(0, 1, 0, List.of()), empty);
        assertFalse(empty.hasPrevious());
        assertFalse(empty.hasNext());
        var exact = IntStream.range(0, SettlementRosterPage.PAGE_SIZE).boxed().toList();
        var single = SettlementRosterPage.of(exact, -1);
        assertEquals(new SettlementRosterPage<>(0, 1, exact.size(), exact), single);
        assertFalse(single.hasPrevious());
        assertFalse(single.hasNext());
        assertThrows(NullPointerException.class, () -> SettlementRosterPage.of(null, 0));
    }

    @Test
    void allRowsAppearOnceAndExtremesClamp() {
        var members = IntStream.range(0, 2 * SettlementRosterPage.PAGE_SIZE + 1).boxed().toList();
        var first = SettlementRosterPage.of(members, Integer.MIN_VALUE);
        var middle = SettlementRosterPage.of(members, 1);
        var last = SettlementRosterPage.of(members, Integer.MAX_VALUE);
        assertEquals(new SettlementRosterPage<>(0, 3, members.size(), members.subList(0, 12)), first);
        assertEquals(new SettlementRosterPage<>(1, 3, members.size(), members.subList(12, 24)), middle);
        assertEquals(new SettlementRosterPage<>(2, 3, members.size(), List.of(24)), last);
        assertFalse(first.hasPrevious());
        assertTrue(first.hasNext());
        assertTrue(middle.hasPrevious());
        assertTrue(middle.hasNext());
        assertTrue(last.hasPrevious());
        assertFalse(last.hasNext());
        var combined = new ArrayList<Integer>();
        combined.addAll(first.rows());
        combined.addAll(middle.rows());
        combined.addAll(last.rows());
        assertEquals(members, combined);
        assertThrows(UnsupportedOperationException.class, () -> first.rows().clear());
    }

    @Test
    void detachedPageDoesNotTrackSourceMutationAndShrinkingRosterClamps() {
        var source = new ArrayList<>(IntStream.range(0, 13).boxed().toList());
        var page = SettlementRosterPage.of(source, 1);
        assertEquals(List.of(12), page.rows());
        source.removeLast();
        assertEquals(List.of(12), page.rows());
        assertEquals(0, SettlementRosterPage.of(source, page.index()).index());
        assertEquals(1, SettlementRosterPage.of(source, page.index()).pageCount());
    }
}
