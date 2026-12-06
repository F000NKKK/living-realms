package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;

/** Immutable bounded result membership; projection values must themselves be safe to share. */
public record Page<T>(List<T> items, Option<PageCursor> nextCursor, Revision snapshotRevision,
                      PageLimit limit) {

    public Page {
        items = List.copyOf(items);
        requireNonNull(nextCursor);
        requireNonNull(snapshotRevision);
        requireNonNull(limit);
        if (items.size() > limit.value()) {
            throw new IllegalArgumentException("Page exceeds its limit");
        }
        if (nextCursor.isSomeAnd(cursor -> !cursor.binding().revision().equals(snapshotRevision))) {
            throw new IllegalArgumentException("Cursor revision does not match page");
        }
    }
}
