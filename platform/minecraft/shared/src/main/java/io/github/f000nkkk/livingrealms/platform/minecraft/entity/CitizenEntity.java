package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.ArrayList;
import java.util.UUID;
import java.util.function.BiConsumer;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenAppearance;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFamilySnapshot;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenGenetics;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenVisualStyle;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWardrobe;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.citizen.CitizenProfileDialog;
import io.github.f000nkkk.livingrealms.platform.render.CitizenRestPose;
import io.github.f000nkkk.livingrealms.platform.render.CitizenBedPose;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.attributes.Attributes;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.DynamicGameEventListener;
import net.minecraft.world.level.gameevent.EntityPositionSource;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.gameevent.PositionSource;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Native projection of a logical citizen, not a population admission owner.
 * Transient; logical settlement identity is bound once by the server adapter.
 */
public final class CitizenEntity extends PathfinderMob {

    private static final EntityDataAccessor<Long> GENOME = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> PROFILE = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> VISUAL_STYLE = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> REHEARSAL = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> REHEARSAL_ORIGIN = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> ATTENTION = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> WORK_PROP = SynchedEntityData.defineId(
            CitizenEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<ItemStack> WORK_ITEM = SynchedEntityData.defineId(
            CitizenEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Long> REST_VISUAL = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> BED_VISUAL = SynchedEntityData.defineId(CitizenEntity.class,
            EntityDataSerializers.INT);
    private static final int PICKUP_INTERVAL_TICKS = 3;
    private static final int PICKUP_LIMIT = 16;
    private static final EntityTypeTest<net.minecraft.world.entity.Entity, ItemEntity> LOOSE_ITEM =
            EntityTypeTest.forClass(ItemEntity.class);
    private static final int SOUND_RADIUS = 7;
    private static final int SOUND_HOLD_TICKS = 12;
    private static final int REHEARSAL_HEIGHT_SCALE = 1024;
    private static final int REHEARSAL_HEIGHT_BITS = 11;
    private static final int REHEARSAL_DIRECTION_SHIFT = 32 + REHEARSAL_HEIGHT_BITS;

    private static final int TERRAIN_SOURCE_SHIFT = REHEARSAL_DIRECTION_SHIFT + 2;
    private static final long TERRAIN_VISUAL = (long) CitizenPosition.REST_UNITS_PER_BLOCK << TERRAIN_SOURCE_SHIFT;
    private static final int VISUAL_SETTLE_TICKS = 3;

    private static final int UNKNOWN_PROFILE = -1;
    private static final int STAGE_BITS = 3;
    private static final CitizenLifeProfile.Sex[] SEXES = CitizenLifeProfile.Sex.values();
    private static final CitizenLifeProfile.Stage[] STAGES = CitizenLifeProfile.Stage.values();

    private CitizenPocketInventory.WorkView mainWork;
    private SimpleContainer legacyWork = new SimpleContainer(1);
    private CitizenPocketInventory pockets;

    /** Old nonempty cargo is recovered in place; new work uses reserved main inventory capacity. */
    public Container workCargo() {
        if (mainWork == null || (legacyWork != null && !legacyWork.isEmpty())) return legacyWork;
        return mainWork;
    }

    public boolean prepareWorkCargo() {
        return (legacyWork == null || legacyWork.isEmpty()) && mainWork != null && mainWork.prepare();
    }

    public void releaseEmptyWorkCargo() {
        if (mainWork != null) mainWork.releaseEmpty();
    }

    /** Host must authenticate the order's polity, worker, stock designation and route. */
    public int transportRoom(ItemStack sample) {
        return pockets == null || !(level() instanceof ServerLevel world) || !world.getServer().isSameThread()
                || !workCargo().isEmpty() ? 0 : pockets.transportRoom(getUUID(), sample);
    }

    /** Reserve real main inventory slots only for the current assigned source ticket. */
    public boolean reserveTransport(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket, ItemStack sample) {
        return transportTicket(ticket, sample)
                && ticket.phase() == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.TO_SOURCE
                && orders.current(ticket.order().id()).orElse(null) == ticket
                && workCargo().isEmpty()
                && pockets.reserveTransport(getUUID(), ticket.order().id(), sample, ticket.order().units());
    }

    /** Same-turn rollback only, before route execution or journal admission. */
    public boolean releaseUnpublishedTransport(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket,
            ItemStack sample) {
        return transportTicket(ticket, sample) && orders.unstartedSource(ticket)
                && pockets.releaseUnpublishedTransport(getUUID(), ticket.order().id());
    }

    /** Owner-confined native plan paired with one detached journal attempt. */
    public static final class PreparedTransport {
        private final CitizenEntity worker;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing sealing;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.Attempt attempt;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selection;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Publication publication;
        private final ResidentStockTransfer.Plan plan;
        private final ItemStack sample;

        private PreparedTransport(CitizenEntity worker,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing sealing,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.Attempt attempt,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selection,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Publication publication,
                ResidentStockTransfer.Plan plan, ItemStack sample) {
            this.worker = worker;
            this.ticket = ticket;
            this.sealing = sealing;
            this.attempt = attempt;
            this.selection = selection;
            this.publication = publication;
            this.plan = plan;
            this.sample = sample.copy();
        }
    }

    /** Host authenticates designation and arrival; the world sealing service owns journal paths. */
    public java.util.Optional<PreparedTransport> prepareTransport(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket,
            net.minecraft.world.level.block.entity.BarrelBlockEntity barrel, ItemStack sample,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer transfer,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing sealing) {
        if (!transportEndpoint(ticket, barrel, sample, transfer)
                || orders.current(ticket.order().id()).orElse(null) != ticket) return java.util.Optional.empty();
        var phase = ticket.phase();
        var pickup = transfer == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP;
        if (pickup ? phase != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.TO_SOURCE
                : phase != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.CARRYING
                    && phase != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.RECOVERY)
            return java.util.Optional.empty();
        var plan = ResidentStockTransfer.prepare(barrel, pockets, getUUID(), ticket.order().id(), sample,
                ticket.order().units(), pickup ? ResidentStockTransfer.Direction.PICKUP : ResidentStockTransfer.Direction.DEPOSIT);
        if (plan.isEmpty()) return java.util.Optional.empty();
        var selected = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection(
                ticket.order(), getUUID(), transfer);
        var ops = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                ((ServerLevel) level()).registryAccess());
        var evidence = plan.orElseThrow().evidence();
        if (!evidence.authenticates(selected)) return java.util.Optional.empty();
        var encoded = ResidentTransferEvidence.CODEC.encodeStart(ops, evidence).result();
        if (encoded.isEmpty()) return java.util.Optional.empty();
        byte[] bytes = encoded.orElseThrow().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var publication = orders.holdPublication(ticket, transfer).orElse(null);
        if (publication == null) return java.util.Optional.empty();
        try {
            var attempt = sealing.submit(selected, bytes);
            if (attempt.isEmpty()) {
                orders.refuseUnstarted(publication);
                return java.util.Optional.empty();
            }
            var accepted = attempt.orElseThrow();
            if (!sealing.monitor(accepted, selected, orders, publication, () -> reviewWorker(ticket))) {
                orders.abandonPublication(publication);
                throw new IllegalStateException("Cannot monitor accepted transport publication");
            }
            return java.util.Optional.of(new PreparedTransport(this, ticket, sealing, accepted,
                    selected, publication, plan.orElseThrow(), sample));
        } catch (RuntimeException | Error failure) {
            orders.execute(publication, () ->
                    io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.UNCERTAIN);
            throw failure;
        }
    }

    /**
     * Host reauthenticates designation and committed arrival on each poll.
     * If authorization is lost, pass false and drain the attempt without applying.
     * Empty means waiting or stale; never start another native attempt from that alone.
     */
    public java.util.Optional<io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome>
            finishTransport(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            PreparedTransport prepared, net.minecraft.world.level.block.entity.BarrelBlockEntity barrel,
            boolean authorized) {
        if (prepared.worker != this || !(level() instanceof ServerLevel world) || !world.getServer().isSameThread()
                || !orders.isPublicationCurrent(prepared.publication, prepared.selection))
            return java.util.Optional.empty();
        var status = prepared.sealing.take(prepared.attempt, prepared.selection);
        if (status == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.Status.WAITING
                || status == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.Status.STALE)
            return java.util.Optional.empty();
        var ticket = prepared.ticket;
        var transfer = prepared.selection.transfer();
        if (status != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.Status.SEALED
                || !authorized || !transportEndpoint(ticket, barrel, prepared.sample, transfer)) {
            return orders.execute(prepared.publication,
                    () -> io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.NativeOutcome.UNCERTAIN);
        }
        return orders.executeRetainingDelivery(prepared.publication, () -> {
            var outcome = ResidentStockTransfer.apply(world, barrel, prepared.plan);
            // A sealed but stale before-image must be reconciled, not silently retried.
            // Successful deposit retains native reservations until durable retirement.
            return ResidentStockTransfer.sealedOutcome(outcome);
        });
    }

    /** Stop an accepted owner-side attempt without applying either inventory.
     * The sealing service drains detached I/O and retains journal evidence. */
    public void abandonTransport(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            PreparedTransport prepared) {
        if (prepared.worker == this) orders.abandonPublication(prepared.publication);
    }

    /** Diagnostic only. Neither a matching journal nor matching inventories authorize recovery. */
    public enum TransportReviewState { WAITING, UNAVAILABLE, INVALID, BEFORE, AFTER, SPLIT, DIVERGED }

    public static final class TransportReview {
        private final CitizenEntity worker;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selected;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing sealing;
        private final io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.Review review;

        private TransportReview(CitizenEntity worker,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportJournal.Selection selected,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing sealing,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.Review review) {
            this.worker = worker;
            this.ticket = ticket;
            this.selected = selected;
            this.sealing = sealing;
            this.review = review;
        }
    }

    /** Host authenticates current polity, designation and the live loaded stock. */
    public java.util.Optional<TransportReview> beginTransportReview(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing sealing) {
        if (!reviewWorker(ticket)) return java.util.Optional.empty();
        var selection = orders.recoverySelection(ticket);
        if (selection.isEmpty()) return java.util.Optional.empty();
        var selected = selection.orElseThrow();
        var accepted = sealing.review(selected).orElse(null);
        if (accepted == null) return java.util.Optional.empty();
        if (!sealing.monitorReview(accepted, selected, orders, ticket, () -> reviewWorker(ticket))) {
            sealing.abandonReview(accepted);
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new TransportReview(this, ticket, selected, sealing, accepted));
    }

    /** Owner-side cancellation of a read-only review; detached I/O drains in the sealing service. */
    public void abandonTransportReview(TransportReview review) {
        if (review.worker == this) review.sealing.abandonReview(review.review);
    }

    /** Host may drain a review after authorization is lost, without inspecting either inventory. */
    public TransportReviewState finishTransportReview(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            TransportReview review, net.minecraft.world.level.block.entity.BarrelBlockEntity barrel,
            boolean authorized) {
        return finishTransportObservation(orders, review, barrel, authorized, null);
    }

    /**
     * Automatic recovery entry point. Host authenticates current polity, designated
     * source stock and worker. Only a complete, exact pickup AFTER observation can
     * resume carrying; every other observation remains read-only. No item mutation.
     */
    public TransportReviewState recoverTransportPickup(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            TransportReview review, net.minecraft.world.level.block.entity.BarrelBlockEntity barrel,
            boolean authorized) {
        return finishTransportObservation(orders, review, barrel, authorized,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP);
    }

    /**
     * Confirm a completed deposit without applying the transfer again or releasing
     * empty cargo reservations before durable retirement. Host authenticates the
     * designated destination stock and current worker on this owner turn.
     */
    public TransportReviewState recoverTransportDeposit(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            TransportReview review, net.minecraft.world.level.block.entity.BarrelBlockEntity barrel,
            boolean authorized) {
        return finishTransportObservation(orders, review, barrel, authorized,
                io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.DEPOSIT);
    }

    private TransportReviewState finishTransportObservation(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders orders,
            TransportReview review, net.minecraft.world.level.block.entity.BarrelBlockEntity barrel,
            boolean authorized,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer recoveryDirection) {
        if (review.worker != this || !(level() instanceof ServerLevel world) || !world.getServer().isSameThread()
                || orders.current(review.ticket.order().id()).orElse(null) != review.ticket)
            return TransportReviewState.UNAVAILABLE;
        if (!authorized || !reviewWorker(review.ticket)) {
            review.sealing.abandonReview(review.review);
            return TransportReviewState.UNAVAILABLE;
        }
        var result = review.sealing.takeReview(review.review, review.selected);
        if (result.status() == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.ReviewStatus.WAITING)
            return TransportReviewState.WAITING;
        if (result.status() != io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing.ReviewStatus.LOADED
                || !authorized || !reviewWorker(review.ticket)
                || !orders.recoverySelection(review.ticket).filter(review.selected::equals).isPresent()
                || barrel == null || barrel.getLevel() != world) return TransportReviewState.UNAVAILABLE;
        var endpoint = review.selected.transfer()
                == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP
                ? review.selected.order().source() : review.selected.order().destination();
        var pos = barrel.getBlockPos();
        if (pos.getX() != endpoint.x() || pos.getY() != endpoint.y() || pos.getZ() != endpoint.z()
                || world.getChunkSource().getChunkNow(Math.floorDiv(pos.getX(), 16), Math.floorDiv(pos.getZ(), 16)) == null
                || world.getBlockEntity(pos) != barrel) return TransportReviewState.UNAVAILABLE;
        var ops = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                world.registryAccess());
        var evidence = ResidentTransferEvidence.decode(result.evidence(), ops, review.selected).orElse(null);
        if (evidence == null) return TransportReviewState.INVALID;
        var observed = evidence.observe(barrel, pockets, getUUID(), review.selected.order().id());
        if (recoveryDirection != null && observed == ResidentTransferEvidence.State.AFTER) {
            if (review.selected.transfer() != recoveryDirection) return TransportReviewState.UNAVAILABLE;
            // Same owner turn, no deferred authorization and no replay of the native transfer.
            var confirmed = switch (recoveryDirection) {
                case PICKUP -> orders.recoverConfirmedPickup(review.ticket, review.selected);
                case DEPOSIT -> orders.recoverConfirmedDeposit(review.ticket, review.selected);
            };
            if (confirmed.isEmpty()) return TransportReviewState.UNAVAILABLE;
        }
        return TransportReviewState.valueOf(observed.name());
    }

