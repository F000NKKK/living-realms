package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenRouteTask;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

/** Geometry only; every directed edge must still pass the native body and placement checks. */
final class ScaffoldRetreatCorridor {
    private ScaffoldRetreatCorridor() {}

    static List<BlockPoint> via(BlockPoint start, BlockPoint column, BlockPoint refuge, boolean xFirst) {
        long distance = horizontal(start, column) + Math.abs((long) start.y() - refuge.y())
                + horizontal(column, refuge);
        if (distance > CitizenRouteTask.MAX_STEPS) return List.of();
        var witness = new ArrayList<BlockPoint>((int) distance + 1);
        witness.add(start);
        horizontal(witness, column.x(), column.z(), xFirst);
        while (witness.getLast().y() != refuge.y()) {
            var from = witness.getLast();
            witness.add(new BlockPoint(from.x(), from.y() + Integer.compare(refuge.y(), from.y()), from.z()));
        }
        horizontal(witness, refuge.x(), refuge.z(), xFirst);
        return witness;
    }

    private static long horizontal(BlockPoint a, BlockPoint b) {
        return Math.abs((long) a.x() - b.x()) + Math.abs((long) a.z() - b.z());
    }

    private static void horizontal(ArrayList<BlockPoint> witness, int x, int z, boolean xFirst) {
        while (witness.getLast().x() != x || witness.getLast().z() != z) {
            var from = witness.getLast();
            int dx = Integer.compare(x, from.x()), dz = Integer.compare(z, from.z());
            witness.add((xFirst ? dx != 0 : dz == 0)
                    ? new BlockPoint(from.x() + dx, from.y(), from.z())
                    : new BlockPoint(from.x(), from.y(), from.z() + dz));
        }
    }
}
