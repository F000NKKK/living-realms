package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32C;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.AtomicFile;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Blocking checkpoint codec, never an ordinary tick operation.
 * One exclusively owned path per transaction domain. */
public final class ShelterPlacementJournal {
    private static final int OBSERVED_PLACEMENT_MAGIC = 0x4c524f50; // LROP
    private static final int MAGIC = 0x4c52504a; // LRPJ
    private static final int CHECKPOINT_MAGIC = 0x4c525043; // LRPC
    private static final int PLAN_MAGIC = 0x4c525053; // LRPS
    private static final int SCHEDULE_MAGIC = 0x4c525351; // LRSQ
    private static final int COMPLETED_MAGIC = 0x4c524243; // LRBC
    private static final int ORDERS_MAGIC = 0x4c524249; // LRBI
    private static final int GENERATION_MAGIC = 0x4c524247; // LRBG
    private static final int SELECTION_MAGIC = 0x4c524253; // LRBS
    private static final int SELECTED_CHECKPOINT_MAGIC = 0x4c525350; // LRSP
    private static final int SCAFFOLD_MAGIC = 0x4c525343; // LRSC
    private static final int SCAFFOLD_INSTALL_MAGIC = 0x4c525346; // LRSF: free scaffold placement
    private static final int SCAFFOLD_INSTALL_BYTES = 93;
    private static final int SCAFFOLD_RECEIPT_MAGIC = 0x4c525352; // LRSR
    private static final int VERSION = 1;
    private static final int MAX_SHELTER_CELLS = ShelterPlan.MAX_SIDE * ShelterPlan.MAX_SIDE
            * (ShelterPlan.MAX_WALL_HEIGHT + 2);
    public static final int MAX_BYTES = 4096;
    public static final int MAX_PLAN_BYTES = 32768;
    public static final int MAX_SCHEDULE_BYTES = 16_384;
    private static final int SHA_256_BYTES = 32;
    private static final int SCAFFOLD_RECEIPT_BYTES = 2 * SHA_256_BYTES + 3 * Integer.BYTES;
    private static final List<ShelterPlan.Role> SOLID_ROLES = List.of(
            ShelterPlan.Role.FLOOR, ShelterPlan.Role.WALL, ShelterPlan.Role.ROOF);

    private ShelterPlacementJournal() {}

    /** Exact approved plan and frozen costs, not placement authority. */
    public record SavedPlan(UUID order, UUID settlement, UUID worker, Revision approval,
            NamespacedId dimension, ShelterMaterialRequirements requirements) {
        public SavedPlan {
            requireNonNull(order);
            requireNonNull(settlement);
            requireNonNull(worker);
            requireNonNull(approval);
            requireNonNull(requirements);
            if (!new SampleBlockState(dimension, Map.of()).fitsMetadata()) {
                throw new IllegalArgumentException("Invalid archived dimension");
            }
        }

        /** Compare against independent archived identity, exact cell and frozen cost. */
        public boolean matches(ShelterPlacementIntent intent) {
            requireNonNull(intent);
            int index = intent.cellIndex();
            if (index >= requirements.plan().cellCount()) {
                return false;
            }
            var step = new ShelterConstructionOrder.Step(order, settlement, worker, approval, index,
                    requirements.plan().cellAt(index));
            return intent.matches(new ShelterWorkReservations.PendingStep(step, requirements.costAt(index)), dimension);
        }
    }

    public enum PrefixObservation { MATCH, CONFLICT, UNAVAILABLE }

    @FunctionalInterface
    public interface PrefixReader {
        /** Compare the exact solid state or required clearance, without loading chunks or writing. */
        PrefixObservation read(NamespacedId dimension, MaterializedShelter.Cell expected);
    }

    /** Number of consecutive matching cells, followed by the first nonmatch (if any). */
    public record PrefixCheck(int matchedCells, PrefixObservation observation) {}

    /**
     * Cold, bounded verification of a previously acknowledged prefix. The owner
     * must supply a trusted stable reader, maintain exclusion and authenticate the
     * approved plan. MATCH means the requested prefix currently agrees with the
     * plan, not that those effects were caused by this order or durably saved.
     * The remaining suffix is never read, and no cells are modified.
     */
    public static PrefixCheck verifyPrefix(SavedPlan approved, int verified, PrefixReader reader) {
        requireNonNull(approved);
        requireNonNull(reader);
        var plan = approved.requirements().plan();
        if (verified < 0 || verified > plan.cellCount()) {
            throw new IllegalArgumentException("Invalid verified shelter prefix");
        }
        for (int i = 0; i < verified; i++) {
            var observation = requireNonNull(reader.read(approved.dimension(), plan.cellAt(i)));
            if (observation != PrefixObservation.MATCH) {
                return new PrefixCheck(i, observation);
            }
        }
        return new PrefixCheck(verified, PrefixObservation.MATCH);
    }

    /** Cold immutable archive; the host owns an exclusive path per order/revision. */
    public static void savePlan(Path path, SavedPlan saved) throws IOException {
        requireNonNull(saved);
        writeRecord(path, PLAN_MAGIC, data -> writePlanData(data, saved));
    }

    private static void writePlanData(DataOutputStream data, SavedPlan saved) throws IOException {
        writeUuid(data, saved.order());
        writeUuid(data, saved.settlement());
        writeUuid(data, saved.worker());
        data.writeLong(saved.approval().value());
        data.writeUTF(saved.dimension().toString());
        var plan = saved.requirements().plan();
        var bounds = plan.geometry().bounds();
        writePoint(data, bounds.min());
        data.writeInt(bounds.max().x() - bounds.min().x() + 1);
        data.writeInt(bounds.max().z() - bounds.min().z() + 1);
        data.writeInt(bounds.max().y() - bounds.min().y() - 1);
        for (var role : SOLID_ROLES) {
            var palette = plan.palettes().get(role);
            data.writeInt(palette.size());
            for (var allocation : palette) {
                data.writeUTF(allocation.block().toString());
                data.writeInt(allocation.count());
            }
        }
        // Sorted unique block IDs define the cost order.
        for (var row : plan.blockCounts()) {
            var cost = saved.requirements().costFor(row.block());
            data.writeUTF(cost.item().toString());
            data.writeInt(cost.itemsPerCell());
        }
    }

    /** Complete alternative order. Its ordinal never reinterprets a legacy journal cursor. */
    public record SavedSchedule(BlockPoint refuge, List<ShelterBuildPlan.Placement> placements) {
        public SavedSchedule {
            requireNonNull(refuge);
            requireNonNull(placements);
            if (placements.isEmpty() || placements.size() > MAX_SHELTER_CELLS) {
                throw new IllegalArgumentException("Invalid construction schedule size");
            }
            placements = List.copyOf(placements);
        }
    }

    /**
     * Write a new independently selected sequence record. The caller must
     * authenticate its layout and approval, retain exclusive path ownership,
     * and retain the returned identity independently before later loading.
     * This record is not a permission to start or resume world writes.
     */
    public static String saveSchedule(Path path, SavedPlan approved, SavedSchedule schedule) throws IOException {
        validateSchedule(approved, schedule);
        byte[] payload = schedulePayload(approved, schedule);
        String identity = HexFormat.of().formatHex(sha256(payload));
        writeRecord(path, SCHEDULE_MAGIC, out -> out.write(payload));
        return identity;
    }

    /** No scanning, no fallback to another schedule and no legacy cursor migration. */
    public static SavedSchedule loadSchedule(Path path, SavedPlan approved, String expectedIdentity)
            throws IOException {
        requireNonNull(expectedIdentity);
        if (!expectedIdentity.matches("[0-9a-f]{64}")) throw new IOException("Invalid approved schedule identity");
        byte[] expected = HexFormat.of().parseHex(expectedIdentity);
        byte[] planHash = fingerprintPlan(approved);
        return readRecord(path, SCHEDULE_MAGIC, MAX_SCHEDULE_BYTES, in -> {
            if (!MessageDigest.isEqual(planHash, in.readNBytes(SHA_256_BYTES))) {
                throw new IOException("Construction schedule has a different approved plan");
            }
            var refuge = readPoint(in);
            int count = in.readInt();
            if (count < 1 || count > MAX_SHELTER_CELLS) throw new IOException("Invalid construction schedule size");
            var placements = new ArrayList<ShelterBuildPlan.Placement>(count);
            for (int i = 0; i < count; i++) {
                placements.add(new ShelterBuildPlan.Placement(in.readInt(), readPoint(in)));
            }
            var schedule = new SavedSchedule(refuge, placements);
            validateSchedule(approved, schedule);
            if (!MessageDigest.isEqual(expected, sha256(schedulePayload(approved, schedule)))) {
                throw new IOException("Construction schedule differs from the selected identity");
            }
            return schedule;
        });
    }


    /** Detached scaffold schedule and cursor, never proof of a native effect. */
    public record SavedScaffold(BlockPoint refuge, ShelterBuildSite.Schedule schedule,
            ShelterScaffoldOrder.Checkpoint checkpoint) {
        public SavedScaffold {
            requireNonNull(refuge);
            requireNonNull(schedule);
            requireNonNull(checkpoint);
        }
    }

