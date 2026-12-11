package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.function.DoubleFunction;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Feet;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFootSupport.Sweep;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Read-only admission: a translated body envelope and grasp targets, never a movement command. */
public final class CitizenAscentRehearsal {

    // Provisional proportions. Use the realized standing collision box, not the age category.
    private static final double STEP_HEIGHT_PER_BODY = 1.0 / 3;
    private static final double REACH_HEIGHT_PER_BODY = 0.70;
    private static final double MAX_CLIMB_RISE = 1;
    private static final double EDGE_GAP = 1.0 / 32;
    private static final double HAND_SPREAD_PER_WIDTH = 0.32;
    private static final double HAND_HALF_WIDTH = 1.0 / 32;

    // Each interval stays within a monotone part of the swing on every axis.
    private static final int SWING_INTERVALS = 8;

    public static final int VISUAL_REHEARSAL_TICKS = 60;

    private static final double LOW_TREAD_RISE = 3.0 / 16;
    private static final double HALF_BLOCK = .5;
    private static final double LIMITED_FULL_BOOT_REACH_RATIO = .82;
    private static final double LEADING_TREAD_CONTACT = .65;
    private static final double LEG_LENGTH_FOR_TREAD = .33;
    private static final double LEG_LENGTH_FOR_FULL_STANCE = .375;
    private static final double LEG_LENGTH_FOR_TALL_CLEARANCE = .675;
    private static final double REFERENCE_ADULT_LEG_LENGTH = .75;
    private static final double TALL_REAR_CLEARANCE = .06;
    private static final double LEGACY_REAR_CONTACT = .34;
    private static final VisualSwing LOW_TREAD = new VisualSwing(.16, .15, .78, .23, .045, 0);
    private static final VisualSwing HALF_TREAD = new VisualSwing(.12, .18, 1, .19, .046, -.16);

    public enum Mode { STEP, CLIMB }

    /** Inward grasp points on a shared ledge, one for each arm. */
    public record Grasp(Feet left, Feet right, double halfWidth) {}

    public record Plan(Mode mode, List<Sweep> sweeps, Option<Grasp> grasp) {
        public Plan {
            requireNonNull(mode);
            sweeps = List.copyOf(sweeps);
            requireNonNull(grasp);
        }

        /**
         * Candidate sole centers for a walking step. Progress belongs to the caller.
         * The lead foot transfers first, then the trailing foot. Targets must
         * still be checked separately against the real tread and each other.
         */
        public Option<StepFeet> stepFeet(double progress) {
            if (mode != Mode.STEP || !(progress >= 0 && progress <= 1)) return none();
            var source = sweeps.getFirst().from();
            var target = sweeps.getLast().to();
            var lead = swing(source, target, Math.min(1, progress * 2));
            var trail = swing(source, target, Math.max(0, progress * 2 - 1));
            return some(new StepFeet(lead, trail));
        }

        /**
         * A single transfer across the riser. Keep the two planted sole centers
         * close to the edge, so both can be reached by the same pelvis.
         * Coordinates are sagittal and measured in blocks.
         */
        public Option<StepPose> walkingPose(double progress, double legLength) {
            if (mode != Mode.STEP) return none();
            return CitizenAscentRehearsal.walkingPose(sweeps.getFirst().from(), sweeps.getLast().to(),
                    progress, legLength);
        }

        /**
         * Visit conservative sagittal boot sweeps from the first lift to the last landing.
         * The observer supplies lateral placement and the actual boot envelope.
         */
        public boolean clearsWalkingSwing(double legLength, Predicate<Sweep> boot) {
            return clearsSwing(progress -> walkingPose(progress, legLength), SWING_INTERVALS, boot);
        }

        /** Check the short, flat approach from the actual rest position to the riser. */
        public boolean clearsWalkingApproach(double legLength, Predicate<Sweep> boot) {
            requireNonNull(boot);
            if (mode != Mode.STEP) return false;
            var source = sweeps.getFirst().from();
            var target = sweeps.getLast().to();
            return clearsSwing(progress -> approachPose(source, target, progress, legLength),
                    SWING_INTERVALS / 2, boot);
        }

        /** Check the last flat transfer from the riser to fully centered destination soles. */
        public boolean clearsWalkingDeparture(double legLength, Predicate<Sweep> boot) {
            requireNonNull(boot);
            if (mode != Mode.STEP) return false;
            var source = sweeps.getFirst().from();
            var target = sweeps.getLast().to();
            return clearsSwing(progress -> departurePose(source, target, progress, legLength),
                    SWING_INTERVALS / 2, boot);
        }

