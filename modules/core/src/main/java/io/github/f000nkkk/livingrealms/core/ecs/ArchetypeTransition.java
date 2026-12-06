package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;

import static java.util.Objects.requireNonNull;

/** Immutable cold-path migration plan between layouts of the same frozen catalog. */
public final class ArchetypeTransition {

    public record ColumnTransfer(int sourceColumn, int targetColumn, ArenaColumnType type) {}

    private final ArchetypeLayout source;
    private final ArchetypeLayout target;
    private final List<Integer> retained;
    private final List<Integer> added;
    private final List<Integer> removed;
    private final List<ColumnTransfer> transfers;

    private ArchetypeTransition(ArchetypeLayout source, ArchetypeLayout target,
            List<Integer> retained, List<Integer> added, List<Integer> removed, List<ColumnTransfer> transfers) {
        this.source = source;
        this.target = target;
        this.retained = List.copyOf(retained);
        this.added = List.copyOf(added);
        this.removed = List.copyOf(removed);
        this.transfers = List.copyOf(transfers);
    }

    /** Fields of retained components keep their identity because both layouts share one catalog. */
    public static ArchetypeTransition plan(ArchetypeLayout source, ArchetypeLayout target) {
        requireNonNull(source);
        requireNonNull(target);
        var from = source.signature();
        var to = target.signature();
        if (from.catalog() != to.catalog()) {
            throw new IllegalArgumentException("Cannot migrate across component catalogs");
        }
        var retained = new ArrayList<Integer>();
        var added = new ArrayList<Integer>();
        var removed = new ArrayList<Integer>();
        var transfers = new ArrayList<ColumnTransfer>();
        for (int i = 0; i < from.size(); i++) {
            int ordinal = from.ordinalAt(i);
            if (!to.contains(ordinal)) {
                removed.add(ordinal);
                continue;
            }
            retained.add(ordinal);
            var fields = from.catalog().at(ordinal).schema().fields();
            for (int field = 0; field < fields.size(); field++) {
                transfers.add(new ColumnTransfer(source.fieldColumn(ordinal, field),
                        target.fieldColumn(ordinal, field), fields.get(field).type()));
            }
        }
        for (int i = 0; i < to.size(); i++) {
            int ordinal = to.ordinalAt(i);
            if (!from.contains(ordinal)) {
                added.add(ordinal);
            }
        }
        return new ArchetypeTransition(source, target, retained, added, removed, transfers);
    }

    public ArchetypeLayout source() {
        return source;
    }

    public ArchetypeLayout target() {
        return target;
    }

    public List<Integer> retained() {
        return retained;
    }

    public List<Integer> added() {
        return added;
    }

    public List<Integer> removed() {
        return removed;
    }

    public List<ColumnTransfer> transfers() {
        return transfers;
    }

    /** Identity signature still permits relocation between chunks of that archetype. */
    public boolean changesSignature() {
        return !source.signature().equals(target.signature());
    }
}
