package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Read one complete authorized candidate set at a single owner-thread boundary. */
public final class StorageStockCapture {

    public sealed interface Failure permits Admission, SourceRejected {}

    public enum Admission implements Failure { LIMIT, POSITION, DUPLICATE, STALE }

    public enum Reason { DENIED, UNAVAILABLE, MISMATCH }

    public record SourceRejected(BlockPoint position, Reason reason) implements Failure {}

    @FunctionalInterface
    public interface Reader {
        Option<StorageStockGroup.Source> read(BlockPoint point);
    }

    private StorageStockCapture() {}

    /**
     * Historical discovery is not permission to read an inventory. Validate
     * the scope, candidate positions and independent per-source authority
     * before any stock read, and again before publication. Trusted callbacks
     * are owner-confined, read-only and nonreentrant. Unavailable or replaced
     * sources refuse the whole result. No live handles or inventory mutations.
     * The result covers this candidate set only, not undiscovered stock.
     */
    public static Result<StorageStockGroup, Failure> capture(StorageDiscoverySession.Completed discovery,
            Predicate<SpatialZone> scopeAuthorized, Predicate<BlockPoint> sourceAuthorized, Reader reader) {
        requireNonNull(discovery);
        requireNonNull(scopeAuthorized);
        requireNonNull(sourceAuthorized);
        requireNonNull(reader);
        var zone = requireNonNull(discovery.zone());
        var points = discovery.candidates();
        if (points.size() > StorageStockGroup.MAX_SOURCES) {
            return err(Admission.LIMIT);
        }
        var unique = new HashSet<BlockPoint>();
        for (var point : points) {
            if (!zone.definition().bounds().contains(point)) {
                return err(Admission.POSITION);
            }
            if (!unique.add(point)) {
                return err(Admission.DUPLICATE);
            }
        }
        if (!scopeAuthorized.test(zone)) {
            return err(Admission.STALE);
        }
        for (var point : points) {
            if (!sourceAuthorized.test(point)) {
                return err(new SourceRejected(point, Reason.DENIED));
            }
        }
        var sources = new ArrayList<StorageStockGroup.Source>(points.size());
        for (var point : points) {
            var result = requireNonNull(reader.read(point));
            if (result.isNone()) {
                return err(new SourceRejected(point, Reason.UNAVAILABLE));
            }
            var source = result.toOptional().orElseThrow();
            if (!zone.definition().dimension().equals(source.dimension()) || !point.equals(source.position())) {
                return err(new SourceRejected(point, Reason.MISMATCH));
            }
            sources.add(source);
        }
        if (!scopeAuthorized.test(zone)) {
            return err(Admission.STALE);
        }
        for (var point : points) {
            if (!sourceAuthorized.test(point)) {
                return err(new SourceRejected(point, Reason.DENIED));
            }
        }
        // Prevalidated exact distinct positions and dimension guarantee group admission.
        return ok(StorageStockGroup.capture(zone.definition().dimension(), sources).ok().toOptional().orElseThrow());
    }
}
