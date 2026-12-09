package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Bounded, stateless physical-storage candidate discovery; never reads inventories. */
public final class StorageDiscovery {

    public static final int MAX_VOLUME = 65_536;
    public static final int MAX_READS = 128;

    public enum Observation { OTHER, CANDIDATE, UNAVAILABLE }

    public sealed interface Failure permits Admission, Unavailable {}

    public enum Admission implements Failure { VOLUME, RANGE }

    public record Unavailable(BlockPoint position) implements Failure {}

    public record Page(int start, int next, int total, List<BlockPoint> candidates) {
        public Page {
            candidates = List.copyOf(candidates);
        }
    }

    @FunctionalInterface
    public interface Reader {
        Observation read(BlockPoint position);
    }

    private StorageDiscovery() {}

    /**
     * X fastest, then Z, then Y. All-or-nothing page; an unavailable cell is
     * not evidence of absence. Caller supplies an authorized loaded-only read
     * on the world owner thread and owns cursor/scope/revision validation.
     * Bounded reference DTOs only; no retained state or primitive scratch.
     */
    public static Result<Page, Failure> scan(Cuboid bounds, int start, int maxReads, Reader reader) {
        requireNonNull(bounds);
        requireNonNull(reader);
        if (!bounds.fitsVolume(MAX_VOLUME)) {
            return err(Admission.VOLUME);
        }
        int total = (int) bounds.volume();
        if (start < 0 || start >= total || maxReads <= 0 || maxReads > MAX_READS) {
            return err(Admission.RANGE);
        }
        int width = (int) ((long) bounds.max().x() - bounds.min().x() + 1);
        int depth = (int) ((long) bounds.max().z() - bounds.min().z() + 1);
        int end = Math.min(total, start + maxReads);
        var candidates = new ArrayList<BlockPoint>();
        for (int index = start; index < end; index++) {
            int column = index / width;
            var point = new BlockPoint(bounds.min().x() + index % width,
                    bounds.min().y() + column / depth, bounds.min().z() + column % depth);
            var observation = requireNonNull(reader.read(point));
            if (observation == Observation.UNAVAILABLE) {
                return err(new Unavailable(point));
            }
            if (observation == Observation.CANDIDATE) {
                candidates.add(point);
            }
        }
        return ok(new Page(start, end, total, candidates));
    }
}
