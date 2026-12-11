package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/**
 * Cold read-only directory admission. The independent expected order list
 * is supplied by the authenticated host, never inferred from the directory
 * or LRBC. The host must authenticate approvals and exclude changes for the
 * entire read and subsequent recovery. No filesystem discovery proves authority.
 */
public final class ShelterRecoveryDirectory {
    private ShelterRecoveryDirectory() {}

    public record Records(List<ShelterPlacementJournal.ApprovedRecovery> incomplete,
            List<ShelterPlacementJournal.ApprovedRecovery> completed) {
        public Records {
            incomplete = List.copyOf(incomplete);
            completed = List.copyOf(completed);
        }
    }

    /**
     * Dedicated directory contains only canonical UUID.lrps and UUID.lrpc
     * files; a UUID.lrpj is recognized but blocks cleared recovery. No links,
     * subdirectories or unknown files are admitted. Catalog is stored separately.
     * Each expected ID requires an exact approved archive and cleared receipt.
     */
    public static Records read(Path directory, NamespacedId dimension, List<UUID> expected) throws IOException {
        requireNonNull(directory);
        requireNonNull(dimension);
        requireNonNull(expected);
        int capacity = ShelterWorkReservations.CAPACITY;
        if (expected.size() > 2 * capacity) throw new IOException("Recovery directory capacity");
        var ids = List.copyOf(expected);
        if (new HashSet<>(ids).size() != ids.size()) throw new IOException("Duplicate expected order");
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Recovery directory is not an ordinary directory");
        }
        var allowed = new HashSet<String>();
        for (var id : ids) {
            allowed.add(id + ".lrps");
            allowed.add(id + ".lrpc");
        }
        try (var entries = Files.newDirectoryStream(directory)) {
            for (var entry : entries) {
                if (!allowed.remove(entry.getFileName().toString())
                        || !Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Unexpected recovery directory entry: " + entry.getFileName());
                }
            }
        }
        if (!allowed.isEmpty()) throw new IOException("Missing expected recovery records");

        var active = new ArrayList<ShelterPlacementJournal.ApprovedRecovery>();
        var terminal = new ArrayList<ShelterPlacementJournal.ApprovedRecovery>();
        for (var id : ids) {
            // Directory preflight excluded every pending path. Under the
            // required stable host exclusion both remaining files are mandatory.
            // loadCheckpoint reconstructs READY/COMPLETE and exact progress
            // from the validated cursor, rather than trusting serialized status.
            var plan = ShelterPlacementJournal.loadPlan(directory.resolve(id + ".lrps"));
            var receipt = ShelterPlacementJournal.loadCheckpoint(directory.resolve(id + ".lrpc"));
            if (!id.equals(plan.order()) || !dimension.equals(plan.dimension())) {
                throw new IOException("Recovery record identity or dimension mismatch");
            }
            if (!plan.matches(receipt.intent())
                    || receipt.progress().totalCells() != plan.requirements().plan().cellCount()) {
                throw new IOException("Recovery receipt differs from approved plan");
            }
            var record = new ShelterPlacementJournal.ApprovedRecovery(plan,
                    new ShelterPlacementJournal.RecoveryEvidence(none(), some(receipt)));
            if (receipt.progress().status() == ShelterConstructionOrder.Status.COMPLETE) {
                terminal.add(record);
            } else {
                active.add(record);
            }
            if (active.size() > capacity || terminal.size() > capacity) {
                throw new IOException("Recovery group capacity");
            }
        }
        return new Records(active, terminal);
    }
}
