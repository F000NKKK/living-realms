package io.github.f000nkkk.livingrealms.platform.ui.settlement;

import java.util.List;

import static java.util.Objects.requireNonNull;

/** Detached bounded roster page; zero-based requested index is clamped against the current snapshot. */
public record SettlementRosterPage<T>(int index, int pageCount, int total, List<T> rows) {

    public static final int PAGE_SIZE = 12;

    public SettlementRosterPage {
        rows = List.copyOf(rows);
    }

    public static <T> SettlementRosterPage<T> of(List<T> members, int requested) {
        requireNonNull(members);
        int total = members.size();
        int pages = Math.max(1, (int) ((total + (long) PAGE_SIZE - 1) / PAGE_SIZE));
        int index = Math.clamp(requested, 0, pages - 1);
        int start = index * PAGE_SIZE;
        int end = (int) Math.min(total, start + (long) PAGE_SIZE);
        return new SettlementRosterPage<>(index, pages, total, members.subList(start, end));
    }

    public boolean hasPrevious() {
        return index > 0;
    }

    public boolean hasNext() {
        return index < pageCount - 1;
    }
}