    private boolean reviewWorker(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket) {
        return ticket != null && pockets != null && level() instanceof ServerLevel world
                && world.getServer().isSameThread() && isAlive() && !isRemoved() && getUUID().equals(ticket.worker())
                && ticket.order().settlement().equals(projectionSettlement)
                && ticket.order().dimension().toString().equals(world.dimension().identifier().toString());
    }

    private boolean transportEndpoint(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket,
            net.minecraft.world.level.block.entity.BarrelBlockEntity barrel, ItemStack sample,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer transfer) {
        if (!transportTicket(ticket, sample) || barrel == null || barrel.getLevel() != level() || transfer == null)
            return false;
        var endpoint = transfer == io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Transfer.PICKUP
                ? ticket.order().source() : ticket.order().destination();
        var pos = barrel.getBlockPos();
        return pos.getX() == endpoint.x() && pos.getY() == endpoint.y() && pos.getZ() == endpoint.z()
                && distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 6.25;
    }

    private boolean transportTicket(io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Ticket ticket,
            ItemStack sample) {
        if (ticket == null || pockets == null || sample.isEmpty() || !sample.getComponentsPatch().isEmpty()
                || !(level() instanceof ServerLevel world) || !world.getServer().isSameThread()
                || !isAlive() || isRemoved() || !getUUID().equals(ticket.worker())
                || !ticket.order().settlement().equals(projectionSettlement)
                || !ticket.order().dimension().toString().equals(world.dimension().identifier().toString())) return false;
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(sample.getItem());
        return key != null && ticket.order().resource().toString().equals(key.toString());
    }

