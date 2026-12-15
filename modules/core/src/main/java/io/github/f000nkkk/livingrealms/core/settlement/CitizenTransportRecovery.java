package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.*;

/**
 * Cold reconciliation, before any worker dispatch. Disk records may conservatively
 * strengthen a known order's quarantine or reconstruct a missing, non-executable
 * custody candidate. No disk record grants dispatch or retirement authority.
 * All files remain untouched; the host authenticates the resulting rows separately.
 */
public final class CitizenTransportRecovery {
    private static final int RECORDS_PER_ORDER = 7;
    private static final Pattern FILE = Pattern.compile(
            Pattern.quote(CitizenTransportSealing.INTENT_PREFIX)
            + "([0-9a-f-]{36})-(PICKUP|DEPOSIT)"
            + Pattern.quote(CitizenTransportSealing.INTENT_SUFFIX)
            + "(?:" + Pattern.quote(CitizenTransportJournal.ADMISSION_SUFFIX)
            + "|" + Pattern.quote(CitizenTransportJournal.RECEIPT_SUFFIX)
            + "|" + Pattern.quote(CitizenTransportJournal.COMPLETION_SUFFIX) + ")?");

    private record Key(UUID id, CitizenTransportOrders.Transfer transfer) {}

    private CitizenTransportRecovery() {}

    /**
     * Bound matching directory records by the configured world order quota.
     * A stale checkpoint may be strengthened to UNCERTAIN, never made executable.
     * A valid admission missing from the checkpoint is retained as a quarantined
     * candidate. Invalid or contradictory records still refuse reconstruction.
     */
    public static List<CitizenTransportOrders.SavedOrder> reconcile(Path worldRoot,
            ScopedWorkQuota.Limits limits, List<CitizenTransportOrders.SavedOrder> checkpoint) throws IOException {
        requireNonNull(worldRoot);
        requireNonNull(limits);
        requireNonNull(checkpoint);
        if (checkpoint.size() > limits.world()) {
            throw new IOException("Transport checkpoint exceeds world quota");
        }
        var rows = new LinkedHashMap<UUID, CitizenTransportOrders.SavedOrder>();
        for (var row : checkpoint) {
            if (rows.putIfAbsent(row.order().id(), row) != null) {
                throw new IOException("Duplicate transport checkpoint order");
            }
        }
        var admissions = new TreeMap<UUID, EnumMap<CitizenTransportOrders.Transfer, CitizenTransportJournal.Selection>>();
        int uniqueOrders = rows.size();
        long count = 0;
        try (var files = Files.newDirectoryStream(worldRoot, CitizenTransportSealing.INTENT_PREFIX + "*")) {
            for (var file : files) {
                if (++count > (long) RECORDS_PER_ORDER * limits.world()) {
                    throw new IOException("Transport recovery record quota exceeded");
                }
                var key = parse(file);
                var row = rows.get(key.id());
                var directions = admissions.get(key.id());
                if (directions == null) {
                    if (row == null) {
                        if (uniqueOrders >= limits.world()) {
                            throw new IOException("Recovered transport order quota exceeded");
                        }
                        uniqueOrders++;
                    }
                    directions = new EnumMap<>(CitizenTransportOrders.Transfer.class);
                    admissions.put(key.id(), directions);
                }
                if (!directions.containsKey(key.transfer())) {
                    var path = CitizenTransportSealing.intentPath(worldRoot, key.id(), key.transfer());
                    var candidate = CitizenTransportJournal.inspectAdmission(path, key.id(), key.transfer());
                    if (row != null && (!candidate.order().equals(row.order())
                            || (row.worker() != null && !row.worker().equals(candidate.worker())))) {
                        throw new IOException("Transport admission conflicts with checkpoint");
                    }
                    directions.put(key.transfer(), candidate);
                }
            }
        } catch (DirectoryIteratorException failure) {
            throw failure.getCause();
        }
        var result = new ArrayList<CitizenTransportOrders.SavedOrder>(uniqueOrders);
        for (var row : rows.values()) {
            var directions = admissions.get(row.order().id());
            result.add(directions == null ? row : quarantine(row, directions, false));
        }
        // Stable order for missing checkpoint rows, regardless of filesystem enumeration.
        for (var entry : admissions.entrySet()) {
            if (rows.containsKey(entry.getKey())) {
                continue;
            }
            var directions = entry.getValue();
            var candidate = directions.values().iterator().next();
            var missing = new CitizenTransportOrders.SavedOrder(candidate.order(), candidate.worker(), UNCERTAIN);
            result.add(quarantine(missing, directions, true));
        }
        return List.copyOf(result);
    }

