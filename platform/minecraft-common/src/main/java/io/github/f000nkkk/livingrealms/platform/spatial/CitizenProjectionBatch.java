package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Cold, owner-thread reconciliation of transient native projections.
 * A batch cannot admit citizens, write their archive or request chunk loads.
 * The native adapter must implement the live UUID and terrain checks.
 */
public final class CitizenProjectionBatch {

    // Projection work budget is independent of founder population size.
    public static final int LIMIT = 3;

    public enum Identity { ABSENT, MATCHING, CONFLICT, UNKNOWN }
    public enum Site { READY, BLOCKED, UNAVAILABLE }
    public enum Failure { INVALID_CURSOR, CAPACITY }

    public interface Adapter {
        /** Search loaded identities across dimensions, including non-citizen entities. */
        Identity identity(UUID citizen, UUID settlement, BlockPoint point);

        /** No chunk loads: check entity readiness, terrain, collision, border and protection. */
        Site site(UUID settlement, BlockPoint point);

        /**
         * Revalidate identity and site on the owner thread immediately before insertion.
         * Return true only if a transient projection with this exact UUID was inserted.
         * Never replace, move or remove an unrelated native entity.
         */
        boolean createIfAbsent(UUID citizen, UUID settlement, BlockPoint point);
    }

    public record Report(int nextIndex, int created, int present, int deferred, int conflicts, int blocked,
            int rejected, int skipped) {}

    private CitizenProjectionBatch() {}

    /**
     * Caller supplies an authenticated settlement and a single detached, UUID-sorted
     * logical snapshot. A continuation is valid only for that same snapshot; restart
     * at zero on replacement. Before a live create, the adapter must revalidate the
     * logical row and the authorized settlement as well as native conditions.
     */
    public static Result<Report, Failure> reconcile(List<CitizenPosition.State> snapshot, UUID settlement,
            int start, Adapter adapter) {
        requireNonNull(snapshot);
        requireNonNull(settlement);
        requireNonNull(adapter);
        int size = snapshot.size();
        if (size > WorldCitizenSession.CAPACITY) {
            return err(Failure.CAPACITY);
        }
        if (start < 0 || start > size) {
            return err(Failure.INVALID_CURSOR);
        }
        int end = Math.min(size, start + LIMIT);
        int created = 0;
        int present = 0;
        int deferred = 0;
        int conflicts = 0;
        int blocked = 0;
        int rejected = 0;
        int skipped = 0;
        for (int index = start; index < end; index++) {
            var state = snapshot.get(index);
            if (!settlement.equals(state.identity().settlement()) || state.position().isNone()) {
                skipped++;
                continue;
            }
            if (state.restOffset() != 0) {
                deferred++;
                continue;
            }
            var citizen = state.identity().citizen();
            var point = state.position().toOptional().orElseThrow();
            var identity = requireNonNull(adapter.identity(citizen, settlement, point));
            if (identity == Identity.MATCHING) {
                present++;
                continue;
            }
            if (identity == Identity.CONFLICT) {
                conflicts++;
                continue;
            }
            if (identity == Identity.UNKNOWN) {
                deferred++;
                continue;
            }
            var site = requireNonNull(adapter.site(settlement, point));
            if (site == Site.BLOCKED) {
                blocked++;
            } else if (site == Site.UNAVAILABLE) {
                deferred++;
            } else if (adapter.createIfAbsent(citizen, settlement, point)) {
                created++;
            } else {
                rejected++;
            }
        }
        return ok(new Report(end, created, present, deferred, conflicts, blocked, rejected, skipped));
    }
}