    // Transient server-only context of the last successfully published style.
    private CitizenWardrobe.Context appliedWardrobe;
    private UUID projectionSettlement;
    private FamilyLookup familyLookup;

    /** Read through the owner-thread settlement adapter; no snapshots are cached on the entity. */
    @FunctionalInterface
    public interface FamilyLookup {
        Option<CitizenFamilySnapshot> read(ServerPlayer visitor, UUID settlement, UUID citizen);
        default int rationUnits(UUID settlement, UUID citizen) { return -1; }
        default int nutritionDebt(UUID settlement, UUID citizen) { return -1; }
    }
    private long nextSoundTick;
    private long idleRoamAfter;
    // Transient owner-side state; never serialized or inferred from a client cue.
    private io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Lease activeBedRest;
    private static final int MEAL_CUE_TICKS = 32;
    private int mealCueStart;

    /** Only low-priority roaming waits. A damage cue is still published immediately. */
    public boolean idleRoamReady(long serverTick) {
        return serverTick >= idleRoamAfter && !CitizenAttention.hitActive(entityData.get(ATTENTION), level().getGameTime());
    }

    public void deferIdleRoamUntil(long serverTick) {
        idleRoamAfter = serverTick;
    }
    private final DynamicGameEventListener<NearbySounds> nearbySounds =
            new DynamicGameEventListener<>(new NearbySounds());