        /** Reverse the same phases for rollback clearance, not for admitting a forward descent. */
        public boolean clears(Predicate<Sweep> body, Predicate<Grasp> ledge) {
            requireNonNull(body);
            requireNonNull(ledge);
            if (mode == Mode.CLIMB && !grasp.isSomeAnd(ledge)) return false;
            for (var sweep : sweeps) {
                if (!body.test(sweep)) return false;
            }
            for (int i = sweeps.size() - 1; i >= 0; i--) {
                var sweep = sweeps.get(i);
                if (!body.test(new Sweep(sweep.to(), sweep.from()))) return false;
            }
            return true;
        }
    }

    /** Sagittal sole centers before applying left/right spacing. */
    public record StepFeet(Feet lead, Feet trail) {}

    public record StepPose(Feet hip, StepFeet feet, Feet leadKnee, Feet trailKnee) {}

    /** Local approach and riser transfer, in the same coordinates used by the renderer. */
    public static Option<StepPose> visualPose(double rise, double progress, double legLength) {
        if (!(Math.abs(rise) <= 0.5) || !(progress >= 0 && progress <= 1)) return none();
        var source = new Feet(0, 0, 0);
        var target = new Feet(1, rise, 0);
        double scaled = progress * 3;
        return scaled <= 1 ? approachPose(source, target, scaled, legLength)
                : walkingPose(source, target, (scaled - 1) / 2, legLength);
    }

    /** A complete center-to-center transfer for the live step renderer. */
    public static Option<StepPose> terrainVisualPose(double rise, double progress, double legLength) {
        if (!(Math.abs(rise) <= 0.5) || !(progress >= 0 && progress <= 1)) return none();
        var source = new Feet(0, 0, 0);
        var target = new Feet(1, rise, 0);
        double scaled = progress * 4;
        if (rise >= LOW_TREAD_RISE && legLength >= LEG_LENGTH_FOR_TREAD
                && rise <= legLength * LIMITED_FULL_BOOT_REACH_RATIO) {
            double tread = (rise - LOW_TREAD_RISE) / (HALF_BLOCK - LOW_TREAD_RISE);
            var profile = LOW_TREAD.blend(HALF_TREAD, tread);
            return stagedTreadPose(source, target, scaled, legLength, profile, tread);
        }
        if (scaled <= 1) return approachPose(source, target, scaled, legLength);
        if (scaled >= 3) return departurePose(source, target, scaled - 3, legLength);
        // Leave the original visual curve in place near the joint's reach limit.
        boolean tallVisualRise = rise > .55 * legLength && rise <= .83 * legLength;
        return walkingPose(source, target, (scaled - 1) / 2, legLength, tallVisualRise);
    }

    /** Render-only: leave room for the entire rotating boot, not only its sole.
     * Keep each terrain contact stationary until the other foot has landed. */
    private static Option<StepPose> stagedTreadPose(Feet source, Feet target, double scaled,
            double legLength, VisualSwing profile, double tread) {
        // Reduce the horizontal reach for shorter limbs. Longer shins can
        // project further forward when bent; set their rear contact back on a
        // tall step rather than moving the planted boot while the toes lift.
        double stride = Math.clamp((legLength - LEG_LENGTH_FOR_TREAD)
                / (LEG_LENGTH_FOR_FULL_STANCE - LEG_LENGTH_FOR_TREAD), 0, 1);
        double shin = Math.clamp((legLength - LEG_LENGTH_FOR_TALL_CLEARANCE)
                / (REFERENCE_ADULT_LEG_LENGTH - LEG_LENGTH_FOR_TALL_CLEARANCE), 0, 1);
        double rearContact = LEGACY_REAR_CONTACT + (profile.rear() - LEGACY_REAR_CONTACT) * stride
                - TALL_REAR_CLEARANCE * tread * shin;
        var rear = new Feet(rearContact, source.y(), source.z());
        var front = new Feet(LEADING_TREAD_CONTACT, target.y(), target.z());
        if (scaled <= 1) {
            return transferPose(source, rear, 1, 0, scaled, legLength, 1 - .01 * smooth(scaled));
        }
        if (scaled >= 3) {
            double progress = scaled - 3;
            return transferPose(front, target, 1, 0, progress, legLength, .99 + .01 * smooth(progress));
        }
        return transferPose(rear, front, 1, 0, (scaled - 1) / 2, legLength, .99, false, profile);
    }

