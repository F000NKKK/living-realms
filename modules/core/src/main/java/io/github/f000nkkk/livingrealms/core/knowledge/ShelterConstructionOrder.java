package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Owner-confined, constant-size progress for one approved shelter. The immutable
 * materialized plan is borrowed; there is no per-block queue or second stock
 * ledger. Native code must implement the atomic authorization/material/world
 * transaction before enabling runtime construction.
 */
public final class ShelterConstructionOrder {
    public static final int MAX_REACH = 3;

    public enum Status { READY, BLOCKED, COMPLETE, CANCELLED, UNCERTAIN }
    public enum Failure { FINISHED, WRONG_WORKER, STALE_APPROVAL, OUT_OF_REACH, REENTRANT, RECONCILIATION_REQUIRED }
    public enum Outcome { COMMITTED, BLOCKED, UNCERTAIN }
    public record Step(UUID order, UUID settlement, UUID worker, Revision approval, int index,
            MaterializedShelter.Cell cell) {}
    public record Progress(int verifiedCells, int totalCells, Status status) {}

    @FunctionalInterface
    public interface Committer {
        /**
         * Synchronous owner transaction. Recheck approval, worker, terrain,
         * protection, and stock. For a solid cell consume exactly the verified
         * item cost and publish the exact block together, or change neither.
         * For an empty cell verify clearance, never destroy blocks.
         * COMMITTED means the operation is fully acknowledged, including any
         * required durable recovery record. BLOCKED means no side effects.
         * UNCERTAIN means the host cannot establish whether effects occurred.
         * It quarantines the order without acknowledging the cell or debiting its claim.
         * Unexpected faults must also be reconciled by the host before retry.
         */
        Outcome commit(Step step);
    }

    private final UUID order;
    private final UUID settlement;
    private final UUID worker;
    private final Revision approval;
    private final MaterializedShelter plan;
    private int index;
    private Status status = Status.READY;
    private boolean executing;

    public ShelterConstructionOrder(UUID order, UUID settlement, UUID worker,
            Revision approval, MaterializedShelter plan) {
        this(order, settlement, worker, approval, plan, 0);
    }

    // Only the reservation domain may restore an independently reconciled prefix.
    ShelterConstructionOrder(UUID order, UUID settlement, UUID worker,
            Revision approval, MaterializedShelter plan, int verified) {
        this.order = requireNonNull(order);
        this.settlement = requireNonNull(settlement);
        this.worker = requireNonNull(worker);
        this.approval = requireNonNull(approval);
        this.plan = requireNonNull(plan);
        this.index = verified;
    }

    public Progress progress() {
        return new Progress(index, plan.cellCount(), status);
    }

    /** Detached, read-only proposal for native preflight and checkpoint preparation.
     * Advance repeats these checks; a proposal does not reserve a physical slot. */
    public Result<Step, Failure> preview(UUID actor, Revision currentApproval, BlockPoint standing) {
        requireNonNull(standing);
        return nextForRouting(actor, currentApproval).andThen(step -> {
            var point = step.cell().point();
            long distance = Math.abs((long) point.x() - standing.x())
                    + Math.abs((long) point.y() - standing.y()) + Math.abs((long) point.z() - standing.z());
            return distance > MAX_REACH ? err(Failure.OUT_OF_REACH) : ok(step);
        });
    }

    /** Read the next authorized cell without implying that the worker has reached it. */
    Result<Step, Failure> nextForRouting(UUID actor, Revision currentApproval) {
        requireNonNull(actor);
        requireNonNull(currentApproval);
        if (executing) return err(Failure.REENTRANT);
        if (status == Status.COMPLETE || status == Status.CANCELLED) return err(Failure.FINISHED);
        if (status == Status.UNCERTAIN) return err(Failure.RECONCILIATION_REQUIRED);
        if (!worker.equals(actor)) return err(Failure.WRONG_WORKER);
        if (!approval.equals(currentApproval)) return err(Failure.STALE_APPROVAL);
        return ok(new Step(order, settlement, worker, approval, index, plan.cellAt(index)));
    }

    /** One cell at most per invocation, no implicit retries or world calls on rejection. */
    public Result<Progress, Failure> advance(UUID actor, Revision currentApproval,
            BlockPoint standing, Committer committer) {
        requireNonNull(committer);
        var proposal = preview(actor, currentApproval, standing);
        if (proposal.isErr()) return err(proposal.err().toOptional().orElseThrow());
        var step = proposal.ok().toOptional().orElseThrow();
        executing = true;
        try {
            var outcome = requireNonNull(committer.commit(step));
            if (outcome == Outcome.UNCERTAIN) {
                status = Status.UNCERTAIN;
                return err(Failure.RECONCILIATION_REQUIRED);
            }
            if (outcome == Outcome.COMMITTED) {
                index++;
                status = index == plan.cellCount() ? Status.COMPLETE : Status.READY;
            } else {
                status = Status.BLOCKED;
            }
            return ok(progress());
        } catch (RuntimeException | Error failure) {
            // A foreign transaction may have changed the world before throwing.
            // Quarantine the order: neither retry nor cancellation can hide ambiguity.
            status = Status.UNCERTAIN;
            throw failure;
        } finally {
            executing = false;
        }
    }

    /** Cancel unfinished work. Already committed blocks are not undone or refunded. */
    public boolean cancel() {
        if (executing || status == Status.COMPLETE || status == Status.CANCELLED || status == Status.UNCERTAIN) return false;
        status = Status.CANCELLED;
        return true;
    }
}
