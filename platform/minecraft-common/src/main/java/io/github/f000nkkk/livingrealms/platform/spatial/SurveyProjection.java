package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Bounded CPU-side projection of committed historical cells, not live block state. */
public final class SurveyProjection {

    public static final int SCAN_LIMIT = 512;
    public static final int MARKER_LIMIT = 128;

    public enum Error { NO_ACTIVE_SURVEY, INVALID_CURSOR }

    public record Marker(BlockPoint position, Observation observation) {}

    /** Next is the exclusive scanned prefix; reaching committed is not necessarily full completion. */
    public record Batch(int start, int next, int committed, List<Marker> markers) {
        public Batch {
            markers = List.copyOf(markers);
        }
    }

    @FunctionalInterface
    interface MarkerSink {
        void accept(int offset, int x, int y, int z, Observation observation);
    }

    record Scan(int next, int markers) {}

    private SurveyProjection() {}

    /**
     * The session supplies the map's own trusted geometry. Longitudinal varies
     * fastest, then transverse, then vertical, as in StraightSamplePlan.
     * No world reads, no full-map scan or per-cell object for matching cells.
     */
    static Result<Batch, Error> project(ClientSurveyMap map, SurveyPageDelivery.Scope scope,
            int start, Cuboid visible) {
        requireNonNull(visible);
        int committed = map.committedCells();
        if (start < 0 || start > committed) {
            return err(Error.INVALID_CURSOR);
        }
        var markers = new ArrayList<Marker>(Math.min(MARKER_LIMIT, committed - start));
        var scan = scan(map, scope, start, committed, visible,
                (offset, x, y, z, observation) -> markers.add(new Marker(new BlockPoint(x, y, z), observation)));
        return ok(new Batch(start, scan.next(), committed, markers));
    }

    /** Trusted internal scan: start/committed belong to the same owned map. */
    static Scan scan(ClientSurveyMap map, SurveyPageDelivery.Scope scope, int start, int committed,
            Cuboid visible, MarkerSink sink) {
        var bounds = scope.bounds();
        var min = bounds.min();
        boolean alongX = scope.axis() == Axis.X;
        int length = (int) (alongX ? (long) bounds.max().x() - min.x() + 1
                : (long) bounds.max().z() - min.z() + 1);
        int width = (int) (alongX ? (long) bounds.max().z() - min.z() + 1
                : (long) bounds.max().x() - min.x() + 1);
        int end = start + Math.min(SCAN_LIMIT, committed - start);
        int count = 0;
        int next = start;
        while (next < end && count < MARKER_LIMIT) {
            int index = next++;
            var observation = map.committedObservationAt(index);
            if (observation == Observation.MATCHING) {
                continue;
            }
            int longitudinal = index % length;
            int slice = index / length;
            int transverse = slice % width;
            int vertical = slice / width;
            int x = min.x() + (alongX ? longitudinal : transverse);
            int y = min.y() + vertical;
            int z = min.z() + (alongX ? transverse : longitudinal);
            if (contains(visible, x, y, z)) {
                sink.accept(count++, x, y, z, observation);
            }
        }
        return new Scan(next, count);
    }

    private static boolean contains(Cuboid bounds, int x, int y, int z) {
        return x >= bounds.min().x() && x <= bounds.max().x()
                && y >= bounds.min().y() && y <= bounds.max().y()
                && z >= bounds.min().z() && z <= bounds.max().z();
    }
}