    private record VisualSwing(double rear, double forwardStart, double forwardEnd,
            double raisedAt, double lift, double hipShift) {
        VisualSwing blend(VisualSwing other, double amount) {
            if (amount == 0) return this;
            if (amount == 1) return other;
            return new VisualSwing(mix(rear, other.rear, amount),
                    mix(forwardStart, other.forwardStart, amount), mix(forwardEnd, other.forwardEnd, amount),
                    mix(raisedAt, other.raisedAt, amount), mix(lift, other.lift, amount),
                    mix(hipShift, other.hipShift, amount));
        }

        private static double mix(double first, double last, double amount) {
            return first + (last - first) * amount;
        }
    }

    private static boolean clearsSwing(DoubleFunction<Option<StepPose>> pose, int intervals, Predicate<Sweep> boot) {
        requireNonNull(boot);
        var initial = pose.apply(0).toOptional();
        if (initial.isEmpty()) return false;
        var previous = initial.orElseThrow().feet();
        for (int i = 1; i <= intervals; i++) {
            var sample = pose.apply((double) i / intervals).toOptional();
            if (sample.isEmpty()) return false;
            var next = sample.orElseThrow().feet();
            boolean lead = i <= intervals / 2;
            var sweep = new Sweep(lead ? previous.lead() : previous.trail(),
                    lead ? next.lead() : next.trail());
            if (!boot.test(sweep)) return false;
            previous = next;
        }
        return true;
    }

    private static Option<StepPose> approachPose(Feet source, Feet target, double progress, double legLength) {
        double dx = target.x() - source.x();
        double dz = target.z() - source.z();
        var edge = new Feet(source.x() + dx * 0.34, source.y(), source.z() + dz * 0.34);
        return transferPose(source, edge, dx, dz, progress, legLength, 1 - 0.01 * smooth(progress));
    }

    private static Option<StepPose> departurePose(Feet source, Feet target, double progress, double legLength) {
        double dx = target.x() - source.x();
        double dz = target.z() - source.z();
        var edge = new Feet(source.x() + dx * 0.66, target.y(), source.z() + dz * 0.66);
        return transferPose(edge, target, dx, dz, progress, legLength, .99 + .01 * smooth(progress));
    }

    private static Option<StepPose> walkingPose(Feet source, Feet target, double progress, double legLength) {
        return walkingPose(source, target, progress, legLength, false);
    }

    private static Option<StepPose> walkingPose(Feet source, Feet target, double progress, double legLength,
            boolean tallVisualRise) {
        if (!(progress >= 0 && progress <= 1)) return none();
        double dx = target.x() - source.x();
        double dz = target.z() - source.z();
        var rear = new Feet(source.x() + dx * 0.34, source.y(), source.z() + dz * 0.34);
        var front = new Feet(source.x() + dx * 0.66, target.y(), source.z() + dz * 0.66);
        return transferPose(rear, front, dx, dz, progress, legLength, .99, tallVisualRise);
    }

    private static Option<StepPose> transferPose(Feet rear, Feet front, double dx, double dz,
            double progress, double legLength, double reachRatio) {
        return transferPose(rear, front, dx, dz, progress, legLength, reachRatio, false);
    }

    private static Option<StepPose> transferPose(Feet rear, Feet front, double dx, double dz,
            double progress, double legLength, double reachRatio, boolean tallVisualRise) {
        return transferPose(rear, front, dx, dz, progress, legLength, reachRatio, tallVisualRise, null);
    }

    private static Option<StepPose> transferPose(Feet rear, Feet front, double dx, double dz,
            double progress, double legLength, double reachRatio, boolean tallVisualRise, VisualSwing profile) {
        if (!(legLength > 0 && legLength <= 1)) return none();
        var lead = swing(rear, front, Math.min(1, progress * 2), tallVisualRise, profile);
        var trail = swing(rear, front, Math.max(0, progress * 2 - 1), tallVisualRise, profile);
        double travel = smooth(progress);
        double x = rear.x() + (front.x() - rear.x()) * travel;
        if (profile != null) {
            double bias = Math.sin(Math.PI * progress);
            x += profile.hipShift() * bias * bias;
        }
        double z = rear.z() + (front.z() - rear.z()) * travel;
        double reach = legLength * reachRatio;
        double leadReach = reachHeight(lead, x, z, reach);
        double trailReach = reachHeight(trail, x, z, reach);
        double hipY = Math.min(leadReach, trailReach);
        if (!(hipY > Math.max(lead.y(), trail.y()))) return none();
        var hip = new Feet(x, hipY, z);
        return some(new StepPose(hip, new StepFeet(lead, trail),
                knee(hip, lead, dx, dz, legLength), knee(hip, trail, dx, dz, legLength)));
    }

