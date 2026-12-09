package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Pure decision for automatic enrollment on an authenticated new physical placement. */
public final class StoragePlacementAdmission {

    public enum Failure {
        NOT_NEW_PLACEMENT, NO_TERRITORY, NOT_MEMBER, PROTECTED, PRIVATE
    }

    private StoragePlacementAdmission() {}

    /**
     * All inputs come from trusted server authority, not a discovery scan or packet.
     * Membership identifies the actor's settlement; territory identifies the
     * settlement at the actual placed block. Protection is an independent
     * authorization to enroll this storage, not merely permission to place blocks.
     * Private placement is an opt-out. This decision creates no ownership record
     * and grants no future inventory read or extraction rights by itself.
     */
    public static Result<UUID, Failure> decide(boolean newPlacement, Option<UUID> territory,
            Option<UUID> membership, boolean enrollmentAllowed, boolean privatePlacement) {
        requireNonNull(territory);
        requireNonNull(membership);
        if (!newPlacement) {
            return err(Failure.NOT_NEW_PLACEMENT);
        }
        if (territory.isNone()) {
            return err(Failure.NO_TERRITORY);
        }
        var settlement = territory.toOptional().orElseThrow();
        if (!membership.isSomeAnd(settlement::equals)) {
            return err(Failure.NOT_MEMBER);
        }
        if (!enrollmentAllowed) {
            return err(Failure.PROTECTED);
        }
        if (privatePlacement) {
            return err(Failure.PRIVATE);
        }
        return ok(settlement);
    }
}
