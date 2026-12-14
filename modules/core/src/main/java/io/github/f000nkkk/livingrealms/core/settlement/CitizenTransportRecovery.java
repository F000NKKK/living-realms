package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.*;

/**
 * Cold reconciliation, before any worker dispatch. Disk records may conservatively
 * strengthen a known order's quarantine, but cannot create or retire an order.
 * All files remain untouched; the host authenticates the resulting rows separately.
 */
public final class CitizenTransportRecovery {
    private static final int RECORDS_PER_ORDER = 6;
    private static final Pattern FILE = Pattern.compile(
            Pattern.quote(CitizenTransportSealing.INTENT_PREFIX)
            + "([0-9a-f-]{36})-(PICKUP|DEPOSIT)"
            + Pattern.quote(CitizenTransportSealing.INTENT_SUFFIX)
            + "(?:" + Pattern.quote(CitizenTransportJournal.ADMISSION_SUFFIX)
            + "|" + Pattern.quote(CitizenTransportJournal.RECEIPT_SUFFIX) + ")?");

    private record Key(UUID id, CitizenTransportOrders.Transfer transfer) {}

    private CitizenTransportRecovery() {}

    /**
     * Bound matching directory records by the configured world order quota.
     * A stale checkpoint may be strengthened to UNCERTAIN, never made executable.
     * Unknown/orphaned or invalid records refuse the entire recovery; no auto repair.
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
        var admissions = new HashMap<UUID, EnumMap<CitizenTransportOrders.Transfer, CitizenTransportJournal.Selection>>();
        long count = 0;
        try (var files = Files.newDirectoryStream(worldRoot, CitizenTransportSealing.INTENT_PREFIX + "*")) {
            for (var file : files) {
                if (++count > (long) RECORDS_PER_ORDER * limits.world()) {
                    throw new IOException("Transport recovery record quota exceeded");
                }
                var key = parse(file);
                var row = rows.get(key.id());
                if (row == null) {
                    throw new IOException("Orphan transport record; preserve world for reconciliation");
                }
                var directions = admissions.computeIfAbsent(key.id(),
                        ignored -> new EnumMap<>(CitizenTransportOrders.Transfer.class));
                if (!directions.containsKey(key.transfer())) {
                    var path = CitizenTransportSealing.intentPath(worldRoot, key.id(), key.transfer());
                    var candidate = CitizenTransportJournal.inspectAdmission(path, key.id(), key.transfer());
                    if (!candidate.order().equals(row.order())
                            || (row.worker() != null && !row.worker().equals(candidate.worker()))) {
                        throw new IOException("Transport admission conflicts with checkpoint");
                    }
                    directions.put(key.transfer(), candidate);
                }
            }
        } catch (DirectoryIteratorException failure) {
            throw failure.getCause();
        }
        var result = new ArrayList<CitizenTransportOrders.SavedOrder>(rows.size());
        for (var row : rows.values()) {
            var directions = admissions.get(row.order().id());
            result.add(directions == null ? row : quarantine(row, directions));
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
            return new Key(id, CitizenTransportOrders.Transfer.valueOf(matcher.group(2)));
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid transport record identity", failure);
        }
    }

    private static CitizenTransportOrders.SavedOrder quarantine(CitizenTransportOrders.SavedOrder row,
            Map<CitizenTransportOrders.Transfer, CitizenTransportJournal.Selection> directions) throws IOException {
        var pickup = directions.get(CitizenTransportOrders.Transfer.PICKUP);
        var deposit = directions.get(CitizenTransportOrders.Transfer.DEPOSIT);
        if (pickup != null && deposit != null && !pickup.worker().equals(deposit.worker())) {
            throw new IOException("Transport directions disagree on worker");
        }
        var candidate = pickup == null ? deposit : pickup;
        Optional<CitizenTransportOrders.Transfer> direction = Optional.empty();
        // Both directions can be retained after a successful pickup. Never guess which is current.
        if (directions.size() == 1) {
            if (row.uncertainTransfer().isPresent() && !row.uncertainTransfer().get().equals(candidate.transfer())) {
                throw new IOException("Transport direction conflicts with checkpoint");
            }
            boolean pickupAlreadyRecorded = candidate.transfer() == CitizenTransportOrders.Transfer.PICKUP
                    && (row.phase() == CARRYING || row.phase() == RECOVERY);
            if (!pickupAlreadyRecorded) {
                direction = Optional.of(candidate.transfer());
            }
        }
        return new CitizenTransportOrders.SavedOrder(row.order(), candidate.worker(), UNCERTAIN, direction);
    }
}