    private static Feet knee(Feet hip, Feet sole, double dx, double dz, double legLength) {
        double vertical = sole.y() - hip.y();
        double forward = (sole.x() - hip.x()) * dx + (sole.z() - hip.z()) * dz;
        double distance = Math.hypot(forward, vertical);
        double bend = Math.sqrt(Math.max(0, legLength * legLength - distance * distance) / 4);
        double kneeForward = forward / 2 - vertical * bend / distance;
        return new Feet(hip.x() + dx * kneeForward, (hip.y() + sole.y()) / 2 + forward * bend / distance,
                hip.z() + dz * kneeForward);
    }

    private static double reachHeight(Feet sole, double x, double z, double reach) {
        double dx = sole.x() - x;
        double dz = sole.z() - z;
        return sole.y() + Math.sqrt(reach * reach - dx * dx - dz * dz);
    }

    private static Feet swing(Feet source, Feet target, double progress) {
        return swing(source, target, progress, false, null);
    }

    private static Feet swing(Feet source, Feet target, double progress, boolean tallVisualRise, VisualSwing profile) {
        if (progress == 0) return source;
        if (progress == 1) return target;
        if (profile != null) {
            double along = smooth(Math.clamp((progress - profile.forwardStart())
                    / (profile.forwardEnd() - profile.forwardStart()), 0, 1));
            double height = smooth(Math.clamp(progress / profile.raisedAt(), 0, 1));
            return new Feet(source.x() + along * (target.x() - source.x()),
                    source.y() + height * (target.y() - source.y()) + Math.sin(Math.PI * progress) * profile.lift(),
                    source.z() + along * (target.z() - source.z()));
        }
        // On tall rendered steps, overlap lift and advance. Keeping the ankle
        // behind the hip until it is fully raised can roll the shin past
        // horizontal and send the proximal boot edge into the riser.
        // This curve does not participate in server admission or locomotion.
        boolean rising = target.y() > source.y();
        double along = smooth(Math.clamp(tallVisualRise
                ? (progress - .16) / .84 : progress * 2 - (rising ? 1 : 0), 0, 1));
        double height = smooth(Math.clamp(tallVisualRise
                ? progress / .46 : progress * 2 - (rising ? 0 : 1), 0, 1));
        return new Feet(source.x() + along * (target.x() - source.x()),
                source.y() + height * (target.y() - source.y()) + Math.sin(Math.PI * progress) / 16,
                source.z() + along * (target.z() - source.z()));
    }

    private static double smooth(double value) {
        return value * value * (3 - 2 * value);
    }

    private CitizenAscentRehearsal() {}

    public static Option<Plan> plan(CitizenFootSupport source, CitizenFootSupport target,
            double bodyHeight, double bodyWidth, double bodyDepth) {
        requireNonNull(source);
        requireNonNull(target);
        if (!(bodyHeight > 0 && bodyHeight <= 2 && bodyWidth > 0 && bodyWidth <= 1
                && bodyDepth > 0 && bodyDepth <= 1)) return none();
        long dx = (long) target.cell().x() - source.cell().x(), dz = (long) target.cell().z() - source.cell().z();
        if (Math.abs(dx) + Math.abs(dz) != 1) return none();
        double rise = target.feet().y() - source.feet().y();
        if (Math.abs(rise) <= bodyHeight * STEP_HEIGHT_PER_BODY && Math.abs(rise) <= 0.5) {
            return source.clearanceTo(target).ok().map(sweeps -> new Plan(Mode.STEP, sweeps, none()));
        }
        // A drop above stepping height is not a climb in reverse.
        if (rise <= 0 || rise > Math.min(MAX_CLIMB_RISE, bodyHeight * REACH_HEIGHT_PER_BODY)) return none();
        var from = source.feet();
        var to = target.feet();
        double halfAlong = (dx == 0 ? bodyDepth : bodyWidth) / 2;
        double approachDistance = 0.5 - halfAlong - EDGE_GAP;
        if (approachDistance <= 0) return none();
        double across = (dx == 0 ? bodyWidth : bodyDepth) * HAND_SPREAD_PER_WIDTH;
        var approach = new Feet(from.x() + dx * approachDistance, from.y(), from.z() + dz * approachDistance);
        var raised = new Feet(approach.x(), to.y(), approach.z());
        double graspX = from.x() + dx * (0.5 + HAND_HALF_WIDTH);
        double graspZ = from.z() + dz * (0.5 + HAND_HALF_WIDTH);
        var grasp = new Grasp(new Feet(graspX + dz * across, to.y(), graspZ - dx * across),
                new Feet(graspX - dz * across, to.y(), graspZ + dx * across), HAND_HALF_WIDTH);
        return some(new Plan(Mode.CLIMB, List.of(new Sweep(from, approach), new Sweep(approach, raised),
                new Sweep(raised, to)), some(grasp)));
    }
}
