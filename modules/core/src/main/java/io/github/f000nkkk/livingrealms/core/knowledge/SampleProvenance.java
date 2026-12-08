package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Ok;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Owner-thread validation of decoded evidence against the authoritative zone registry. */
public final class SampleProvenance {

    public enum Status {
        CURRENT, HISTORICAL, ORPHANED
    }

    public enum Conflict {
        INVALID_REVISIONS, IDENTITY_MISMATCH, REVISION_CONFLICT, GEOMETRY_CONFLICT
    }

    public record Failure(UUID id, Conflict cause) {
        public Failure {
            requireNonNull(id);
            requireNonNull(cause);
        }
    }

    public record Entry(SpatialZone source, Status status) {
        public Entry {
            requireNonNull(source);
            requireNonNull(status);
        }
    }

    private SampleProvenance() {}

    /**
     * Classify all evidence without changing either repository. A conflict refuses the report.
     * Only CURRENT is an exact match; historical/orphaned evidence is not live authorization.
     * A current record cannot authenticate the entire history of a deleted/recreated zone.
     */
    public static Result<List<Entry>, Failure> inspect(SampleRepository samples, SpatialZoneRegistry zones) {
        requireNonNull(samples);
        Revision ceiling = requireNonNull(zones).revision();
        var report = new ArrayList<Entry>();
        for (var source : samples.provenance()) {
            var classified = classify(source, zones, ceiling);
            if (classified instanceof Err<Status, Failure>(var failure)) {
                return err(failure);
            }
            report.add(new Entry(source, ((Ok<Status, Failure>) classified).value()));
        }
        return ok(List.copyOf(report));
    }

    private static Result<Status, Failure> classify(SpatialZone source, SpatialZoneRegistry zones, Revision ceiling) {
        if (!source.hasValidRevisions(ceiling)) {
            return reject(source, Conflict.INVALID_REVISIONS);
        }
        if (!(zones.find(source.id()) instanceof Some<SpatialZone>(var current))) {
            return ok(Status.ORPHANED);
        }
        if (!source.owner().equals(current.owner())
                || !source.definition().dimension().equals(current.definition().dimension())) {
            return reject(source, Conflict.IDENTITY_MISMATCH);
        }
        if (source.revision().compareTo(current.revision()) > 0
                || source.geometryRevision().compareTo(current.geometryRevision()) > 0
                || source.contentRevision().compareTo(current.contentRevision()) > 0) {
            return reject(source, Conflict.REVISION_CONFLICT);
        }
        if (source.geometryRevision().equals(current.geometryRevision())
                && !source.definition().equals(current.definition())) {
            return reject(source, Conflict.GEOMETRY_CONFLICT);
        }
        if (source.revision().equals(current.revision())) {
            if (!source.equals(current)) {
                return reject(source, Conflict.REVISION_CONFLICT);
            }
            return ok(Status.CURRENT);
        }
        return ok(Status.HISTORICAL);
    }

    private static Result<Status, Failure> reject(SpatialZone source, Conflict conflict) {
        return err(new Failure(source.id(), conflict));
    }
}