    private static Key parse(Path file) throws IOException {
        var matcher = FILE.matcher(file.getFileName().toString());
        if (!matcher.matches()) {
            throw new IOException("Invalid transport record name");
        }
        try {
            var id = UUID.fromString(matcher.group(1));
            if (!id.toString().equals(matcher.group(1))) {
                throw new IOException("Noncanonical transport order identity");
            }
            var transfer = CitizenTransportOrders.Transfer.valueOf(matcher.group(2));
            if (file.getFileName().toString().endsWith(CitizenTransportJournal.COMPLETION_SUFFIX)
                    && transfer != CitizenTransportOrders.Transfer.DEPOSIT) {
                throw new IOException("Invalid transport completion direction");
            }
            // Completion is recognized only as another retained record. It must not
            // suppress custody reconstruction before the retirement protocol exists.
            return new Key(id, transfer);
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid transport record identity", failure);
        }
    }

    private static CitizenTransportOrders.SavedOrder quarantine(CitizenTransportOrders.SavedOrder row,
            Map<CitizenTransportOrders.Transfer, CitizenTransportJournal.Selection> directions,
            boolean missingCheckpoint) throws IOException {
        var pickup = directions.get(CitizenTransportOrders.Transfer.PICKUP);
        var deposit = directions.get(CitizenTransportOrders.Transfer.DEPOSIT);
        if (pickup != null && deposit != null
                && (!pickup.worker().equals(deposit.worker()) || !pickup.order().equals(deposit.order()))) {
            throw new IOException("Transport directions disagree on order or worker");
        }
        var candidate = pickup == null ? deposit : pickup;
        Optional<CitizenTransportOrders.Transfer> direction = Optional.empty();
        // A confirmed delivery checkpoint is a selection for re-observation, not a
        // proof of persisted stock or permission to retire. Never reinterpret it as pickup.
        // Retain the inert post-release checkpoint even if journal cleanup was
        // interrupted. It is not a permission to release the logical assignment.
        if (row.phase() == RELEASE_CONFIRMED) {
            return row;
        }
        if (row.phase() == DELIVERY_CONFIRMED) {
            return new CitizenTransportOrders.SavedOrder(row.order(), candidate.worker(), UNCERTAIN,
                    deposit == null ? Optional.empty() : Optional.of(deposit.transfer()));
        }
        // Retain a known independently checkpointed direction when both matching
        // admissions exist; no direction is inferred from the file enumeration.
        if (directions.size() == 2 && row.uncertainTransfer().isPresent()) {
            return new CitizenTransportOrders.SavedOrder(row.order(), candidate.worker(), UNCERTAIN,
                    row.uncertainTransfer());
        }
        // A disagreement about direction alone does not affect the worker or endpoint claims.
        // Keep this order isolated rather than refusing startup for independent orders.
        // Persist unknown as unknown: a later restart with fewer records is not new custody evidence.
        if (directions.size() == 1) {
            boolean previouslyUnknown = !missingCheckpoint && row.phase() == UNCERTAIN
                    && row.uncertainTransfer().isEmpty();
            boolean conflictingDirection = row.uncertainTransfer().isPresent()
                    && row.uncertainTransfer().get() != candidate.transfer();
            boolean pickupAlreadyRecorded = candidate.transfer() == CitizenTransportOrders.Transfer.PICKUP
                    && (row.phase() == CARRYING || row.phase() == RECOVERY);
            if (!previouslyUnknown && !conflictingDirection && !pickupAlreadyRecorded) {
                direction = Optional.of(candidate.transfer());
            }
        }
        return new CitizenTransportOrders.SavedOrder(row.order(), candidate.worker(), UNCERTAIN, direction);
    }
}