    public CitizenEntity(EntityType<? extends CitizenEntity> type, Level level) {
        super(type, level);
        setNoAi(true);
        setPersistenceRequired();
    }

    /** Server-only transient ownership, never read from client data or native entity saves. */
    public boolean bindProjection(UUID settlement, FamilyLookup lookup) {
        requireNonNull(settlement);
        if (projectionSettlement != null) {
            throw new IllegalStateException("Citizen projection already bound");
        }
        requireNonNull(lookup);
        if (!(level() instanceof ServerLevel world)) return false;
        var inventory = CitizenWorkInventory.open(world.getServer());
        var personal = CitizenPocketInventory.open(world.getServer());
        if (inventory == null || personal == null || !inventory.accepts(getUUID(), settlement)) return false;
        var view = personal.workView(getUUID(), settlement);
        if (view == null) return false;
        var old = inventory.existing(getUUID());
        if (old != null && !old.isEmpty() && !view.isEmpty()) return false;
        legacyWork = old;
        mainWork = view;
        pockets = personal;
        mainWork.releaseEmpty();
        familyLookup = lookup;
        projectionSettlement = settlement;
        return true;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // Clear an active transient rest cue on the native day boundary, even
        // when the founder has left the settlement. No world scan or new task.
        if (level() instanceof ServerLevel daylight) {
            if (activeBedRest != null) {
                var lease = activeBedRest;
                boolean inspect = Math.floorMod(tickCount + getId(), 4) == 0;
                if (!bedRestEligible(daylight, lease)
                        || (inspect && !MinecraftCitizenBedRest.available(daylight, lease.bed()))) {
                    stopRestVisual();
                }
            } else if (entityData.get(BED_VISUAL) != 0
                    || (entityData.get(REST_VISUAL) != 0L && !MinecraftCitizenDaylight.night(daylight))) {
                stopRestVisual();
            }
        }
        if (level() instanceof ServerLevel && (workProp() == WorkProp.EATING || workProp() == WorkProp.FEEDING)
                && tickCount - mealCueStart >= MEAL_CUE_TICKS) showWorkProp(WorkProp.NONE);
        if (activeBedRest != null || projectionSettlement == null || !isAlive() || isRemoved()
                || !(level() instanceof ServerLevel serverLevel)
                || (tickCount + getId()) % PICKUP_INTERVAL_TICKS != 0
                || !serverLevel.getGameRules().get(GameRules.MOB_GRIEFING)) return;
        var nearby = new ArrayList<ItemEntity>(8);
        var area = getBoundingBox().inflate(1.0, 0.5, 1.0);
        serverLevel.getEntities(LOOSE_ITEM, area, item -> item.isAlive() && !item.hasPickUpDelay()
                && item instanceof StarterTimberDrop eligibility && eligibility.livingRealms$isOrdinaryLooseItem(),
                nearby, PICKUP_LIMIT);
        if (nearby.isEmpty()) return;
        if (pockets == null) return;
        for (var item : nearby) {
            var stack = item.getItem();
            var remaining = pockets.insert(getUUID(), stack);
            int pickedUp = stack.getCount() - remaining.getCount();
            if (pickedUp <= 0) continue;
            take(item, pickedUp);
            if (remaining.isEmpty()) item.discard();
            else item.setItem(remaining);
        }
    }