    private static ShelterScaffoldOrder validateScaffold(SavedPlan approved, Cuboid territory,
            SavedScaffold saved) throws IOException {
        var bound = ShelterScaffoldOrder.bind(approved, saved.refuge(), territory, saved.schedule());
        if (bound.isErr()) throw new IOException("Invalid scaffold schedule");
        var order = bound.ok().toOptional().orElseThrow();
        var checkpoint = saved.checkpoint();
        var p = checkpoint.progress();
        int count = saved.schedule().install().size();
        if (!order.identity().equals(checkpoint.identity()) || p == null
                || p.installed() < 0 || p.installed() > count
                || p.removed() < 0 || p.removed() > count
                || (p.permanentComplete() && p.installed() != count)
                || (!p.permanentComplete() && p.removed() != 0)) {
            throw new IOException("Invalid scaffold checkpoint");
        }
        long minimum = (long) p.installed() + p.removed() + (p.permanentComplete() ? 1 : 0);
        if (checkpoint.serial() < minimum || (p.installed() == 0 && checkpoint.serial() != 0)) {
            throw new IOException("Invalid scaffold checkpoint serial");
        }
        return order;
    }

    private static byte[] scaffoldPayload(SavedPlan approved, Cuboid territory, SavedScaffold saved)
            throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(buffer)) {
            data.write(fingerprintPlan(approved));
            writePoint(data, territory.min());
            writePoint(data, territory.max());
            writePoint(data, saved.refuge());
            var schedule = saved.schedule();
            writeSupports(data, schedule.install());
            data.writeInt(schedule.permanent().size());
            for (var entry : schedule.permanent()) {
                data.writeInt(entry.cellIndex());
                writePoint(data, entry.stance());
            }
            writeSupports(data, schedule.remove());
            var p = saved.checkpoint().progress();
            data.writeInt(p.installed());
            data.writeByte(p.permanentComplete() ? 1 : 0);
            data.writeInt(p.removed());
            data.writeLong(saved.checkpoint().serial());
        }
        return buffer.toByteArray();
    }

    private static void writeSupports(DataOutputStream data, List<ShelterBuildSite.SupportAction> actions)
            throws IOException {
        data.writeInt(actions.size());
        for (var action : actions) {
            writePoint(data, action.point());
            writePoint(data, action.stance());
        }
    }

    private static List<ShelterBuildSite.SupportAction> readSupports(DataInputStream data) throws IOException {
        int count = data.readInt();
        if (count < 1 || count > ShelterBuildSite.MAX_TEMPORARY_SUPPORTS) {
            throw new IOException("Invalid scaffold support count");
        }
        var result = new ArrayList<ShelterBuildSite.SupportAction>(count);
        for (int i = 0; i < count; i++) {
            result.add(new ShelterBuildSite.SupportAction(readPoint(data), readPoint(data)));
        }
        return result;
    }

    /**
     * Publish one immutable checkpoint file, at a new exclusively owned path.
     * The owner must independently select the exact returned digest only after
     * reconciling native effects, stock and durability. Never overwrite an
     * earlier generation or infer the selected checkpoint from a directory.
     */
    public static String saveScaffold(Path path, SavedPlan approved, Cuboid territory, SavedScaffold saved)
            throws IOException {
        validateScaffold(approved, territory, saved);
        byte[] payload = scaffoldPayload(approved, territory, saved);
        if (payload.length > MAX_SCHEDULE_BYTES - 3 * Integer.BYTES) {
            throw new IOException("Scaffold checkpoint exceeds record limit");
        }
        writeRecord(path, SCAFFOLD_MAGIC, data -> data.write(payload));
        return HexFormat.of().formatHex(sha256(payload));
    }

    /** Read the exact independently selected record, without resuming or mutating the world. */
    public static SavedScaffold loadScaffold(Path path, SavedPlan approved, Cuboid territory,
            String expectedIdentity) throws IOException {
        requireNonNull(expectedIdentity);
        if (!expectedIdentity.matches("[0-9a-f]{64}")) throw new IOException("Invalid scaffold identity");
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Scaffold checkpoint is not an ordinary file");
        }
        byte[] expected = HexFormat.of().parseHex(expectedIdentity);
        byte[] planHash = fingerprintPlan(approved);
        return readRecord(path, SCAFFOLD_MAGIC, MAX_SCHEDULE_BYTES, in -> {
            if (!MessageDigest.isEqual(planHash, in.readNBytes(SHA_256_BYTES))) {
                throw new IOException("Scaffold checkpoint has a different approved plan");
            }
            if (!territory.min().equals(readPoint(in)) || !territory.max().equals(readPoint(in))) {
                throw new IOException("Scaffold checkpoint has a different territory");
            }
            var refuge = readPoint(in);
            var install = readSupports(in);
            int count = in.readInt();
            if (count < 1 || count > MAX_SHELTER_CELLS) throw new IOException("Invalid scaffold sequence size");
            var permanent = new ArrayList<ShelterBuildPlan.Placement>(count);
            for (int i = 0; i < count; i++) {
                permanent.add(new ShelterBuildPlan.Placement(in.readInt(), readPoint(in)));
            }
            var schedule = new ShelterBuildSite.Schedule(install, permanent, readSupports(in));
            int installed = in.readInt();
            int complete = in.readUnsignedByte();
            if (complete > 1) throw new IOException("Invalid scaffold completion flag");
            var progress = new ShelterScaffoldOrder.Progress(installed, complete == 1, in.readInt());
            var identity = new ShelterScaffoldOrder.Identity(approved.order(), approved.settlement(),
                    approved.worker(), approved.approval(), approved.dimension());
            var saved = new SavedScaffold(refuge, schedule,
                    new ShelterScaffoldOrder.Checkpoint(identity, progress, in.readLong()));
            validateScaffold(approved, territory, saved);
            if (!MessageDigest.isEqual(expected, sha256(scaffoldPayload(approved, territory, saved)))) {
                throw new IOException("Scaffold checkpoint differs from selected identity");
            }
            return saved;
        });
    }

    /**
     * Off-thread readback of an exact selected install. Not a completion receipt,
     * game permission or proof of a world mutation. The host must still hold
     * the outstanding ticket and reconcile before replay or settlement.
     */
    public static final class ScaffoldInstallPermit {
        private final ShelterScaffoldOrder order;
        private final ShelterScaffoldOrder.Checkpoint before;
        private final ShelterScaffoldOrder.Prepared prepared;
        private final Cuboid territory;
        private final UUID token;
        private final String installIdentity;

        private ScaffoldInstallPermit(ShelterScaffoldOrder order, ShelterScaffoldOrder.Checkpoint before,
                ShelterScaffoldOrder.Prepared prepared, Cuboid territory, UUID token,
                String installIdentity) {
            this.order = order;
            this.before = before;
            this.prepared = prepared;
            this.territory = territory;
            this.token = token;
            this.installIdentity = installIdentity;
        }

        public boolean matches(ShelterScaffoldOrder current, ShelterScaffoldOrder.Checkpoint checkpoint,
                ShelterScaffoldOrder.Prepared request, Cuboid currentTerritory) {
            return order == current && before.equals(checkpoint) && prepared == request
                    && territory.equals(currentTerritory);
        }

        public UUID token() { return token; }
        public NamespacedId dimension() { return order.identity().dimension(); }
        public UUID orderId() { return order.identity().order(); }
        public BlockPoint target() { return prepared.decision().target().toOptional().orElseThrow().point(); }

        /** Necessary exact successor, not a physical or logical acknowledgement. */
        public ShelterScaffoldOrder.Checkpoint expectedSuccessor() {
            return order.confirm(before, prepared, ShelterScaffoldOrder.Confirmation.SUPPORT_PRESENT)
                    .ok().toOptional().orElseThrow();
        }
    }

    /** Publish the intent at a new path; no game state is mutated. */
    public static String saveScaffoldInstall(Path path, SavedPlan approved, Cuboid territory,
            String selectedScaffold, ShelterScaffoldOrder order, ShelterScaffoldOrder.Checkpoint before,
            ShelterScaffoldOrder.Prepared prepared, UUID token) throws IOException {
        byte[] payload = scaffoldInstallPayload(approved, territory, selectedScaffold, order, before, prepared, token);
        writeRecord(path, SCAFFOLD_INSTALL_MAGIC, out -> out.write(payload));
        return HexFormat.of().formatHex(sha256(payload));
    }

    /**
     * Load only the exact permit selected independently by the owner from a
     * verified checkpoint and durable pending slot. Never scan for a permit.
     * Disk I/O must run off the game tick; only the immutable result crosses.
     */
    public static ScaffoldInstallPermit loadScaffoldInstall(Path path, Path checkpointPath,
            SavedPlan approved, Cuboid territory,
            String selectedScaffold, String selectedInstall, ShelterScaffoldOrder order,
            ShelterScaffoldOrder.Checkpoint before, ShelterScaffoldOrder.Prepared prepared, UUID token)
            throws IOException {
        requireNonNull(selectedInstall);
        if (!selectedInstall.matches("[0-9a-f]{64}") || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid selected scaffold install");
        }
        var selected = loadScaffold(checkpointPath, approved, territory, selectedScaffold);
        if (!selected.checkpoint().equals(before) || !selected.refuge().equals(order.refuge())
                || !selected.schedule().equals(order.schedule())) {
            throw new IOException("Scaffold installation is not for the on-disk checkpoint");
        }
        byte[] expected = scaffoldInstallPayload(approved, territory, selectedScaffold, order, before, prepared, token);
        if (!MessageDigest.isEqual(HexFormat.of().parseHex(selectedInstall), sha256(expected))) {
            throw new IOException("Scaffold install differs from selected identity");
        }
        return readRecord(path, SCAFFOLD_INSTALL_MAGIC, SCAFFOLD_INSTALL_BYTES, in -> {
            if (!MessageDigest.isEqual(expected, in.readNBytes(expected.length))) {
                throw new IOException("Scaffold install differs from selected request");
            }
            return new ScaffoldInstallPermit(order, before, prepared, territory, token, selectedInstall);
        });
    }

    /** Receipt binds the exact pending debit to an independently selected successor. */
    public record ScaffoldReceipt(String installIdentity, String successorIdentity,
            ShelterScaffoldOrder.Checkpoint successor) {}

    /** Read the exact next LRSC, without updating the selected generation. */
    public static SavedScaffold verifiedScaffoldSuccessor(Path file, SavedPlan approved, Cuboid territory,
            ScaffoldInstallPermit permit, String successorIdentity) throws IOException {
        requireNonNull(permit);
        if (!permit.territory.equals(territory)) throw new IOException("Scaffold successor territory changed");
        var saved = loadScaffold(file, approved, territory, successorIdentity);
        if (!saved.checkpoint().equals(permit.expectedSuccessor())
                || !saved.refuge().equals(permit.order.refuge()) || !saved.schedule().equals(permit.order.schedule())) {
            throw new IOException("Scaffold successor differs from exact completed install");
        }
        return saved;
    }

    /**
     * Publish at a new path only after the owner has independently confirmed
     * the physical and logical durability of the exact selected effect.
     * The pending record and previous checkpoint are never removed here.
     */
    public static ScaffoldReceipt saveScaffoldReceipt(Path path, Path successorFile, SavedPlan approved,
            Cuboid territory, ScaffoldInstallPermit permit, String successorIdentity) throws IOException {
        var successor = verifiedScaffoldSuccessor(successorFile, approved, territory, permit, successorIdentity);
        var hex = HexFormat.of();
        writeRecord(path, SCAFFOLD_RECEIPT_MAGIC, data -> {
            data.write(hex.parseHex(permit.installIdentity));
            data.write(hex.parseHex(successorIdentity));
        });
        return new ScaffoldReceipt(permit.installIdentity, successorIdentity, successor.checkpoint());
    }

    /** Reload exact independently selected pending and successor identities, not the latest file. */
    public static ScaffoldReceipt loadScaffoldReceipt(Path path, Path successorFile, SavedPlan approved,
            Cuboid territory, ScaffoldInstallPermit permit, String successorIdentity) throws IOException {
        var successor = verifiedScaffoldSuccessor(successorFile, approved, territory, permit, successorIdentity);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing scaffold receipt");
        var hex = HexFormat.of();
        return readRecord(path, SCAFFOLD_RECEIPT_MAGIC, SCAFFOLD_RECEIPT_BYTES, data -> {
            if (!MessageDigest.isEqual(hex.parseHex(permit.installIdentity), data.readNBytes(SHA_256_BYTES))
                    || !MessageDigest.isEqual(hex.parseHex(successorIdentity), data.readNBytes(SHA_256_BYTES))) {
                throw new IOException("Scaffold receipt differs from selected identities");
            }
            return new ScaffoldReceipt(permit.installIdentity, successorIdentity, successor.checkpoint());
        });
    }

    /** Re-read the exact, still-selected pending file before trusting a retained permit. */
    public static void verifyScaffoldInstall(Path pending, Path checkpoint, SavedPlan approved, Cuboid territory,
            String checkpointIdentity, ScaffoldInstallPermit permit) throws IOException {
        requireNonNull(permit);
        loadScaffoldInstall(pending, checkpoint, approved, territory, checkpointIdentity, permit.installIdentity,
                permit.order, permit.before, permit.prepared, permit.token);
    }

    private static byte[] scaffoldInstallPayload(SavedPlan approved, Cuboid territory, String selectedScaffold,
            ShelterScaffoldOrder order, ShelterScaffoldOrder.Checkpoint before,
            ShelterScaffoldOrder.Prepared prepared, UUID token) throws IOException {
        requireNonNull(selectedScaffold);
        requireNonNull(token);
        if (!selectedScaffold.matches("[0-9a-f]{64}")) throw new IOException("Invalid selected scaffold");
        var action = order.pendingInstallation(before, prepared).toOptional()
                .orElseThrow(() -> new IOException("Scaffold install does not match pending work"));
        var saved = new SavedScaffold(order.refuge(), order.schedule(), before);
        validateScaffold(approved, territory, saved);
        byte[] fingerprint = sha256(scaffoldPayload(approved, territory, saved));
        if (!MessageDigest.isEqual(HexFormat.of().parseHex(selectedScaffold), fingerprint)) {
            throw new IOException("Scaffold install is not for the selected checkpoint");
        }
        var buffer = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(buffer)) {
            data.write(fingerprint);
            writeUuid(data, token);
            data.writeLong(before.serial());
            data.writeBoolean(prepared.decision().kind() == ShelterScaffoldOrder.Kind.REPAIR);
            writePoint(data, action.point());
            writePoint(data, action.stance());
        }
        return buffer.toByteArray();
    }

    private static byte[] fingerprintPlan(SavedPlan plan) throws IOException {
        requireNonNull(plan);
        var buffer = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(buffer)) {
            data.writeInt(PLAN_MAGIC);
            data.writeInt(VERSION);
            writePlanData(data, plan);
        }
        return sha256(buffer.toByteArray());
    }

    private static byte[] schedulePayload(SavedPlan approved, SavedSchedule schedule) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(buffer)) {
            data.write(fingerprintPlan(approved));
            writePoint(data, schedule.refuge());
            data.writeInt(schedule.placements().size());
            for (var entry : schedule.placements()) {
                data.writeInt(entry.cellIndex());
                writePoint(data, entry.stance());
            }
        }
        return buffer.toByteArray();
    }

    private static byte[] sha256(byte[] input) throws IOException {
        return ShelterRecoveryDirectory.digest("SHA-256").digest(input);
    }

    static void validateSchedule(SavedPlan approved, SavedSchedule schedule) throws IOException {
        requireNonNull(approved);
        requireNonNull(schedule);
        var plan = approved.requirements().plan();
        var refuge = schedule.refuge();
        if (refuge.y() == Integer.MAX_VALUE || plan.bounds().contains(refuge)
                || plan.bounds().contains(new BlockPoint(refuge.x(), refuge.y() + 1, refuge.z()))) {
            throw new IOException("Construction refuge is not outside the approved plan");
        }
        int paid = plan.blockCounts().stream().mapToInt(MaterializedShelter.BlockCount::count).sum();
        if (schedule.placements().size() != paid) throw new IOException("Incomplete construction schedule");
        var solids = new HashSet<BlockPoint>(paid);
        for (var placement : schedule.placements()) {
            int index = placement.cellIndex();
            if (index < 0 || index >= plan.cellCount()) throw new IOException("Invalid construction schedule index");
            var cell = plan.cellAt(index);
            var point = cell.point();
            if (cell.block().isNone() || !solids.add(point)) throw new IOException("Duplicate or unpaid scheduled cell");
            var feet = placement.stance();
            long distance = Math.abs((long) feet.x() - point.x()) + Math.abs((long) feet.y() - point.y())
                    + Math.abs((long) feet.z() - point.z());
            if (distance > ShelterConstructionOrder.MAX_REACH || feet.y() == Integer.MAX_VALUE
                    || solids.contains(feet) || solids.contains(new BlockPoint(feet.x(), feet.y() + 1, feet.z()))) {
                throw new IOException("Invalid or obstructed scheduled construction stance");
            }
        }
    }

    /**
     * Independent host-supplied inventory of approved order identities for one
     * dimension. Never derive it from a scan of the recovery directory or LRBC.
     * The checksum is not authentication; the host owns completeness and trust.
     */
    public record ExpectedOrders(NamespacedId dimension, List<UUID> orders) {
        public ExpectedOrders {
            if (!new SampleBlockState(dimension, Map.of()).fitsMetadata()) {
                throw new IllegalArgumentException("Invalid order inventory dimension");
            }
            requireNonNull(orders);
            if (orders.size() > 2 * ShelterWorkReservations.CAPACITY) {
                throw new IllegalArgumentException("Order inventory capacity");
            }
            orders = List.copyOf(orders);
            if (new HashSet<>(orders).size() != orders.size()) {
                throw new IllegalArgumentException("Duplicate order inventory identity");
            }
        }
    }

    /** Immutable new-file publication; the host supplies durable generation selection. */
    public static void saveExpectedOrders(Path path, ExpectedOrders expected) throws IOException {
        requireNonNull(expected);
        writeRecord(path, ORDERS_MAGIC, data -> writeExpectedOrders(data, expected));
    }

    /** Bounded decode of an independently published order inventory. */
    public static ExpectedOrders loadExpectedOrders(Path path) throws IOException {
        return readRecord(path, ORDERS_MAGIC, MAX_BYTES, ShelterPlacementJournal::readExpectedOrders);
    }

    private static void writeExpectedOrders(DataOutputStream data, ExpectedOrders expected) throws IOException {
        data.writeUTF(expected.dimension().toString());
        data.writeInt(expected.orders().size());
        for (var order : expected.orders()) writeUuid(data, order);
    }

    private static ExpectedOrders readExpectedOrders(DataInputStream data) throws IOException {
        var dimension = readId(data);
        int count = data.readInt();
        if (count < 0 || count > 2 * ShelterWorkReservations.CAPACITY) {
            throw new IOException("Invalid order inventory count");
        }
        var ids = new ArrayList<UUID>(count);
        for (int i = 0; i < count; i++) ids.add(readUuid(data));
        return new ExpectedOrders(dimension, ids);
    }

    /**
     * Immutable cold catalog snapshot; use a new exclusively owned path.
     * The catalog is only an index. Host must authenticate each original
     * archive and terminal receipt and verify the world independently before
     * admitting any restored footprint. Never infer completion from this file.
     */
    public static void saveCompletedCatalog(Path path, List<ShelterWorkReservations.CompletedFootprint> footprints)
            throws IOException {
        var entries = validateCompletedCatalog(footprints);
        writeRecord(path, COMPLETED_MAGIC, data -> writeCompletedEntries(data, entries));
    }

    /** Bounded read-only decode; does not publish claims or grant authority. */
    public static List<ShelterWorkReservations.CompletedFootprint> loadCompletedCatalog(Path path) throws IOException {
        return readRecord(path, COMPLETED_MAGIC, MAX_PLAN_BYTES, ShelterPlacementJournal::readCompletedEntries);
    }

    private static void writeCompletedEntries(DataOutputStream data,
            List<ShelterWorkReservations.CompletedFootprint> entries) throws IOException {
        data.writeInt(entries.size());
        for (var entry : entries) {
            writeUuid(data, entry.order());
            data.writeUTF(entry.dimension().toString());
            writePoint(data, entry.bounds().min());
            writePoint(data, entry.bounds().max());
        }
    }

    private static List<ShelterWorkReservations.CompletedFootprint> readCompletedEntries(DataInputStream data)
            throws IOException {
        int count = data.readInt();
        if (count < 0 || count > ShelterWorkReservations.CAPACITY) {
            throw new IOException("Invalid completed catalog count");
        }
        var entries = new ArrayList<ShelterWorkReservations.CompletedFootprint>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new ShelterWorkReservations.CompletedFootprint(readUuid(data), readId(data),
                    new Cuboid(readPoint(data), readPoint(data))));
        }
        return validateCompletedCatalog(entries);
    }

    /**
     * One immutable generation binds the independent order inventory and
     * completed catalog and exact archive digest in a single checksummed file.
     * It does not authenticate either list or prove native durability.
     */
    public record RecoveryGeneration(long generation, ExpectedOrders expected,
            List<ShelterWorkReservations.CompletedFootprint> completed, String archiveDigest) {
        public RecoveryGeneration {
            if (generation <= 0) throw new IllegalArgumentException("Invalid recovery generation");
            requireNonNull(expected);
            completed = List.copyOf(completed);
            if (!requireNonNull(archiveDigest).matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid recovery archive digest");
            }
        }
    }

    private static void verifyGeneration(RecoveryGeneration snapshot) throws IOException {
        var expected = snapshot.expected();
        for (var entry : validateCompletedCatalog(snapshot.completed())) {
            if (!expected.dimension().equals(entry.dimension())
                    || !expected.orders().contains(entry.order())) {
                throw new IOException("Completed footprint outside order inventory");
            }
        }
    }

    /** New-file publication only; durable generation selection remains with the host. */
    public static void saveRecoveryGeneration(Path path, RecoveryGeneration snapshot) throws IOException {
        requireNonNull(snapshot);
        verifyGeneration(snapshot);
        writeRecord(path, GENERATION_MAGIC, data -> {
            data.writeLong(snapshot.generation());
            writeExpectedOrders(data, snapshot.expected());
            writeCompletedEntries(data, snapshot.completed());
            data.writeUTF(snapshot.archiveDigest());
        });
    }

    /** Require the independently selected generation and dimension, never guess the latest. */
    public static RecoveryGeneration loadRecoveryGeneration(Path path, long generation, NamespacedId dimension)
            throws IOException {
        requireNonNull(dimension);
        var snapshot = readRecord(path, GENERATION_MAGIC, MAX_PLAN_BYTES, data ->
                new RecoveryGeneration(data.readLong(), readExpectedOrders(data), readCompletedEntries(data), data.readUTF()));
        if (generation != snapshot.generation() || !dimension.equals(snapshot.expected().dimension())) {
            throw new IOException("Unexpected recovery generation or dimension");
        }
        verifyGeneration(snapshot);
        return snapshot;
    }

    /**
     * Prepare an immutable numbered generation from independently authenticated,
     * cleared source records and the owner's completed-footprint snapshot.
     * The owner excludes all changes to source, root and native state throughout
     * preparation and selection. Validate the complete source before creating
     * any destination. Each copied file is forced and atomically published;
     * compare the destination to the original digest before publishing LRBG.
     * Never overwrite an existing generation or change selected.lrbs here.
     * An interrupted/failed preparation may leave an unselected directory;
     * only the owner may reconcile or remove it. No directory fsync guarantee,
     * native save, automatic selection or approval authority is implied.
     */
    public static RecoveryGeneration prepareRecoveryGeneration(Path root, long generation,
            ExpectedOrders expected, List<ShelterWorkReservations.CompletedFootprint> completed,
            Path sourceDirectory) throws IOException {
        requireNonNull(root);
        requireNonNull(expected);
        if (generation <= 0) throw new IOException("Invalid recovery generation");
        var catalog = validateCompletedCatalog(completed);
        var source = ShelterRecoveryDirectory.read(sourceDirectory, expected.dimension(), expected.orders());
        verifyCompletedCatalog(catalog, source.completed());
        var fingerprint = ShelterRecoveryDirectory.fingerprint(sourceDirectory, expected);
        var snapshot = new RecoveryGeneration(generation, expected, catalog, fingerprint);
        verifyGeneration(snapshot);

        var destination = Files.createDirectory(generationDirectory(root, generation));
        var records = Files.createDirectory(destination.resolve("records"));
        for (var id : expected.orders()) {
            copyGenerationRecord(sourceDirectory.resolve(id + ".lrps"), records.resolve(id + ".lrps"),
                    MAX_PLAN_BYTES);
            copyGenerationRecord(sourceDirectory.resolve(id + ".lrpc"), records.resolve(id + ".lrpc"),
                    MAX_BYTES);
        }
        // The source is bounded and stable by contract. Revalidate the copy,
        // including the exact digest and terminal catalog, before publishing it.
        ShelterRecoveryDirectory.readGeneration(records, snapshot);
        saveRecoveryGeneration(destination.resolve("generation.lrbg"), snapshot);
        return snapshot;
    }

    static void copyGenerationRecord(Path source, Path destination, int limit) throws IOException {
        // Reapply the codec bound at the copy boundary even though the
        // exclusively owned source has already passed directory preflight.
        byte[] bytes;
        try (var input = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(limit + 1);
        }
        if (bytes.length > limit) throw new IOException("Recovery record exceeds copy limit");
        AtomicFile.replace(destination, output -> output.write(bytes));
    }

    /** Detached, validated records from the explicitly selected generation. */
    public record SelectedRecovery(RecoveryGeneration generation, ShelterRecoveryDirectory.Records records) {}

    private record Selection(long generation, NamespacedId dimension, String digest) {
        private Selection {
            if (generation <= 0) throw new IllegalArgumentException("Invalid selected generation");
            requireNonNull(dimension);
            if (!requireNonNull(digest).matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid selected generation digest");
            }
        }
    }

    private static Selection readSelection(Path root, NamespacedId dimension) throws IOException {
        var selection = readRecord(root.resolve("selected.lrbs"), SELECTION_MAGIC, MAX_BYTES, data ->
                new Selection(data.readLong(), readId(data), data.readUTF()));
        if (!dimension.equals(selection.dimension())) throw new IOException("Foreign selected dimension");
        return selection;
    }

    private static Path generationDirectory(Path root, long generation) {
        return root.resolve(Long.toString(generation));
    }

    private static String generationDigest(Path path) throws IOException {
        var digest = ShelterRecoveryDirectory.digest("SHA-256");
        ShelterRecoveryDirectory.fingerprintRecord(digest, path, MAX_PLAN_BYTES);
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Select a prepared immutable generation in an exclusively owned root.
     * Each positive decimal generation directory contains generation.lrbg and
     * records/. A previous value of zero means no selection may exist.
     * Validate the entire prior selected snapshot (when present) and candidate
     * before atomically replacing selected.lrbs.
     * The host must authenticate approvals and completeness, establish native
     * durability and exclusion, and synchronize directories as appropriate.
     * This is a logical commit marker, not a crash-durability guarantee.
     * No scanning for newer generations, automatic fallback or deletion.
     */
    public static void selectRecoveryGeneration(Path root, NamespacedId dimension, long previous, long next)
            throws IOException {
        writeSelection(root, validateSelectionCandidate(root, dimension, previous, next).selection());
    }

    /**
     * Host capability for an independently authenticated, quiescent save.
     * Confirmation must cover every exact archive, physical block and logical
     * stock effect, not merely a completed save request or a checksum.
     * Directory forcing must be supported by the actual local filesystem.
     * Implementations must not mutate the generation or reenter publication.
     */
    public interface GenerationSaveAuthority {
        boolean confirmed(SelectedRecovery candidate) throws IOException;
        void forceDirectory(Path directory) throws IOException;
    }

    /**
     * Blocking explicit publication boundary, not a tick operation.
     * The owner retains exclusive root/source/native access throughout.
     * Validate before invoking the host, require independently confirmed
     * native/logical persistence, then force directories bottom-up before
     * changing LRBS. Revalidate exact candidate identity after callbacks.
     * A failure before replacement leaves LRBS unchanged; a failure during
     * replacement or the final root force has uncertain durability. The
     * owner must reconcile, never blindly retry or select an older snapshot.
     * No loader activation or portable filesystem guarantee is implied.
     */
    public static void publishRecoveryGeneration(Path root, NamespacedId dimension, long previous, long next,
            GenerationSaveAuthority authority) throws IOException {
        requireNonNull(authority);
        var candidate = validatePublicationCandidate(root, dimension, previous, next);
        if (!authority.confirmed(candidate.recovery())) {
            throw new IOException("Native and logical recovery generation is not confirmed");
        }
        var directory = generationDirectory(root, next);
        authority.forceDirectory(directory.resolve("records"));
        authority.forceDirectory(directory);
        authority.forceDirectory(root);
        var verified = validatePublicationCandidate(root, dimension, previous, next);
        if (!candidate.selection().equals(verified.selection())) {
            throw new IOException("Recovery generation changed during publication");
        }
        writeSelection(root, verified.selection());
        authority.forceDirectory(root);
    }

    /**
     * The first playable construction domain has no authenticated cancellation,
     * demolition or reassignment transaction. Durable publication therefore
     * only adds orders or advances their exact immutable approved plans.
     * The logical-only diagnostic selector deliberately has no such policy.
     */
    private static SelectionCandidate validatePublicationCandidate(Path root, NamespacedId dimension,
            long previous, long next) throws IOException {
        var candidate = validateSelectionCandidate(root, dimension, previous, next);
        if (previous == 0) return candidate;
        var prior = readSelectedRecovery(root, dimension);
        var nextReceipts = new HashMap<UUID, ShelterWorkReservations.AppliedCheckpoint>();
        for (var order : candidate.recovery().records().incomplete()) {
            nextReceipts.put(order.plan().order(), order.evidence().receipt().toOptional().orElseThrow());
        }
        for (var order : candidate.recovery().records().completed()) {
            nextReceipts.put(order.plan().order(), order.evidence().receipt().toOptional().orElseThrow());
        }
        var previousRecords = generationDirectory(root, previous).resolve("records");
        var nextRecords = generationDirectory(root, next).resolve("records");
        for (var order : prior.generation().expected().orders()) {
            var receipt = nextReceipts.get(order);
            if (receipt == null) {
                throw new IOException("Recovery publication would forget a previous order");
            }
            // Both directories have passed the exact codec byte limits and
            // digest checks under exclusive stable host ownership.
            var filename = order + ".lrps";
            if (Files.mismatch(previousRecords.resolve(filename), nextRecords.resolve(filename)) != -1) {
                throw new IOException("Recovery publication would replace an approved plan");
            }
            var oldReceipt = loadCheckpoint(previousRecords.resolve(order + ".lrpc"));
            int oldCursor = oldReceipt.progress().verifiedCells();
            int nextCursor = receipt.progress().verifiedCells();
            if (nextCursor < oldCursor || (nextCursor == oldCursor && !oldReceipt.equals(receipt))) {
                throw new IOException("Recovery publication would regress or rewrite an acknowledged checkpoint");
            }
        }
        return candidate;
    }

    private record SelectionCandidate(Selection selection, SelectedRecovery recovery) {}

    private static SelectionCandidate validateSelectionCandidate(Path root, NamespacedId dimension,
            long previous, long next) throws IOException {
        requireNonNull(root);
        requireNonNull(dimension);
        if (previous < 0 || next <= previous) throw new IOException("Non-increasing recovery generation");
        var marker = root.resolve("selected.lrbs");
        if (previous == 0) {
            if (!Files.notExists(marker, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Recovery generation already selected");
            }
        } else if (readSelectedRecovery(root, dimension).generation().generation() != previous) {
            throw new IOException("Stale recovery generation selection");
        }
        var directory = generationDirectory(root, next);
        var path = directory.resolve("generation.lrbg");
        var generation = loadRecoveryGeneration(path, next, dimension);
        var records = ShelterRecoveryDirectory.readGeneration(directory.resolve("records"), generation);
        var selected = new Selection(next, dimension, generationDigest(path));
        return new SelectionCandidate(selected, new SelectedRecovery(generation, records));
    }

    private static void writeSelection(Path root, Selection selected) throws IOException {
        replaceRecord(root.resolve("selected.lrbs"), SELECTION_MAGIC, data -> {
            data.writeLong(selected.generation());
            data.writeUTF(selected.dimension().toString());
            data.writeUTF(selected.digest());
        });
    }

    /**
     * Load only the named committed generation; fail closed if marker, LRBG,
     * or its exact archive bytes disagree. Caller supplies trusted dimension
     * and stable exclusive ownership throughout read and native admission.
     */
    public static SelectedRecovery readSelectedRecovery(Path root, NamespacedId dimension) throws IOException {
        var selected = readSelection(root, requireNonNull(dimension));
        var directory = generationDirectory(root, selected.generation());
        var path = directory.resolve("generation.lrbg");
        if (!selected.digest().equals(generationDigest(path))) {
            throw new IOException("Selected generation content mismatch");
        }
        var snapshot = loadRecoveryGeneration(path, selected.generation(), dimension);
        var records = ShelterRecoveryDirectory.readGeneration(directory.resolve("records"), snapshot);
        return new SelectedRecovery(snapshot, records);
    }

    /**
     * Compare an untrusted catalog with the independently supplied complete set
     * of authenticated approved terminal records. Order of entries is irrelevant.
     * This is a structural check only: callers must still verify the world,
     * establish native/logical durability, and exclude competing mutations.
     * No inference of completeness from directory contents or from the index.
     */
    public static void verifyCompletedCatalog(
            List<ShelterWorkReservations.CompletedFootprint> catalog,
            List<ApprovedRecovery> completed) throws IOException {
        var index = validateCompletedCatalog(catalog);
        requireNonNull(completed);
        if (completed.size() != index.size()) throw new IOException("Incomplete completed catalog");
        var records = List.copyOf(completed);
        var expected = new ArrayList<ShelterWorkReservations.CompletedFootprint>(records.size());
        for (var record : records) {
            if (ShelterWorkReservations.completedRecoveryFailure(record).isSome()) {
                throw new IOException("Invalid terminal evidence in completed catalog");
            }
            var plan = record.plan();
            expected.add(new ShelterWorkReservations.CompletedFootprint(plan.order(), plan.dimension(),
                    plan.requirements().plan().geometry().bounds()));
        }
        var verified = validateCompletedCatalog(expected);
        if (!new HashSet<>(index).equals(new HashSet<>(verified))) {
            throw new IOException("Completed catalog differs from approved records");
        }
    }

    /**
     * Cold host startup gate. A missing, damaged or inconsistent catalog
     * aborts before allocating a claim domain or observing world/stock.
     * Both lists must be the independently authenticated, complete and
     * reconciled records for the protected domain, not derived from the
     * catalog. Keep native exclusion and path ownership for this entire call.
     * The same immutable terminal list is used for catalog comparison and
     * world verification; the catalog is never directly installed as authority.
     * No records or native state are changed by this operation.
     */
    public static Result<ShelterWorkReservations, ShelterWorkReservations.Failure> recoverCatalogDomain(
            Path catalogPath, MemoryBudget budget, MemoryBackend backend,
            List<ApprovedRecovery> incomplete, List<ApprovedRecovery> completed,
            PrefixReader prefix, PlacementMaterialAvailability.Reader stock) throws IOException {
        requireNonNull(incomplete);
        requireNonNull(completed);
        if (incomplete.size() > ShelterWorkReservations.CAPACITY
                || completed.size() > ShelterWorkReservations.CAPACITY) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    ShelterWorkReservations.Admission.CAPACITY);
        }
        var active = List.copyOf(incomplete);
        var terminal = List.copyOf(completed);
        verifyCompletedCatalog(loadCompletedCatalog(catalogPath), terminal);
        return ShelterWorkReservations.recoverDomain(budget, backend, active, terminal, prefix, stock);
    }

    private static List<ShelterWorkReservations.CompletedFootprint> validateCompletedCatalog(
            List<ShelterWorkReservations.CompletedFootprint> entries) throws IOException {
        requireNonNull(entries);
        if (entries.size() > ShelterWorkReservations.CAPACITY) throw new IOException("Completed catalog capacity");
        var snapshot = List.copyOf(entries);
        for (int i = 0; i < snapshot.size(); i++) {
            var current = snapshot.get(i);
            if (!new SampleBlockState(current.dimension(), Map.of()).fitsMetadata()) {
                throw new IOException("Invalid completed catalog dimension");
            }
            if (!current.bounds().fitsVolume(MAX_SHELTER_CELLS)) {
                throw new IOException("Invalid completed catalog bounds");
            }
            for (int j = 0; j < i; j++) {
                var previous = snapshot.get(j);
                if (current.order().equals(previous.order())) throw new IOException("Duplicate completed order");
                if (current.dimension().equals(previous.dimension())
                        && current.bounds().intersects(previous.bounds())) {
                    throw new IOException("Overlapping completed footprints");
                }
            }
        }
        return snapshot;
    }

    /** Restore the original palette order and unit costs, without querying stock. */
    public static SavedPlan loadPlan(Path path) throws IOException {
        return readRecord(path, PLAN_MAGIC, MAX_PLAN_BYTES, data -> {
            var order = readUuid(data);
            var settlement = readUuid(data);
            var worker = readUuid(data);
            var approval = new Revision(data.readLong());
            var dimension = readId(data);
            var origin = readPoint(data);
            int width = data.readInt();
            int depth = data.readInt();
            int height = data.readInt();
            var bounds = new Cuboid(origin, new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
            var geometry = ShelterPlan.create(origin, width, depth, height, bounds);
            if (geometry.isErr()) {
                throw new IOException("Invalid archived shelter geometry");
            }
            var shape = geometry.ok().toOptional().orElseThrow();
            var counts = new EnumMap<ShelterPlan.Role, Integer>(ShelterPlan.Role.class);
            for (int i = 0; i < shape.cellCount(); i++) {
                counts.merge(shape.roleAt(i), 1, Integer::sum);
            }
            var palettes = new EnumMap<ShelterPlan.Role, List<ConstructionPalette.Allocation>>(ShelterPlan.Role.class);
            for (var role : SOLID_ROLES) {
                int size = data.readInt();
                if (size <= 0 || size > ConstructionPalette.MAX_VARIANTS) {
                    throw new IOException("Invalid archived shelter palette size");
                }
                var palette = new ArrayList<ConstructionPalette.Allocation>(size);
                var seen = new HashSet<NamespacedId>();
                int remaining = counts.get(role);
                for (int i = 0; i < size; i++) {
                    var block = readId(data);
                    int count = data.readInt();
                    if (!new SampleBlockState(block, Map.of()).fitsMetadata() || !seen.add(block)
                            || count <= 0 || count > remaining) {
                        throw new IOException("Invalid archived shelter allocation");
                    }
                    remaining -= count;
                    palette.add(new ConstructionPalette.Allocation(block, count));
                }
                if (remaining != 0) {
                    throw new IOException("Incomplete archived shelter palette");
                }
                palettes.put(role, List.copyOf(palette));
            }
            var plan = MaterializedShelter.fromArchive(shape, palettes);
            var costs = new HashMap<NamespacedId, PlacementMaterialDemand.Cost>();
            for (var row : plan.blockCounts()) {
                costs.put(row.block(), new PlacementMaterialDemand.Cost(readId(data), data.readInt()));
            }
            return new SavedPlan(order, settlement, worker, approval, dimension,
                    ShelterMaterialRequirements.fromArchive(plan, costs));
        });
    }

    /** Diagnostic evidence, deliberately not a decision to replay or discard records. */
    public enum RecoveryAssessment {
        NO_RECORDS, ORPHAN_RECEIPT, DIFFERENT_INTENT,
        UNAVAILABLE, UNCHANGED_NO_RECEIPT, APPLIED_NO_RECEIPT,
        APPLIED_MATCHING_RECEIPT, RECEIPT_DISAGREES_WITH_WORLD,
        ITEM_ONLY, BLOCK_ONLY, CONFLICT
    }

    /**
     * Detached records read under exclusive path ownership. The owner must
     * keep the domain quiescent between the disk read and native observation.
     * An observation must refer to the exact pending intent, not a new order.
     */
    public record RecoveryEvidence(Option<ShelterPlacementIntent> pending,
            Option<ShelterWorkReservations.AppliedCheckpoint> receipt) {
        public RecoveryEvidence {
            requireNonNull(pending);
            requireNonNull(receipt);
        }

        public RecoveryAssessment assess(Option<ShelterPlacementIntent.Observation> observation) {
            requireNonNull(observation);
            if (pending.isNone()) {
                return receipt.isNone() ? RecoveryAssessment.NO_RECORDS : RecoveryAssessment.ORPHAN_RECEIPT;
            }
            var intent = pending.toOptional().orElseThrow();
            if (receipt.isSomeAnd(value -> !intent.equals(value.intent()))) {
                return RecoveryAssessment.DIFFERENT_INTENT;
            }
            var state = intent.classify(observation);
            if (receipt.isSome()) {
                return switch (state) {
                    case APPLIED -> RecoveryAssessment.APPLIED_MATCHING_RECEIPT;
                    case UNAVAILABLE -> RecoveryAssessment.UNAVAILABLE;
                    default -> RecoveryAssessment.RECEIPT_DISAGREES_WITH_WORLD;
                };
            }
            return switch (state) {
                case UNCHANGED -> RecoveryAssessment.UNCHANGED_NO_RECEIPT;
                case APPLIED -> RecoveryAssessment.APPLIED_NO_RECEIPT;
                case ITEM_ONLY -> RecoveryAssessment.ITEM_ONLY;
                case BLOCK_ONLY -> RecoveryAssessment.BLOCK_ONLY;
                case CONFLICT -> RecoveryAssessment.CONFLICT;
                case UNAVAILABLE -> RecoveryAssessment.UNAVAILABLE;
            };
        }
    }

    /**
     * Cold blocking read for startup reconciliation. Only proven absence is
     * represented as None. A damaged, inaccessible or wrongly typed file
     * propagates an I/O failure; the host must leave the domain disabled.
     * Neither path is changed, and a matching receipt is not a durability proof.
     */
    public static RecoveryEvidence readRecovery(Path pendingPath, Path receiptPath) throws IOException {
        requireNonNull(pendingPath);
        requireNonNull(receiptPath);
        Option<ShelterPlacementIntent> pending = Files.notExists(pendingPath, LinkOption.NOFOLLOW_LINKS)
                ? none() : some(load(pendingPath));
        Option<ShelterWorkReservations.AppliedCheckpoint> receipt = Files.notExists(receiptPath, LinkOption.NOFOLLOW_LINKS)
                ? none() : some(loadCheckpoint(receiptPath));
        return new RecoveryEvidence(pending, receipt);
    }

    /**
     * Detached startup input. Reading it grants no authority to alter the world
     * or retire records. The host must authenticate the archived approval and
     * exclude competing changes throughout reconciliation.
     */
    public record ApprovedRecovery(SavedPlan plan, RecoveryEvidence evidence) {}

    /**
     * Read all three records for a single approved order before observing
     * native state. Both intent and receipt must refer to the independent
     * archived plan, and a receipt must describe its exact total cell count.
     * Two different steps of the same plan remain distinguishable in assess().
     * A missing archive is an error even if the journal and receipt are absent.
     */
    public static ApprovedRecovery readApprovedRecovery(Path planPath, Path pendingPath, Path receiptPath)
            throws IOException {
        var plan = loadPlan(planPath);
        var evidence = readRecovery(pendingPath, receiptPath);
        var recovered = new ApprovedRecovery(plan, evidence);
        validateRecovery(recovered);
        return recovered;
    }

    private static void validateRecovery(ApprovedRecovery recovered) throws IOException {
        var plan = recovered.plan();
        var evidence = recovered.evidence();
        if (evidence.pending().isSomeAnd(intent -> !plan.matches(intent))) {
            throw new IOException("Pending placement does not match approved shelter archive");
        }
        int total = plan.requirements().plan().cellCount();
        if (evidence.receipt().isSomeAnd(receipt -> !plan.matches(receipt.intent())
                || !appliedProgress(receipt.intent(), total).equals(receipt.progress()))) {
            throw new IOException("Applied receipt does not match approved shelter archive");
        }
    }

    /** Relation of the retained receipt to the current pending step of the approved plan. */
    public enum RecoverySequence { EMPTY, RECEIPT_ONLY, FIRST_INTENT, MATCHING_RECEIPT, PREDECESSOR, CONFLICT }

    @FunctionalInterface
    public interface PendingReader {
        /** Observe exactly the supplied pending target and stock slot. */
        Option<ShelterPlacementIntent.Observation> read(ShelterPlacementIntent intent) throws IOException;
    }

    /** Sequence-aware diagnostic summary, not an instruction to mutate or resume. */
    public enum RecoveryFinding {
        NO_RECORDS, VERIFIED_RECEIPT_PREFIX, PENDING_UNCHANGED, APPLIED_WITHOUT_MATCHING_RECEIPT,
        APPLIED_WITH_MATCHING_RECEIPT, SEQUENCE_CONFLICT, PREFIX_CONFLICT, UNAVAILABLE,
        ITEM_ONLY, BLOCK_ONLY, PENDING_CONFLICT, RECEIPT_DISAGREEMENT, INCONSISTENT_EVIDENCE
    }

    /** Evidence only: no combination authorizes replay, retirement or refund. */
    public record RecoveryInspection(RecoverySequence sequence, Option<PrefixCheck> prefix,
            Option<ShelterPlacementIntent.Recovery> pendingState) {
        public RecoveryInspection {
            requireNonNull(sequence);
            requireNonNull(prefix);
            requireNonNull(pendingState);
        }

        /**
         * Preserve the distinction between an older receipt and a matching
         * receipt. A matching receipt disagrees with any observed state other
         * than APPLIED; unavailable evidence remains unknown. Even a verified
         * receipt prefix proves neither the remaining suffix nor live authority.
         */
        public RecoveryFinding finding() {
            if (sequence == RecoverySequence.EMPTY || sequence == RecoverySequence.CONFLICT) {
                if (prefix.isSome() || pendingState.isSome()) return RecoveryFinding.INCONSISTENT_EVIDENCE;
                return sequence == RecoverySequence.EMPTY
                        ? RecoveryFinding.NO_RECORDS : RecoveryFinding.SEQUENCE_CONFLICT;
            }
            if (prefix.isNone()) return RecoveryFinding.INCONSISTENT_EVIDENCE;
            var checked = prefix.toOptional().orElseThrow();
            if (checked.matchedCells() < 0 || checked.observation() == null) {
                return RecoveryFinding.INCONSISTENT_EVIDENCE;
            }
            if (checked.observation() != PrefixObservation.MATCH) {
                if (pendingState.isSome()) return RecoveryFinding.INCONSISTENT_EVIDENCE;
                return checked.observation() == PrefixObservation.CONFLICT
                        ? RecoveryFinding.PREFIX_CONFLICT : RecoveryFinding.UNAVAILABLE;
            }
            if (sequence == RecoverySequence.RECEIPT_ONLY) {
                return pendingState.isNone() ? RecoveryFinding.VERIFIED_RECEIPT_PREFIX
                        : RecoveryFinding.INCONSISTENT_EVIDENCE;
            }
            if (pendingState.isNone()) return RecoveryFinding.INCONSISTENT_EVIDENCE;
            var state = pendingState.toOptional().orElseThrow();
            if (sequence == RecoverySequence.MATCHING_RECEIPT) {
                if (state == ShelterPlacementIntent.Recovery.UNAVAILABLE) return RecoveryFinding.UNAVAILABLE;
                return state == ShelterPlacementIntent.Recovery.APPLIED
                        ? RecoveryFinding.APPLIED_WITH_MATCHING_RECEIPT : RecoveryFinding.RECEIPT_DISAGREEMENT;
            }
            return switch (state) {
                case UNCHANGED -> RecoveryFinding.PENDING_UNCHANGED;
                case APPLIED -> RecoveryFinding.APPLIED_WITHOUT_MATCHING_RECEIPT;
                case ITEM_ONLY -> RecoveryFinding.ITEM_ONLY;
                case BLOCK_ONLY -> RecoveryFinding.BLOCK_ONLY;
                case CONFLICT -> RecoveryFinding.PENDING_CONFLICT;
                case UNAVAILABLE -> RecoveryFinding.UNAVAILABLE;
            };
        }
    }

    /**
     * Inspect validated archived records under host-owned exclusion. A retained
     * predecessor is normal only when every intervening cell is unpaid and the
     * entire prefix before the pending cell currently matches. Never recheck a
     * predecessor's old stock count: later placements may have used its slot.
     * An unrelated/skipped/backwards sequence or broken prefix stops all further
     * reads. No record is removed, rewritten or considered durably applied.
     */
    public static RecoveryInspection inspectRecovery(Path planPath, Path pendingPath, Path receiptPath,
            PrefixReader prefixReader, PendingReader pendingReader) throws IOException {
        requireNonNull(prefixReader);
        requireNonNull(pendingReader);
        return inspectRecovery(readApprovedRecovery(planPath, pendingPath, receiptPath), prefixReader, pendingReader);
    }

    /**
     * Dimension-bound inspection of the same validated record snapshot used for
     * the observations. No second archive read and no native reader invocation
     * for a foreign dimension, including empty and receipt-only states.
     * The caller still owns exclusion and authenticates the archived approval.
     */
    public static RecoveryInspection inspectRecovery(Path planPath, Path pendingPath, Path receiptPath,
            NamespacedId expectedDimension, PrefixReader prefixReader, PendingReader pendingReader)
            throws IOException {
        requireNonNull(expectedDimension);
        requireNonNull(prefixReader);
        requireNonNull(pendingReader);
        var recovered = readApprovedRecovery(planPath, pendingPath, receiptPath);
        if (!recovered.plan().dimension().equals(expectedDimension)) {
            throw new IOException("Archived shelter is outside the authenticated dimension");
        }
        return inspectRecovery(recovered, prefixReader, pendingReader);
    }

    /** Validate and evaluate one detached snapshot without reopening its archive files. */
    public static RecoveryInspection inspectRecovery(ApprovedRecovery recovered,
            PrefixReader prefixReader, PendingReader pendingReader) throws IOException {
        requireNonNull(recovered);
        requireNonNull(prefixReader);
        requireNonNull(pendingReader);
        validateRecovery(recovered);
        var evidence = recovered.evidence();
        var plan = recovered.plan();
        if (evidence.pending().isNone()) {
            if (evidence.receipt().isNone()) {
                return new RecoveryInspection(RecoverySequence.EMPTY, none(), none());
            }
            var receipt = evidence.receipt().toOptional().orElseThrow();
            return new RecoveryInspection(RecoverySequence.RECEIPT_ONLY,
                    some(verifyPrefix(plan, receipt.progress().verifiedCells(), prefixReader)), none());
        }
        var intent = evidence.pending().toOptional().orElseThrow();
        RecoverySequence sequence = RecoverySequence.FIRST_INTENT;
        int previous = 0;
        if (evidence.receipt().isSome()) {
            var receipt = evidence.receipt().toOptional().orElseThrow();
            if (receipt.intent().equals(intent)) {
                sequence = RecoverySequence.MATCHING_RECEIPT;
                previous = intent.cellIndex();
            } else {
                sequence = RecoverySequence.PREDECESSOR;
                previous = receipt.progress().verifiedCells();
            }
        }
        if (previous > intent.cellIndex()) {
            return new RecoveryInspection(RecoverySequence.CONFLICT, none(), none());
        }
        for (int i = previous; i < intent.cellIndex(); i++) {
            if (plan.requirements().costAt(i).isSome()) {
                return new RecoveryInspection(RecoverySequence.CONFLICT, none(), none());
            }
        }
        var prefix = verifyPrefix(plan, intent.cellIndex(), prefixReader);
        if (prefix.observation() != PrefixObservation.MATCH) {
            return new RecoveryInspection(sequence, some(prefix), none());
        }
        return new RecoveryInspection(sequence, some(prefix), some(intent.classify(pendingReader.read(intent))));
    }

    /** A zero-debit observation, never a normal placement intent or proof of a world write. */
    public static void saveObservedPlacement(Path path, SavedPlan approved, String scheduleIdentity,
            int ordinal, int index) throws IOException {
        var payload = observedPlacementPayload(approved, scheduleIdentity, ordinal, index);
        writeRecord(path, OBSERVED_PLACEMENT_MAGIC, out -> out.write(payload));
    }

    /** Validate against an independently selected plan and exact ordinal, not the file's own fields. */
    public static void verifyObservedPlacement(Path path, SavedPlan approved, String scheduleIdentity,
            int ordinal, int index) throws IOException {
        var expected = observedPlacementPayload(approved, scheduleIdentity, ordinal, index);
        var actual = readRecord(path, OBSERVED_PLACEMENT_MAGIC, MAX_BYTES, data -> data.readNBytes(expected.length));
        if (!java.util.Arrays.equals(expected, actual)) throw new IOException("Observed shelter placement changed");
    }

    private static byte[] observedPlacementPayload(SavedPlan approved, String scheduleIdentity, int ordinal, int index)
            throws IOException {
        var plan = approved.requirements().plan();
        // Selected ordinals enumerate only structural placements, not clearance cells
        // in the canonical geometry. The host still authenticates the exact schedule.
        int paid = plan.blockCounts().stream().mapToInt(MaterializedShelter.BlockCount::count).sum();
        if (ordinal < 0 || ordinal >= paid || index < 0 || index >= plan.cellCount()
                || plan.cellAt(index).block().isNone() || !scheduleIdentity.matches("[0-9a-f]{64}")) {
            throw new IOException("Invalid observed shelter placement");
        }
        byte[] digest = HexFormat.of().parseHex(scheduleIdentity);
        var encoded = new ByteArrayOutputStream(2 * SHA_256_BYTES + 2 * Integer.BYTES);
        try (var data = new DataOutputStream(encoded)) {
            data.write(fingerprintPlan(approved));
            data.write(digest);
            data.writeInt(ordinal);
            data.writeInt(index);
        }
        return encoded.toByteArray();
    }

    /** Caller exclusively owns the path; unresolved intent must never be replaced. */
    public static void save(Path path, ShelterPlacementIntent intent) throws IOException {
        requireNonNull(intent);
        writeRecord(path, MAGIC, data -> writeIntent(data, intent));
    }

    public static ShelterPlacementIntent load(Path path) throws IOException {
        return readRecord(path, MAGIC, MAX_BYTES, ShelterPlacementJournal::readIntent);
    }

    /**
     * Immutable applied-step receipt, stored separately from the pending intent.
     * Caller owns the path; do not overwrite an existing receipt. Successful
     * file replacement alone does not establish durable world/inventory state.
     */
    public static void saveCheckpoint(Path path, ShelterWorkReservations.AppliedCheckpoint checkpoint)
            throws IOException {
        validateCheckpoint(checkpoint);
        writeRecord(path, CHECKPOINT_MAGIC, data -> writeCheckpoint(data, checkpoint));
    }

    /**
     * Replace an exact previous receipt only for the next paid cell of the
     * independent approved plan, while its matching pending intent is intact.
     * Intervening clearance cells must already have been verified by the host.
     * Exclusive ownership of both paths and durable physical effects are host
     * prerequisites. This is not a filesystem CAS or a durability acknowledgement.
     * The pending intent is retained even after successful replacement.
     */
    public static void advanceCheckpoint(Path receiptPath, Path pendingPath, SavedPlan approved,
            ShelterWorkReservations.AppliedCheckpoint previous,
            ShelterWorkReservations.AppliedCheckpoint next) throws IOException {
        requireNonNull(receiptPath);
        requireNonNull(pendingPath);
        requireNonNull(approved);
        validateCheckpoint(previous);
        validateCheckpoint(next);
        int total = approved.requirements().plan().cellCount();
        if (!approved.matches(previous.intent()) || !approved.matches(next.intent())
                || previous.progress().totalCells() != total || next.progress().totalCells() != total
                || next.intent().cellIndex() <= previous.intent().cellIndex()) {
            throw new IOException("Receipt advancement does not match approved shelter");
        }
        for (int i = previous.progress().verifiedCells(); i < next.intent().cellIndex(); i++) {
            if (approved.requirements().costAt(i).isSome()) {
                throw new IOException("Receipt advancement skips a paid cell");
            }
        }
        if (!loadCheckpoint(receiptPath).equals(previous)) {
            throw new IOException("Previous placement receipt changed");
        }
        if (!load(pendingPath).equals(next.intent())) {
            throw new IOException("Pending placement differs from next receipt");
        }
        replaceRecord(receiptPath, CHECKPOINT_MAGIC, data -> writeCheckpoint(data, next));
    }

    /** Last paid placement of a selected sequence; not a canonical progress count. */
    public record SelectedCheckpoint(String sequenceIdentity, int ordinal, ShelterPlacementIntent intent) {
        public SelectedCheckpoint {
            requireNonNull(sequenceIdentity);
            requireNonNull(intent);
            if (!sequenceIdentity.matches("[0-9a-f]{64}") || ordinal < 0 || ordinal >= MAX_SHELTER_CELLS) {
                throw new IllegalArgumentException("Invalid selected placement checkpoint");
            }
        }
    }

    /** Read only against a separately authenticated plan and selected schedule. */
    public static SelectedCheckpoint loadSelectedCheckpoint(Path path, ShelterSelectedApproach selected)
            throws IOException {
        requireNonNull(selected);
        return readRecord(path, SELECTED_CHECKPOINT_MAGIC, MAX_BYTES, data -> {
            var checkpoint = new SelectedCheckpoint(data.readUTF(), data.readInt(), readIntent(data));
            requireSelectedCheckpoint(selected, checkpoint);
            return checkpoint;
        });
    }

    /**
     * Publish one already durable paid placement for an exclusively owned journal.
     * The host must authenticate physical persistence independently. Matching files
     * only bind identities; they cannot establish a block write, stock debit or replay right.
     * Never point this operation at a canonical receipt. Retain the pending intent.
     */
    public static void advanceSelectedCheckpoint(Path receiptPath, Path pendingPath,
            ShelterSelectedApproach selected, Option<SelectedCheckpoint> previous, SelectedCheckpoint next)
            throws IOException {
        requireNonNull(selected);
        requireNonNull(previous);
        requireSelectedCheckpoint(selected, next);
        if (previous instanceof Some<SelectedCheckpoint>(var last)) {
            requireSelectedCheckpoint(selected, last);
            if (next.ordinal() != last.ordinal() + 1
                    || !loadSelectedCheckpoint(receiptPath, selected).equals(last)) {
                throw new IOException("Previous selected placement changed or a step was skipped");
            }
        } else if (next.ordinal() != 0) {
            throw new IOException("First selected placement must have ordinal zero");
        }
        if (!load(pendingPath).equals(next.intent())) {
            throw new IOException("Pending placement differs from selected checkpoint");
        }
        RecordWriter write = data -> {
            data.writeUTF(next.sequenceIdentity());
            data.writeInt(next.ordinal());
            writeIntent(data, next.intent());
        };
        if (previous.isNone()) {
            writeRecord(receiptPath, SELECTED_CHECKPOINT_MAGIC, write);
        } else {
            replaceRecord(receiptPath, SELECTED_CHECKPOINT_MAGIC, write);
        }
    }

    private static void requireSelectedCheckpoint(ShelterSelectedApproach selected, SelectedCheckpoint checkpoint)
            throws IOException {
        if (!selected.matches(requireNonNull(checkpoint))) {
            throw new IOException("Selected placement checkpoint does not match the approved sequence");
        }
    }

    private static void validateCheckpoint(ShelterWorkReservations.AppliedCheckpoint checkpoint) {
        requireNonNull(checkpoint);
        var intent = requireNonNull(checkpoint.intent());
        var progress = requireNonNull(checkpoint.progress());
        if (!progress.equals(appliedProgress(intent, progress.totalCells()))) {
            throw new IllegalArgumentException("Invalid applied placement progress");
        }
    }

    private static void writeCheckpoint(DataOutputStream data, ShelterWorkReservations.AppliedCheckpoint checkpoint)
            throws IOException {
        writeIntent(data, checkpoint.intent());
        data.writeInt(checkpoint.progress().totalCells());
    }

    public static ShelterWorkReservations.AppliedCheckpoint loadCheckpoint(Path path) throws IOException {
        return readRecord(path, CHECKPOINT_MAGIC, MAX_BYTES, data -> {
            var intent = readIntent(data);
            return new ShelterWorkReservations.AppliedCheckpoint(intent, appliedProgress(intent, data.readInt()));
        });
    }

    private static ShelterConstructionOrder.Progress appliedProgress(ShelterPlacementIntent intent, int total) {
        int verified = intent.cellIndex() + 1;
        if (total < verified || total > MAX_SHELTER_CELLS) {
            throw new IllegalArgumentException("Invalid applied placement cursor");
        }
        return new ShelterConstructionOrder.Progress(verified, total, verified == total
                ? ShelterConstructionOrder.Status.COMPLETE : ShelterConstructionOrder.Status.READY);
    }

    @FunctionalInterface
    private interface RecordWriter {
        void write(DataOutputStream data) throws IOException;
    }

    @FunctionalInterface
    private interface RecordReader<T> {
        T read(DataInputStream data) throws IOException;
    }

    private static void writeRecord(Path path, int magic, RecordWriter writer) throws IOException {
        requireNonNull(path);
        // Unknown existence and dangling symbolic links are not an empty journal.
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unresolved or inaccessible placement record");
        }
        replaceRecord(path, magic, writer);
    }

    private static void replaceRecord(Path path, int magic, RecordWriter writer) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(buffer)) {
            data.writeInt(magic);
            data.writeInt(VERSION);
            writer.write(data);
        }
        byte[] payload = buffer.toByteArray();
        AtomicFile.replace(path, output -> {
            output.write(payload);
            new DataOutputStream(output).writeInt(checksum(payload, payload.length));
        });
    }

    private static <T> T readRecord(Path path, int magic, int maxBytes, RecordReader<T> reader) throws IOException {
        requireNonNull(path);
        byte[] bytes;
        try (var input = Files.newInputStream(path)) {
            bytes = input.readNBytes(maxBytes + 1);
        }
        if (bytes.length > maxBytes || bytes.length < 3 * Integer.BYTES) {
            throw new IOException("Invalid placement record size");
        }
        int length = bytes.length - Integer.BYTES;
        try (var checksumInput = new DataInputStream(new ByteArrayInputStream(bytes, length, Integer.BYTES))) {
            if (checksumInput.readInt() != checksum(bytes, length)) throw new IOException("Placement record checksum mismatch");
        }
        try (var data = new DataInputStream(new ByteArrayInputStream(bytes, 0, length))) {
            if (data.readInt() != magic) throw new IOException("Invalid placement record magic");
            if (data.readInt() != VERSION) throw new IOException("Unsupported placement record version");
            T result = reader.read(data);
            if (data.read() != -1) throw new IOException("Trailing placement record bytes");
            return result;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid placement record", invalid);
        }
    }

    private static void writeIntent(DataOutputStream data, ShelterPlacementIntent intent) throws IOException {
        writeUuid(data, intent.order());
        writeUuid(data, intent.settlement());
        writeUuid(data, intent.worker());
        data.writeLong(intent.approval().value());
        data.writeInt(intent.cellIndex());
        data.writeUTF(intent.dimension().toString());
        writePoint(data, intent.target());
        data.writeUTF(intent.beforeBlock().toString());
        data.writeUTF(intent.desiredBlock().toString());
        writePoint(data, intent.source());
        data.writeInt(intent.slot());
        data.writeUTF(intent.item().toString());
        data.writeInt(intent.beforeCount());
        data.writeInt(intent.cost());
    }

    private static ShelterPlacementIntent readIntent(DataInputStream data) throws IOException {
        return new ShelterPlacementIntent(readUuid(data), readUuid(data), readUuid(data),
                new Revision(data.readLong()), data.readInt(), readId(data), readPoint(data),
                readId(data), readId(data), readPoint(data), data.readInt(), readId(data),
                data.readInt(), data.readInt());
    }

    /**
     * Remove only the expected, intact record after the host has established
     * that no effects occurred or that their checkpoint is durable.
     * Requires exclusive path ownership across read and deletion. This does
     * not synchronize the parent directory or prove crash-durable removal.
     * A missing, corrupt or different record is an error, never a successful
     * acknowledgement. Do not retry a failed deletion without reconciliation.
     */
    public static void remove(Path path, ShelterPlacementIntent expected) throws IOException {
        requireNonNull(path);
        requireNonNull(expected);
        if (!load(path).equals(expected)) {
            throw new IOException("Placement journal differs from acknowledged intent");
        }
        Files.delete(path);
    }

    private static int checksum(byte[] bytes, int length) {
        var crc = new CRC32C();
        crc.update(bytes, 0, length);
        return (int) crc.getValue();
    }

    private static void writeUuid(DataOutputStream data, UUID id) throws IOException {
        data.writeLong(id.getMostSignificantBits());
        data.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream data) throws IOException {
        return new UUID(data.readLong(), data.readLong());
    }

    private static void writePoint(DataOutputStream data, BlockPoint point) throws IOException {
        data.writeInt(point.x());
        data.writeInt(point.y());
        data.writeInt(point.z());
    }

    private static BlockPoint readPoint(DataInputStream data) throws IOException {
        return new BlockPoint(data.readInt(), data.readInt(), data.readInt());
    }

    private static NamespacedId readId(DataInputStream data) throws IOException {
        var id = NamespacedId.parse(data.readUTF());
        if (id.isErr()) throw new IOException("Invalid placement journal identity");
        return id.ok().toOptional().orElseThrow();
    }
}