    public boolean belongsToProjection(UUID settlement) {
        return requireNonNull(settlement).equals(projectionSettlement);
    }

    /**
     * Consume interaction before Mob's generic item actions. An unbound,
     * stale or unreachable projection cannot open a resident profile.
     */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 relativeHit) {
        if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer visitor
                && level() instanceof ServerLevel serverLevel && serverLevel.getServer().isSameThread()
                && projectionSettlement != null && isAlive() && !isRemoved() && visitor.isAlive()
                && !visitor.isSpectator() && visitor.level() == serverLevel
                && serverLevel.getServer().getPlayerList().getPlayer(visitor.getUUID()) == visitor
                && serverLevel.getEntityInAnyDimension(getUUID()) == this
                && visitor.isWithinEntityInteractionRange(this, 0) && visitor.hasLineOfSight(this)) {
            var family = familyLookup.read(visitor, projectionSettlement, getUUID());
            CitizenProfileDialog.open(visitor, hasAppearance()
                    ? some(new CitizenProfileDialog.Appearance(visualStage(), visualSex())) : none(),
                    family, family.isSome() ? familyLookup.rationUnits(projectionSettlement, getUUID()) : -1,
                    family.isSome() ? familyLookup.nutritionDebt(projectionSettlement, getUUID()) : -1);
        }
        // Never allow generic held-item fallback (names, leads, spawn eggs or
        // equipment), including on the predicting client or a second hand.
        return InteractionResult.CONSUME;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GENOME, 0L);
        builder.define(PROFILE, UNKNOWN_PROFILE);
        builder.define(VISUAL_STYLE, CitizenVisualStyle.NO_STYLE);
        builder.define(REHEARSAL, 0L);
        builder.define(REHEARSAL_ORIGIN, 0L);
        builder.define(ATTENTION, 0L);
        builder.define(WORK_PROP, WorkProp.NONE.ordinal());
        builder.define(WORK_ITEM, ItemStack.EMPTY);
        builder.define(REST_VISUAL, 0L);
        builder.define(BED_VISUAL, 0);
    }

    public enum WorkProp { NONE, BUILD_BLOCK, SHOVEL, BARE_HAND, CRAFTING_TABLE, OAK_PLANKS, WOODEN_PICKAXE, STONE_PICKAXE, STOCK_ITEM, EATING, MEAL_CARRY, FEEDING }
    private static final WorkProp[] WORK_PROPS = WorkProp.values();

    /** Renderer cue only: no inventory, persistence or loot. */
    public void showWorkProp(WorkProp prop) {
        if (!(level() instanceof ServerLevel)) return;
        if (prop != WorkProp.NONE) {
            stopRestVisual();
            stopGreetingVisual();
        }
        if (prop != WorkProp.STOCK_ITEM && prop != WorkProp.EATING && prop != WorkProp.MEAL_CARRY
                && prop != WorkProp.FEEDING && !workItem().isEmpty()) entityData.set(WORK_ITEM, ItemStack.EMPTY);
        entityData.set(WORK_PROP, prop.ordinal());
    }

    public void showWorkItem(ItemStack item) {
        if (!(level() instanceof ServerLevel) || item.isEmpty()) return;
        entityData.set(WORK_ITEM, new ItemStack(item.getItem()));
        showWorkProp(WorkProp.STOCK_ITEM);
    }

    /** Visual-only copy of an already consumed food item, never a held inventory stack. */
    public void showMealItem(ItemStack item) {
        if (!(level() instanceof ServerLevel) || item.isEmpty()) return;
        entityData.set(WORK_ITEM, new ItemStack(item.getItem()));
        showWorkProp(WorkProp.EATING);
        mealCueStart = tickCount;
    }

    /** Ordinary food cue only; actual custody belongs to the ration archive. */
    public void showCarriedMeal(ItemStack item) {
        if (!(level() instanceof ServerLevel) || item.isEmpty()) return;
        if (workProp() != WorkProp.MEAL_CARRY || !workItem().is(item.getItem())) {
            entityData.set(WORK_ITEM, new ItemStack(item.getItem()));
            showWorkProp(WorkProp.MEAL_CARRY);
        }
    }

    public void stopCarriedMeal() {
        if (workProp() == WorkProp.MEAL_CARRY) showWorkProp(WorkProp.NONE);
    }

    /** Short gesture only after a confirmed handoff; no inventory mutation. */
    public void showFeedingMeal(ItemStack item) {
        if (!(level() instanceof ServerLevel) || item.isEmpty()) return;
        entityData.set(WORK_ITEM, new ItemStack(item.getItem()));
        showWorkProp(WorkProp.FEEDING);
        mealCueStart = tickCount;
    }

    public boolean mealGestureActive() {
        return workProp() == WorkProp.EATING || workProp() == WorkProp.FEEDING;
    }

    public void stopMealVisual() {
        if (workProp() == WorkProp.EATING) showWorkProp(WorkProp.NONE);
    }

    public ItemStack workItem() {
        return entityData.get(WORK_ITEM);
    }

    public WorkProp workProp() {
        int value = entityData.get(WORK_PROP);
        return value >= 0 && value < WORK_PROPS.length ? WORK_PROPS[value] : WorkProp.NONE;
    }

    public void animateWorkStroke() {
        if (level() instanceof ServerLevel && workProp() != WorkProp.NONE) {
            swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        boolean damaged = super.hurtServer(level, source, amount);
        if (damaged && amount > 0 && isAlive() && projectionSettlement != null) {
            var point = source.getSourcePosition();
            if (point == null) point = getEyePosition().add(getViewVector(1F));
            stopRestVisual();
            attend(point, level.getGameTime(), true);
        }
        return damaged;
    }

    @Override
    public void updateDynamicGameEventListener(BiConsumer<DynamicGameEventListener<?>, ServerLevel> update) {
        if (level() instanceof ServerLevel level) update.accept(nearbySounds, level);
    }

    /** A brief mutual glance, using the existing replicated attention animation.
     * Damage cues retain priority; no sound, inventory or logical position changes. */
    public void greet(CitizenEntity other, boolean response, boolean play) {
        if (!(level() instanceof ServerLevel) || other == this || other.level() != level()
                || !isAlive() || !other.isAlive()) return;
        long tick = level().getGameTime();
        if (CitizenAttention.hitActive(entityData.get(ATTENTION), tick)) return;
        stopRestVisual();
        attend(other.getEyePosition(), tick, false, true, response, play);
        nextSoundTick = Math.max(nextSoundTick, tick + SOUND_HOLD_TICKS);
    }

    public void beginRestVisual() {
        if (!(level() instanceof ServerLevel daylight) || !MinecraftCitizenDaylight.night(daylight)
                || !isAlive() || projectionSettlement == null || workProp() != WorkProp.NONE
                || CitizenAttention.hitActive(entityData.get(ATTENTION), level().getGameTime())) return;
        stopGreetingVisual();
        entityData.set(REST_VISUAL, CitizenRestPose.cue(level().getGameTime()));
    }

    /**
     * Render-only sleep at the exact reserved bed. The owner has just checked the
     * bed and stable bedside stance; do not move, change hitbox or write bed state.
     */
    public void beginBedRestVisual(io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Lease lease) {
        if (!(level() instanceof ServerLevel daylight) || !bedRestEligible(daylight, lease)
                || !MinecraftCitizenBedRest.available(daylight, lease.bed())) {
            stopRestVisual();
            return;
        }
        var bed = lease.bed();
        int cue = CitizenBedPose.encode(bed.head(), bed.foot(), lease.stance());
        if (cue == 0) {
            stopRestVisual();
            return;
        }
        activeBedRest = lease;
        stopGreetingVisual();
        entityData.set(REST_VISUAL, 0L);
        entityData.set(BED_VISUAL, cue);
    }

    private boolean bedRestEligible(ServerLevel level,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Lease lease) {
        return MinecraftCitizenDaylight.night(level) && isAlive() && !isRemoved() && projectionSettlement != null
                && workProp() == WorkProp.NONE && !isPassenger() && !isInWater()
                && getUUID().equals(lease.resident())
                && lease.bed().dimension().toString().equals(level.dimension().identifier().toString())
                && !CitizenAttention.hitActive(entityData.get(ATTENTION), level.getGameTime())
                && CitizenBedPose.atStance(lease.stance(), getX(), getY(), getZ());
    }

    /** Server observation only; visual cues cannot create an active rest. */
    public boolean restingAtBed(io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Lease lease) {
        return activeBedRest == lease && level() instanceof ServerLevel world
                && bedRestEligible(world, lease) && MinecraftCitizenBedRest.available(world, lease.bed());
    }

    public CitizenBedPose visualBedRest() {
        return CitizenBedPose.decode(entityData.get(BED_VISUAL)).orElse(null);
    }

    public void stopRestVisual() {
        if (level() instanceof ServerLevel) {
            activeBedRest = null;
            entityData.set(REST_VISUAL, 0L);
            entityData.set(BED_VISUAL, 0);
        }
    }

    public void stopGreetingVisual() {
        if (level() instanceof ServerLevel && CitizenAttention.greetingCue(entityData.get(ATTENTION))) {
            entityData.set(ATTENTION, 0L);
        }
    }

    public CitizenRestPose visualRest(float partialTick, boolean stationary) {
        return CitizenRestPose.sample(entityData.get(REST_VISUAL), level().getGameTime(),
                partialTick, getUUID().hashCode(), stationary && isAlive() && workProp() == WorkProp.NONE);
    }

    public CitizenAttention visualAttention(float partialTick) {
        return CitizenAttention.sample(entityData.get(ATTENTION), level().getGameTime(), partialTick);
    }

    private void attend(Vec3 point, long tick, boolean hit) {
        attend(point, tick, hit, false, false, false);
    }

    private void attend(Vec3 point, long tick, boolean hit, boolean greeting, boolean response, boolean play) {
        var offset = point.subtract(getEyePosition());
        double distance = offset.horizontalDistance();
        float yaw = distance < 1E-4 ? getYRot() : (float) Math.toDegrees(Math.atan2(-offset.x, offset.z));
        float pitch = (float) Math.toDegrees(Math.atan2(-offset.y, distance));
        entityData.set(ATTENTION, greeting
                ? (play ? CitizenAttention.encodePlay(tick, response, yaw, pitch)
                        : CitizenAttention.encodeGreeting(tick, response, yaw, pitch))
                : CitizenAttention.encode(tick, hit, yaw, pitch));
    }

    private final class NearbySounds implements GameEventListener {
        private final EntityPositionSource ears = new EntityPositionSource(CitizenEntity.this, 0);

        @Override public PositionSource getListenerSource() { return ears; }
        @Override public int getListenerRadius() { return SOUND_RADIUS; }

        @Override
        public boolean handleGameEvent(ServerLevel level, Holder<GameEvent> event, GameEvent.Context context, Vec3 point) {
            long tick = level.getGameTime();
            if (projectionSettlement == null || !isAlive() || level != level() || context.sourceEntity() == CitizenEntity.this
                    || tick < nextSoundTick || CitizenAttention.hitActive(entityData.get(ATTENTION), tick)) return false;
            boolean foliage = (event == GameEvent.BLOCK_DESTROY || event == GameEvent.BLOCK_PLACE)
                    && context.affectedState() != null && context.affectedState().is(BlockTags.LEAVES);
            boolean distinct = foliage || event == GameEvent.BLOCK_OPEN || event == GameEvent.BLOCK_CLOSE
                    || event == GameEvent.PROJECTILE_LAND || event == GameEvent.EXPLODE;
            boolean steps = event == GameEvent.STEP || event == GameEvent.HIT_GROUND || event == GameEvent.SWIM;
            double distanceSquared = position().distanceToSqr(point);
            if ((!distinct && !steps) || distanceSquared < .25 || distanceSquared > (distinct ? 49 : 16)) return false;
            // Rate-limit repeat footsteps per citizen, not global events. A hit always takes priority.
            nextSoundTick = tick + SOUND_HOLD_TICKS;
            attend(point, tick, false);
            return true;
        }
    }

    /** Invoked by the authoritative server projection adapter only. */
    public void applyAppearance(CitizenAppearance appearance, CitizenWardrobe.Context wardrobe) {
        requireNonNull(appearance);
        requireNonNull(wardrobe);
        var scale = getAttribute(Attributes.SCALE);
        if (scale != null && scale.getBaseValue() != appearance.scale()) {
            scale.setBaseValue(appearance.scale());
        }
        long genome = appearance.genome().packed();
        int profile = (appearance.sex().ordinal() << STAGE_BITS) | appearance.stage().ordinal();
        // Continuous growth changes scale independently of the discrete style.
        // Recompute only on biological stage, genetic profile or wardrobe changes.
        if (entityData.get(GENOME) == genome && entityData.get(PROFILE) == profile
                && wardrobe.equals(appliedWardrobe)) return;
        int style = CitizenVisualStyle.derive(appearance.genome(), getUUID(),
                appearance.sex(), appearance.stage(), wardrobe);
        entityData.set(GENOME, genome);
        entityData.set(PROFILE, profile);
        entityData.set(VISUAL_STYLE, style);
        appliedWardrobe = wardrobe;
    }

    public boolean hasAppearance() {
        return entityData.get(PROFILE) != UNKNOWN_PROFILE;
    }

    public CitizenGenetics.Genome visualGenome() {
        return new CitizenGenetics.Genome(entityData.get(GENOME));
    }

    /** Call only for a projection with an authoritative appearance. */
    public CitizenLifeProfile.Sex visualSex() {
        return SEXES[entityData.get(PROFILE) >>> STAGE_BITS];
    }

    public CitizenLifeProfile.Stage visualStage() {
        return STAGES[entityData.get(PROFILE) & ((1 << STAGE_BITS) - 1)];
    }

    public int visualStyleKey() {
        return entityData.get(VISUAL_STYLE);
    }

    /** Transient render-only rehearsal of a previously checked step from an integer rest height. */
    public boolean showStepRehearsal(BlockPos source, int dx, int dz, double rise) {
        return publishStepPose(source, dx, dz, rise, 0);
    }

    /** Publish the visual reference frame of a motion after its corridor is reserved. */
    public void beginStepVisual(CitizenStepMotion motion) {
        stopRestVisual();
        stopGreetingVisual();
        if (!motion.terrain()) {
            entityData.set(REHEARSAL, 0L);
            return;
        }
        var from = motion.startRest();
        var to = motion.endRest();
        var cell = from.point();
        var source = new BlockPos(cell.x(), cell.y(), cell.z());
        long metadata = TERRAIN_VISUAL | ((long) from.offset() << TERRAIN_SOURCE_SHIFT);
        publishStepPose(source, to.point().x() - cell.x(), to.point().z() - cell.z(),
                to.feet().y() - from.feet().y(), metadata);
    }

    /** Stop the interrupted terrain animation without removing its entity. */
    public void stopStepVisual() {
        entityData.set(REHEARSAL, 0L);
    }

    private boolean publishStepPose(BlockPos source, int dx, int dz, double rise, long metadata) {
        double units = rise * REHEARSAL_HEIGHT_SCALE;
        if (projectionSettlement == null || Math.abs(dx) + Math.abs(dz) != 1
                || !(Math.abs(rise) <= 0.5) || units != Math.rint(units)) return false;
        int direction = dz != 0 ? (dz > 0 ? 0 : 2) : (dx < 0 ? 1 : 3);
        long height = (long) units + REHEARSAL_HEIGHT_SCALE / 2;
        long start = Integer.toUnsignedLong((int) level().getGameTime());
        entityData.set(REHEARSAL_ORIGIN, source.asLong());
        entityData.set(REHEARSAL, Long.MIN_VALUE | start | (height << 32)
                | ((long) direction << REHEARSAL_DIRECTION_SHIFT) | metadata);
        return true;
    }

    public record StepRehearsal(float yaw, double rise, int age) {}

    public StepRehearsal visualStepRehearsal() {
        long packed = entityData.get(REHEARSAL);
        int age = (int) level().getGameTime() - (int) packed;
        if (packed == 0 || (packed & TERRAIN_VISUAL) != 0
                || age < 0 || age >= CitizenAscentRehearsal.VISUAL_REHEARSAL_TICKS) return null;
        var source = BlockPos.of(entityData.get(REHEARSAL_ORIGIN));
        if (getX() != source.getX() + 0.5 || getY() != source.getY() || getZ() != source.getZ() + 0.5) {
            return null;
        }
        return new StepRehearsal(stepDirection(packed) * 90F, stepRise(packed), age);
    }

    public record TerrainVisual(int direction, double rise, int age, double originX, double originY, double originZ) {}

    public TerrainVisual visualTerrainStep() {
        long packed = entityData.get(REHEARSAL);
        int age = (int) level().getGameTime() - (int) packed;
        if ((packed & TERRAIN_VISUAL) == 0 || age < 0 || age >= CitizenStepMotion.TERRAIN_TICKS + VISUAL_SETTLE_TICKS) {
            return null;
        }
        var source = BlockPos.of(entityData.get(REHEARSAL_ORIGIN));
        int offset = (int) ((packed >>> TERRAIN_SOURCE_SHIFT) & (CitizenPosition.REST_UNITS_PER_BLOCK - 1));
        return new TerrainVisual(stepDirection(packed), stepRise(packed), age,
                source.getX() + .5, source.getY() + (double) offset / CitizenPosition.REST_UNITS_PER_BLOCK,
                source.getZ() + .5);
    }

    private static int stepDirection(long packed) {
        return (int) ((packed >>> REHEARSAL_DIRECTION_SHIFT) & 3);
    }

    private static double stepRise(long packed) {
        int height = (int) ((packed >>> 32) & ((1 << REHEARSAL_HEIGHT_BITS) - 1));
        return (double) height / REHEARSAL_HEIGHT_SCALE - 0.5;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes();
    }
}
