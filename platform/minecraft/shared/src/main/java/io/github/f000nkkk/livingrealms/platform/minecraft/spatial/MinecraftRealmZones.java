package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenTravelPlanning;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWalkWitness;
import io.github.f000nkkk.livingrealms.core.settlement.ConstructionRetreatSnapshot;
import io.github.f000nkkk.livingrealms.platform.minecraft.spatial.MinecraftShelterStaging.BuilderPhase;
import io.github.f000nkkk.livingrealms.core.knowledge.ConstructionSupplyDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialAvailability;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementIntent;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementSaveCoverage;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffoldClaim;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.chunk.storage.IOWorker;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations;
import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialDemand;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterScaffoldOrder;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterMaterialRequirements;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSitePlanning;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSiteSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterExpansion;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementDevelopment;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenMealPolicy;
import io.github.f000nkkk.livingrealms.core.settlement.StarterFarm;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerDebugConfig;
import io.github.f000nkkk.livingrealms.platform.runtime.DiagnosticRateLimit;
import net.minecraft.server.permissions.Permissions;
import java.io.IOException;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat;
import io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailGeometry;
import io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailRouteSearch;
import io.github.f000nkkk.livingrealms.core.knowledge.VanillaRailSitePreparation;
import io.github.f000nkkk.livingrealms.foundation.types.Some;
import io.github.f000nkkk.livingrealms.core.knowledge.KnowledgeArchiveCodec;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldCheckpoint;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneOverlay;
import java.util.HashMap;
import java.util.LinkedHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import io.github.f000nkkk.livingrealms.platform.spatial.TrailStrip;
import io.github.f000nkkk.livingrealms.core.knowledge.StarterWoodSearch;
import net.minecraft.world.entity.player.Player;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.StarterTimberDrop;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.FoundingBlocks;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftCitizenDaylight;
import java.util.Map;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import io.github.f000nkkk.livingrealms.core.knowledge.StorageDiscovery;
import io.github.f000nkkk.livingrealms.core.knowledge.StorageDiscoverySession;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.server.level.ServerPlayer;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementNames;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.MarkerRemoval;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Ok;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmSelection;
import io.github.f000nkkk.livingrealms.platform.spatial.CornerOrder;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmLayerVisibility;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateLimits;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudControls;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiActionPolicy;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandDeleteConfirmation;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequestGate;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;
import io.github.f000nkkk.livingrealms.platform.ui.UiIngress;
import io.github.f000nkkk.livingrealms.platform.ui.UiPendingFeedback;
import io.github.f000nkkk.livingrealms.platform.ui.UiPeerReadiness;
import io.github.f000nkkk.livingrealms.platform.ui.UiRefreshQueue;
import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiDelivery;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.UiStateTransport;
import io.github.f000nkkk.livingrealms.platform.minecraft.ui.settlement.SettlementDialog;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandModes;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmZoneTypes;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmZoneTargets;
import io.github.f000nkkk.livingrealms.platform.spatial.PlayerZoneAccess;
import io.github.f000nkkk.livingrealms.platform.spatial.SampleCaptureGate;
import io.github.f000nkkk.livingrealms.platform.spatial.SampleCaptureService;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageRequest;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageRequestGate;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPageDelivery;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldZoneSession;
import io.github.f000nkkk.livingrealms.platform.spatial.DemographicSupplySurvey;
import io.github.f000nkkk.livingrealms.platform.spatial.StarterShelterBlueprint;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldSettlementSession;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenWorldContracts;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldSpatialCitizenSession;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenProjectionBatch;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenStepFacing;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSpawnSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenIdleRoam;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenIdleSchedule;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenFamilySnapshot;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenMotionReservations;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenRouteTask;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWorkDispatch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWorkExperience;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWorkRate;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSkills;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenMentorship;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenHomeRest;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenSchoolPolicy;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenEducation;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStudyTravel;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLineage;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLessonSchedule;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenWardrobe;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneAutosave;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

/** Shared vanilla server adapter, compiled separately against each loader. */
public final class MinecraftRealmZones {

    private static final Logger LOGGER = LoggerFactory.getLogger(MinecraftRealmZones.class);
    private static final String COMMAND = "realm";
    private static final String TYPE_ARGUMENT = "type";
    private static final String NAME_ARGUMENT = "name";
    private static final String PAGE_ARGUMENT = "page";
    private static final String TARGET_ID = "zone";
    private static final String TARGET_REVISION = "revision";
    private static final String AUTOSAVE_REQUEST = "request";
    private static final String STOCK_SOURCE = "source";
    private static final String TRAIL_SELECTION = "strip";
    private static final int MAX_WOOD_ROUTE_CHECKS = 8;
    private enum TargetAction { REFRESH, REQUEST_DELETE, DELETE }
    private enum StarterShelterCheck { SITE, VANILLA_MATERIALS, ROUTE, STAGE_BUILDER, BUILD_HOME, SUGGEST_SITE, DEVELOPMENT, FOOD_REGISTER, RATION_ENABLE, FARM_REGISTER, FARM_HARVEST, FARM_PLANT, FARM_COLLECT, FARM_AUTO_MENU, FARM_AUTO_SET, FARM_AUTO_STOP, BREAD_CRAFT, BAKERY_SET, BAKERY_STOP, CANCEL_STAGING, APPROVE_STAGING, BARREL, ASSIGN_STOCK, SUPPLY_QUARRY, TRAIL, WOOD_SURVEY, WOOD_HARVEST, STARTER_CRAFT, STARTER_WORKSHOP, STARTER_PICKAXE, STARTER_STONE, STARTER_STONE_PICKAXE }
    private static final long SHELTER_PREVIEW_BUDGET = 512_000;
    private static final String ARCHIVE = "livingrealms-zones.lrzn";
    private static final String KNOWLEDGE_ARCHIVE = "livingrealms-knowledge.lrkr";
    private static final String SETTLEMENT_ARCHIVE = "livingrealms-settlements.lrzn";
    private static final int WORLD_LIMIT = WandCoordinateLimits.WORLD_LIMIT;
    private static final int MAX_ZONES = 10_000;
    private static final long MAX_ZONE_VOLUME = WandCoordinateLimits.MAX_ZONE_VOLUME;
    private static final int MAX_SELECTIONS = 256;
    private static final int MAX_SETTLEMENTS = 256;
    private static final int MAX_FOUNDING_PLACEMENTS = 16;
    private static final int CITIZEN_PROJECTION_INTERVAL_TICKS = 20;
    private static final int CITIZEN_PROJECTION_BUDGET = 8;
    private static final int CITIZEN_RECLAIM_BUDGET = 4;
    private static final long DEMOGRAPHY_DAY_TICKS = CitizenSchoolPolicy.DAY_TICKS;
    private static final int DEMOGRAPHY_EVENT_BUDGET = 8;
    private static final int DEMOGRAPHY_PAIR_BUDGET = 32;
    private static final int CHUNK_BLOCKS = 16;
    private static final long SETTLEMENT_REGISTRY_BYTES = SettlementRegistry.memoryBytes(MAX_SETTLEMENTS);
    private static final long SETTLEMENT_CHECKPOINT_BYTES = WorldSettlementSession.checkpointMemoryBytes(MAX_SETTLEMENTS);
    private static final long UI_INGRESS_MEMORY_BYTES = 16 * 1024L;
    private static final long SPATIAL_INDEX_MEMORY_BYTES = SpatialZoneRegistry.indexMemoryBytes(MAX_ZONES);
    private static final int SAMPLE_BLOCKS_PER_TICK = 2 * SampleArchiveCodec.MAX_BLOCKS;
    private static final int SAMPLE_PALETTE_CAPACITY = SampleArchiveCodec.MAX_PALETTE;
    private static final long SAMPLE_MEMORY_BYTES = 4 * 1024 * 1024L;
    private static final long CHECKPOINT_MEMORY_BYTES = KnowledgeArchiveCodec.MAX_BYTES
            + WorldZoneSession.checkpointMemoryBytes(MAX_ZONES);
    private static final long WORLD_PRIMITIVE_MEMORY_BYTES =
            UI_INGRESS_MEMORY_BYTES + SPATIAL_INDEX_MEMORY_BYTES + SAMPLE_MEMORY_BYTES + CHECKPOINT_MEMORY_BYTES;
    private static final long UI_TICKET_LIFETIME_TICKS = 1200;
    private static final long UI_ISSUE_INTERVAL_TICKS = 2;
    private static final long DELETE_CONFIRMATION_TICKS = 300;

    private record FoundingLocation(ServerLevel level, BlockPos position) {}

    private record FoundingPlacement(ServerPlayer player, Block block, boolean capital) {}

    // Cold bounded adapter metadata; None marks competing placements in the same tick.
    private final Map<FoundingLocation, Option<FoundingPlacement>> foundingPlacements = new LinkedHashMap<>();
    private static final long FOUNDING_PREVIEW_TICKS = 200;
    private final Map<UUID, FoundingPreview> foundingPreviews = new LinkedHashMap<>();
    private static final long PICKUP_CONFIRM_TICKS = 200;
    private static final double PICKUP_REACH_SQUARED = 36.0;
    private final Map<UUID, PendingMarkerPickup> pendingMarkerPickups = new LinkedHashMap<>();

    private record PendingMarkerPickup(ServerPlayer player, UUID token, UUID settlement, Revision revision,
            NamespacedId dimension, BlockPoint anchor, boolean capital, long expires) {}

    private record FoundingPreview(ServerPlayer player, NamespacedId dimension, BlockPoint anchor,
            boolean capital, Cuboid territory, boolean overlaps, InteractionHand hand, ItemStack marker, long expires) {
        boolean holdsMarker() {
            return !marker.isEmpty() && player.getItemInHand(hand) == marker;
        }
    }

    private record ActiveWandSurvey(ServerPlayer player, RealmZoneTargets.Target source) {}

    private record ActiveStorageSurvey(ServerPlayer player, StorageDiscoverySession discovery) {}

    private record CompletedStorageSurvey(ServerPlayer player, StorageDiscoverySession.Completed discovery) {}

    private record WandRefreshContext(ServerPlayer player, NamespacedId dimension, UUID sessionId, boolean hud) {}

    private record UiContext(RealmWandMode mode, NamespacedId type, Option<Cuboid> selectionPreview,
            Option<Cuboid> selectionBounds, Option<SpatialZone> target, Option<Cuboid> draftBounds,
            Option<NamespacedId> draftType, Set<NamespacedId> visibleLayers, boolean deleteConfirmation,
            CornerOrder selectionOrder, CornerOrder draftOrder) {}
    private static final NamespacedId INFRASTRUCTURE = id("infrastructure");
    private static final NamespacedId FUNCTIONAL = id("functional");
    private static final NamespacedId DEFAULT_TYPE = id("roadway");
    private static final Map<NamespacedId, ZoneType> TYPES = Map.of(
            DEFAULT_TYPE, new ZoneType(INFRASTRUCTURE, false),
            id("curb"), new ZoneType(INFRASTRUCTURE, false),
            id("sidewalk"), new ZoneType(INFRASTRUCTURE, false),
            id("residential"), new ZoneType(FUNCTIONAL, true));

    private final RealmOverlayTransport transport;
    private final UiStateTransport<WandUiDelivery> wandUiTransport;
    private RealmLayerVisibility layers;
    private WorldZoneSession session;
    private WorldSettlementSession settlements;
    private WorldSpatialCitizenSession citizens;
    private MinecraftServer activeServer;
    private MemoryBudget activeWorldBudget;
    private RealmSelection selection;
    private RealmSelection editDraft;
    private RealmWandModes modes;
    private RealmZoneTypes selectedTypes;
    private RealmZoneTargets targets;
    private UiRequestGate<WandRefreshContext, UiContext> uiRequests;
    private UiIngress uiIngress;
    private SampleCaptureService sampleCapture;
    private ActiveWandSurvey activeWandSurvey;
    private ActiveStorageSurvey activeStorageSurvey;
    private CompletedStorageSurvey completedStorageSurvey;
    private WorldCheckpoint checkpoint;
    private WandDeleteConfirmation<WandRefreshContext> deleteConfirmations;
    private UiPeerReadiness<ServerGamePacketListenerImpl> uiPeers;
    private UiRefreshQueue<WandRefreshContext> uiRefresh;
    // At most one undelivered result per live ticket scope; owner thread only.
    private UiPendingFeedback<WandRefreshContext> uiFeedback;
    private Option<MinecraftSupplyRegions> supplyRegions = none();
    // Technical byte budget, independent of simulation order quotas.
    private static final long TRANSPORT_SEALING_BYTES = 64L * 1024 * 1024;
    private static final int TRANSPORT_RETIREMENT_INTERVAL_TICKS = 20;
    private MinecraftTransportArchive transportArchive;
    private MinecraftTransportRecoveryLane transportRecovery;
    private MinecraftTransportRetirementLane transportRetirement;
    private io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportRoutes transportRoutes;
    private io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportTransfers transportTransfers;
    private io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing transportSealing;
    private io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders transportOrders;
    private Option<MinecraftFoodRations> foodRations = none();
    private Option<MinecraftFarmRegions> farmRegions = none();
    private Option<MinecraftConstructionStocks> constructionStocks = none();
    private long uiTick;
    private int citizenProjectionCursor;
    private int mealAdmissionPhase;
    private static final int IDLE_OFFER_CAPACITY = 4;
    private CitizenIdleSchedule<PendingIdleStep> idleSteps;
    private record PendingIdleStep(ServerPlayer player, WorldSpatialCitizenSession.ProjectionCandidate candidate,
            BlockPoint anchor, boolean capital, CitizenEntity projection) {}
    private long schoolRosterPrunedDay = -1;
    private static final long LESSON_TICKS = 100;
    private static final int LESSON_NEARBY_LIMIT = 16;
    private static final double LESSON_RADIUS = 4;
    private static final int LESSON_CAPACITY = 32;
    private static final int CLASS_LEARNER_CAPACITY = 3;
    private static final int CLASS_CANDIDATE_LIMIT = 8;
    private static final int LESSONS_PER_SETTLEMENT = 4;
    private static final int LESSON_SEARCHES_PER_PROJECTION = 2;
    private Option<MinecraftStudyAreas> studyAreas = none();
    private Option<MinecraftHomes> completedHomes = none();
    private record ActiveLesson(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, UUID mentor, CitizenPosition.Rest mentorRest,
            UUID learner, CitizenPosition.Rest learnerRest, CitizenSkills.Trade trade,
            long day, long finishes, MinecraftStudyAreas.Entry area) {}
    private CitizenLessonSchedule<ActiveLesson> lessons;
    private int lessonSearchesRemaining;
    // Independent bounded travel reservations; route searches still share the server tick gate.
    private static final int STUDY_VISIT_CAPACITY = 8;
    private static final int STUDY_VISITS_PER_SETTLEMENT = 2;
    private static final class StudyVisit {
        private ActiveLesson offer;
        private boolean mentorTravels;
        private BlockPoint goal;
        private final long startedAt;
        private long routeStartedAt;
        private boolean needsSecondLeg;
        // Kept from initial admission until the second route takes ownership.
        private final BlockPoint pupilGoal;

        StudyVisit(ActiveLesson offer, boolean mentorTravels, BlockPoint goal, long startedAt, BlockPoint pupilGoal) {
            this.offer = offer;
            this.mentorTravels = mentorTravels;
            this.goal = goal;
            this.startedAt = startedAt;
            this.routeStartedAt = startedAt;
            this.pupilGoal = pupilGoal;
            this.needsSecondLeg = pupilGoal != null;
        }

        UUID mover() {
            return mentorTravels ? offer.mentor() : offer.learner();
        }
    }
    private CitizenLessonSchedule<StudyVisit> studyVisits;
    private long lastCitizenPathTick;
    private long lastRailSurveyTick;
    private static final int MAX_RAIL_PREVIEWS = 16;
    private static final long RAIL_PREVIEW_TICKS = 200;
    private final Map<UUID, RailPreview> railPreviews = new LinkedHashMap<>();

    private record RailPreview(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            boolean capital, Cuboid selection, List<BlockPoint> cells, long expires) {}
    private final Map<UUID, ActiveCitizenStep> activeCitizenSteps = new LinkedHashMap<>();
    private final CitizenArrivalFacing citizenArrivalFacing = new CitizenArrivalFacing();
    private final CitizenEntity.FamilyLookup residentFamilyLookup = new CitizenEntity.FamilyLookup() {
        @Override public Option<CitizenFamilySnapshot> read(ServerPlayer viewer, UUID settlement, UUID citizen) {
            return residentFamily(viewer, settlement, citizen);
        }
        @Override public int rationUnits(UUID settlement, UUID citizen) {
            return dailyRationUnits(settlement, citizen);
        }
        @Override public int nutritionDebt(UUID settlement, UUID citizen) {
            if (citizens == null) return -1;
            return foodRations.toOptional().map(ledger -> ledger.get(settlement))
                    .map(receipt -> receipt.knownDebt(citizen, citizens.day())).orElse(-1);
        }
    };
    private final CitizenMotionReservations citizenMotionReservations = new CitizenMotionReservations();
    private final Map<UUID, ActiveCitizenRoute> activeCitizenRoutes = new LinkedHashMap<>();
    private CitizenTravelPlanning recoveryTravel;
    private static final long ROUTE_TIMEOUT_TICKS = 1200;
    private static final long SHELTER_WAIT_TICKS = 2400;
    private static final long SHELTER_BUILD_TICKS = 6000;
    private static final long SHELTER_BUILD_RETRY_TICKS = 10;
    private static final long SHELTER_APPROVAL_RETRY_TICKS = 100;
    private final Map<UUID, HeldShelter> stagedShelters = new LinkedHashMap<>();
    private final Set<UUID> automaticShelterApprovals = new HashSet<>();
    private final io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations bedReservations =
            new io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations(64);

    private record HeldShelter(ServerPlayer player, MinecraftShelterStaging job,
            MemoryReservation memory, BuilderPhase phase, long retryAt,
            java.util.Optional<MinecraftStarterApproval.SavedSelection> selection,
            java.util.Optional<MinecraftShelterPlacementProbe.ScaffoldInstall> installation,
            java.util.Optional<MemoryReservation> approvalMemory,
            java.util.Optional<MinecraftStarterApproval.ConfirmedScaffold> confirmed,
            Option<MinecraftStarterApproval.CompletedScaffold> completed) {
        HeldShelter(ServerPlayer player, MinecraftShelterStaging job, MemoryReservation memory, BuilderPhase phase,
                long retryAt, java.util.Optional<MinecraftStarterApproval.SavedSelection> selection,
                java.util.Optional<MinecraftShelterPlacementProbe.ScaffoldInstall> installation,
                java.util.Optional<MemoryReservation> approvalMemory,
                java.util.Optional<MinecraftStarterApproval.ConfirmedScaffold> confirmed) {
            this(player, job, memory, phase, retryAt, selection, installation, approvalMemory, confirmed, none());
        }
        HeldShelter(ServerPlayer player, MinecraftShelterStaging job, MemoryReservation memory, BuilderPhase phase) {
            this(player, job, memory, phase, 0, java.util.Optional.empty(), java.util.Optional.empty(),
                    java.util.Optional.empty(), java.util.Optional.empty());
        }
        boolean approved() { return phase != BuilderPhase.UNAPPROVED; }
        BlockPoint destination() {
            return switch (phase) {
                case APPROACHING, AT_SCAFFOLD, SAVING_INTENT, INTENT_SAVED, INTENT_FAILED,
                        APPLYING_SCAFFOLD, VERIFYING_SCAFFOLD, MUTATION_STOPPED -> nextScaffold().stance();
                case SAVED, SCAFFOLDS_CONFIRMED, SCAFFOLD_UNAVAILABLE -> confirmed.map(proof ->
                        job.schedule().install().get(proof.installed() - 1).stance()).orElse(job.refuge());
                default -> job.refuge();
            };
        }
        ShelterBuildSite.SupportAction nextScaffold() {
            return job.schedule().install().get(confirmed.map(MinecraftStarterApproval.ConfirmedScaffold::installed)
                    .orElse(0));
        }
        HeldShelter in(BuilderPhase next) {
            return new HeldShelter(player, job, memory, next, 0, selection, installation, approvalMemory, confirmed,
                    completed);
        }
        HeldShelter completedWith(MinecraftStarterApproval.CompletedScaffold proof) {
            return new HeldShelter(player, job, memory, BuilderPhase.HOME_COMPLETE, 0, selection, installation,
                    approvalMemory, confirmed, some(proof));
        }
        HeldShelter retry(long time) {
            return new HeldShelter(player, job, memory, phase, time, selection, installation, approvalMemory, confirmed,
                    completed);
        }
        void closeMemory() {
            try {
                approvalMemory.ifPresent(MemoryReservation::close);
            } finally {
                memory.close();
            }
        }
    }
    private record ApprovalWork(MinecraftStarterApproval approval, MemoryReservation memory) {}
    private record ApprovalResult(MinecraftShelterStaging stage, java.util.Optional<IOException> failure,
            java.util.Optional<MinecraftStarterApproval.SavedSelection> selection) {}
    private record ScaffoldIntentResult(MinecraftShelterStaging stage,
            java.util.Optional<MinecraftShelterPlacementProbe.ScaffoldInstall> installation,
            java.util.Optional<IOException> failure, boolean retryable) {}
    private SingleFlight<ApprovalResult> shelterApprovals;
    private SingleFlight<ScaffoldIntentResult> scaffoldIntents;
    private SingleFlight<ScaffoldSaveResult> scaffoldSaves;
    private record ScaffoldSaveResult(HeldShelter held,
            Option<MinecraftStarterApproval.ConfirmedScaffold> proof) {}
    private record ScaffoldRepair(UUID order, RealmScaffoldClaim.Installation claim, int ordinal) {}
    private record ScaffoldRepairSave(ScaffoldRepair repair, boolean confirmed) {}
    private SingleFlight<ScaffoldRepairSave> scaffoldRepairSaves;
    private ScaffoldRepair scaffoldRepair;
    private static final long SCAFFOLD_SAVE_BYTES = 96L * 1024 * 1024;
    record WorldBudgets(MemoryBudget ordinary, MemoryBudget scaffoldProof) {
        static WorldBudgets create(long ordinaryBytes) {
            return partition(ordinaryBytes, ProcessMemoryBudget.child(Math.addExact(ordinaryBytes, SCAFFOLD_SAVE_BYTES)));
        }

        static WorldBudgets partition(long ordinaryBytes, MemoryBudget parent) {
            return new WorldBudgets(parent.child(ordinaryBytes), parent.child(SCAFFOLD_SAVE_BYTES));
        }
    }

    private MemoryBudget scaffoldSaveBudget;
    // One ordinary private construction worker can hold this runtime at a time.
    // It never adopts a job from records left on disk.
    private static final long TRAIL_TIMEOUT_TICKS = 1000;
    private static final long SHOVEL_STRIKE_TICKS = 4;
    private static final long TRAIL_RETAINED_BYTES = 2048;
    private record TrailTile(TrailStrip.Work work, BlockState before) {}
    private record TrailOrder(ServerPlayer owner, SettlementRegistry.Settlement settlement, BlockPoint marker,
            UUID worker, List<TrailTile> tiles, long expires, MemoryReservation memory) {}
    private record WoodTool(BlockPoint berth, MinecraftWorkTools.Slot axe) {}
    private record WoodSupply(UUID order, BlockPoint rock, BlockPoint bench) {}
    private record WoodOrder(ServerPlayer owner, SettlementRegistry.Settlement settlement, BlockPoint marker,
            UUID worker, Cuboid grove, StarterWoodSearch.Work work, Option<WoodTool> tool,
            long expires, MemoryReservation memory, boolean followup, WoodSupply supply) {}
    private record WoodRefill(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, Cuboid grove, BlockPoint stock, long expires) {}
    private record WoodRoute(UUID citizen, CitizenRouteTask approach) {}
    private static final class WoodHaul {
        private final WoodOrder order;
        private final List<UUID> looseLogs;
        private final long settleBy;
        private BlockPoint origin;
        private int stored;
        private UUID reservedDrop;
        private BlockPoint pickup;
        private CitizenEntity carrier;
        private boolean returning;
        private net.minecraft.world.phys.Vec3 looseOrigin;
        private BlockPoint berth;

        private WoodHaul(WoodOrder order, List<UUID> looseLogs, long settleBy) {
            this.order = order;
            this.looseLogs = looseLogs;
            this.settleBy = settleBy;
            this.origin = order.work().stance();
        }
    }

    private record StarterCraftOrder(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint stock, BlockPoint berth, UUID worker,
            MinecraftStarterCraft.Plan plan, long expires, MemoryReservation memory) {}

    private enum WorkshopTask { INSTALL, WOODEN_PICKAXE, STONE_PICKAXE, MINE_STONE, BREAD }
    private enum WorkshopPhase { TO_STOCK, TO_SITE, RETURNING }
    private sealed interface WorkshopStock permits WorkbenchMaterial, PickaxeMaterials, StoneMaterials, BreadMaterials {}
    private record BreadMaterials(MinecraftStarterBread.Plan plan) implements WorkshopStock {}
    private record StoneMaterials(MinecraftStarterStone.Order order) implements WorkshopStock {}
    private record WorkbenchMaterial(MinecraftStarterWorkshop.StockSlot slot) implements WorkshopStock {}
    private record PickaxeMaterials(MinecraftStarterTools.Plan plan) implements WorkshopStock {}

    private record StarterWorkshopOrder(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint stock, BlockPoint target, BlockPoint berth, BlockPoint stance, UUID worker,
            WorkshopStock materials, long expires, MemoryReservation memory, UUID supplyOrder, boolean automaticTool) {}
    private record StarterToolFollowup(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint stock, BlockPoint bench, long expires) {}

    private static final long WOOD_SWING_TICKS = 14;
    private static final long WOOD_SETTLE_TICKS = 36;
    private static final long CRAFT_WORK_TICKS = 22;
    private static final long WORKSHOP_PLACE_TICKS = 6;
    private static final long WORKSHOP_TOOL_TICKS = 26;
    private static final int STONE_SWINGS = 3;
    private static final long STONE_SWING_TICKS = 9;
    private static final long WORKSHOP_TOOL_BYTES = 8192;
    private static final long CRAFT_TIMEOUT_TICKS = 600;
    private static final long CRAFT_RETAINED_BYTES = 2048;
    private record FarmSeed(BlockPoint stock, BlockPoint berth, MinecraftStarterSeeding.SeedSlot slot) {}
    private record FarmDelivery(BlockPoint stock, BlockPoint berth, MinecraftFarmCargo.Drop drop) {}
    private record FarmOrder(ServerPlayer owner, SettlementRegistry.Settlement settlement, BlockPoint marker,
            MinecraftFarmRegions.Region field, StarterFarm.Work work, UUID worker, long expires, MemoryReservation memory,
            FarmSeed seed, FarmDelivery delivery) {}
    private record CargoRecovery(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint stock, BlockPoint berth, UUID worker,
            net.minecraft.world.item.ItemStack expected, long expires, MemoryReservation memory) {}
    private CargoRecovery cargoRecovery;
    private static final long MEAL_VISUAL_TICKS = 32;
    private static final class MealVisual {
        long until = -1;
    }
    private record MealVisit(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint stock, BlockPoint berth, UUID worker,
            long day, long expires, MemoryReservation memory, MealVisual visual, MinecraftMealCargo returning,
            CitizenPosition.Rest recipient, UUID pickupBeneficiary) {}
    private final io.github.f000nkkk.livingrealms.core.settlement.CitizenMealVisits<MealVisit> mealVisits =
            new io.github.f000nkkk.livingrealms.core.settlement.CitizenMealVisits<>();
    private boolean mealDebitUncertain;
    private record MealReviewTicket(UUID token, ServerPlayer owner, MinecraftFoodRations.Review review,
            BlockPoint stock, long expires) {}
    private MealReviewTicket mealReviewTicket;
    private FarmOrder farmOrder;
    private long farmStrikeAt;
    private boolean farmFetchingSeed;
    private CitizenEntity farmCarrier;
    private static final long FARM_AUTO_INTERVAL = 100;
    private int farmAutoPhase;
    private boolean farmAutoDispatch;
    private boolean farmAutoJob;
    private boolean bakeryDispatch;
    private MinecraftSupplyRegions.Bakery bakeryJob;
    private StarterCraftOrder starterCraft;
    private long craftFinishedAt;
    private StarterWorkshopOrder starterWorkshop;
    private StarterToolFollowup starterToolFollowup;
    private WorkshopPhase workshopPhase;
    private long workshopPlaceAt;
    private int workshopStoneSwings;
    private ServerLevel workshopStoneWorld;
    private int workshopStoneBreaker;
    private CitizenEntity workshopStoneCarrier;
    private int woodStrikes;
    private ServerLevel woodStrikeWorld;
    private int woodStrikeEntity;
    private static final double WOOD_REACH_SQUARED = 2.25;
    private static final double WOOD_FALL_RADIUS_SQUARED = 25.0;
    private WoodHaul woodHaul;
    private static final int GROVE_MAINTENANCE_INTERVAL = 100;
    private static final int GROVE_MAINTENANCE_PHASE = 37;
    private record GrovePlantOrder(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, Cuboid grove, BlockPoint stock, MinecraftStarterReplant.Site site,
            BlockPoint berth, UUID worker, MinecraftStarterReplant.Seed seed,
            long expires, MemoryReservation memory) {}
    private GrovePlantOrder grovePlant;
    private boolean groveFetchingSeed;
    private long groveSurveySweep;
    private long woodSurveySweep;
    private static final long WOOD_RETAINED_BYTES = 2048;
    private WoodOrder wood;
    private WoodRefill woodRefill;
    private long woodStrikeAt;
    private boolean woodFetchingTool;
    private TrailOrder trail;
    private int trailOrdinal;
    private long trailStrikeAt;

    private record StarterReserveOrder(HeldShelter finished, StarterSupplyQuarry quarry, int reserve, long expires) {}
    private StarterReserveOrder starterReserve;
    private long nextStarterReserveCheck;
    private StarterBuild build;
    private SingleFlight<BuildIoResult> buildWrites;
    private SingleFlight<BuildRetreatResult> buildRetreats;
    private record BuildRetreatResult(UUID job, int ordinal, List<BlockPoint> witness) {}
    private MemoryReservation buildWriteReservation;
    private static final class StarterBuild {
        final UUID job;
        final ConstructionSupplyDemand.Scope supplyScope;
        Option<ConstructionSupplyDemand> supply = none();
        long nextSupplyCheck;
        boolean supplyStockObserved;
        long nextQuarryCheck;
        StarterSupplyQuarry quarry;
        final MinecraftStarterApproval.SavedSelection selection;
        final java.util.Optional<MinecraftStarterApproval.ConfirmedScaffold> scaffold;
        final List<RealmScaffoldClaim.Installation> claims;
        final int count;
        long expires;
        final StarterBuildStall stall = new StarterBuildStall();
        int ordinal;
        long retryAt;
        BlockPoint stance;
        BuildRequest pending;
        final StarterBuildStall.WriteGate writeGate = new StarterBuildStall.WriteGate();
        ConstructionRetreatSnapshot retreatSnapshot;
        boolean retreatSubmitted;
        List<BlockPoint> retreatResult;
        final StarterBuildStall.ReturnRoute exit = new StarterBuildStall.ReturnRoute();
        final StarterBuildStall.PlacementApproach workApproach = new StarterBuildStall.PlacementApproach();
        final StarterBuildStall.RepairApproach repairApproach = new StarterBuildStall.RepairApproach();
        final StarterBuildStall.RepairApproach pendingApproach = new StarterBuildStall.RepairApproach();
        boolean walking;
        boolean repairTravel;
        boolean repairOnReturn;
        BlockPoint failedRepairStance;
        boolean editReported;
        boolean storageReported;
        boolean materialReported;

        /** Keep an accepted order alive while its authorized quarry still owes materials. */
        void renewForSupply(long now) {
            expires = StarterBuildStall.extendLease(expires, now, SHELTER_BUILD_TICKS, true);
        }

        void releaseRetreatScan() {
            if (retreatSnapshot != null) {
                if (retreatSubmitted) retreatSnapshot.cancel();
                else retreatSnapshot.close();
                retreatSnapshot = null;
            }
            retreatSubmitted = false;
            retreatResult = null;
        }

        StarterBuild(MinecraftStarterApproval.SavedSelection selection,
                java.util.Optional<MinecraftStarterApproval.ConfirmedScaffold> scaffold, int count, long expires) {
            this.selection = selection;
            this.scaffold = scaffold;
            this.claims = scaffold.map(MinecraftStarterApproval.ConfirmedScaffold::claims).orElseGet(List::of);
            var stage = selection.approval().stage();
            this.job = stage.token();
            var settlement = stage.settlement();
            this.supplyScope = new ConstructionSupplyDemand.Scope(job, settlement.id(), settlement.revision(),
                    settlement.dimension(), stage.stock(), StarterShelterBlueprint.MATERIAL);
            this.count = count;
            this.expires = expires;
        }
    }
    private record BuildRequest(UUID job, int ordinal, BlockPoint stance,
            ShelterWorkReservations.PendingStep step, java.util.Optional<ShelterPlacementIntent> intent,
            List<BlockPoint> retreatWitness, java.util.Optional<ShelterPlacementIntent> superseded) {
        BuildRequest(UUID job, int ordinal, BlockPoint stance, ShelterWorkReservations.PendingStep step,
                java.util.Optional<ShelterPlacementIntent> intent, List<BlockPoint> retreatWitness) {
            this(job, ordinal, stance, step, intent, retreatWitness, java.util.Optional.empty());
        }

        BuildRequest atVerifiedApproach(BlockPoint current, List<BlockPoint> witness) {
            return new BuildRequest(job, ordinal, current, step, intent, List.copyOf(witness), superseded);
        }

        BuildRequest observeInsteadOfDebit(List<BlockPoint> witness) {
            return new BuildRequest(job, ordinal, stance, step, java.util.Optional.empty(), witness,
                    java.util.Optional.of(intent.orElseThrow()));
        }
    }
    private sealed interface BuildIoResult permits BuildWrite, StarterCompletionWrite,
            StarterCleanupPreparation, StarterCleanupConfirmation {}
    private record BuildWrite(BuildRequest request, java.util.Optional<IOException> failure) implements BuildIoResult {}
    private record StarterCompletionWrite(UUID job, Option<MinecraftStarterApproval.CompletedScaffold> proof,
            java.util.Optional<IOException> failure) implements BuildIoResult {}
    private record StarterCleanupPreparation(UUID job, MinecraftStarterApproval.CompletedScaffold original,
            Option<MinecraftStarterApproval.PendingCleanup> pending) implements BuildIoResult {}
    private record StarterCleanupConfirmation(UUID job, MinecraftStarterApproval.CompletedScaffold original,
            Option<MinecraftStarterApproval.CompletedScaffold> confirmed) implements BuildIoResult {}
    private MemoryReservation intentReservation;
    private ApprovalWork pendingShelterApproval;
    private DirectorySync shelterApprovalSync;
    private java.nio.file.Path shelterApprovalRoot;
    private static final long SHELTER_PREVIEW_TICKS = 160;
    private static final int SHELTER_PREVIEW_ATTEMPTS = 512;
    private record PendingShelterPreview(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, boolean capital, Cuboid selection, BlockPoint stock, MaterializedShelter blueprint,
            ShelterMaterialRequirements requirement, ShelterSitePlanning.Scope scope, long expires) {}
    private ShelterSitePlanning shelterPlanning;
    private PendingShelterPreview pendingShelterPreview;
    private ShelterSitePlanning.Scope cancelledShelterPreview;
    private static final long APPROVAL_IO_BUDGET = 160_000;

    private record ActiveCitizenRoute(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, UUID citizen, CitizenRouteTask task, long startedAt, MinecraftHomes.Home home,
            boolean notifyOwner, long retryAt, CitizenWalkWitness witness, boolean provisionalBuild) {
        ActiveCitizenRoute deferredUntil(long tick) {
            return new ActiveCitizenRoute(player, settlement, anchor, citizen, task, startedAt, home, notifyOwner, tick, null, provisionalBuild);
        }

        ActiveCitizenRoute withWitness(CitizenWalkWitness path) {
            return new ActiveCitizenRoute(player, settlement, anchor, citizen, task, startedAt, home, notifyOwner, retryAt, path, provisionalBuild);
        }
    }

    /** Bounded transient motion with a corridor lease; owner thread only. */
    private record ActiveCitizenStep(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, UUID citizen, CitizenEntity projection, CitizenStepMotion motion, int tick,
            CitizenMotionReservations.Lease lease, boolean idle, boolean passiveLife) {}
    private long uiDeliverySequence;
    private long lastShelterRouteCheck = Long.MIN_VALUE;
    private RealmOverlayRenderer overlay;
    private ZoneAutosave autosave;
    private final ServerDebugConfig debug;
    private final DiagnosticRateLimit diagnostics = new DiagnosticRateLimit();
    // The launcher opts in only when it can account for every loaded protection participant.
    private final boolean privateScaffoldMutationSupported;
    private final MinecraftTransportAuthority transportAuthority;

    public MinecraftRealmZones() {
        this((player, frame) -> false);
    }

    public MinecraftRealmZones(RealmOverlayTransport transport) {
        this(transport, UiStateTransport.disabled());
    }

    public MinecraftRealmZones(RealmOverlayTransport transport, UiStateTransport<WandUiDelivery> wandUiTransport) {
        this(transport, wandUiTransport, ServerDebugConfig.DEFAULT);
    }

    public MinecraftRealmZones(RealmOverlayTransport transport, UiStateTransport<WandUiDelivery> wandUiTransport,
            ServerDebugConfig debug) {
        this(transport, wandUiTransport, debug, false);
    }

    public MinecraftRealmZones(RealmOverlayTransport transport, UiStateTransport<WandUiDelivery> wandUiTransport,
            ServerDebugConfig debug, boolean privateScaffoldMutationSupported) {
        this(transport, wandUiTransport, debug, privateScaffoldMutationSupported, MinecraftTransportAuthority.NONE);
    }

    public MinecraftRealmZones(RealmOverlayTransport transport, UiStateTransport<WandUiDelivery> wandUiTransport,
            ServerDebugConfig debug, boolean privateScaffoldMutationSupported, MinecraftTransportAuthority transportAuthority) {
        this.privateScaffoldMutationSupported = privateScaffoldMutationSupported;
        this.transportAuthority = java.util.Objects.requireNonNull(transportAuthority);
        this.debug = java.util.Objects.requireNonNull(debug);
        this.transport = java.util.Objects.requireNonNull(transport);
        this.wandUiTransport = java.util.Objects.requireNonNull(wandUiTransport);
    }

    public static ServerDebugConfig loadDebugConfig(java.nio.file.Path configDirectory) {
        return ServerDebugConfig.loadOrCreate(configDirectory).unwrapOrElse(failure -> {
            LOGGER.warn("Living Realms diagnostics disabled: cannot read or create {} ({})",
                    ServerDebugConfig.FILE_NAME, failure);
            return ServerDebugConfig.DEFAULT;
        });
    }

    private static NamespacedId id(String path) {
        return new NamespacedId(LivingRealmsCore.MOD_ID, path);
    }

    static NamespacedId dimension(Level level) {
        return NamespacedId.parse(level.dimension().identifier().toString())
                .unwrapOrElse(error -> { throw new IllegalStateException("Invalid server dimension: " + error); });
    }

    public void start(MinecraftServer server) {
        if (debug.messages()) LOGGER.info("Living Realms world session initialization begin");
        if (session != null) {
            throw new IllegalStateException("Zone session already exists");
        }
        var dimensions = new HashMap<NamespacedId, Cuboid>();
        for (var level : server.getAllLevels()) {
            int minY = level.getMinY();
            int maxY = Math.addExact(minY, level.getHeight()) - 1;
            dimensions.put(dimension(level), new Cuboid(new BlockPoint(-WORLD_LIMIT, minY, -WORLD_LIMIT),
                    new BlockPoint(WORLD_LIMIT, maxY, WORLD_LIMIT)));
        }
        var budgets = WorldBudgets.create(WORLD_PRIMITIVE_MEMORY_BYTES
                + StorageDiscoverySession.RESERVED_BYTES + SETTLEMENT_REGISTRY_BYTES
                + SETTLEMENT_CHECKPOINT_BYTES + WorldSpatialCitizenSession.RUNTIME_MEMORY_BYTES
                + WorldSpatialCitizenSession.runtimeCheckpointMemoryBytes() + CitizenPathSearch.CONSTRUCTION_SCRATCH_BYTES
                + VanillaRailRouteSearch.SCRATCH_BYTES + TRANSPORT_SEALING_BYTES
                + MinecraftTransportRetirementLane.RESERVATION_BYTES);
        var worldBudget = budgets.ordinary();
        var admission = UiIngress.create(MAX_SELECTIONS, worldBudget.child(UI_INGRESS_MEMORY_BYTES));
        if (admission instanceof Err<UiIngress, UiError> failure) {
            throw new IllegalStateException("Cannot initialize Living Realms UI admission: "
                    + failure.error().descriptor().code().value());
        }
        uiIngress = ((Ok<UiIngress, UiError>) admission).value();
        boolean started = false;
        try {
            session = WorldZoneSession.open(server.getWorldPath(LevelResource.ROOT).resolve(ARCHIVE),
                    dimensions, TYPES, MAX_ZONES, MAX_ZONE_VOLUME, worldBudget.child(SPATIAL_INDEX_MEMORY_BYTES));
            settlements = WorldSettlementSession.open(server.getWorldPath(LevelResource.ROOT).resolve(SETTLEMENT_ARCHIVE),
                    dimensions, MAX_SETTLEMENTS, worldBudget.child(SETTLEMENT_REGISTRY_BYTES));
            constructionStocks = MinecraftConstructionStocks.open(server);
            supplyRegions = MinecraftSupplyRegions.open(server);
            foodRations = MinecraftFoodRations.open(server);
            if (foodRations.isNone()) LOGGER.error("Cannot restore food ration receipts; food debit is disabled.");
            farmRegions = MinecraftFarmRegions.open(server);
            if (farmRegions.isNone()) LOGGER.error("Cannot restore farm regions; farm designation is unavailable.");
            if (supplyRegions.isNone()) LOGGER.error("Cannot restore supply regions; demographic supply is unavailable.");
            studyAreas = MinecraftStudyAreas.open(server);
            completedHomes = MinecraftHomes.open(server);
            if (completedHomes.isNone()) LOGGER.error("Cannot restore completed home registry; additional housing capacity is unavailable.");
            if (studyAreas.isNone()) LOGGER.error("Cannot restore study areas; mentorship is disabled until the saved data can be read.");
            citizens = WorldSpatialCitizenSession.openRuntime(server.getWorldPath(LevelResource.ROOT),
                    settlements, worldBudget.child(WorldSpatialCitizenSession.RUNTIME_MEMORY_BYTES), MemoryBackend.HEAP);
            openTransport(server);
            if (transportAuthority instanceof MinecraftPrivateTransportAuthority authority) authority.open(server);
            var knowledgePath = server.getWorldPath(LevelResource.ROOT).resolve(KNOWLEDGE_ARCHIVE);
            var knowledge = SampleCaptureService.open(knowledgePath, session,
                    worldBudget.child(SAMPLE_MEMORY_BYTES), SAMPLE_BLOCKS_PER_TICK);
            if (knowledge instanceof Err(var failure)) {
                throw new IOException("Cannot restore Living Realms knowledge: " + failure);
            }
            sampleCapture = ((Ok<SampleCaptureService, SampleCaptureService.OpenFailure>) knowledge).value();
            selection = new RealmSelection(MAX_SELECTIONS);
            editDraft = new RealmSelection(MAX_SELECTIONS);
            modes = new RealmWandModes(MAX_SELECTIONS);
            targets = new RealmZoneTargets(MAX_SELECTIONS);
            uiRequests = new UiRequestGate<>(MAX_SELECTIONS, UI_TICKET_LIFETIME_TICKS, UI_ISSUE_INTERVAL_TICKS);
            deleteConfirmations = new WandDeleteConfirmation<>(MAX_SELECTIONS, DELETE_CONFIRMATION_TICKS);
            uiPeers = new UiPeerReadiness<>(MAX_SELECTIONS);
            uiRefresh = new UiRefreshQueue<>(MAX_SELECTIONS, UI_ISSUE_INTERVAL_TICKS);
            uiFeedback = new UiPendingFeedback<>(MAX_SELECTIONS);
            uiTick = 0;
            citizenProjectionCursor = 0;
            schoolRosterPrunedDay = -1;
            lessons = new CitizenLessonSchedule<>(worldBudget, LESSON_CAPACITY, LESSONS_PER_SETTLEMENT);
            idleSteps = new CitizenIdleSchedule<>(worldBudget, IDLE_OFFER_CAPACITY);
            studyVisits = new CitizenLessonSchedule<>(worldBudget, STUDY_VISIT_CAPACITY, STUDY_VISITS_PER_SETTLEMENT);
            lessonSearchesRemaining = 0;
            lastCitizenPathTick = -1;
            lastRailSurveyTick = -1;
            uiDeliverySequence = 0;
            lastShelterRouteCheck = Long.MIN_VALUE;
            selectedTypes = new RealmZoneTypes(MAX_SELECTIONS, TYPES.keySet(), DEFAULT_TYPE);
            layers = new RealmLayerVisibility(MAX_SELECTIONS, TYPES.values().stream()
                    .map(ZoneType::layer).collect(java.util.stream.Collectors.toUnmodifiableSet()));
            overlay = new RealmOverlayRenderer(transport);
            var host = io.github.f000nkkk.livingrealms.platform.host.RuntimeHost.current();
            if (transportOrders != null) {
                transportRoutes = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportRoutes(transportOrders);
                transportTransfers = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportTransfers(transportOrders);
                transportRecovery = new MinecraftTransportRecoveryLane(transportOrders);
                transportSealing = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing(
                        transportOrders.limits(), worldBudget.child(TRANSPORT_SEALING_BYTES), host.directorySync(),
                        server.getWorldPath(LevelResource.ROOT));
                transportRetirement = MinecraftSavedDataLane.open(server)
                        .map(lane -> new MinecraftTransportRetirementLane(transportOrders,
                                worldBudget.child(MinecraftTransportRetirementLane.RESERVATION_BYTES),
                                host.directorySync(), lane)).orElse(null);
            }
            if (debug.messages()) {
                var capabilities = io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities.capture();
                LOGGER.info("Living Realms host: {}, arch={}, JVM processors={}, maxHeapBytes={}, vectorModuleResolved={}, productionKernels=scalar",
                        host.name(), capabilities.architecture(), capabilities.availableProcessors(),
                        capabilities.maxHeapBytes(), capabilities.vectorModuleResolved());
            }
            checkpoint = WorldCheckpoint.forSpatial(session, sampleCapture, knowledgePath,
                    worldBudget.child(CHECKPOINT_MEMORY_BYTES + SETTLEMENT_CHECKPOINT_BYTES
                            + WorldSpatialCitizenSession.runtimeCheckpointMemoryBytes()),
                    settlements, citizens, some(host.directorySync()));
            shelterApprovalRoot = server.getWorldPath(LevelResource.ROOT);
            shelterApprovalSync = host.directorySync();
            shelterPlanning = new ShelterSitePlanning();
            shelterApprovals = new SingleFlight<>();
            scaffoldIntents = new SingleFlight<>();
            scaffoldSaves = new SingleFlight<>();
            scaffoldRepairSaves = new SingleFlight<>();
            buildWrites = new SingleFlight<>();
            buildRetreats = new SingleFlight<>();
            recoveryTravel = new CitizenTravelPlanning((resident, failure) -> {
                if (diagnostics.allow(DiagnosticRateLimit.Source.ROUTE)) {
                    LOGGER.warn("Detached route failed for citizen {}", resident, failure);
                }
            });
            autosave = new ZoneAutosave(ZoneAutosave.DEFAULT_INTERVAL_TICKS);
            activeWorldBudget = worldBudget;
            scaffoldSaveBudget = budgets.scaffoldProof();
            activeServer = server;
            started = true;
            if ("true".equalsIgnoreCase(System.getenv(MinecraftBlockTaxonomyAudit.ENABLE_ENV))) {
                try {
                    MinecraftBlockTaxonomyAudit.export(server.getWorldPath(LevelResource.ROOT));
                    if (debug.messages()) LOGGER.info("Living Realms block taxonomy audit exported");
                } catch (IOException failure) {
                    LOGGER.warn("Cannot export Living Realms block taxonomy audit", failure);
                }
            }
            if (debug.messages()) LOGGER.info("Living Realms world session started: zones={}, revision={}",
                    session.zoneCount(), session.revision().value());
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load Living Realms world data", failure);
        } finally {
            if (!started) {
                releaseServerState();
            }
        }
    }

    public void tick(MinecraftServer server) {
        if (selection != null) {
            uiTick++;
            uiIngress.nextTick();
            sampleCapture.nextTick();
            tickSurvey();
            tickFoundingPlacements();
            foundingPreviews.values().removeIf(preview -> !currentUiPlayer(preview.player())
                    || !preview.holdsMarker() || uiTick >= preview.expires()
                    || !dimension(preview.player().level()).equals(preview.dimension()));
            railPreviews.values().removeIf(preview -> !railPreviewLive(preview));
            pendingMarkerPickups.values().removeIf(pending -> !currentUiPlayer(pending.player())
                    || uiTick >= pending.expires() || !dimension(pending.player().level()).equals(pending.dimension()));
            tickShelterPlanning(server);
            tickShelterStaging(server);
            tickShelterApproval();
            tickScaffoldIntent();
            tickScaffoldSave();
            tickScaffoldRepairSave();
            tickBuildRetreat();
            tickBuildWrite();
            tickCitizenMotion(server);
            // Admission gets every fourth tick when enabled; active routes retain the other even ticks.
            if (transportAuthority instanceof MinecraftPrivateTransportAuthority authority && transportOrders != null) {
                authority.maintain(transportOrders, 16);
            }
            tickTransportRecovery(server);
            tickTransportAdmission(server);
            // Share the existing search slot; leave alternating ticks to legacy work.
            if (transportRoutes != null && transportRoutes.tick(uiTick,
                    uiTick % 2 == 0 && lastCitizenPathTick != uiTick)) {
                lastCitizenPathTick = uiTick;
            }
            if (transportTransfers != null) transportTransfers.tick(16);
            if (transportRoutes != null) transportRoutes.dispatchArrivals(16);
            tickCitizenRoute(server);
            tickTrailWork();
            tickWoodWork();
            tickWoodHaul();
            tickGrovePlant();
            tickWoodRefill();
            tickStarterCraft();
            tickStarterWorkshop();
            tickFarmOrder();
            tickCargoRecovery();
            tickMealVisit();
            tickFarmMaintenance(server);
            tickBakery(server);
            tickStarterSupply();
            tickGroveMaintenance(server);
            tickStarterToolFollowup();
            tickMentorship();
            tickCitizenProjection(server);
            maintainBedReservations(server);
            tickIdleCitizenStep(server);
            tickDemography(server);
            tickStorageSurvey();
            uiPeers.retain((id, connection) -> {
                var player = server.getPlayerList().getPlayer(id);
                return player != null && player.connection == connection;
            });
            uiRequests.retain((id, scope) -> liveUiScope(server, id, scope));
            uiRefresh.retain(uiRequests::hasScope);
            deleteConfirmations.retain(uiTick, uiRequests::hasScope);
            uiFeedback.retain(uiRequests::hasScope);
            selection.retain(player -> server.getPlayerList().getPlayer(player) != null);
            editDraft.retain(player -> server.getPlayerList().getPlayer(player) != null);
            modes.retain(player -> server.getPlayerList().getPlayer(player) != null);
            targets.retain(player -> server.getPlayerList().getPlayer(player) != null);
            selectedTypes.retain(player -> server.getPlayerList().getPlayer(player) != null);
            layers.retain(player -> server.getPlayerList().getPlayer(player) != null);
            uiRefresh.drain(uiTick, (id, context) -> {
                if (liveUiScope(server, id, context) && uiRequests.hasScope(id, context)) {
                    var feedback = uiFeedback.peek(id, context);
                    if (wandUiTransport.publish(context.player(), () -> captureUiState(context)
                            .map(state -> new WandUiDelivery(false, context.sessionId(), state, feedback, ++uiDeliverySequence)))) {
                        feedback.inspect(value -> uiFeedback.acknowledge(id, context, value));
                    }
                }
            });
            uiRequests.visitRefreshCandidates(uiTick, (id, published) -> {
                var scope = published.scope();
                if (!uiRefresh.hasPending(id, scope) && !published.context().equals(uiContext(scope))) {
                    uiRefresh.schedule(id, scope, uiTick);
                }
            });
            overlay.tick(server, this);
            if (transportSealing != null) transportSealing.maintain();
            maintainTransportRetirement(server);
            captureTransport();
            if (autosave.tick(checkpoint) instanceof Err(var failure)) {
                if (diagnostics.allow(DiagnosticRateLimit.Source.AUTOSAVE)) {
                    LOGGER.error("Living Realms world checkpoint failed; unsaved changes remain dirty: {}", failure);
                }
            }
        }
    }

    private static boolean liveUiScope(MinecraftServer server, UUID id, WandRefreshContext scope) {
        var player = server.getPlayerList().getPlayer(id);
        return UiPeerReadiness.isCurrent(scope.player(), player) && RealmWandItem.holdingWand(player)
                && dimension(player.level()).equals(scope.dimension());
    }

    /** A queued callback can outlive a disconnected/replaced ServerPlayer before the next retain pass. */
    private boolean currentUiPlayer(ServerPlayer player) {
        return activeServer != null && UiPeerReadiness.isCurrent(player,
                activeServer.getPlayerList().getPlayer(player.getUUID()));
    }

    private void openTransport(MinecraftServer server) {
        transportArchive = MinecraftTransportArchive.open(server).orElse(null);
        if (transportArchive == null) {
            LOGGER.error("Cannot restore transport archive; universal dispatch is disabled.");
            return;
        }
        transportOrders = transportArchive.restore(this::transportRowAuthorized).orElse(null);
        if (transportOrders == null) {
            LOGGER.error("Transport archive membership or quota validation failed; original archive retained.");
        }
    }

    /** Cold authentication only; native marker, stock designation and arrival are checked again at dispatch. */
    private boolean transportRowAuthorized(
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.SavedOrder row) {
        var order = row.order();
        var settlement = settlements.find(order.settlement()).toOptional().orElse(null);
        return settlement != null && settlement.dimension().equals(order.dimension())
                && settlement.territory().contains(order.source())
                && settlement.territory().contains(order.destination())
                && settlements.polityOf(order.settlement()).isSomeAnd(order.kingdom()::equals)
                && (row.worker() == null || citizens.isResident(order.settlement(), row.worker()));
    }

    /**
     * Bounded automatic retirement of persisted RELEASE_CONFIRMED candidates.
     * No native cargo transfer is dispatched here. The logical assignment holds
     * the worker and both endpoints while the detached native save lane runs.
     */
    private void maintainTransportRetirement(MinecraftServer server) {
        if (transportRetirement == null || transportOrders == null) return;
        var outcome = transportRetirement.poll();
        if (outcome.failure().isPresent() && diagnostics.allow(DiagnosticRateLimit.Source.AUTOSAVE)) {
            LOGGER.error("Living Realms transport retirement failed; custody retained",
                    outcome.failure().orElseThrow());
        }
        if (outcome.status() == MinecraftTransportRetirementLane.Status.WAITING
                || uiTick % TRANSPORT_RETIREMENT_INTERVAL_TICKS != 0) return;
        var ticket = transportOrders.nextReleasedCandidate().orElse(null);
        if (ticket == null) return;
        var domain = transportOrders;
        var retirement = MinecraftTransportRetirement.begin(server.getWorldPath(LevelResource.ROOT),
                server.getWorldPath(LevelResource.DATA), SharedConstants.getCurrentVersion().dataVersion().version(),
                domain, ticket, server.registryAccess()).orElse(null);
        if (retirement == null) return;
        var row = retirement.cleanup().released();
        var lease = new MinecraftTransportRetirementLane.SaveLease() {
            private boolean closed;

            @Override public boolean isCurrent() {
                return !closed && activeServer == server && transportOrders == domain
                        && retirement.isCurrent(domain) && transportRowAuthorized(row)
                        && io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo
                                .liveUnclaimed(server, row.order().id());
            }

            @Override public void close() {
                closed = true;
            }
        };
        boolean accepted = false;
        try {
            accepted = transportRetirement.tryStart(retirement, lease);
        } catch (RuntimeException failure) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.AUTOSAVE)) {
                LOGGER.error("Living Realms transport retirement admission failed; custody retained", failure);
            }
        } finally {
            if (!accepted) lease.close();
        }
    }

    /** Server-owned admission. No player presence or diagnostic/experimental switch. */
    private void tickTransportAdmission(MinecraftServer server) {
        if (transportAuthority == MinecraftTransportAuthority.NONE || server != activeServer
                || transportOrders == null || transportRoutes == null || transportTransfers == null
                || transportSealing == null || !transportOrders.hasQueued() || uiTick % 4 != 0
                || lastCitizenPathTick == uiTick || settlements.isDirty() || citizens.isDirty()) return;
        // Count even a refused preflight as consuming the slot. An attempt can run two local searches.
        lastCitizenPathTick = uiTick;
        try {
            if (!citizens.prepareTransportOccupancy()) return;
            MinecraftTransportScheduler.probe(citizens, transportOrders, transportRoutes, transportTransfers,
                    transportSealing, citizenMotionReservations, citizenArrivalFacing,
                    order -> transportScope(server, order),
                    id -> activeCitizenSteps.containsKey(id) || busyForWork(id),
                    activeWorldBudget, this::requestSave, this::transportFailure);
        } catch (RuntimeException failure) {
            transportFailure(failure);
        }
    }

    private void tickTransportRecovery(MinecraftServer server) {
        if (transportRecovery == null || server != activeServer || transportSealing == null
                || transportRoutes == null || transportTransfers == null) return;
        try {
            transportRecovery.poll(8, order -> transportScope(server, order), this::requestSave, this::transportFailure);
            if (uiTick % 20 == 1) transportRecovery.begin(transportSealing,
                    order -> transportScope(server, order), this::transportFailure);
            if (uiTick % 20 == 3) recoverUnstartedTransport(server);
            if (uiTick % 4 == 1 && io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo
                    .recoverColdOrphans(server, transportOrders) > 0) requestSave();
            if (uiTick % 8 != 2 || lastCitizenPathTick == uiTick || settlements.isDirty() || citizens.isDirty()) return;
            if (transportRecovery.resume(citizens, transportRoutes, transportTransfers, transportSealing,
                    citizenMotionReservations, citizenArrivalFacing, order -> transportScope(server, order),
                    activeWorldBudget, this::requestSave, this::transportFailure)) lastCitizenPathTick = uiTick;
        } catch (RuntimeException failure) {
            transportFailure(failure);
        }
    }

    /** One cold reservation rollback per second; no player or loaded projection required. */
    private void recoverUnstartedTransport(MinecraftServer server) {
        var ticket = transportOrders.nextUnstartedCandidate().orElse(null);
        if (ticket == null || !transportRowAuthorized(
                new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.SavedOrder(
                        ticket.order(), ticket.worker(), ticket.phase()))) return;
        if (io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo
                .recoverUnstarted(server, transportOrders, ticket)) requestSave();
    }

    private void transportFailure(RuntimeException failure) {
        if (diagnostics.allow(DiagnosticRateLimit.Source.AUTOSAVE)) {
            LOGGER.error("Living Realms transport admission or execution failed; custody retained", failure);
        }
    }

    private java.util.Optional<MinecraftTransportScheduler.Scope> transportScope(MinecraftServer server,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Order order) {
        if (server != activeServer || !server.isSameThread()) return java.util.Optional.empty();
        var row = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.SavedOrder(
                order, null, io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.QUEUED);
        if (!transportRowAuthorized(row)) return java.util.Optional.empty();
        var settlement = settlements.find(order.settlement()).toOptional().orElseThrow();
        var grant = transportAuthority.authorize(server, order, settlement).orElse(null);
        if (grant == null || !grant.matches(server, order, settlement.founder())) return java.util.Optional.empty();
        var domain = transportOrders;
        java.util.function.BooleanSupplier current = () -> activeServer == server && server.isSameThread()
                && transportOrders == domain && transportRowAuthorized(row)
                && settlements.find(order.settlement()).isSomeAnd(value ->
                        value.founder().equals(settlement.founder()) && value.territory().equals(settlement.territory()))
                && grant.matches(server, order, settlement.founder()) && grant.current().getAsBoolean();
        if (!current.getAsBoolean()) return java.util.Optional.empty();
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                net.minecraft.resources.Identifier.parse(order.resource().toString()));
        var sample = item.getDefaultInstance();
        if (sample.isEmpty()) return java.util.Optional.empty();
        return java.util.Optional.of(new MinecraftTransportScheduler.Scope(grant.level(), settlement.territory(),
                sample, current, grant.cellAllowed(), id -> Set.of()));
    }

    private void captureTransport() {
        if (transportArchive != null && transportOrders != null) transportArchive.capture(transportOrders);
    }

    /** Save event on the server owner: coalesce with any active periodic checkpoint. */
    public void requestSave() {
        captureTransport();
        if (checkpoint != null && checkpoint.requestLatest() instanceof Err(var failure)) {
            LOGGER.error("Living Realms explicit checkpoint failed; unsaved changes remain dirty: {}", failure);
        }
    }

    public void stop() {
        if (session == null) {
            return;
        }
        var budget = activeWorldBudget;
        try {
            if (transportRoutes != null) transportRoutes.close();
            if (transportTransfers != null) transportTransfers.close();
            if (transportRecovery != null) transportRecovery.close();
            if (transportRetirement != null) transportRetirement.close();
            if (transportSealing != null) transportSealing.close();
            // Unconsumed publication holds snapshot as UNCERTAIN, never as retryable work.
            captureTransport();
            checkpoint.finish();
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot save Living Realms world data", failure);
        } finally {
            releaseServerState();
        }
        if (debug.messages()) {
            var snapshot = budget.snapshot();
            LOGGER.info("Living Realms world session stopped: reservedBytes={}, activeReservations={}",
                    snapshot.reservedBytes(), snapshot.activeReservations());
        }
    }

    private void releaseServerState() {
        // Java resource boundary: reverse declaration order, retain suppressed close failures.
        // Partial startup may leave any of these references null; try-with-resources handles that.
        try (var ingress = uiIngress; var world = session; var settlementWorld = settlements; var citizenWorld = citizens;
                var samples = sampleCapture;
                var storage = activeStorageSurvey == null ? null : activeStorageSurvey.discovery();
                var sealing = transportSealing; var retirement = transportRetirement;
                var recovery = transportRecovery; var transfers = transportTransfers; var routes = transportRoutes) {
            // Release storage discovery -> sample capture -> citizens -> settlements -> world session -> LRMS ingress.
        } finally {
            // Never retain a half-closed world or its queues after a failed shutdown.
            foundingPlacements.clear();
            foundingPreviews.clear();
            supplyRegions = none();
            transportSealing = null;
            transportRetirement = null;
            transportRoutes = null;
            transportTransfers = null;
            transportRecovery = null;
            transportOrders = null;
            if (transportAuthority instanceof MinecraftPrivateTransportAuthority authority) authority.clear();
            transportArchive = null;
            foodRations = none();
            mealDebitUncertain = false;
            mealReviewTicket = null;
            mealAdmissionPhase = 0;
            farmRegions = none();
            studyAreas = none();
            completedHomes = none();
            constructionStocks = none();
            railPreviews.clear();
            pendingMarkerPickups.clear();
            citizenProjectionCursor = 0;
            schoolRosterPrunedDay = -1;
            if (idleSteps != null) idleSteps.clear();
            idleSteps = null;
            if (lessons != null) lessons.clear();
            lessons = null;
            if (studyVisits != null) studyVisits.clear();
            studyVisits = null;
            lessonSearchesRemaining = 0;
            for (var step : activeCitizenSteps.values()) {
                citizenMotionReservations.release(step.lease());
            }
            activeCitizenSteps.clear();
            if (recoveryTravel != null) {
                try {
                    recoveryTravel.close();
                } catch (RuntimeException failure) {
                    LOGGER.warn("Cannot drain detached citizen route searches", failure);
                }
                recoveryTravel = null;
            }
            activeCitizenRoutes.clear();
            if (shelterPlanning != null) shelterPlanning.close();
            shelterPlanning = null;
            pendingShelterPreview = null;
            cancelledShelterPreview = null;
            if (shelterApprovals != null) {
                try {
                    shelterApprovals.await();
                } finally {
                    if (pendingShelterApproval != null) pendingShelterApproval.memory().close();
                }
            }
            pendingShelterApproval = null;
            shelterApprovals = null;
            if (scaffoldIntents != null) {
                try {
                    scaffoldIntents.await();
                } finally {
                    if (intentReservation != null) intentReservation.close();
                }
            }
            scaffoldIntents = null;
            if (scaffoldSaves != null) scaffoldSaves.await();
            scaffoldSaves = null;
            if (scaffoldRepairSaves != null) scaffoldRepairSaves.await();
            scaffoldRepairSaves = null;
            scaffoldRepair = null;
            intentReservation = null;
            starterReserve = null;
            if (buildWrites != null) {
                try {
                    buildWrites.await();
                } finally {
                    if (buildWriteReservation != null) buildWriteReservation.close();
                }
            }
            buildWrites = null;
            buildWriteReservation = null;
            if (build != null) build.releaseRetreatScan();
            if (buildRetreats != null) {
                try {
                    buildRetreats.await();
                } catch (RuntimeException failure) {
                    LOGGER.warn("Cannot drain detached retreat search", failure);
                }
            }
            buildRetreats = null;
            build = null;
            if (trail != null) {
                trail.memory().close();
                trail = null;
            }
            woodRefill = null;
            if (wood != null) {
                clearWoodCracks(wood);
                wood.memory().close();
                wood = null;
            }
            if (woodHaul != null) {
                releaseCarriedWood(woodHaul);
                releaseWoodDrops(woodHaul);
                woodHaul.order.memory().close();
                woodHaul = null;
            }
            if (grovePlant != null) {
                grovePlant.memory().close();
                grovePlant = null; // Unconsumed sapling remains in persisted work cargo.
                groveFetchingSeed = false;
            }
            if (starterCraft != null) {
                starterCraft.memory().close();
                starterCraft = null;
            }
            starterToolFollowup = null;
            mealVisits.clear(job -> {
                try { clearMealVisual(job); }
                finally { job.memory().close(); }
            });
            if (cargoRecovery != null) {
                cargoRecovery.memory().close();
                cargoRecovery = null; // Cargo remains in the citizen's persisted inventory.
            }
            if (farmOrder != null) {
                releaseFarmCargo(farmOrder);
                farmOrder.memory().close();
                farmOrder = null;
            }
            farmStrikeAt = 0;
            farmFetchingSeed = false;
            farmAutoPhase = 0;
            farmAutoDispatch = false;
            farmAutoJob = false;
            bakeryDispatch = false;
            bakeryJob = null;
            if (starterWorkshop != null) {
                clearStoneEffects(starterWorkshop);
                starterWorkshop.memory().close();
                starterWorkshop = null;
            }
            shelterApprovalRoot = null;
            shelterApprovalSync = null;
            stagedShelters.values().forEach(HeldShelter::closeMemory);
            stagedShelters.clear();
            automaticShelterApprovals.clear();
            bedReservations.clear();
            citizenArrivalFacing.clear();
            activeServer = null;
            activeWorldBudget = null;
            scaffoldSaveBudget = null;
            session = null;
            settlements = null;
            citizens = null;
            selection = null;
            editDraft = null;
            modes = null;
            targets = null;
            uiRequests = null;
            uiIngress = null;
            sampleCapture = null;
            activeWandSurvey = null;
            activeStorageSurvey = null;
            completedStorageSurvey = null;
            checkpoint = null;
            deleteConfirmations = null;
            uiPeers = null;
            uiRefresh = null;
            uiFeedback = null;
            selectedTypes = null;
            overlay = null;
            autosave = null;
            layers = null;
            uiTick = 0;
            uiDeliverySequence = 0;
            lastShelterRouteCheck = Long.MIN_VALUE;
        }
    }

    /** Player operations and command-backed actions used by the native dialogs. */
    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal(COMMAND)
                .then(Commands.literal("pos1").executes(context -> select(context.getSource(), true)))
                .then(Commands.literal("pos2").executes(context -> select(context.getSource(), false)))
                .then(Commands.literal("clear").executes(context -> clear(context.getSource())))
                .then(Commands.literal("target").executes(context -> describeTarget(context.getSource()))
                        .then(Commands.literal("clear").executes(context -> clearTarget(context.getSource())))
                        .then(Commands.literal("begin").executes(context -> beginEdit(context.getSource())))
                        .then(Commands.literal("cancel").executes(context -> cancelEdit(context.getSource())))
                        .then(Commands.literal("confirm").executes(context -> confirmEdit(context.getSource())))
                        .then(targetAction("refresh", TargetAction.REFRESH))
                        .then(targetAction("request_delete", TargetAction.REQUEST_DELETE))
                        .then(targetAction("delete", TargetAction.DELETE))
                        .then(Commands.literal("type")
                                .executes(context -> draftType(context.getSource()))
                                .then(Commands.argument(TYPE_ARGUMENT, StringArgumentType.greedyString())
                                        .suggests((context, builder) -> {
                                            for (var type : zoneTypes()) {
                                                if (type.toString().startsWith(builder.getRemaining())) {
                                                    builder.suggest(type.toString());
                                                }
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(context -> changeDraftType(context.getSource(),
                                                StringArgumentType.getString(context, TYPE_ARGUMENT))))))
                .then(Commands.literal("create")
                        .executes(context -> createSelected(context.getSource()))
                        .then(Commands.argument(TYPE_ARGUMENT, StringArgumentType.greedyString())
                                .executes(context -> create(context.getSource(),
                                        StringArgumentType.getString(context, TYPE_ARGUMENT)))));
        RealmModeCommands.attach(root, this);
        RealmTypeCommands.attach(root, this);
        RealmLayerCommands.attach(root, this);
        RealmZoneCommands.attachMaterialDemand(root, this);
        RealmZoneCommands.attachStorageDiscovery(root, this);
        root
                .then(Commands.literal("settlement_name").then(Commands.argument(NAME_ARGUMENT, StringArgumentType.greedyString())
                        .executes(context -> renameSettlement(context.getSource().getPlayerOrException(),
                                SettlementRegistry.NameTarget.SETTLEMENT, StringArgumentType.getString(context, NAME_ARGUMENT), none()))))
                .then(Commands.literal("state_name").then(Commands.argument(NAME_ARGUMENT, StringArgumentType.greedyString())
                        .executes(context -> renameSettlement(context.getSource().getPlayerOrException(),
                                SettlementRegistry.NameTarget.POLITY, StringArgumentType.getString(context, NAME_ARGUMENT), none()))))
                .then(Commands.literal(SettlementDialog.PICKUP)
                        .then(Commands.argument(TARGET_ID, StringArgumentType.word())
                                .then(Commands.argument(TARGET_REVISION, LongArgumentType.longArg(0))
                                        .executes(this::beginMarkerPickup))))
                .then(Commands.literal(SettlementDialog.PICKUP_CONFIRM)
                        .then(Commands.argument(TARGET_ID, StringArgumentType.word())
                                .executes(context -> finishMarkerPickup(context, true))))
                .then(Commands.literal(SettlementDialog.PICKUP_CANCEL)
                        .then(Commands.argument(TARGET_ID, StringArgumentType.word())
                                .executes(context -> finishMarkerPickup(context, false))))
                .then(nameEditCommand(SettlementDialog.RENAME_SETTLEMENT, SettlementRegistry.NameTarget.SETTLEMENT))
                .then(nameEditCommand(SettlementDialog.RENAME_POLITY, SettlementRegistry.NameTarget.POLITY))
                .then(autosaveNameCommand(SettlementDialog.AUTOSAVE_SETTLEMENT, SettlementRegistry.NameTarget.SETTLEMENT))
                .then(autosaveNameCommand(SettlementDialog.AUTOSAVE_POLITY, SettlementRegistry.NameTarget.POLITY))
                .then(Commands.literal(SettlementDialog.PREVIEW_SHELTER)
                        .then(Commands.argument(TARGET_ID, StringArgumentType.word())
                                .then(Commands.argument(TARGET_REVISION, LongArgumentType.longArg(0))
                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.SITE))
                                        .then(Commands.literal("vanilla_materials")
                                                .executes(context -> previewStarterShelter(context,
                                                        StarterShelterCheck.VANILLA_MATERIALS)))
                                        .then(Commands.literal("route")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.ROUTE)))
                                        .then(Commands.literal("stage")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.STAGE_BUILDER)))
                                        .then(Commands.literal("build")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.BUILD_HOME)))
                                        .then(Commands.literal("suggest")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.SUGGEST_SITE)))
                                        .then(Commands.literal("development")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.DEVELOPMENT)))
                                        .then(Commands.literal("food_register")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.FOOD_REGISTER))))
                                        .then(Commands.literal("bakery_stop")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.BAKERY_STOP)))
                                        .then(Commands.literal("bakery_set")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .then(Commands.argument(STOCK_SOURCE, StringArgumentType.word())
                                                                .then(Commands.argument("bread_target", IntegerArgumentType.integer(16, 64))
                                                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.BAKERY_SET))))))
                                        .then(Commands.literal("bread_craft")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.BREAD_CRAFT))))
                                        .then(Commands.literal("ration_enable")
                                                .then(Commands.argument(STOCK_SOURCE, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.RATION_ENABLE))))
                                        .then(Commands.literal("farm_auto")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.FARM_AUTO_MENU)))
                                        .then(Commands.literal("farm_auto_stop")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.FARM_AUTO_STOP)))
                                        .then(Commands.literal("farm_auto_set")
                                                .then(Commands.argument("farm_crop", StringArgumentType.word())
                                                        .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                                .then(Commands.argument(STOCK_SOURCE, StringArgumentType.word())
                                                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.FARM_AUTO_SET))))))
                                        .then(Commands.literal("farm_collect")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.FARM_COLLECT)))
                                        .then(Commands.literal("farm_plant")
                                                .then(Commands.argument("farm_crop", StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.FARM_PLANT))))
                                        .then(Commands.literal("farm_harvest")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.FARM_HARVEST)))
                                        .then(Commands.literal("farm_register")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context, StarterShelterCheck.FARM_REGISTER))))
                                        .then(Commands.literal("stage_cancel")
                                                .then(Commands.argument("stage_token", StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.CANCEL_STAGING))))
                                        .then(Commands.literal("stage_approve")
                                                .then(Commands.argument("stage_token", StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.APPROVE_STAGING))))
                                        .then(Commands.literal("trail")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.TRAIL))))
                                        .then(Commands.literal("wood_survey")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.WOOD_SURVEY))))
                                        .then(Commands.literal("wood_harvest")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.WOOD_HARVEST))))
                                        .then(Commands.literal("starter_craft")
                                                .then(Commands.argument(STOCK_SOURCE, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.STARTER_CRAFT))))
                                        .then(Commands.literal("supply_quarry")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.SUPPLY_QUARRY))))
                                        .then(Commands.literal("starter_workshop")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.STARTER_WORKSHOP))))
                                        .then(Commands.literal("starter_pickaxe")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.STARTER_PICKAXE))))
                                        .then(Commands.literal("starter_stone")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.STARTER_STONE))))
                                        .then(Commands.literal("starter_stone_pickaxe")
                                                .then(Commands.argument(TRAIL_SELECTION, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.STARTER_STONE_PICKAXE))))
                                        .then(Commands.literal("barrel")
                                                .executes(context -> previewStarterShelter(context, StarterShelterCheck.BARREL)))
                                        .then(Commands.literal("assign")
                                                .then(Commands.argument(STOCK_SOURCE, StringArgumentType.word())
                                                        .executes(context -> previewStarterShelter(context,
                                                                StarterShelterCheck.ASSIGN_STOCK)))))))
                .then(Commands.literal(SettlementDialog.ROSTER_PAGE)
                        .then(Commands.argument(TARGET_ID, StringArgumentType.word())
                                .then(Commands.argument(PAGE_ARGUMENT, IntegerArgumentType.integer(0))
                                        .executes(this::openSettlementPage))));
        root.then(Commands.literal("meal_cargo")
                .then(Commands.literal("status")
                        .executes(context -> mealCargoStatus(context.getSource().getPlayerOrException(), 0))
                        .then(Commands.argument(PAGE_ARGUMENT, IntegerArgumentType.integer(0, 31))
                                .executes(context -> mealCargoStatus(context.getSource().getPlayerOrException(),
                                        IntegerArgumentType.getInteger(context, PAGE_ARGUMENT)))))
                .then(Commands.literal("review")
                        .then(Commands.argument("carrier", StringArgumentType.word())
                                .executes(context -> reviewMealCargo(context.getSource().getPlayerOrException(),
                                        StringArgumentType.getString(context, "carrier")))))
                .then(Commands.literal("return_orphan")
                        .then(Commands.argument("carrier", StringArgumentType.word())
                                .executes(context -> returnOrphanMealCargo(context.getSource().getPlayerOrException(),
                                        StringArgumentType.getString(context, "carrier")))))
                .then(Commands.literal("confirm")
                        .then(Commands.argument("ticket", StringArgumentType.word())
                                .then(Commands.literal("in_custody")
                                        .executes(context -> reconcileMealCargo(context.getSource().getPlayerOrException(),
                                                StringArgumentType.getString(context, "ticket"), MinecraftFoodRations.Reconciliation.IN_CUSTODY)))
                                .then(Commands.literal("not_in_custody")
                                        .executes(context -> reconcileMealCargo(context.getSource().getPlayerOrException(),
                                                StringArgumentType.getString(context, "ticket"), MinecraftFoodRations.Reconciliation.NOT_IN_CUSTODY))))));
        // Ordinary gameplay order ingress; not a diagnostic or recovery override.
        root.then(Commands.literal("transport")
                .then(Commands.literal("order")
                        .then(Commands.argument("source", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                        .then(Commands.argument("destination", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                        .then(Commands.argument("resource", StringArgumentType.word())
                        .then(Commands.argument("units", IntegerArgumentType.integer(1, 2304))
                                .executes(context -> submitPrivateTransport(context.getSource().getPlayerOrException(),
                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(context, "source"),
                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(context, "destination"),
                                        StringArgumentType.getString(context, "resource"),
                                        IntegerArgumentType.getInteger(context, "units")))))))));
        RealmDiagnosticCommands.attach(root, debug.commands(), MinecraftRealmZones::canUseDiagnostics,
                this::defineDiagnostics);
        dispatcher.register(RealmZoneCommands.attach(root, this));
    }

    /**
     * Explicit initial gameplay order, not a recovery command. Permission is bound
     * to the exact order and both already-loaded, ordinary stock instances.
     * Subsequent dispatch and movement do not depend on the player's position.
     */
    public int submitPrivateTransport(ServerPlayer player, BlockPos source, BlockPos destination,
            String resource, int units) {
        if (!(transportAuthority instanceof MinecraftPrivateTransportAuthority authority)
                || transportOrders == null || !privateScaffoldOwner(player) || !player.mayBuild()
                || player.isSpectator() || units < 1 || units > 2304 || source.equals(destination)) {
            return settlementFeedback(player, "unavailable");
        }
        final net.minecraft.resources.Identifier key;
        try {
            key = net.minecraft.resources.Identifier.parse(resource);
        } catch (RuntimeException invalid) {
            return settlementFeedback(player, "unavailable");
        }
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(key);
        if (item.getDefaultInstance().isEmpty()
                || !key.equals(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item))) {
            return settlementFeedback(player, "unavailable");
        }
        var from = new BlockPoint(source.getX(), source.getY(), source.getZ());
        var to = new BlockPoint(destination.getX(), destination.getY(), destination.getZ());
        return withOwnedFoundingMarker(player, (settlement, marker) -> {
            var kingdom = settlements.polityOf(settlement.id()).toOptional().orElse(null);
            if (kingdom == null || !settlement.territory().contains(from) || !settlement.territory().contains(to)) {
                return settlementFeedback(player, "unavailable");
            }
            var order = new io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Order(
                    UUID.randomUUID(), kingdom, settlement.id(), settlement.dimension(), from, to,
                    new NamespacedId(key.getNamespace(), key.getPath()), units,
                    io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Priority.NORMAL);
            if (!authority.approve(player, settlement, order)) return settlementFeedback(player, "unavailable");
            if (!transportOrders.submit(order)) {
                authority.revoke(order.id());
                return settlementFeedback(player, "busy");
            }
            requestSave();
            player.sendSystemMessage(Component.literal("Transport order queued: " + order.id()));
            return 1;
        });
    }

    private static String describeMealCargo(MinecraftMealCargo held) {
        return "carrier=" + held.carrier() + " beneficiary=" + held.beneficiary()
                + " pickup_day=" + held.pickupDay() + " source=" + held.source().toShortString()
                + " portions=" + held.portions();
    }

    private int mealCargoStatus(ServerPlayer player, int page) {
        if (!privateScaffoldOwner(player)) return settlementFeedback(player, "unavailable");
        return withOwnedFoundingMarker(player, (settlement, marker) -> {
            var ledger = foodRations.toOptional().orElse(null);
            if (ledger == null) return settlementFeedback(player, "unavailable");
            var rows = ledger.cargoSnapshot().stream().filter(held -> held.settlement().equals(settlement.id()))
                    .sorted(java.util.Comparator.comparing(MinecraftMealCargo::carrier)).toList();
            player.sendSystemMessage(Component.literal("Meal cargo: " + rows.size() + " records, page " + page
                    + " (zero-based, 8 per page)."));
            for (var held : rows.stream().skip((long) page * 8).limit(8).toList()) {
                var review = ledger.review(held.carrier());
                var status = review == null ? "confirmed/in-flight" : "uncertain " + review.uncertainty();
                player.sendSystemMessage(Component.literal(status + " " + describeMealCargo(held)
                        + " resident=" + citizens.isResident(settlement.id(), held.carrier())));
            }
            return 1;
        });
    }

    /** Explicit owner recovery, never a remote or automatic transfer for an unloaded resident. */
    private int returnOrphanMealCargo(ServerPlayer player, String carrier) {
        if (!privateScaffoldOwner(player)) return settlementFeedback(player, "unavailable");
        final UUID id;
        try { id = UUID.fromString(carrier); }
        catch (IllegalArgumentException invalid) { return settlementFeedback(player, "unavailable"); }
        return withOwnedFoundingMarker(player, (settlement, marker) -> {
            var ledger = foodRations.toOptional().orElse(null);
            var receipt = authorizedMealStock(player, settlement, marker);
            var held = ledger == null ? null : ledger.visibleCargo(id, settlement.id());
            if (held == null || receipt == null || citizens.isDirty() || settlements.isDirty()
                    || citizens.isResident(settlement.id(), id) || mealVisits.busy(id)
                    || activeCitizenRoutes.containsKey(id) || activeCitizenSteps.containsKey(id)
                    || !withinPickupReach(player, receipt.point()))
                return settlementFeedback(player, "unavailable");
            var barrel = new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(receipt.point());
            if (barrel == null) return settlementFeedback(player, "unavailable");
            try {
                if (!ledger.returnToStock(receipt, held, barrel)) {
                    player.sendSystemMessage(Component.literal("Orphan meal return refused: stock changed or full. Cargo retained."));
                    return 0;
                }
                ledger.queueSave(activeServer);
                LOGGER.info("Owner {} returned confirmed orphan meal cargo: {}", player.getUUID(), describeMealCargo(held));
                player.sendSystemMessage(Component.literal("Orphan meal returned to stock; no nutrition credited."));
                return 1;
            } catch (RuntimeException error) {
                ledger.queueSave(activeServer);
                LOGGER.error("Cannot confirm orphan meal return", error);
                player.sendSystemMessage(Component.literal("Orphan meal return failed; inspect cargo status before retrying."));
                return 0;
            }
        });
    }

    private int reviewMealCargo(ServerPlayer player, String carrier) {
        if (!privateScaffoldOwner(player)) return settlementFeedback(player, "unavailable");
        mealReviewTicket = null;
        final UUID id;
        try { id = UUID.fromString(carrier); }
        catch (IllegalArgumentException invalid) { return settlementFeedback(player, "unavailable"); }
        return withOwnedFoundingMarker(player, (settlement, marker) -> {
            var ledger = foodRations.toOptional().orElse(null);
            var receipt = authorizedMealStock(player, settlement, marker);
            var review = ledger == null ? null : ledger.review(id);
            if (receipt == null || review == null || !review.held().settlement().equals(settlement.id())
                    || new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(receipt.point()) == null)
                return settlementFeedback(player, "unavailable");
            var token = UUID.randomUUID();
            mealReviewTicket = new MealReviewTicket(token, player, review, receipt.point(), uiTick + 1200);
            player.sendSystemMessage(Component.literal("Uncertain " + review.uncertainty() + ": " + describeMealCargo(review.held())));
            player.sendSystemMessage(Component.literal("Current stock=" + receipt.stock().toShortString()
                    + ". Verify actual inventory and pickup/return history manually; this is not proof of the outcome."));
            player.sendSystemMessage(Component.literal("If all listed food is still in custody: /realm meal_cargo confirm " + token + " in_custody"));
            player.sendSystemMessage(Component.literal("If none of it is still in custody: /realm meal_cargo confirm " + token + " not_in_custody"));
            player.sendSystemMessage(Component.literal("For a partial or unknown outcome do not confirm. Ticket expires in 1200 ticks; no items or nutrition will be changed."));
            return 1;
        });
    }

    private int reconcileMealCargo(ServerPlayer player, String token, MinecraftFoodRations.Reconciliation decision) {
        if (!privateScaffoldOwner(player)) return settlementFeedback(player, "unavailable");
        var ticket = mealReviewTicket;
        if (ticket == null || ticket.owner() != player || !ticket.token().toString().equals(token)
                || uiTick >= ticket.expires()) return settlementFeedback(player, "unavailable");
        mealReviewTicket = null; // One-use, even when revalidation refuses.
        return withOwnedFoundingMarker(player, (settlement, marker) -> {
            var ledger = foodRations.toOptional().orElse(null);
            var receipt = authorizedMealStock(player, settlement, marker);
            if (ledger == null || receipt == null || !ticket.stock().equals(receipt.point())
                    || !ticket.review().held().settlement().equals(settlement.id())
                    || new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(receipt.point()) == null
                    || !ledger.reconcile(ticket.review(), decision)) return settlementFeedback(player, "unavailable");
            ledger.queueSave(activeServer);
            LOGGER.warn("Owner {} reconciled uncertain meal {} as {}: {}", player.getUUID(),
                    ticket.review().uncertainty(), decision, describeMealCargo(ticket.review().held()));
            player.sendSystemMessage(Component.literal("Meal custody reconciled as " + decision
                    + ". No stock contents or nutrition changed."));
            return 1;
        });
    }

    private void defineDiagnostics(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("settlement")
                        .then(Commands.literal("inspect")
                                .executes(context -> inspectSettlement(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("repair_crew")
                                .executes(context -> repairInitialCrew(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("place_crew")
                                .executes(context -> placeSettlementCrew(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("project_crew")
                                .executes(context -> projectSettlementCrew(context.getSource().getPlayerOrException(), 0))
                                .then(Commands.argument(PAGE_ARGUMENT, IntegerArgumentType.integer(0))
                                        .executes(context -> projectSettlementCrew(context.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(context, PAGE_ARGUMENT))))))
                .then(Commands.literal("stock")
                        .then(Commands.literal("register")
                                .executes(context -> registerSupply(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("clear")
                                .executes(context -> clearSupply(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("status")
                                .executes(context -> supplyStatus(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("education")
                        .then(Commands.literal("register")
                                .executes(context -> registerStudyArea(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("clear")
                                .executes(context -> clearStudyArea(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("status")
                                .executes(context -> studyAreaStatus(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("configure")
                                .then(Commands.argument("subject", StringArgumentType.word())
                                        .then(Commands.argument("opens", IntegerArgumentType.integer(0, CitizenSchoolPolicy.DAY_TICKS - 1))
                                                .then(Commands.argument("closes", IntegerArgumentType.integer(0, CitizenSchoolPolicy.DAY_TICKS - 1))
                                                        .executes(context -> configureStudyArea(context.getSource().getPlayerOrException(),
                                                                StringArgumentType.getString(context, "subject"),
                                                                IntegerArgumentType.getInteger(context, "opens"),
                                                                IntegerArgumentType.getInteger(context, "closes")))))))
                        .then(Commands.literal("teacher")
                                .then(Commands.argument("teacher_id", StringArgumentType.word())
                                        .executes(context -> assignSchoolTeacher(context.getSource().getPlayerOrException(),
                                                StringArgumentType.getString(context, "teacher_id")))))
                        .then(Commands.literal("enroll")
                                .then(Commands.argument("pupil_id", StringArgumentType.word())
                                        .executes(context -> changeSchoolRoster(context.getSource().getPlayerOrException(),
                                                StringArgumentType.getString(context, "pupil_id"), true))))
                        .then(Commands.literal("unenroll")
                                .then(Commands.argument("pupil_id", StringArgumentType.word())
                                        .executes(context -> changeSchoolRoster(context.getSource().getPlayerOrException(),
                                                StringArgumentType.getString(context, "pupil_id"), false))))
                        .then(Commands.literal("open_enrollment")
                                .executes(context -> changeSchoolRoster(context.getSource().getPlayerOrException(), null, false)))
                        .then(Commands.literal("auto_enrollment")
                                .executes(context -> configureManagedEnrollment(context.getSource().getPlayerOrException(), true)))
                        .then(Commands.literal("manual_enrollment")
                                .executes(context -> configureManagedEnrollment(context.getSource().getPlayerOrException(), false)))
                        .then(Commands.literal("profile")
                                .then(Commands.argument("citizen_id", StringArgumentType.word())
                                        .executes(context -> educationProfile(context.getSource().getPlayerOrException(),
                                                StringArgumentType.getString(context, "citizen_id"))))))
                .then(Commands.literal("rail").then(Commands.literal("survey")
                        .executes(context -> surveyRail(context.getSource().getPlayerOrException()))))
                .then(Commands.literal("navigation")
                        .then(Commands.literal("dispatch")
                                .executes(context -> dispatchCitizen(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("cancel")
                                .executes(context -> cancelCitizenRoute(context.getSource().getPlayerOrException())))
                        .then(Commands.literal("walk")
                                .then(Commands.argument(PAGE_ARGUMENT, IntegerArgumentType.integer(0))
                                        .executes(context -> startCitizenRoute(context.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(context, PAGE_ARGUMENT)))))
                        .then(Commands.literal("route")
                                .then(Commands.argument(PAGE_ARGUMENT, IntegerArgumentType.integer(0))
                                        .executes(context -> inspectCitizenRoute(context.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(context, PAGE_ARGUMENT), false))))
                        .then(Commands.literal("step")
                                .then(Commands.argument(PAGE_ARGUMENT, IntegerArgumentType.integer(0))
                                        .executes(context -> inspectCitizenRoute(context.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(context, PAGE_ARGUMENT), true))))
                        .then(Commands.literal("experimental").requires(source -> ExperimentalFeatures.enabled())
                                .then(diagnosticDestination("probe_step", this::rehearseCitizenStep))
                                .then(diagnosticDestination("probe_route", this::rehearseCitizenRoute))
                                .then(diagnosticDestination("walk_step", this::moveCitizenTerrainStep))));
    }

    @FunctionalInterface
    private interface DiagnosticDestination {
        int apply(ServerPlayer player, int page, BlockPos destination);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> diagnosticDestination(
            String name, DiagnosticDestination handler) {
        String destination = "destination";
        return Commands.literal(name).then(Commands.argument(PAGE_ARGUMENT, IntegerArgumentType.integer(0))
                .then(Commands.argument(destination, BlockPosArgument.blockPos())
                        .executes(context -> handler.apply(context.getSource().getPlayerOrException(),
                                IntegerArgumentType.getInteger(context, PAGE_ARGUMENT),
                                BlockPosArgument.getBlockPos(context, destination)))));
    }

    private static boolean canUseDiagnostics(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    boolean isAvailable() {
        return session != null && selection != null;
    }

    RealmWandMode mode(ServerPlayer player) {
        return modes.get(player.getUUID());
    }

    boolean setMode(ServerPlayer player, RealmWandMode mode) {
        deleteConfirmations.cancel(player.getUUID());
        uiRequests.invalidate(player.getUUID());
        uiRequests.scope(player.getUUID()).inspect(scope -> uiRefresh.schedule(player.getUUID(), scope, uiTick));
        return modes.set(player.getUUID(), mode);
    }

    void cycleMode(ServerPlayer player) {
        if (!isAvailable()) {
            player.sendSystemMessage(Component.translatable("message.livingrealms.realm.unavailable"));
            return;
        }
        var next = mode(player).next();
        if (!setMode(player, next)) {
            player.sendSystemMessage(Component.translatable("message.livingrealms.realm.mode_capacity"));
            return;
        }
        player.sendSystemMessage(Component.translatable("message.livingrealms.realm.mode_current",
                RealmModeCommands.label(next)));
    }

    Set<NamespacedId> zoneTypes() {
        return TYPES.keySet();
    }

    NamespacedId selectedType(ServerPlayer player) {
        return selectedTypes.get(player.getUUID());
    }

    boolean setSelectedType(ServerPlayer player, NamespacedId type) {
        return selectedTypes.set(player.getUUID(), type);
    }

    /**
     * Trusted server action boundary. The caller must consume a current UI ticket before entry.
     * The world service owns successful samples; only immutable provenance is returned.
     * Called only after a live UI action ticket has been consumed.
     */
    Result<SpatialZone, SampleCaptureService.Failure> captureSample(ServerPlayer player,
            RealmZoneTargets.Target expected) {
        if (!isAvailable() || !RealmWandItem.holdingWand(player)
                || !overlayTarget(player).isSomeAnd(expected::equals)) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    new SampleCaptureService.CaptureFailure(SampleCaptureGate.AdmissionError.NOT_FOUND));
        }
        return sampleCapture.capture(access(player), expected, zone -> isLayerVisible(player, zone),
                new MinecraftSampleReader(player.level(), SAMPLE_PALETTE_CAPACITY));
    }

    /** Read-only diagnostic command: authenticated player, selected source and destination. */
    Result<SampleCaptureService.Preview, SampleCaptureService.PreviewFailure> previewSample(
            ServerPlayer player, SampleRepeat.Axis axis, int length) {
        if (!isAvailable() || !currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || !(overlayTarget(player) instanceof Some<RealmZoneTargets.Target>(var target))) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE);
        }
        var level = player.level();
        if (!(selectionBounds(player) instanceof Some<Cuboid>(var bounds))
                || !WandCoordinateLimits.allows(bounds, level.getMinY(),
                        Math.addExact(level.getMinY(), level.getHeight()) - 1)) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    SampleCaptureService.PreviewAdmission.DESTINATION_UNAVAILABLE);
        }
        return sampleCapture.preview(player.getUUID(), dimension(level), target,
                zone -> isLayerVisible(player, zone), bounds, axis, length);
    }

    Result<SampleCaptureService.Survey, SampleCaptureService.PreviewFailure> surveySample(
            ServerPlayer player, UUID destination, Revision revision, SampleRepeat.Axis axis, int length, int start) {
        if (!isAvailable() || !currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || !(overlayTarget(player) instanceof Some<RealmZoneTargets.Target>(var target))) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE);
        }
        var level = player.level();
        return sampleCapture.survey(player.getUUID(), dimension(level), target,
                new RealmZoneTargets.Target(destination, dimension(level), revision),
                zone -> isLayerVisible(player, zone), axis, length, start,
                new MinecraftSampleReader(level, SAMPLE_PALETTE_CAPACITY), MinecraftSampleReader::isVanillaAir);
    }

    Result<SampleCaptureService.Survey, SampleCaptureService.PreviewFailure> beginSurvey(
            ServerPlayer player, UUID destination, Revision revision, SampleRepeat.Axis axis, int length) {
        if (!isAvailable() || !currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || !(overlayTarget(player) instanceof Some<RealmZoneTargets.Target>(var source))) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE);
        }
        var world = dimension(player.level());
        return sampleCapture.beginSurvey(player.getUUID(), world, source,
                new RealmZoneTargets.Target(destination, world, revision), zone -> isLayerVisible(player, zone), axis, length)
                .inspect(value -> activeWandSurvey = new ActiveWandSurvey(player, source));
    }

    Result<SampleCaptureService.CompletedSurvey, SampleCaptureService.PreviewFailure> completedSurvey(ServerPlayer player) {
        return completedPublication(player).map(SampleCaptureService.CompletedPublication::survey);
    }

    Result<SampleCaptureService.CompletedPublication, SampleCaptureService.PreviewFailure> completedPublication(ServerPlayer player) {
        if (!isAvailable() || !currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || !(overlayTarget(player) instanceof Some<RealmZoneTargets.Target>(var source))) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE);
        }
        return sampleCapture.completedPublication(player.getUUID(), dimension(player.level()), source,
                zone -> isLayerVisible(player, zone));
    }

    /** Trusted server entry only; future UI must authenticate and admit its request separately. */
    Result<List<PlacementMaterialDemand.ItemCount>, SampleCaptureService.MaterialFailure> completedMaterialDemand(
            ServerPlayer player, UUID surveyId) {
        if (!isAvailable() || !currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || mode(player) != RealmWandMode.VIEW
                || !(overlayTarget(player) instanceof Some<RealmZoneTargets.Target>(var source))) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err(
                    new SampleCaptureService.MaterialSurveyRejected(SampleCaptureService.PreviewAdmission.SOURCE_UNAVAILABLE));
        }
        return sampleCapture.completedMaterialDemand(player.getUUID(), dimension(player.level()), source,
                zone -> isLayerVisible(player, zone), surveyId, MinecraftPlacementMaterials::resolve);
    }

    /** Read-only survey request, after independent loader-origin authentication. */
    Option<SurveyPageDelivery> surveyPage(ServerPlayer player, SurveyPageRequest request) {
        if (!isAvailable() || !currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || mode(player) != RealmWandMode.VIEW) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        var id = player.getUUID();
        if (!uiPeers.ready(id, player.connection) || !uiIngress.admit(id)) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        var world = dimension(player.level());
        var current = uiRequests.scope(id).filter(scope ->
                scope.player() == player && scope.hud() && scope.dimension().equals(world)).map(WandRefreshContext::sessionId);
        return SurveyPageRequestGate.read(request, current, () ->
                overlayTarget(player).andThen(source -> sampleCapture.completedPage(id, world, source,
                        zone -> isLayerVisible(player, zone), request.surveyId(), request.start(),
                        SampleCaptureService.SURVEY_PAGE_LIMIT).ok()
                        .map(page -> SurveyPageDelivery.from(request.session(), page))));
    }

    boolean cancelSurvey(ServerPlayer player) {
        if (!isAvailable() || !currentUiPlayer(player) || activeWandSurvey == null
                || activeWandSurvey.player() != player) {
            return false;
        }
        return retireSurvey();
    }

    private boolean retireSurvey() {
        var active = activeWandSurvey;
        try {
            return sampleCapture.cancelSurvey(active.player().getUUID(), active.source().dimension());
        } finally {
            activeWandSurvey = null;
        }
    }

    private void tickSurvey() {
        if (activeWandSurvey == null) {
            return;
        }
        var active = activeWandSurvey;
        var player = active.player();
        if (!currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || !dimension(player.level()).equals(active.source().dimension())
                || !overlayTarget(player).isSomeAnd(active.source()::equals)) {
            retireSurvey();
            return;
        }
        var result = sampleCapture.advanceSurvey(player.getUUID(), active.source().dimension(),
                zone -> isLayerVisible(player, zone), new MinecraftSampleReader(player.level(), SAMPLE_PALETTE_CAPACITY),
                MinecraftSampleReader::isVanillaAir);
        result.inspect(survey -> {
            if (survey.observation().next() == survey.total()) {
                activeWandSurvey = null;
                player.sendSystemMessage(RealmZoneCommands.surveySummary(survey));
            }
        }).inspectErr(error -> {
            if (error != SampleCaptureService.PreviewAdmission.TICK_CAPACITY) {
                activeWandSurvey = null;
                player.sendSystemMessage(Component.translatable("message.livingrealms.realm.preview_sample_rejected",
                        error.toString()));
            }
        });
    }

    private static final String SETTLEMENT_MESSAGE = "message.livingrealms.realm.settlement_";

    /**
     * Server-side cancellation policy shared by all loader player-break events.
     * Registered markers may be mined by their authenticated founder only.
     * Mining does not dismantle the settlement or mutate its registry.
     * Other blocks retain vanilla and other mods' existing decisions.
     */
    public boolean allowFoundingBlockBreak(LevelAccessor level, Player player, BlockPos position, BlockState state) {
        boolean authenticated = player instanceof ServerPlayer serverPlayer
                && currentUiPlayer(serverPlayer) && serverPlayer.level() == level
                && !serverPlayer.isSpectator() && serverPlayer.mayBuild();
        Option<UUID> actor = authenticated ? some(player.getUUID()) : none();
        if (allowFoundingBlockRemoval(level, position, state, actor)) {
            return true;
        }
        if (player instanceof ServerPlayer serverPlayer && currentUiPlayer(serverPlayer)) {
            settlementFeedback(serverPlayer, "marker_protected");
        }
        return false;
    }

    /** Environmental destruction has no authenticated owner. */
    public boolean allowFoundingBlockRemoval(LevelAccessor level, BlockPos position, BlockState state) {
        return allowFoundingBlockRemoval(level, position, state, none());
    }

    private boolean allowFoundingBlockRemoval(LevelAccessor level, BlockPos position, BlockState state,
            Option<UUID> actor) {
        if (!(level instanceof ServerLevel serverLevel) || activeServer == null
                || serverLevel.getServer() != activeServer || !activeServer.isSameThread() || settlements == null
                || state == null || !FoundingBlocks.isMarker(state.getBlock())) {
            return true;
        }
        var anchor = new BlockPoint(position.getX(), position.getY(), position.getZ());
        var removal = settlements.markerRemoval(dimension(serverLevel), anchor, actor);
        if (removal != MarkerRemoval.UNREGISTERED) {
            return false; // Registered anchors are picked up through the explicit owner confirmation.
        }
        // An attempted removal invalidates any queued founding at this location,
        // even if a subsequent vanilla or loader check prevents destruction.
        var location = new FoundingLocation(serverLevel, position);
        if (foundingPlacements.containsKey(location)) {
            foundingPlacements.put(location, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none());
        }
        return true;
    }

    /** First interaction previews; crouch and interact at the exact same anchor to confirm. */
    public boolean allowFoundingBlockPlacement(ServerPlayer player, Level level, BlockPos position,
            InteractionHand hand, boolean capital) {
        if (!(level instanceof ServerLevel serverLevel) || activeServer == null
                || serverLevel.getServer() != activeServer || settlements == null || citizens == null
                || !isAvailable() || !activeServer.isSameThread() || !currentUiPlayer(player)
                || player.level() != serverLevel || player.isSpectator() || !player.mayBuild()) {
            settlementFeedback(player, "unavailable");
            return false;
        }
        var anchor = new BlockPoint(position.getX(), position.getY(), position.getZ());
        var world = dimension(serverLevel);
        if (settlements.markerAt(world, anchor).isSome()) {
            if (settlements.markerPlacementAllowed(world, anchor, player.getUUID(), capital)) {
                return true; // Restoring an existing registered marker is not new founding.
            }
            return rejectFoundingPreview(player, "marker_restore_denied");
        }
        if (!serverLevel.mayInteract(player, position)) {
            return rejectFoundingPreview(player, "preview_protected");
        }
        if (!serverLevel.getWorldBorder().isWithinBounds(position)) {
            return rejectFoundingPreview(player, "preview_bounds");
        }
        if (settlements.count() >= MAX_SETTLEMENTS) {
            return rejectFoundingPreview(player, "preview_settlement_capacity");
        }
        if (citizens.availableAdmissionSlots() < CitizenWorldContracts.INITIAL_CREW) {
            return rejectFoundingPreview(player, "preview_population_capacity");
        }
        var result = settlements.previewFounding(player.getUUID(), world, anchor, capital);
        boolean overlaps = result.isErrAnd(error -> error == ZoneMutationError.OVERLAP);
        if (result.isErr() && !overlaps) {
            return rejectFoundingPreview(player, switch (result.err().toOptional().orElseThrow()) {
                case FORBIDDEN -> "preview_existing_capital";
                case NOT_FOUND -> "preview_needs_capital";
                case OUT_OF_BOUNDS -> "preview_bounds";
                case UNKNOWN_DIMENSION -> "preview_dimension";
                default -> "preview_unavailable";
            });
        }
        var bounds = (overlaps ? settlements.foundingBounds(world, anchor) : result)
                .ok().toOptional().orElseThrow();
        var min = bounds.min();
        var max = bounds.max();
        if (!serverLevel.getWorldBorder().isWithinBounds(new BlockPos(min.x(), anchor.y(), min.z()))
                || !serverLevel.getWorldBorder().isWithinBounds(new BlockPos(max.x(), anchor.y(), max.z()))) {
            return rejectFoundingPreview(player, "preview_bounds");
        }
        if (!overlaps) {
            var positions = CitizenSpawnSearch.surveyFounding(bounds, anchor, CitizenWorldContracts.INITIAL_CREW,
                    citizenSpawnReader(player, anchor)).ok().toOptional().orElse(null);
            if (positions == null || positions.candidates().size() != CitizenWorldContracts.INITIAL_CREW) {
                return rejectFoundingPreview(player, positions != null && positions.incomplete()
                        ? "preview_crew_unavailable" : "preview_crew_terrain");
            }
        }
        var previous = foundingPreviews.get(player.getUUID());
        if (!overlaps && player.isShiftKeyDown() && previous != null && !previous.overlaps()
                && previous.player() == player && previous.hand() == hand && previous.holdsMarker()
                && previous.dimension().equals(world) && previous.anchor().equals(anchor)
                && previous.capital() == capital && previous.territory().equals(bounds)
                && uiTick < previous.expires()) {
            if (foundingPlacements.size() >= MAX_FOUNDING_PLACEMENTS) {
                settlementFeedback(player, "busy");
                return false;
            }
            // Consume the preview only once vanilla actually places the marker.
            return true;
        }
        if (previous == null && foundingPreviews.size() >= MAX_FOUNDING_PLACEMENTS) {
            settlementFeedback(player, "busy");
            return false;
        }
        var preview = new FoundingPreview(player, world, anchor, capital, bounds, overlaps,
                hand, player.getItemInHand(hand), uiTick + FOUNDING_PREVIEW_TICKS);
        var outline = foundingOutline(preview);
        if (!overlay.sendFounding(player, outline)) {
            foundingPreviews.remove(player.getUUID());
            settlementFeedback(player, "preview_unavailable");
            return false;
        }
        foundingPreviews.put(player.getUUID(), preview);
        if (overlaps) {
            settlementFeedback(player, "preview_overlap");
        } else {
            settlementFeedback(player, "preview_ready", max.x() - min.x() + 1, max.z() - min.z() + 1);
        }
        return false;
    }

    private boolean rejectFoundingPreview(ServerPlayer player, String reason) {
        foundingPreviews.remove(player.getUUID());
        settlementFeedback(player, reason);
        return false;
    }

    Option<ZoneOverlay.Outline> foundingPreview(ServerPlayer player) {
        var preview = foundingPreviews.get(player.getUUID());
        return preview != null && preview.player() == player && uiTick < preview.expires()
                && dimension(player.level()).equals(preview.dimension()) && preview.holdsMarker()
                ? some(foundingOutline(preview)) : none();
    }

    private static ZoneOverlay.Outline foundingOutline(FoundingPreview preview) {
        return new ZoneOverlay.Outline(preview.territory(),
                preview.overlaps() ? ZoneOverlay.CONFLICT_COLOR : ZoneOverlay.PLACEMENT_COLOR);
    }

    /** Receives the vanilla result only after this player was authorized to attempt placement. */
    public void finishFoundingBlockItemPlacement(ServerPlayer player, Level level, BlockPos position, Block block,
            InteractionHand hand, boolean capital, boolean placed) {
        if (!isAvailable() || settlements == null || citizens == null
                || !currentUiPlayer(player) || !activeServer.isSameThread()
                || player.isSpectator() || !player.mayBuild()
                || !(level instanceof ServerLevel serverLevel) || player.level() != serverLevel) {
            return;
        }
        var preview = foundingPreviews.get(player.getUUID());
        boolean matchesPreview = preview != null && !preview.overlaps() && preview.player() == player
                && preview.capital() == capital && preview.hand() == hand
                && preview.dimension().equals(dimension(serverLevel)) && uiTick < preview.expires()
                && preview.anchor().equals(new BlockPoint(position.getX(), position.getY(), position.getZ()));
        if (!placed) {
            if (matchesPreview && uiIngress.admit(player.getUUID())) {
                settlementFeedback(player, "preview_placement_blocked");
            }
            return;
        }
        if (matchesPreview) {
            foundingPreviews.remove(player.getUUID());
        }
        var location = new FoundingLocation(serverLevel, position.immutable());
        if (foundingPlacements.containsKey(location)) {
            foundingPlacements.put(location, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none());
            settlementFeedback(player, "marker_conflict");
            return;
        }
        if (foundingPlacements.size() >= MAX_FOUNDING_PLACEMENTS || !uiIngress.admit(player.getUUID())) {
            settlementFeedback(player, "busy");
            return;
        }
        foundingPlacements.put(location, fromNullable(new FoundingPlacement(player, block, capital)));
    }

    private void tickFoundingPlacements() {
        // Process at most MAX_FOUNDING_PLACEMENTS once, no retry and no forced chunk load.
        try {
            foundingPlacements.forEach((location, pending) ->
                    pending.inspect(placement -> activateFoundingPlacement(location, placement)));
        } finally {
            foundingPlacements.clear();
        }
    }

    private void activateFoundingPlacement(FoundingLocation location, FoundingPlacement placement) {
        var player = placement.player();
        var level = location.level();
        var position = location.position();
        if (!currentUiPlayer(player) || player.level() != level || player.isSpectator() || !player.mayBuild()) {
            return;
        }
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(position.getX(), CHUNK_BLOCKS),
                Math.floorDiv(position.getZ(), CHUNK_BLOCKS));
        if (chunk == null || chunk.getBlockState(position).getBlock() != placement.block()
                || !level.mayInteract(player, position) || !level.getWorldBorder().isWithinBounds(position)) {
            settlementFeedback(player, "marker_unavailable");
            return;
        }
        var dimension = dimension(level);
        var anchor = new BlockPoint(position.getX(), position.getY(), position.getZ());
        if (settlements.markerAt(dimension, anchor).isSome()) {
            settlementFeedback(player, settlements.markerPlacementAllowed(dimension, anchor, player.getUUID(),
                    placement.capital()) ? "marker_restored" : "marker_restore_denied");
            return;
        }
        if (citizens.availableAdmissionSlots() < CitizenWorldContracts.INITIAL_CREW) {
            settlementFeedback(player, "crew_capacity");
            return;
        }
        var id = UUID.randomUUID();
        var founded = placement.capital()
                ? settlements.foundCapital(id, player.getUUID(), dimension, anchor)
                : settlements.foundDependent(id, player.getUUID(), dimension, anchor);
        founded.match(value -> {
            player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE
                    + (placement.capital() ? "created_capital" : "created_settlement")));
            if (citizens.ensureInitialCrew(value.id()).isOk()) {
                var report = placeWaitingCitizens(player, value.id(), anchor);
                settlementFeedback(player, report.remaining() == 0 ? "founders_ready" : "founders_waiting",
                        report.placed(), report.remaining());
            } else {
                settlementFeedback(player, "founders_admission_failed");
            }
            requestSave();
            return 1;
        }, error -> settlementFeedback(player, "rejected", error.toString()));
    }

    private int reportInitialCrew(ServerPlayer player, UUID settlement) {
        return citizens.ensureInitialCrew(settlement).match(count -> {
            player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "crew_ready", count));
            return 1;
        }, error -> settlementFeedback(player, "crew_rejected", error.toString()));
    }

    /** Administrative recovery only; ordinary founding automatically attempts the crew. */
    private int repairInitialCrew(ServerPlayer player) {
        if (settlements == null || citizens == null || !currentUiPlayer(player)
                || !activeServer.isSameThread() || player.isSpectator()
                || !activeServer.getPlayerList().isOp(player.nameAndId())) {
            return settlementFeedback(player, "unavailable");
        }
        if (!uiIngress.admit(player.getUUID())) {
            return settlementFeedback(player, "busy");
        }
        var position = player.blockPosition();
        return settlements.at(dimension(player.level()), new BlockPoint(position.getX(), position.getY(), position.getZ()))
                .filter(value -> value.founder().equals(player.getUUID()))
                .match(value -> {
                    int result = reportInitialCrew(player, value.id());
                    requestSave();
                    return result;
                }, () -> settlementFeedback(player, "unavailable"));
    }

    /** Shared authenticated owner action at an existing loaded founding marker. */
    private int withOwnedFoundingMarker(ServerPlayer player,
            java.util.function.BiFunction<SettlementRegistry.Settlement, BlockPoint, Integer> action) {
        if (!isAvailable() || settlements == null || citizens == null
                || !activeServer.isSameThread() || !currentUiPlayer(player) || player.isSpectator() || !player.mayBuild()) {
            return settlementFeedback(player, "unavailable");
        }
        if (!uiIngress.admit(player.getUUID())) {
            return settlementFeedback(player, "busy");
        }
        var pos = player.blockPosition();
        return settlements.at(dimension(player.level()), new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                .filter(value -> value.founder().equals(player.getUUID())).match(value -> {
                    var members = settlements.ownedPolityMembers(player.getUUID());
                    for (var member : members) {
                        if (member.id().equals(value.id())
                                && foundingMarkerAvailable(player, member.anchor(), members.getFirst().id().equals(value.id()))) {
                            return action.apply(value, member.anchor());
                        }
                    }
                    return settlementFeedback(player, "marker_unavailable");
                }, () -> settlementFeedback(player, "unavailable"));
    }

    private boolean foundingMarkerAvailable(ServerPlayer player, BlockPoint anchor, boolean capital) {
        var level = player.level();
        var marker = new BlockPos(anchor.x(), anchor.y(), anchor.z());
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(anchor.x(), CHUNK_BLOCKS),
                Math.floorDiv(anchor.z(), CHUNK_BLOCKS));
        return chunk != null && level.getWorldBorder().isWithinBounds(marker)
                && level.mayInteract(player, marker)
                && FoundingBlocks.isMarkerKind(chunk.getBlockState(marker).getBlock(), capital);
    }

    /** Explicit retry after terrain changes; no new citizen identity or forced chunk load. */
    private int placeSettlementCrew(ServerPlayer player) {
        return withOwnedFoundingMarker(player, (value, anchor) -> reportCrewPlacement(player, value.id(), anchor));
    }

    /** Read-only owner diagnostic using the normalized selection corners as endpoints. */
    private int surveyRail(ServerPlayer player) {
        railPreviews.remove(player.getUUID());
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (lastRailSurveyTick == uiTick || railPreviews.size() >= MAX_RAIL_PREVIEWS) {
                return settlementFeedback(player, "busy");
            }
            if (!RealmWandItem.holdingWand(player)
                    || !(selectionBounds(player) instanceof Some<Cuboid>(var bounds))) {
                return settlementFeedback(player, "rail_selection");
            }
            lastRailSurveyTick = uiTick;
            var terrain = new MinecraftRailTerrainProbe(player.level(), player, value.territory());
            var excluded = new Cuboid(anchor, anchor);
            return VanillaRailRouteSearch.find(value.territory(), excluded, bounds.min(), activeWorldBudget,
                    terrain::cost, bounds.max()::equals).match(route -> {
                var cells = route.segments().stream().map(VanillaRailGeometry.Segment::point).toList();
                return VanillaRailSitePreparation.prepare(cells, value.territory(), excluded, terrain).match(plan -> {
                    boolean capital = settlements.ownedPolityMembers(player.getUUID()).getFirst().id().equals(value.id());
                    railPreviews.put(player.getUUID(), new RailPreview(player, value, anchor, capital, bounds,
                            cells, uiTick + RAIL_PREVIEW_TICKS));
                    player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "rail_result",
                            plan.railCount(), route.cost()));
                    return 1;
                }, error -> settlementFeedback(player, "rail_rejected", error.toString()));
            }, error -> settlementFeedback(player, "rail_rejected", error.toString()));
        });
    }

    private boolean railPreviewLive(RailPreview preview) {
        var player = preview.player();
        if (uiTick >= preview.expires() || !currentUiPlayer(player) || player.isSpectator() || !player.mayBuild()
                || !RealmWandItem.holdingWand(player)
                || !dimension(player.level()).equals(preview.settlement().dimension())
                || !selectionBounds(player).isSomeAnd(preview.selection()::equals)) {
            return false;
        }
        var position = player.blockPosition();
        var point = new BlockPoint(position.getX(), position.getY(), position.getZ());
        return settlements.at(preview.settlement().dimension(), point).isSomeAnd(preview.settlement()::equals)
                && foundingMarkerAvailable(player, preview.anchor(), preview.capital());
    }

    Option<ZoneOverlay> railPreview(ServerPlayer player, Cuboid interest) {
        var preview = railPreviews.get(player.getUUID());
        if (preview == null || preview.player() != player || !railPreviewLive(preview)) {
            return none();
        }
        return some(ZoneOverlay.railRoute(preview.cells(), interest));
    }

    /** Diagnostic materialization only; logical archives remain the sole save authority. */
    private int projectSettlementCrew(ServerPlayer player, int start) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (settlements.isDirty() || citizens.isDirty()) {
                requestSave();
                return settlementFeedback(player, "projection_pending_save");
            }
            var snapshot = citizens.positionedCitizens(value.id());
            var adapter = citizenProjectionAdapter(player, value, anchor);
            return CitizenProjectionBatch.reconcile(snapshot, value.id(), start, adapter).match(report -> {
                player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "projection_result",
                        report.created(), report.present(), report.deferred(), report.conflicts(),
                        report.blocked(), report.rejected(), report.nextIndex(), snapshot.size()));
                return 1;
            }, error -> settlementFeedback(player, "projection_cursor"));
        });
    }

    /** Read-only step/climb diagnostic, separate from gameplay movement. */
    private int rehearseCitizenStep(ServerPlayer player, int index, BlockPos destination) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (settlements.isDirty() || citizens.isDirty()) {
                return settlementFeedback(player, "projection_pending_save");
            }
            var snapshot = citizens.positionedCitizens(value.id());
            if (index >= snapshot.size()) {
                return settlementFeedback(player, "route_index", snapshot.size());
            }
            var state = snapshot.get(index);
            var citizen = state.identity().citizen();
            if (activeCitizenSteps.containsKey(citizen) || activeCitizenRoutes.containsKey(citizen)) {
                return settlementFeedback(player, "busy");
            }
            var source = state.rest().toOptional().orElseThrow();
            var target = new BlockPoint(destination.getX(), destination.getY(), destination.getZ());
            var result = citizenProjectionAdapter(player, value, anchor)
                    .rehearsesFootStep(citizen, value.id(), source, target).toOptional();
            if (result.isEmpty()) return settlementFeedback(player, "step_probe_blocked");
            var observed = result.orElseThrow();
            player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "step_probe_surface", observed.targetY(),
                String.format(java.util.Locale.ROOT, "%.3f", observed.bodyHeight())));
            if (!observed.clear()) {
                observed.approachLanding().inspect(feet -> player.sendSystemMessage(Component.translatable(
                        SETTLEMENT_MESSAGE + "step_probe_off_center", feet.x(), feet.y(), feet.z())));
                return settlementFeedback(player, "step_probe_blocked");
            }
            var mode = observed.mode().toOptional().orElseThrow();
            player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + switch (mode) {
                case STEP -> observed.previewShown() ? "step_probe_preview" : "step_probe_clear";
                case CLIMB -> "step_probe_climb_clear";
            }));
            return 1;
        });
    }

    private int rehearseCitizenRoute(ServerPlayer player, int index, BlockPos destination) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (lastCitizenPathTick == uiTick) return settlementFeedback(player, "busy");
            if (settlements.isDirty() || citizens.isDirty()) return settlementFeedback(player, "projection_pending_save");
            var snapshot = citizens.positionedCitizens(value.id());
            if (index >= snapshot.size()) return settlementFeedback(player, "route_index", snapshot.size());
            var state = snapshot.get(index);
            var citizen = state.identity().citizen();
            if (activeCitizenSteps.containsKey(citizen) || activeCitizenRoutes.containsKey(citizen)) {
                return settlementFeedback(player, "busy");
            }
            lastCitizenPathTick = uiTick;
            var from = state.rest().toOptional().orElseThrow();
            var target = new BlockPoint(destination.getX(), destination.getY(), destination.getZ());
            return citizenProjectionAdapter(player, value, anchor)
                    .rehearsesFootRoute(citizen, value.id(), from, target, activeWorldBudget)
                    .match(route -> {
                        player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "route_probe_result",
                                route.next().cell().toString(), route.next().feet().y(), route.distance()));
                        return 1;
                    }, error -> settlementFeedback(player, "route_rejected", error.toString()));
        });
    }

    /** Local route preview or an explicit single-cell diagnostic movement toward the founder. */
    private int inspectCitizenRoute(ServerPlayer player, int index, boolean move) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (lastCitizenPathTick == uiTick) {
                return settlementFeedback(player, "busy");
            }
            var snapshot = citizens.positionedCitizens(value.id());
            if (index >= snapshot.size()) {
                return settlementFeedback(player, "route_index", snapshot.size());
            }
            lastCitizenPathTick = uiTick;
            if (move && (settlements.isDirty() || citizens.isDirty())) {
                requestSave();
                return settlementFeedback(player, "projection_pending_save");
            }
            var state = snapshot.get(index);
            if (move && (busyForWork(state.identity().citizen()))) {
                return settlementFeedback(player, "busy");
            }
            var position = player.blockPosition();
            var goal = new BlockPoint(position.getX(), position.getY(), position.getZ());
            var start = state.position().toOptional().orElseThrow();
            return findCitizenRoute(player, value, anchor, state, goal,
                    occupiedRouteCells(snapshot, state.identity().citizen(), start)).match(route -> {
                if (move) {
                    interruptIdleStep(state.identity().citizen());
                    return moveCitizenStep(player, value, anchor, state, start, route);
                }
                player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "route_result",
                        state.identity().citizen().toString(), route.next().toString(), route.distance()));
                return 1;
            }, error -> settlementFeedback(player, "route_rejected", error.toString()));
        });
    }

    /** Include logically placed citizens even when their native projection is absent or displaced. */
    static Set<BlockPoint> occupiedRouteCells(List<CitizenPosition.State> snapshot, UUID walker, BlockPoint start) {
        return occupiedRouteCells(snapshot, walker, start, CitizenPathSearch.HORIZONTAL_RADIUS);
    }

    private static Set<BlockPoint> occupiedRouteCells(List<CitizenPosition.State> snapshot, UUID walker,
            BlockPoint start, int radius) {
        var occupied = new HashSet<BlockPoint>();
        for (var state : snapshot) {
            if (state.identity().citizen().equals(walker)) continue;
            var point = state.position().toOptional().orElse(null);
            if (point != null
                    && Math.abs((long) point.x() - start.x()) <= radius
                    && Math.abs((long) point.z() - start.z()) <= radius
                    && Math.abs((long) point.y() - start.y()) <= CitizenPathSearch.VERTICAL_RADIUS) {
                occupied.add(point);
            }
        }
        return occupied;
    }

    /** Snapshot the founder's current cell as a fixed goal, not a moving player reference. */
    private int startCitizenRoute(ServerPlayer player, int index) {
        return withOwnedFoundingMarker(player, (settlement, anchor) -> {
            if (activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) {
                return settlementFeedback(player, "busy");
            }
            var snapshot = citizens.positionedCitizens(settlement.id());
            if (index >= snapshot.size()) {
                return settlementFeedback(player, "route_index", snapshot.size());
            }
            var state = snapshot.get(index);
            if (busyForWork(state.identity().citizen())) {
                return settlementFeedback(player, "busy");
            }
            var position = player.blockPosition();
            var goal = new BlockPoint(position.getX(), position.getY(), position.getZ());
            var task = CitizenRouteTask.start(state.position().toOptional().orElseThrow(), goal);
            if (task.arrived()) {
                return settlementFeedback(player, "step_arrived");
            }
            return enqueueCitizenRoute(player, settlement, anchor, state.identity().citizen(), task);
        });
    }

    /** First work-site staging slice. Selection is explicit; worker choice is automatic.
     * No invented occupation, material consumption or block writes.
     */
    private int dispatchCitizen(ServerPlayer player) {
        if (!ExperimentalFeatures.enabled()) return settlementFeedback(player, "dispatch_disabled");
        return withOwnedFoundingMarker(player, (settlement, anchor) -> {
            if (activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) {
                return settlementFeedback(player, "busy");
            }
            if (!RealmWandItem.holdingWand(player)
                    || !(selectionBounds(player) instanceof Some<Cuboid>(var bounds))
                    || !bounds.min().equals(bounds.max())) {
                return settlementFeedback(player, "dispatch_selection");
            }
            var goal = bounds.min();
            var proposal = CitizenWorkDispatch.select(settlement.id(), settlement.territory(), goal,
                    citizens.day(), citizens.positionedCitizens(settlement.id()), citizen ->
                            busyForWork(citizen));
            return proposal.match(value -> enqueueCitizenRoute(player, settlement, anchor, value.citizen(), value.route()),
                    failure -> settlementFeedback(player, "dispatch_" + failure.name().toLowerCase(java.util.Locale.ROOT)));
        });
    }

    /** Use one route owner and one reservation rule for both manual and automatic dispatch. */
    private int enqueueCitizenRoute(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, UUID citizen, CitizenRouteTask task) {
        return enqueueCitizenRoute(player, settlement, anchor, citizen, task, true);
    }

    private int enqueueCitizenRoute(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, UUID citizen, CitizenRouteTask task, boolean notifyOwner) {
        return enqueueCitizenRoute(player, settlement, anchor, citizen, task, notifyOwner, null);
    }

    private int enqueueCitizenRoute(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, UUID citizen, CitizenRouteTask task, boolean notifyOwner, MinecraftHomes.Home home) {
        return enqueueCitizenRoute(player, settlement, anchor, citizen, task, notifyOwner, home, false);
    }

    private int enqueueCitizenRoute(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, UUID citizen, CitizenRouteTask task, boolean notifyOwner, MinecraftHomes.Home home,
            boolean provisionalBuild) {
        if (studySeatBlocked(settlement.dimension(), citizen, task.goal())
                || mealVisits.reserved(settlement.dimension(), citizen, task.goal())) {
            return notifyOwner ? settlementFeedback(player, "dispatch_reserved") : 0;
        }
        for (var route : activeCitizenRoutes.values()) {
            if (route.settlement().dimension().equals(settlement.dimension())
                    && route.task().goal().equals(task.goal())) {
                return notifyOwner ? settlementFeedback(player, "dispatch_reserved") : 0;
            }
        }
        interruptIdleStep(citizen);
        stopCitizenRestVisual(player, citizen);
        activeCitizenRoutes.put(citizen, new ActiveCitizenRoute(player, settlement, anchor, citizen, task, uiTick, home, notifyOwner, 0, null, provisionalBuild));
        if (notifyOwner) {
            settlementFeedback(player, "walk_started_normal");
        }
        return 1;
    }

    private boolean busyForWork(UUID citizen) {
        return busyForWorkIgnoringCargo(citizen) || (activeServer != null
                && activeServer.overworld().getEntityInAnyDimension(citizen) instanceof CitizenEntity worker
                && !worker.workCargo().getItem(0).isEmpty());
    }

    private boolean busyForWorkIgnoringCargo(UUID citizen) {
        return (lessons != null && lessons.busy(citizen)) || visitingSchool(citizen)
                || busyOutsideLesson(citizen) || schoolDuty(citizen);
    }

    /** Do not interrupt held orders: this only excludes new work proposals. */
    private boolean schoolDuty(UUID citizen) {
        if (!ExperimentalFeatures.enabled() || activeServer == null || citizens == null || settlements == null
                || !(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return false;
        var school = registry.dutySchool(citizen, uiTick).orElse(null);
        if (school == null || !citizens.isResident(school.settlement(), citizen)
                || !citizens.lifeProfile(citizen).isSomeAnd(life -> CitizenMentorship.mentorEligible(life, citizens.day()))
                || !schoolTeacherQualified(school.policy(), citizens.skills(citizen).unwrapOr(CitizenSkills.EMPTY))) return false;
        var dim = new NamespacedId(school.dimension().getNamespace(), school.dimension().getPath());
        var anchor = new BlockPoint(school.anchor().getX(), school.anchor().getY(), school.anchor().getZ());
        var settlement = settlements.at(dim, anchor).toOptional().orElse(null);
        if (settlement == null || !school.matches(settlement, anchor)) return false;
        var owner = activeServer.getPlayerList().getPlayer(school.founder());
        if (owner == null || !currentUiPlayer(owner) || owner.isSpectator() || !owner.mayBuild()
                || !dimension(owner.level()).equals(dim)) return false;
        var pos = owner.blockPosition();
        if (!settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))) return false;
        var members = settlements.ownedPolityMembers(owner.getUUID());
        return !members.isEmpty() && foundingMarkerAvailable(owner, anchor, members.getFirst().id().equals(settlement.id()));
    }

    private boolean visitingSchool(UUID citizen) {
        return studyVisits != null && studyVisits.busy(citizen);
    }

    private boolean carriesMeal(UUID citizen) {
        return foodRations.toOptional().map(ledger -> ledger.cargo(citizen)).isPresent();
    }

    private boolean busyOutsideLesson(UUID citizen) {
        return carriesMeal(citizen) || busyOutsideMealCargo(citizen)
                || (activeServer != null
                    && activeServer.overworld().getEntityInAnyDimension(citizen) instanceof CitizenEntity entity
                    && entity.mealGestureActive());
    }

    private boolean busyOutsideMealCargo(UUID citizen) {
        var step = activeCitizenSteps.get(citizen);
        return (step != null && !step.idle()) || activeCitizenRoutes.containsKey(citizen)
                || (transportOrders != null && transportOrders.ownsWorker(citizen))
                || publicWorksCitizen(citizen)
                || mealVisits.busy(citizen)
                || stagedShelters.values().stream().anyMatch(held -> held.phase().holdsWorker()
                        && held.job().worker().equals(citizen));
    }

    /** Visual role follows an actual held work order, not a held item or a permanent profession. */
    private CitizenWardrobe.Occupation workOccupation(UUID settlement, UUID citizen) {
        if (farmOrder != null && farmOrder.settlement().id().equals(settlement) && farmOrder.worker().equals(citizen)) {
            return CitizenWardrobe.Occupation.FARMER;
        }
        var held = stagedShelters.get(settlement);
        if (held != null && held.phase().holdsWorker() && held.job().worker().equals(citizen)) {
            return CitizenWardrobe.Occupation.BUILDER;
        }
        if (trail != null && trail.settlement().id().equals(settlement) && trail.worker().equals(citizen)) {
            return CitizenWardrobe.Occupation.BUILDER;
        }
        if ((wood != null && wood.settlement().id().equals(settlement) && wood.worker().equals(citizen))
                || (woodHaul != null && woodHaul.order.settlement().id().equals(settlement)
                        && woodHaul.order.worker().equals(citizen))
                || (grovePlant != null && grovePlant.settlement().id().equals(settlement)
                        && grovePlant.worker().equals(citizen))) {
            return CitizenWardrobe.Occupation.WOODWORKER;
        }
        if (starterWorkshop != null && starterWorkshop.settlement().id().equals(settlement)
                && starterWorkshop.worker().equals(citizen)) {
            return starterWorkshop.materials() instanceof StoneMaterials
                    ? CitizenWardrobe.Occupation.MINER : CitizenWardrobe.Occupation.CRAFTER;
        }
        if (starterCraft != null && starterCraft.settlement().id().equals(settlement)
                && starterCraft.worker().equals(citizen)) {
            return CitizenWardrobe.Occupation.CRAFTER;
        }
        return CitizenWardrobe.Occupation.UNASSIGNED;
    }

    /** Read one current skill profile when a work interval is scheduled.
     * A pending interval is never shortened retroactively. */
    private int dailyRationUnits(UUID settlement, UUID citizen) {
        if (citizens == null) return -1;
        return foodRations.toOptional().map(ledger -> ledger.get(settlement))
                .map(receipt -> receipt.units(citizen, citizens.day())).orElse(-1);
    }

    private long skilledWorkTicks(UUID settlement, UUID citizen, CitizenSkills.Trade trade, long baseTicks, long minimumTicks) {
        var skills = citizens.skills(citizen).unwrapOr(CitizenSkills.EMPTY);
        long normal = CitizenWorkRate.duration(skills.rank(trade), baseTicks, minimumTicks);
        int effectiveRation = foodRations.toOptional().map(ledger -> ledger.get(settlement))
                .map(receipt -> receipt.workUnits(citizen, citizens.day())).orElse(-1);
        return io.github.f000nkkk.livingrealms.core.settlement.CitizenRationAllocation.workTicks(normal, effectiveRation);
    }

    /** Native work is already consumed/confirmed when this method runs.
     * Failure to store experience must never replay a terrain or inventory mutation. */
    private void awardCompletedWork(UUID settlement, UUID citizen, CitizenWorkExperience work, int units) {
        int experience = work.experience(units);
        if (experience == 0) return;
        if (citizens.awardWork(settlement, citizen, work.trade(), experience) instanceof Err(var failure)) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.EXPERIENCE)) {
                LOGGER.warn("Cannot record {} experience for resident {}: {}", work, citizen, failure);
            }
        } else if (citizens.isDirty()) {
            requestSave();
        }
    }

    private boolean publicWorksCitizen(UUID citizen) {
        return (trail != null && trail.worker().equals(citizen))
                || (wood != null && wood.worker().equals(citizen))
                || (woodHaul != null && woodHaul.order.worker().equals(citizen))
                || (grovePlant != null && grovePlant.worker().equals(citizen))
                || (starterCraft != null && starterCraft.worker().equals(citizen))
                || (starterWorkshop != null && starterWorkshop.worker().equals(citizen))
                || (farmOrder != null && farmOrder.worker().equals(citizen))
                || (cargoRecovery != null && cargoRecovery.worker().equals(citizen));
    }

    private void interruptIdleStep(UUID citizen) {
        var step = activeCitizenSteps.get(citizen);
        if (step != null && step.idle()) cancelCitizenRouteStep(activeServer, citizen);
    }

    /** Bound every staged worker to the same live owner, marker revision and stock location. */
    private void tickShelterStaging(MinecraftServer server) {
        for (var held : List.copyOf(stagedShelters.values())) {
            var job = held.job();
            var player = held.player();
            boolean live = currentShelterJob(held, server);
            boolean walking = job.phase() == MinecraftShelterStaging.Phase.WALKING
                    || held.phase() == BuilderPhase.APPROACHING;
            boolean building = held.phase() == BuilderPhase.BUILDING_HOME;
            boolean stillAssigned = building
                    ? build != null && build.job.equals(job.token())
                    : walking ? activeCitizenRoutes.containsKey(job.worker())
                    : !held.phase().holdsWorker() || workerAtShelterPoint(held, held.destination());
            if (!live || !stillAssigned) {
                releaseShelterStaging(held, server);
                if (currentUiPlayer(player)) settlementFeedback(player, "shelter_stage_released");
            } else if (held.phase() == BuilderPhase.UNAPPROVED
                    && !approvalPending(job) && !shelterApprovals.isOccupied()
                    && !settlements.isDirty() && !citizens.isDirty()
                    && job.automaticApprovalDue(automaticShelterApprovals, uiTick, held.retryAt())) {
                // Retain the explicit request until publication is admitted, not merely attempted.
                var attempt = held.retry(uiTick + SHELTER_APPROVAL_RETRY_TICKS);
                stagedShelters.put(job.settlement().id(), attempt);
                if (privateScaffoldOwner(player)) approveStagedShelter(player, job.settlement(), attempt);
            } else if (held.phase() == BuilderPhase.SAVED && uiTick >= held.retryAt()
                    && lastCitizenPathTick != uiTick && !settlements.isDirty() && !citizens.isDirty()) {
                if (job.firstScaffoldStance().isEmpty()) {
                    if (build == null && !buildWrites.isOccupied()) beginStarterBuild(held);
                    continue;
                }
                if (!privateScaffoldOwner(player)) {
                    markScaffoldUnavailable(held);
                    continue;
                }
                var attempt = held.retry(uiTick + 20);
                stagedShelters.put(job.settlement().id(), attempt);
                if (restoreStarterSupports(attempt, attempt.destination())) continue;
                approachScaffold(attempt, attempt.nextScaffold().stance());
            } else if (held.phase() == BuilderPhase.AT_SCAFFOLD && uiTick >= held.retryAt()
                    && lastCitizenPathTick != uiTick && !settlements.isDirty() && !citizens.isDirty()
                    && !scaffoldIntents.isOccupied()) {
                if (!privateScaffoldOwner(player)) {
                    markScaffoldUnavailable(held);
                    continue;
                }
                var attempt = held.retry(uiTick + 20);
                stagedShelters.put(job.settlement().id(), attempt);
                if (restoreStarterSupports(attempt, attempt.destination())) continue;
                prepareScaffoldIntent(attempt);
            } else if (held.phase() == BuilderPhase.INTENT_SAVED && uiTick >= held.retryAt()
                    && lastCitizenPathTick != uiTick && !settlements.isDirty() && !citizens.isDirty()) {
                if (!privateScaffoldOwner(player)) {
                    markScaffoldUnavailable(held);
                    continue;
                }
                var attempt = held.retry(uiTick + 20);
                stagedShelters.put(job.settlement().id(), attempt);
                if (restoreStarterSupports(attempt, attempt.destination())) continue;
                applyScaffoldStep(attempt);

            } else if (held.phase() == BuilderPhase.SCAFFOLDS_CONFIRMED && build == null && !buildWrites.isOccupied()
                    && lastCitizenPathTick != uiTick && !settlements.isDirty() && !citizens.isDirty()) {
                if (!privateScaffoldOwner(player)) markScaffoldUnavailable(held);
                else if (uiTick >= held.retryAt()) {
                    var attempt = held.retry(uiTick + 20);
                    stagedShelters.put(job.settlement().id(), attempt);
                    if (!restoreStarterSupports(attempt, attempt.destination())) beginStarterBuild(attempt);
                }
            } else if (building && uiTick >= build.retryAt && privateScaffoldOwner(player)
                    && lastCitizenPathTick != uiTick && !settlements.isDirty() && !citizens.isDirty()) {
                tickStarterBuild(held);
            }
        }
    }

    private boolean currentShelterJob(HeldShelter held, MinecraftServer server) {
        var job = held.job();
        var player = held.player();
        var ownerPos = player.blockPosition();
        long expires = held.phase() == BuilderPhase.BUILDING_HOME && build != null && build.job.equals(job.token())
                ? build.expires : job.expires();
        return uiTick < expires && server == activeServer && currentUiPlayer(player) && player.mayBuild()
                && citizens.canWork(job.settlement().id(), job.worker())
                && !player.isSpectator() && dimension(player.level()).equals(job.settlement().dimension())
                && job.settlement().territory().contains(new BlockPoint(ownerPos.getX(), ownerPos.getY(), ownerPos.getZ()))
                && foundingMarkerAvailable(player, job.marker(), job.capital())
                && settlements.markerAt(job.settlement().dimension(), job.marker()).isSomeAnd(value ->
                        constructionStocks.andThen(stock -> stock.source(value))
                                .isSomeAnd(source -> job.matchesSite(value, source)));
    }

    private boolean workerAtShelterPoint(HeldShelter held, BlockPoint point) {
        var job = held.job();
        var entity = held.player().level().getEntityInAnyDimension(job.worker());
        if (!(entity instanceof CitizenEntity worker) || !worker.isAlive()
                || worker.level() != held.player().level() || !worker.belongsToProjection(job.settlement().id())) {
            return false;
        }
        var rest = new CitizenPosition.Rest(point, 0);
        return MinecraftCitizenProjection.atFeet(worker, rest.feet())
                && new MinecraftCitizenSpawnProbe(held.player().level()).readTravel(point)
                        == CitizenSpawnSearch.Observation.CANDIDATE;
    }

    private void releaseShelterStaging(HeldShelter held, MinecraftServer server) {
        if (!stagedShelters.remove(held.job().settlement().id(), held)) return;
        automaticShelterApprovals.remove(held.job().token());
        if (build != null && build.job.equals(held.job().token())) {
            setBuilderProp(held, false);
            build.releaseRetreatScan();
            build = null;
        }
        try {
            var route = activeCitizenRoutes.get(held.job().worker());
            if (held.phase().holdsWorker() && route != null && route.player() == held.player()
                    && activeCitizenRoutes.remove(held.job().worker(), route)) {
                cancelCitizenRouteStep(server, held.job().worker());
            }
        } finally {
            held.closeMemory();
        }
    }

    private int cancelCitizenRoute(ServerPlayer player) {
        if (!currentUiPlayer(player) || !activeServer.isSameThread()) {
            return settlementFeedback(player, "unavailable");
        }
        int cancelled = 0;
        for (var route : List.copyOf(activeCitizenRoutes.values())) {
            if (route.player() != player || !activeCitizenRoutes.remove(route.citizen(), route)) {
                continue;
            }
            cancelCitizenRouteStep(activeServer, route.citizen());
            cancelled++;
        }
        if (cancelled == 0) {
            return settlementFeedback(player, "unavailable");
        }
        player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "walk_cancelled_many", cancelled));
        return 1;
    }

    private void cancelCitizenRouteStep(MinecraftServer server, UUID citizen) {
        var step = activeCitizenSteps.remove(citizen);
        if (step != null) {
            try {
                settleInterruptedCitizen(server, step);
            } finally {
                citizenMotionReservations.release(step.lease());
            }
        }
    }

    /** Bounded round robin; at most one terrain search per server tick across all routes. */
    private void tickCitizenRoute(MinecraftServer server) {
        recoveryTravel.retain((resident, task) -> {
            var route = activeCitizenRoutes.get(resident);
            return route != null && route.task() == task && needsDetachedWorkPlan(route)
                    && (haulingCitizen(resident) || farmingCitizen(resident)
                        || constructionRoute(stagedShelters.get(route.settlement().id()), resident));
        });
        for (var route : List.copyOf(activeCitizenRoutes.values())) {
            var player = route.player();
            if (server != activeServer || !currentUiPlayer(player) || player.isSpectator() || !player.mayBuild()
                    || !dimension(player.level()).equals(route.settlement().dimension())
                    || uiTick - route.startedAt() >= ROUTE_TIMEOUT_TICKS) {
                activeCitizenRoutes.remove(route.citizen(), route);
                cancelCitizenRouteStep(server, route.citizen());
                if (route.notifyOwner() && currentUiPlayer(player)) {
                    settlementFeedback(player, "walk_stopped");
                }
                continue;
            }
            if (activeCitizenSteps.containsKey(route.citizen())) {
                continue;
            }
            if (route.home() != null && (!MinecraftCitizenDaylight.night(player.level())
                    || bedReservations.get(route.citizen()).filter(lease -> lease.stance().equals(route.task().goal())).isEmpty())) {
                activeCitizenRoutes.remove(route.citizen(), route);
                continue;
            }
            if (route.task().arrived() || route.task().exhausted()) {
                var held = stagedShelters.get(route.settlement().id());
                if (route.task().arrived() && held != null && held.phase().holdsWorker()
                        && held.job().worker().equals(route.citizen())) {
                    // Hold a stable saved stance, not an intermediate animation sample.
                    if (settlements.isDirty() || citizens.isDirty()) continue;
                    if (held.phase() == BuilderPhase.BUILDING_HOME && build != null
                            && build.job.equals(held.job().token())) {
                        activeCitizenRoutes.remove(route.citizen(), route);
                        var run = build;
                        if (!run.walking) continue;
                        var arrival = run.repairTravel ? StarterBuildStall.TravelArrival.UNREACHED
                                : StarterBuildStall.arrival(run.stance, some(route.task().expected()),
                                        point -> workerAtShelterPoint(held, point));
                        finishStarterTravelAttempt(held, run, arrival);
                        continue;
                    }
                    if (!route.task().expected().equals(held.destination())
                            || !workerAtShelterPoint(held, held.destination())) {
                        releaseShelterStaging(held, server);
                        settlementFeedback(player, "shelter_stage_released");
                        continue;
                    }
                    if (held.phase() == BuilderPhase.APPROACHING) {
                        markScaffoldArrival(held);
                    } else {
                        var waiting = held.job().arrived(route.task().expected(), uiTick, uiTick + SHELTER_WAIT_TICKS);
                        stagedShelters.put(route.settlement().id(), new HeldShelter(player, waiting,
                                held.memory(), BuilderPhase.UNAPPROVED));
                        settlementFeedback(player, "shelter_stage_arrived", waiting.refuge().x(),
                                waiting.refuge().y(), waiting.refuge().z());
                    }
                } else if (route.notifyOwner() && route.home() == null && !publicWorksCitizen(route.citizen())) {
                    player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE
                            + (route.task().arrived() ? "walk_arrived" : "walk_stopped")));
                }
                activeCitizenRoutes.remove(route.citizen(), route);
                continue;
            }
            if (uiTick < route.retryAt() || settlements.isDirty() || citizens.isDirty() || lastCitizenPathTick == uiTick) {
                continue;
            }
            var ownerPos = player.blockPosition();
            if (!route.settlement().territory().contains(new BlockPoint(ownerPos.getX(), ownerPos.getY(), ownerPos.getZ()))
                    && !(route.home() != null && residentLifeScope(player, route.settlement()))) {
                activeCitizenRoutes.remove(route.citizen(), route);
                if (route.notifyOwner()) settlementFeedback(player, "walk_stopped");
                continue;
            }
            // Never silently retarget a route to an index that has changed.
            var snapshot = citizens.positionedCitizens(route.settlement().id());
            var state = snapshot.stream()
                    .filter(row -> row.identity().citizen().equals(route.citizen())
                            && row.position().isSomeAnd(route.task().expected()::equals)).findFirst();
            if (state.isEmpty()) {
                activeCitizenRoutes.remove(route.citizen(), route);
                if (route.notifyOwner()) settlementFeedback(player, "walk_stopped");
                continue;
            }
            // A serviced route goes to the tail even when its motion is deferred.
            activeCitizenRoutes.remove(route.citizen(), route);
            activeCitizenRoutes.put(route.citizen(), route);
            lastCitizenPathTick = uiTick;
            if (route.home() != null && (!(completedHomes instanceof Some<MinecraftHomes>(var homes))
                    || !homes.current(route.settlement(), route.anchor()).contains(route.home())
                    || !settlements.markerAt(route.settlement().dimension(), route.anchor()).isSomeAnd(route.settlement()::equals))) {
                activeCitizenRoutes.remove(route.citizen(), route);
                continue;
            }
            var held = stagedShelters.get(route.settlement().id());
            boolean construction = constructionRoute(held, route.citizen());
            boolean hauling = haulingCitizen(route.citizen());
            var occupied = occupiedRouteCells(snapshot, route.citizen(), route.task().expected(),
                    construction || hauling ? CitizenPathSearch.CONSTRUCTION_RADIUS : CitizenPathSearch.HORIZONTAL_RADIUS);
            if (publicWorksCitizen(route.citizen())
                    || (held != null && (held.phase() == BuilderPhase.APPROACHING || held.phase() == BuilderPhase.BUILDING_HOME)
                    && held.job().worker().equals(route.citizen()))) {
                avoidBuilderOwner(occupied, player, route.task().expected());
            }
            if (starterWorkshop != null && starterWorkshop.worker().equals(route.citizen())) {
                occupied.add(starterWorkshop.target());
            }
            boolean farming = farmingCitizen(route.citizen());
            if (farming) {
                avoidBuilderOwner(occupied, player, route.task().expected());
                blockFarmCells(occupied, farmOrder.field().bounds());
            }
            if ((cargoRecovery != null && cargoRecovery.worker().equals(route.citizen()))
                    || mealVisits.busy(route.citizen())) {
                avoidBuilderOwner(occupied, player, route.task().expected());
                blockRecoveryField(occupied, route.settlement(), route.task().expected());
            }
            boolean flatWork = hauling || farming;
            var witness = route.witness();
            if ((flatWork || construction) && needsDetachedWorkPlan(route)) {
                if (!flatWork) addStudySeats(route.settlement().dimension(), route.citizen(), occupied);
                var probe = new MinecraftCitizenPathProbe(player.level(), player, occupied);
                var task = route.task();
                if (witness == null || !witness.applies(task)
                        || (!flatWork && !witness.atFlatLowerBound())
                        || probe.read(task.expected(), witness.next()) != CitizenPathSearch.Edge.PASSABLE) {
                    var attempt = recoveryTravel.pulse(route.citizen(), task, route.settlement().territory(),
                            activeWorldBudget.child(SHELTER_PREVIEW_BUDGET),
                            point -> probe.standing(point) == CitizenPathSearch.Edge.PASSABLE);
                    if (attempt.waiting()) continue;
                    var path = attempt.witness();
                    witness = path.size() > 1 && path.size() - 1 <= task.remaining()
                            ? new CitizenWalkWitness(path, 0) : null;
                    if (witness != null && (!witness.applies(task)
                            || (!flatWork && !witness.atFlatLowerBound())
                            || probe.read(task.expected(), witness.next()) != CitizenPathSearch.Edge.PASSABLE)) {
                        witness = null;
                    }
                }
            } else {
                witness = null;
            }
            // Only a shortest-possible flat route may replace a builder's live
            // search: a longer detached route must not hide a scaffold shortcut.
            Result<CitizenPathSearch.Route, CitizenPathSearch.Failure> result = witness != null
                    ? ok(new CitizenPathSearch.Route(witness.next(), witness.remaining()))
                    : flatWork
                            ? findWoodTravel(player, route.settlement(), route.task().expected(), route.task().goal(), occupied)
                            : findCitizenRoute(player, route.settlement(), route.anchor(), state.orElseThrow(),
                                    route.task().goal(), occupied, construction);
            var appliedRoute = witness == route.witness() ? route : route.withWitness(witness);
            if (appliedRoute != route) activeCitizenRoutes.replace(route.citizen(), route, appliedRoute);
            if (route.provisionalBuild() && !result.ok().isSomeAnd(route.task()::fits)) {
                // Refuse the candidate, not the order. The builder's usual
                // stance/exit retry will pick another option without spending stock.
                activeCitizenRoutes.remove(route.citizen(), appliedRoute);
                continue;
            }
            if (result.isErr()) {
                var failure = result.err().toOptional().orElseThrow();
                int delay = CitizenRouteTask.retryDelay(failure, route.citizen());
                if (delay > 0) {
                    // Hold the goal and committed position. Other residents may use later ticks.
                    activeCitizenRoutes.replace(route.citizen(), appliedRoute, appliedRoute.deferredUntil(uiTick + delay));
                } else {
                    activeCitizenRoutes.remove(route.citizen(), appliedRoute);
                    if (route.notifyOwner()) settlementFeedback(player, "route_rejected", failure.toString());
                }
                continue;
            }
            if (moveCitizenStep(player, route.settlement(), route.anchor(), state.orElseThrow(),
                    route.task().expected(), result.ok().toOptional().orElseThrow(), false) == 0
                    && !deferUncommittedCitizenStep(appliedRoute, route.task().expected())) {
                activeCitizenRoutes.remove(route.citizen(), appliedRoute);
            }
        }
    }

    private static boolean constructionRoute(HeldShelter held, UUID citizen) {
        return held != null
                && (held.phase() == BuilderPhase.BUILDING_HOME || held.phase() == BuilderPhase.APPROACHING)
                && held.job().worker().equals(citizen);
    }

    private boolean haulingCitizen(UUID citizen) {
        return (woodHaul != null && woodHaul.order.worker().equals(citizen))
                || (wood != null && wood.tool().isSome() && wood.worker().equals(citizen))
                || (starterCraft != null && starterCraft.worker().equals(citizen))
                || (starterWorkshop != null && starterWorkshop.worker().equals(citizen))
                || (cargoRecovery != null && cargoRecovery.worker().equals(citizen))
                || mealVisits.busy(citizen);
    }

    private boolean farmingCitizen(UUID citizen) {
        return farmOrder != null && farmOrder.worker().equals(citizen);
    }

    private static boolean needsDetachedWorkPlan(ActiveCitizenRoute route) {
        return route.retryAt() != 0 || route.witness() != null
                || CitizenTravelPlanning.prefersInitialSnapshot(route.task());
    }

    private boolean deferUncommittedCitizenStep(ActiveCitizenRoute route, BlockPoint source) {
        int delay = route.task().retryDelayAfterUncommittedStep(source, route.citizen());
        return delay > 0 && activeCitizenRoutes.replace(route.citizen(), route, route.deferredUntil(uiTick + delay));
    }

    private Result<CitizenPathSearch.Route, CitizenPathSearch.Failure> findCitizenRoute(ServerPlayer player,
            SettlementRegistry.Settlement settlement, BlockPoint anchor,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.State state, BlockPoint goal,
            Set<BlockPoint> occupied) {
        return findCitizenRoute(player, settlement, anchor, state, goal, occupied, false);
    }

    private Result<CitizenPathSearch.Route, CitizenPathSearch.Failure> findCitizenRoute(ServerPlayer player,
            SettlementRegistry.Settlement settlement, BlockPoint anchor, CitizenPosition.State state, BlockPoint goal,
            Set<BlockPoint> occupied, boolean construction) {
        var rest = state.rest().toOptional().orElseThrow();
        var adapter = citizenProjectionAdapter(player, settlement, anchor, false,
                homeRoute(state.identity().citizen()));
        var blocked = new HashSet<>(occupied);
        addStudySeats(settlement.dimension(), state.identity().citizen(), blocked);
        var walk = new MinecraftCitizenPathProbe(player.level(), player, blocked);
        CitizenPathSearch.Reader shaft = (from, to) -> blocked.contains(to) ? CitizenPathSearch.Edge.BLOCKED
                : adapter.scaffoldEdge(state.identity().citizen(), settlement.id(), rest, from, to);
        return construction ? CitizenPathSearch.findConstruction(settlement.territory(), rest.point(), goal,
                activeWorldBudget, walk, shaft) : CitizenPathSearch.findWithScaffolding(settlement.territory(),
                rest.point(), goal, activeWorldBudget, walk, shaft);
    }

    /** Explicit single terrain step, using the same reservations, tick lifecycle and rollback as flat steps. */
    private int moveCitizenTerrainStep(ServerPlayer player, int index, BlockPos destination) {
        return withOwnedFoundingMarker(player, (settlement, anchor) -> {
            if (settlements.isDirty() || citizens.isDirty()) return settlementFeedback(player, "projection_pending_save");
            var snapshot = citizens.positionedCitizens(settlement.id());
            if (index >= snapshot.size()) return settlementFeedback(player, "route_index", snapshot.size());
            var state = snapshot.get(index);
            var citizen = state.identity().citizen();
            if (busyForWork(citizen)) {
                return settlementFeedback(player, "busy");
            }
            interruptIdleStep(citizen);
            var adapter = citizenProjectionAdapter(player, settlement, anchor);
            var from = state.rest().toOptional().orElseThrow();
            var target = new BlockPoint(destination.getX(), destination.getY(), destination.getZ());
            var planned = from.point().x() == target.x() && from.point().z() == target.z()
                    ? adapter.scaffoldMotion(from, target) : adapter.terrainMotion(from, target);
            return planned.match(
                    motion -> startCitizenMotion(player, settlement, anchor, citizen, adapter, motion),
                    () -> settlementFeedback(player, "step_blocked"));
        });
    }

    private int moveCitizenStep(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.State state,
            BlockPoint start, CitizenPathSearch.Route route) {
        return moveCitizenStep(player, settlement, anchor, state, start, route, true);
    }

    private int moveCitizenStep(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            CitizenPosition.State state, BlockPoint start, CitizenPathSearch.Route route, boolean notifyOwner) {
        if (route.distance() == 0) {
            return notifyOwner ? settlementFeedback(player, "step_arrived") : 0;
        }
        var citizen = state.identity().citizen();
        var adapter = citizenProjectionAdapter(player, settlement, anchor, false, homeRoute(citizen));
        var next = route.next();
        var planned = start.x() == next.x() && start.z() == next.z()
                ? adapter.scaffoldMotion(state.rest().toOptional().orElseThrow(), next)
                : CitizenStepMotion.between(start, next).ok();
        return planned.match(motion -> startCitizenMotion(player, settlement, anchor, citizen, adapter, motion,
                false, notifyOwner), () -> notifyOwner ? settlementFeedback(player, "step_blocked") : 0);
    }

    private int startCitizenMotion(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            UUID citizen, MinecraftCitizenProjection adapter, CitizenStepMotion motion) {
        return startCitizenMotion(player, settlement, anchor, citizen, adapter, motion, false);
    }

    private int startCitizenMotion(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            UUID citizen, MinecraftCitizenProjection adapter, CitizenStepMotion motion, boolean idle) {
        return startCitizenMotion(player, settlement, anchor, citizen, adapter, motion, idle, !idle);
    }

    private int startCitizenMotion(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            UUID citizen, MinecraftCitizenProjection adapter, CitizenStepMotion motion, boolean idle, boolean notifyOwner) {
        if (studySeatBlocked(settlement.dimension(), citizen, motion.end())
                || mealVisits.reserved(settlement.dimension(), citizen, motion.end())) {
            return notifyOwner ? settlementFeedback(player, "dispatch_reserved") : 0;
        }
        var projection = adapter.movable(citizen, settlement.id(), motion, 0);
        if (projection == null) {
            return notifyOwner ? settlementFeedback(player, "step_blocked") : 0;
        }
        var reservation = citizenMotionReservations.acquire(citizen, settlement.dimension(), motion);
        if (reservation.isErr()) {
            return notifyOwner ? settlementFeedback(player, "step_reserved",
                    reservation.err().toOptional().orElseThrow().toString()) : 0;
        }
        activeCitizenSteps.put(citizen, new ActiveCitizenStep(player, settlement, anchor, citizen,
                projection, motion, 0, reservation.ok().toOptional().orElseThrow(), idle, idle || homeRoute(citizen)));
        projection.beginStepVisual(motion);
        return 1;
    }

    private void tickCitizenMotion(MinecraftServer server) {
        // Stable bounded snapshot: at most CAPACITY leases. No native world work
        // is performed off-thread, and a completed step cannot starve the others.
        for (var active : List.copyOf(activeCitizenSteps.values())) {
            if (activeCitizenSteps.remove(active.citizen(), active)) {
                advanceCitizenMotion(server, active);
            }
        }
    }

    private void advanceCitizenMotion(MinecraftServer server, ActiveCitizenStep active) {
        boolean committed = false;
        boolean renewed = false;
        boolean blockedBeforeCommit = false;
        try {
            var player = active.player();
            if (server != activeServer || !currentUiPlayer(player) || settlements.isDirty()
                    || !dimension(player.level()).equals(active.settlement().dimension())) {
                return;
            }
            var adapter = citizenProjectionAdapter(player, active.settlement(), active.anchor(), true, active.passiveLife());
            var projection = adapter.movable(active.citizen(), active.settlement().id(), active.motion(), active.tick());
            if (projection != active.projection()) {
                blockedBeforeCommit = projection == null;
                return;
            }
            int nextTick = active.tick() + 1;
            var sample = active.motion().sample(nextTick).ok().toOptional().orElseThrow();
            if (sample.arrived()) {
                // Commit only at the final sample. Failed or interrupted motion
                // leaves the saved starting cell intact.
                var result = active.motion().scaffold()
                        ? citizens.climbScaffold(active.citizen(), active.settlement().dimension(),
                                active.motion().startRest(), active.motion().endRest(),
                                WorldSpatialCitizenSession.MIGRATION_CHUNK_CAPACITY)
                        : citizens.stepRest(active.citizen(), active.settlement().dimension(),
                                active.motion().startRest(), active.motion().endRest(),
                                WorldSpatialCitizenSession.MIGRATION_CHUNK_CAPACITY);
                if (result.isErr()) {
                    if (!active.idle()) settlementFeedback(player, "step_rejected", result.err().toOptional().orElseThrow().toString());
                    return;
                }
                committed = true;
            }
            float previousYaw = projection.getYRot();
            float yaw = CitizenStepFacing.yaw(previousYaw,
                    sample.x() - projection.getX(), sample.z() - projection.getZ());
            projection.snapTo(sample.x(), sample.y(), sample.z(), yaw, projection.getXRot());
            if (yaw != previousYaw) {
                projection.setYBodyRot(yaw);
                projection.setYHeadRot(yaw);
            }
            if (sample.arrived()) {
                citizenArrivalFacing.remember(active.citizen(), active.settlement().id(), active.motion().end(), yaw);
            } else {
                activeCitizenSteps.put(active.citizen(), new ActiveCitizenStep(player, active.settlement(), active.anchor(),
                        active.citizen(), projection, active.motion(), nextTick, active.lease(), active.idle(), active.passiveLife()));
                renewed = true;
            }
        } catch (RuntimeException failure) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.STEP)) {
                LOGGER.error("Cannot advance Living Realms citizen step {}", active.citizen(), failure);
            }
        } finally {
            if (!renewed) {
                citizenMotionReservations.release(active.lease());
            }
            if (committed) {
                advanceCitizenRoute(active);
                requestSave();
                // The normal projection pass reconciles a failed native
                // publication without destroying the living entity.
            } else if (!renewed) {
                var interrupted = activeCitizenRoutes.get(active.citizen());
                boolean deferred = blockedBeforeCommit && interrupted != null
                        && deferUncommittedCitizenStep(interrupted, active.motion().start());
                if (interrupted != null && !deferred) {
                    activeCitizenRoutes.remove(active.citizen(), interrupted);
                }
                settleInterruptedCitizen(server, active);
                if (!deferred && !active.idle() && (interrupted == null || interrupted.notifyOwner())
                        && currentUiPlayer(active.player())) {
                    settlementFeedback(active.player(), "step_interrupted");
                }
            }
        }
    }

    private void advanceCitizenRoute(ActiveCitizenStep active) {
        var route = activeCitizenRoutes.remove(active.citizen());
        if (route == null) {
            return;
        }
        var advanced = route.task().advance(active.motion());
        if (advanced.isOk()) {
            var task = advanced.ok().toOptional().orElseThrow();
            var witness = route.witness() == null ? null
                    : route.witness().afterCommitted(active.motion().start(), active.motion().end()).toOptional().orElse(null);
            activeCitizenRoutes.put(route.citizen(), new ActiveCitizenRoute(route.player(), route.settlement(),
                    route.anchor(), route.citizen(), task, route.startedAt(), route.home(), route.notifyOwner(), 0, witness, false));
        }
    }

    private void settleInterruptedCitizen(MinecraftServer server, ActiveCitizenStep active) {
        var existing = server.overworld().getEntityInAnyDimension(active.citizen());
        var entity = active.projection();
        if (existing != entity || !entity.isAlive() || !entity.belongsToProjection(active.settlement().id())) {
            return;
        }
        entity.stopStepVisual();
        var player = active.player();
        if (server != activeServer || settlements.isDirty() || !currentUiPlayer(player)
                || !dimension(player.level()).equals(active.settlement().dimension())) {
            return;
        }
        var adapter = citizenProjectionAdapter(player, active.settlement(), active.anchor(), true, active.passiveLife());
        var rest = active.motion().startRest();
        if (adapter.canSettleInPlace(entity, active.settlement().id(), rest, rest)) {
            MinecraftCitizenProjection.settleInPlace(entity, rest);
        }
        // If that corridor is blocked, retain the projection. The normal
        // bounded projection pass can admit another rest once it is safe.
    }

    private MinecraftCitizenProjection citizenProjectionAdapter(ServerPlayer player,
            SettlementRegistry.Settlement value, BlockPoint anchor) {
        return citizenProjectionAdapter(player, value, anchor, false);
    }

    private boolean homeRoute(UUID citizen) {
        var route = activeCitizenRoutes.get(citizen);
        return route != null && route.home() != null;
    }

    private boolean ownerInSettlement(ServerPlayer player, SettlementRegistry.Settlement value) {
        var pos = player.blockPosition();
        return settlements.at(dimension(player.level()), new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                .isSomeAnd(value::equals);
    }

    /**
     * Passive resident life only. Outside the settlement, require the trusted
     * unpublished integrated-world policy, the authenticated founder and the
     * same dimension. Native per-cell permission and loaded-terrain checks remain.
     */
    private boolean residentLifeScope(ServerPlayer player, SettlementRegistry.Settlement value) {
        if (!currentUiPlayer(player) || player.isSpectator() || !player.mayBuild()
                || !player.getUUID().equals(value.founder()) || !dimension(player.level()).equals(value.dimension()))
            return false;
        return CitizenIdleRoam.permitsLife(true, ownerInSettlement(player, value), privateScaffoldOwner(player));
    }

    private MinecraftCitizenProjection citizenProjectionAdapter(ServerPlayer player,
            SettlementRegistry.Settlement value, BlockPoint anchor, boolean inFlight) {
        return citizenProjectionAdapter(player, value, anchor, inFlight, false);
    }

    private MinecraftCitizenProjection citizenProjectionAdapter(ServerPlayer player,
            SettlementRegistry.Settlement value, BlockPoint anchor, boolean inFlight, boolean passiveLife) {
        var level = player.level();
        return new MinecraftCitizenProjection(level, player, value.territory(), (citizen, rest) -> {
            if (!currentUiPlayer(player) || player.level() != level || settlements.isDirty()
                    || (!inFlight && citizens.isDirty())) {
                return false;
            }
            if (passiveLife ? !residentLifeScope(player, value) : !ownerInSettlement(player, value)) {
                return false;
            }
            var members = settlements.ownedPolityMembers(player.getUUID());
            if (members.isEmpty() || !settlements.markerAt(value.dimension(), anchor).isSomeAnd(value::equals)
                    || !foundingMarkerAvailable(player, anchor, members.getFirst().id().equals(value.id()))) {
                return false;
            }
            return citizens.matchesRest(value.id(), citizen, rest);
        }, citizens::appearance, citizen -> workOccupation(value.id(), citizen),
                citizenArrivalFacing, residentFamilyLookup);
    }

    private Option<CitizenFamilySnapshot> residentFamily(ServerPlayer viewer, UUID settlement, UUID citizen) {
        if (citizens == null || settlements == null || viewer.level().getServer() != activeServer
                || !currentUiPlayer(viewer)) return none();
        var position = viewer.blockPosition();
        return settlements.at(dimension(viewer.level()),
                new BlockPoint(position.getX(), position.getY(), position.getZ()))
                .filter(value -> value.id().equals(settlement) && value.founder().equals(viewer.getUUID()))
                .filter(value -> uiIngress.admit(viewer.getUUID()))
                .andThen(value -> citizens.family(settlement, citizen));
    }

    /**
     * Advance relative to the persisted simulation day, not the mutable vanilla
     * daylight clock. Only explicitly opted-in, currently authorized and fully
     * loaded supply regions can authorize conception or delivery.
     */
    private void tickDemography(MinecraftServer server) {
        if (server != activeServer || citizens == null || settlements == null
                || uiTick % DEMOGRAPHY_DAY_TICKS != 0) {
            return;
        }
        long seed = server.overworld().getSeed();
        long nextDay = Math.incrementExact(citizens.day());
        citizens.simulateDay(seed, nextDay,
                DEMOGRAPHY_EVENT_BUDGET, DEMOGRAPHY_PAIR_BUDGET,
                this::demographicResources, (mother, father) -> true); // Family exclusivity is enforced by the session.
        if (foodRations instanceof Some<MinecraftFoodRations>(var ledger)) {
            if (ledger.advanceDay(citizens.day())) ledger.queueSave(server);
        }
    }

    /** Explicit operator and founder opt-in to a bounded, dedicated supply area.
     * The grant is runtime-only; a restart requires fresh authorization.
     */
    /** Explicit saved designation; no block placement or chunk loading. */
    private int registerStudyArea(ServerPlayer player) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!ExperimentalFeatures.enabled() || !activeServer.getPlayerList().isOp(player.nameAndId())
                    || !RealmWandItem.holdingWand(player)
                    || !(selectionBounds(player) instanceof Some<Cuboid>(var region))
                    || !CitizenMentorship.studyAreaEligible(region, value.territory())) {
                player.sendSystemMessage(Component.literal("Study area denied: experimental mode, operator, owned marker, wand selection and at most "
                        + CitizenMentorship.MAX_STUDY_CELLS + " blocks required."));
                return 0;
            }
            if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) {
                player.sendSystemMessage(Component.literal("Study area storage is unavailable."));
                return 0;
            }
            switch (registry.register(value, anchor, region)) {
                case REFUSED -> {
                    player.sendSystemMessage(Component.literal("Study area capacity or location refused."));
                    return 0;
                }
                case ASSIGNED -> registry.queueSave(activeServer);
                case SAME -> { }
            }
            var school = registry.entry(value.id()).toOptional().orElseThrow();
            player.sendSystemMessage(Component.literal("School registered: " + region.volume()
                    + " blocks; " + schoolPolicyStatus(school.policy())
                    + (school.autoStaff() ? "; automatic staffing" : "")
                    + ". " + schoolRosterStatus(school)));
            return 1;
        });
    }

    private int configureStudyArea(ServerPlayer player, String subject, int opens, int closes) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!ExperimentalFeatures.enabled() || !activeServer.getPlayerList().isOp(player.nameAndId())) return 0;
            if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return 0;
            CitizenSchoolPolicy policy;
            try {
                policy = new CitizenSchoolPolicy(subject, opens, closes);
            } catch (IllegalArgumentException invalid) {
                player.sendSystemMessage(Component.literal("Subject must be all, builder, farmer, crafter, woodworker or miner."));
                return 0;
            }
            switch (registry.configure(value, anchor, policy)) {
                case REFUSED -> {
                    player.sendSystemMessage(Component.literal("Register a current owned study area first."));
                    return 0;
                }
                case ASSIGNED -> registry.queueSave(activeServer);
                case SAME -> { }
            }
            player.sendSystemMessage(Component.literal("School policy: " + schoolPolicyStatus(policy)));
            return 1;
        });
    }

    private int assignSchoolTeacher(ServerPlayer player, String target) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!ExperimentalFeatures.enabled() || !activeServer.getPlayerList().isOp(player.nameAndId())) return 0;
            if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return 0;
            var area = registry.entry(value.id()).toOptional().orElse(null);
            if (area == null || !area.matches(value, anchor)) {
                player.sendSystemMessage(Component.literal("Register a current owned study area first."));
                return 0;
            }
            if (target.equals("managed")) {
                var change = registry.managedStaff(value, anchor);
                if (change == MinecraftStudyAreas.Change.REFUSED) return 0;
                if (change == MinecraftStudyAreas.Change.ASSIGNED) registry.queueSave(activeServer);
                player.sendSystemMessage(Component.literal("Managed school staffing enabled."));
                return 1;
            }
            java.util.Optional<UUID> teacher = java.util.Optional.empty();
            if (!target.equals("auto")) {
                UUID id;
                try {
                    id = UUID.fromString(target);
                } catch (IllegalArgumentException invalid) {
                    player.sendSystemMessage(Component.literal("Use a citizen UUID, auto or managed."));
                    return 0;
                }
                var resident = citizens.positionedCitizens(value.id()).stream()
                        .filter(row -> row.identity().citizen().equals(id)).findFirst();
                if (resident.isEmpty() || !resident.get().life().isSomeAnd(life ->
                        CitizenMentorship.mentorEligible(life, citizens.day()))
                        || !schoolTeacherQualified(area.policy(), resident.get().skills().unwrapOr(CitizenSkills.EMPTY))) {
                    player.sendSystemMessage(Component.literal("Teacher must be a positioned adult resident qualified for the school subject."));
                    return 0;
                }
                teacher = java.util.Optional.of(id);
            }
            switch (registry.assignTeacher(value, anchor, teacher)) {
                case REFUSED -> {
                    player.sendSystemMessage(Component.literal("Teacher assignment refused; citizen may already be assigned to another school."));
                    return 0;
                }
                case ASSIGNED -> registry.queueSave(activeServer);
                case SAME -> { }
            }
            player.sendSystemMessage(Component.literal("School teacher: " + teacher.map(UUID::toString).orElse("automatic selection")));
            return 1;
        });
    }

    /** Read-only logical education report; does not require the resident to be projected. */
    private int educationProfile(ServerPlayer player, String target) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            UUID id;
            try {
                id = UUID.fromString(target);
            } catch (IllegalArgumentException invalid) {
                player.sendSystemMessage(Component.literal("Use a citizen UUID."));
                return 0;
            }
            if (!citizens.isResident(value.id(), id)) {
                player.sendSystemMessage(Component.literal("No resident with that identity in this settlement."));
                return 0;
            }
            var life = citizens.lifeProfile(id).toOptional();
            if (life.isEmpty()) {
                player.sendSystemMessage(Component.literal("Resident life profile unavailable."));
                return 0;
            }
            var education = citizens.education(id).unwrapOr(CitizenEducation.EMPTY);
            var skills = citizens.skills(id).unwrapOr(CitizenSkills.EMPTY);
            player.sendSystemMessage(Component.literal("Education profile " + id + "; "
                    + (education.graduationAge(life.get(), citizens.day()) ? "graduation age reached" : "not graduated")));
            for (var trade : CitizenSkills.Trade.values()) {
                player.sendSystemMessage(Component.literal(trade.name() + ": "
                        + education.taughtExperience(trade) + " taught XP, "
                        + education.completedLessons(trade) + " lessons, "
                        + education.qualification(trade, life.get(), citizens.day()).name()
                        + "; total XP " + skills.experience(trade) + ", rank " + skills.rank(trade).name()));
            }
            return 1;
        });
    }

    private int changeSchoolRoster(ServerPlayer player, String target, boolean add) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!ExperimentalFeatures.enabled() || !activeServer.getPlayerList().isOp(player.nameAndId())) return 0;
            if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return 0;
            var area = registry.entry(value.id()).toOptional().orElse(null);
            if (area == null || !area.matches(value, anchor)) {
                player.sendSystemMessage(Component.literal("Register a current owned study area first."));
                return 0;
            }
            MinecraftStudyAreas.Change result;
            if (target == null) {
                result = registry.automaticRoster(value, anchor);
            } else {
                UUID id;
                try {
                    id = UUID.fromString(target);
                } catch (IllegalArgumentException invalid) {
                    player.sendSystemMessage(Component.literal("Use a citizen UUID."));
                    return 0;
                }
                if (add && citizens.positionedCitizens(value.id()).stream().noneMatch(row ->
                        row.identity().citizen().equals(id) && row.life().isSomeAnd(life ->
                                CitizenMentorship.learnerEligible(life, citizens.day())))) {
                    player.sendSystemMessage(Component.literal("Pupil must be a positioned adolescent resident."));
                    return 0;
                }
                result = registry.changeRoster(value, anchor, id, add);
            }
            switch (result) {
                case REFUSED -> {
                    player.sendSystemMessage(Component.literal("Enrollment refused: roster capacity or conflicting school role."));
                    return 0;
                }
                case ASSIGNED -> registry.queueSave(activeServer);
                case SAME -> { }
            }
            var updated = registry.entry(value.id()).toOptional().orElseThrow();
            player.sendSystemMessage(Component.literal("School roster: " + schoolRosterStatus(updated)));
            return 1;
        });
    }

    private int configureManagedEnrollment(ServerPlayer player, boolean enabled) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!ExperimentalFeatures.enabled() || !activeServer.getPlayerList().isOp(player.nameAndId())) return 0;
            if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return 0;
            var change = registry.managedRoster(value, anchor, enabled);
            if (change == MinecraftStudyAreas.Change.REFUSED) return 0;
            if (change == MinecraftStudyAreas.Change.ASSIGNED) registry.queueSave(activeServer);
            player.sendSystemMessage(Component.literal("School roster: "
                    + schoolRosterStatus(registry.entry(value.id()).toOptional().orElseThrow())));
            return 1;
        });
    }

    private static String schoolRosterStatus(MinecraftStudyAreas.Entry area) {
        return area.roster().map(roster -> (area.autoEnroll() ? "managed; " : "manual; ")
                + roster.size() + "/" + MinecraftStudyAreas.ROSTER_CAPACITY
                + " enrolled: " + roster).orElse("open enrollment");
    }

    /** At most 32 x 8 direct logical checks once per persisted simulation day.
     * Unplaced residents are checked by identity; missing biological profiles alone never cause removal.
     */
    private void pruneSchoolRosters() {
        if (!ExperimentalFeatures.enabled() || schoolRosterPrunedDay == citizens.day()
                || !(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return;
        schoolRosterPrunedDay = citizens.day();
        boolean changed = false;
        for (var area : registry.snapshot()) {
            var dimension = new NamespacedId(area.dimension().getNamespace(), area.dimension().getPath());
            var anchor = new BlockPoint(area.anchor().getX(), area.anchor().getY(), area.anchor().getZ());
            var current = settlements.at(dimension, anchor).toOptional().orElse(null);
            if (current == null || !area.matches(current, anchor)) continue;
            changed |= registry.pruneRoster(area, id -> {
                if (!citizens.isResident(area.settlement(), id)) return true;
                return citizens.lifeProfile(id).isSomeAnd(life ->
                        !CitizenMentorship.learnerEligible(life, citizens.day()));
            });
        }
        if (changed) registry.queueSave(activeServer);
    }

    /** Recruit the first available qualified resident in the bounded projection rotation.
     * An unloaded but still qualified incumbent is not a vacancy. */
    private void autoStaffSchool(SettlementRegistry.Settlement settlement, BlockPoint anchor,
            CitizenPosition.State state) {
        if (!ExperimentalFeatures.enabled() || !(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return;
        var area = registry.entry(settlement.id()).toOptional().orElse(null);
        if (area == null || !area.matches(settlement, anchor) || !area.autoStaff()) return;
        if (area.teacher().isPresent()) {
            UUID incumbent = area.teacher().get();
            if (citizens.isResident(settlement.id(), incumbent)
                    && citizens.lifeProfile(incumbent).isSomeAnd(life -> CitizenMentorship.mentorEligible(life, citizens.day()))
                    && schoolTeacherQualified(area.policy(), citizens.skills(incumbent).unwrapOr(CitizenSkills.EMPTY))) return;
        }
        UUID id = state.identity().citizen();
        if (state.position().isNone() || !state.life().isSomeAnd(life -> CitizenMentorship.mentorEligible(life, citizens.day()))
                || !schoolTeacherQualified(area.policy(), state.skills().unwrapOr(CitizenSkills.EMPTY))
                || busyOutsideLesson(id) || lessons.busy(id) || visitingSchool(id)
                || activeCitizenSteps.containsKey(id)
                || lessons.snapshot().stream().anyMatch(lesson -> lesson.settlement().id().equals(settlement.id()))
                || studyVisits.snapshot().stream().anyMatch(visit -> visit.offer.settlement().id().equals(settlement.id()))) return;
        if (registry.recruitTeacher(area, id) == MinecraftStudyAreas.Change.ASSIGNED) registry.queueSave(activeServer);
    }

    /** Reuse the bounded projection turn; never scan a whole population to fill a class. */
    private void autoEnrollSchoolPupil(SettlementRegistry.Settlement settlement, BlockPoint anchor,
            CitizenPosition.State state) {
        if (!ExperimentalFeatures.enabled() || !(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return;
        var area = registry.entry(settlement.id()).toOptional().orElse(null);
        UUID id = state.identity().citizen();
        if (area == null || !area.matches(settlement, anchor) || !area.autoEnroll()
                || area.roster().orElseThrow().size() >= MinecraftStudyAreas.ROSTER_CAPACITY
                || area.allowsLearner(id) || state.position().isNone()
                || !state.life().isSomeAnd(life -> CitizenMentorship.learnerEligible(life, citizens.day()))) return;
        // The current entry identity is the lease authority; avoid interrupting an active class.
        if (lessons.snapshot().stream().anyMatch(lesson -> lesson.settlement().id().equals(settlement.id()))
                || studyVisits.snapshot().stream().anyMatch(visit -> visit.offer.settlement().id().equals(settlement.id()))) return;
        if (registry.changeRoster(settlement, anchor, id, true) == MinecraftStudyAreas.Change.ASSIGNED) {
            registry.queueSave(activeServer);
        }
    }

    private static boolean schoolTeacherQualified(CitizenSchoolPolicy policy, CitizenSkills skills) {
        for (var trade : CitizenSkills.Trade.values()) {
            if (policy.allows(trade) && CitizenMentorship.qualified(skills, trade)) return true;
        }
        return false;
    }

    private String schoolPolicyStatus(CitizenSchoolPolicy policy) {
        return policy.subject() + "; hours " + (policy.opens() == policy.closes() ? "all day"
                : policy.opens() + "–" + policy.closes()) + "; "
                + (policy.openAt(uiTick) ? "open" : "closed")
                + " at simulation tick " + uiTick % CitizenSchoolPolicy.DAY_TICKS;
    }

    private int clearStudyArea(ServerPlayer player) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!activeServer.getPlayerList().isOp(player.nameAndId())) return 0;
            if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) {
                player.sendSystemMessage(Component.literal("Study area storage is unavailable."));
                return 0;
            }
            boolean removed = registry.clear(value);
            if (removed) registry.queueSave(activeServer);
            player.sendSystemMessage(Component.literal(removed ? "Study area cleared." : "No owned study area registered."));
            return removed ? 1 : 0;
        });
    }

    private int studyAreaStatus(ServerPlayer player) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) {
                player.sendSystemMessage(Component.literal("Study area storage is unavailable; mentorship disabled."));
                return 0;
            }
            var area = registry.entry(value.id()).toOptional().orElse(null);
            player.sendSystemMessage(Component.literal(area == null ? "No study area; local learning enabled."
                    : !area.matches(value, anchor) ? "Study area is stale; register again or clear."
                            : "Study area: " + area.bounds().min() + " to " + area.bounds().max()
                                    + "; " + schoolPolicyStatus(area.policy())
                                    + "; teacher " + area.teacher().map(UUID::toString).orElse("automatic selection")
                                    + (area.autoStaff() ? " (managed staffing)" : "")
                                    + "; " + schoolRosterStatus(area)
                                    + "; family lessons may take place outside."));
            return 1;
        });
    }

    private boolean supplyOwnerAllowed(ServerPlayer player) {
        return activeServer != null && (activeServer.getPlayerList().isOp(player.nameAndId())
                || (activeServer.isSingleplayer() && !activeServer.isDedicatedServer()
                    && !activeServer.isPublished()
                    && activeServer.isSingleplayerOwner(new net.minecraft.server.players.NameAndId(player.getGameProfile()))));
    }

    private int enableFoodRations(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, String expected) {
        if (!privateScaffoldOwner(player) || !(foodRations instanceof Some<MinecraftFoodRations>(var registry))) {
            return settlementFeedback(player, "ration_unavailable");
        }
        // A fresh single-block selection is explicit consent to this food source.
        // Never derive the assignment from the construction stock or a stale dialog.
        var stock = selectedMealStock(player, settlement, anchor)
                .filter(point -> SettlementDialog.stockArgument(point).equals(expected)).orElse(null);
        if (stock == null || !registry.enable(settlement, stock)) return settlementFeedback(player, "ration_stock");
        mealReviewTicket = null;
        registry.queueSave(activeServer);
        settlementFeedback(player, "ration_enabled");
        return 1;
    }

    private java.util.Optional<BlockPoint> selectedMealStock(ServerPlayer player,
            SettlementRegistry.Settlement settlement, BlockPoint marker) {
        return singleSelectedStock(player, settlement).toOptional()
                .filter(stock -> breadSupplyCurrent(settlement, marker, stock)
                        && new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(stock) != null);
    }

    private int registerSupply(ServerPlayer player) {
        return withOwnedFoundingMarker(player, (value, anchor) -> registerSupplyAt(player, value, anchor));
    }

    /** Explicit designation by the owner; never performed by resident simulation. */
    private int registerSupplyAt(ServerPlayer player, SettlementRegistry.Settlement value, BlockPoint anchor) {
        if (!supplyOwnerAllowed(player)
                || !RealmWandItem.holdingWand(player)
                || !(selectionBounds(player) instanceof Some<Cuboid>(var region))
                || !DemographicSupplySurvey.eligible(region, value.territory())
                || !(supplyRegions instanceof Some<MinecraftSupplyRegions>(var registry))) {
            return settlementFeedback(player, "development_food_register_denied", DemographicSupplySurvey.MAX_CELLS);
        }
        if (lastShelterRouteCheck == uiTick) return settlementFeedback(player, "busy");
        lastShelterRouteCheck = uiTick;
        boolean capital = settlements.ownedPolityMembers(player.getUUID()).getFirst().id().equals(value.id());
        var observation = DemographicSupplySurvey.observe(region, value.territory(),
                new MinecraftDemographicSupplyReader(player, region));
        if (!observation.verified()) return settlementFeedback(player, "development_food_register_unverified");
        if (observation.foodUnits() == 0) return settlementFeedback(player, "development_food_foundation_empty");
        if (!registry.assign(value, anchor, capital, region)) return settlementFeedback(player, "development_food_register_denied", DemographicSupplySurvey.MAX_CELLS);
        registry.queueSave(activeServer);
        settlementFeedback(player, "development_food_registered", observation.foodUnits(), observation.beds());
        return 1;
    }

    private int clearSupply(ServerPlayer player) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!supplyOwnerAllowed(player) || !(supplyRegions instanceof Some<MinecraftSupplyRegions>(var registry))) {
                return settlementFeedback(player, "unavailable");
            }
            boolean removed = registry.clear(value.id());
            if (removed) registry.queueSave(activeServer);
            player.sendSystemMessage(Component.literal(removed ? "Supply registration cleared." : "No registered supply region."));
            return removed ? 1 : 0;
        });
    }

    private int supplyStatus(ServerPlayer player) {
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            var observation = demographicResources(value.id());
            long pending = citizens.pendingBirthsFor(value.id());
            player.sendSystemMessage(Component.literal("Day " + citizens.day() + "; residents "
                    + citizens.countFor(value.id()) + "; pending births " + pending + "; verified "
                    + observation.verified() + "; beds " + observation.beds() + "; food items " + observation.foodUnits()));
            return 1;
        });
    }

    private MinecraftSupplyRegions.Region supplyRegion(UUID settlement) {
        return supplyRegions.toOptional().map(registry -> registry.get(settlement)).orElse(null);
    }

    private CitizenWorldContracts.ResourceObservation demographicResources(UUID settlement) {
        var region = supplyRegion(settlement);
        if (region == null || activeServer == null) return DemographicSupplySurvey.UNKNOWN;
        var owner = activeServer.getPlayerList().getPlayer(region.founder());
        if (owner == null || !currentUiPlayer(owner) || owner.isSpectator() || !owner.mayBuild()
                || !supplyOwnerAllowed(owner)
                || !dimension(owner.level()).toString().equals(region.dimension().toString())
                || !foundingMarkerAvailable(owner, region.anchor(), region.capital())) {
            return DemographicSupplySurvey.UNKNOWN;
        }
        var current = settlements.markerAt(dimension(owner.level()), region.anchor());
        if (!(current instanceof Some<SettlementRegistry.Settlement>(var value))
                || !region.matches(value, region.anchor())) {
            return DemographicSupplySurvey.UNKNOWN;
        }
        var supply = DemographicSupplySurvey.observe(region.bounds(), value.territory(),
                new MinecraftDemographicSupplyReader(owner, region.bounds()));
        if (!supply.verified()) return supply;
        var extra = observedHomes(owner, value, region.anchor(), region.bounds());
        // Only extra confirmed beds can increase the existing verified supply.
        // Never double count a bed whose home layer intersects the original survey.
        return new CitizenWorldContracts.ResourceObservation(true, supply.foodUnits(),
                supply.beds() + extra.additionalBeds());
    }

    private record HomeCapacity(int homes, int additionalBeds, int unknown) {}

    private HomeCapacity observedHomes(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, Cuboid existingSupply) {
        if (!(completedHomes instanceof Some<MinecraftHomes>(var registry))) return new HomeCapacity(0, 0, 1);
        int count = 0, beds = 0, unknown = 0;
        for (var home : registry.current(settlement, anchor)) {
            count++;
            if (existingSupply != null && home.bedLayer().intersects(existingSupply)) continue;
            var observed = MinecraftDemographicSupplyReader.homeBeds(owner, home);
            if (observed.isPresent()) beds += observed.getAsInt();
            else unknown++;
        }
        return new HomeCapacity(count, beds, unknown);
    }

    /** Bounded global projection batch per second, even when many settlements or players exist. */
    private void tickCitizenProjection(MinecraftServer server) {
        if (server != activeServer || settlements == null || citizens == null
                || uiTick % CITIZEN_PROJECTION_INTERVAL_TICKS != 0
                || settlements.isDirty() || citizens.isDirty()) {
            return;
        }
        pruneSchoolRosters();
        lessonSearchesRemaining = Math.min(LESSON_SEARCHES_PER_PROJECTION, lessons.remaining());
        var turn = citizens.projectionBatch(citizenProjectionCursor, CITIZEN_PROJECTION_BUDGET);
        citizenProjectionCursor = turn.nextIndex();
        var maintenance = citizens.maintainSpatial(turn, WorldSpatialCitizenSession.MIGRATION_CHUNK_CAPACITY,
                CITIZEN_RECLAIM_BUDGET);
        if (maintenance.changed()) {
            requestSave();
            return; // Publish the new partition layout before reconciling native entities.
        }
        var ready = new ArrayList<PendingIdleStep>(CITIZEN_PROJECTION_BUDGET);
        turn.candidates().forEach(candidate -> {
            if (citizens.isDirty() || settlements.isDirty() || !citizens.projectionLocationCurrent(candidate)) return;
            var value = candidate.settlement();
            var candidateId = candidate.state().identity().citizen();
            if (activeCitizenSteps.containsKey(candidateId)
                    || (transportRoutes != null && transportRoutes.moving(candidateId))) {
                return; // A transient intermediate sample is not a stale projection.
            }
            var existing = server.overworld().getEntityInAnyDimension(candidate.state().identity().citizen());
            if (existing != null) {
                // A collision with an unrelated or unbound entity is never authorization to delete it.
                if (!(existing instanceof CitizenEntity projection) || !projection.belongsToProjection(value.id())
                        || !projection.isAlive()) return;
                var rest = candidate.state().rest().toOptional();
                if (rest.isEmpty() || !value.dimension().equals(dimension(projection.level()))) {
                    projection.discard();
                    return; // Retry only after vanilla has retired the old entity.
                }
            }
            var player = server.getPlayerList().getPlayer(value.founder());
            if (player == null || !currentUiPlayer(player) || player.isSpectator() || !player.mayBuild()
                    || !dimension(player.level()).equals(value.dimension())) {
                return;
            }
            boolean ownerLocal = ownerInSettlement(player, value);
            if (!residentLifeScope(player, value)) return;
            var members = settlements.ownedPolityMembers(player.getUUID());
            for (var member : members) {
                if (member.id().equals(value.id()) && foundingMarkerAvailable(player, member.anchor(),
                        members.getFirst().id().equals(value.id()))) {
                    if (candidate.state().position().isNone()) {
                        if (ownerLocal) placeWaitingCitizens(player, value.id(), member.anchor());
                        return; // Projection waits for the logical placement checkpoint.
                    }
                    if (ownerLocal) {
                        autoStaffSchool(value, member.anchor(), candidate.state());
                        autoEnrollSchoolPupil(value, member.anchor(), candidate.state());
                    }
                    var adapter = citizenProjectionAdapter(player, value, member.anchor(), false, true);
                    var rest = candidate.state().rest().toOptional().orElseThrow();
                    if (existing instanceof CitizenEntity projection) {
                        var site = adapter.site(value.id(), rest);
                        if (site == CitizenProjectionBatch.Site.BLOCKED) {
                            recoverCitizenRest(candidate, adapter, projection);
                        } else if (site == CitizenProjectionBatch.Site.READY) {
                            if (!MinecraftCitizenProjection.atFeet(projection, rest.feet())
                                    && adapter.canSettleInPlace(projection, value.id(), rest, rest)) {
                                MinecraftCitizenProjection.settleInPlace(projection, rest);
                            }
                            adapter.refreshAppearance(projection, value.id(), rest);
                            syncMealCarryVisual(projection, value.id());
                            if (ownerLocal && offerMealRecovery(player, value, member.anchor(), candidate.state(), projection, rest)) return;
                            if (ownerLocal && offerCargoRecovery(player, value, member.anchor(), candidate.state(), projection, rest)) return;
                            ready.add(new PendingIdleStep(player, candidate, member.anchor(),
                                    members.getFirst().id().equals(value.id()), projection));
                        }
                    } else {
                        var report = CitizenProjectionBatch.reconcile(List.of(candidate.state()), value.id(), 0, adapter)
                                .ok().toOptional().orElseThrow();
                        if (report.blocked() != 0 || report.rejected() != 0) recoverCitizenRest(candidate, adapter, null);
                    }
                    return;
                }
            }
        });
        if (citizens.isDirty() || settlements.isDirty()) return;
        // First arbitrate meals among this already reconciled batch. No population scan
        // or additional native projections; preserve ordinary order for other activities.
        PendingIdleStep admittedMeal = null;
        if (!mealVisits.full() && lastCitizenPathTick != uiTick && !mealDebitUncertain) {
            var ordered = io.github.f000nkkk.livingrealms.core.settlement.CitizenMealPolicy.orderCandidates(
                    ready, this::mealPriorityDebt, mealAdmissionPhase);
            for (var offer : ordered) {
                if (lastCitizenPathTick == uiTick || citizens.isDirty() || settlements.isDirty()) break;
                if (!liveProjectionOffer(offer) || !ownerInSettlement(offer.player(), offer.candidate().settlement())) continue;
                var candidate = offer.candidate();
                if (offerMealVisit(offer.player(), candidate.settlement(), offer.anchor(), candidate.state(),
                        offer.projection(), candidate.state().rest().toOptional().orElseThrow())) {
                    mealAdmissionPhase = io.github.f000nkkk.livingrealms.core.settlement.CitizenMealPolicy.nextPhase(mealAdmissionPhase);
                    admittedMeal = offer;
                    break;
                }
            }
        }
        for (var offer : ready) {
            if (offer == admittedMeal || citizens.isDirty() || settlements.isDirty() || !liveProjectionOffer(offer)) continue;
            var candidate = offer.candidate();
            if (ownerInSettlement(offer.player(), candidate.settlement())) {
                tryStartLesson(offer.player(), candidate.settlement(), offer.anchor(), candidate.state(),
                        offer.projection(), candidate.state().rest().toOptional().orElseThrow());
            }
            offerIdleCitizenStep(offer.player(), candidate, offer.anchor(), offer.capital(), offer.projection());
        }
    }

    private boolean liveProjectionOffer(PendingIdleStep offer) {
        var candidate = offer.candidate();
        var projection = offer.projection();
        return citizens.projectionLocationCurrent(candidate) && currentUiPlayer(offer.player())
                && projection.isAlive() && projection.level() == offer.player().level()
                && projection.belongsToProjection(candidate.settlement().id())
                && !activeCitizenSteps.containsKey(projection.getUUID())
                && candidate.state().rest().isSomeAnd(rest -> MinecraftCitizenProjection.atFeet(projection, rest.feet()));
    }

    private int mealPriorityDebt(PendingIdleStep offer) {
        var candidate = offer.candidate();
        var id = candidate.state().identity().citizen();
        var receipt = foodRations.toOptional().map(ledger -> ledger.get(candidate.settlement().id())).orElse(null);
        return receipt == null ? 0 : receipt.debt(id);
    }

    /** Search only the loaded local entities around a projected adolescent,
     * never materialize an entire settlement to find a teacher. */
    private void tryStartLesson(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, CitizenPosition.State state, CitizenEntity learner, CitizenPosition.Rest rest) {
        if (!ExperimentalFeatures.enabled() || lessonSearchesRemaining <= 0
                || !lessons.hasRoom(settlement.id()) || citizens.isDirty() || settlements.isDirty()) return;
        UUID student = state.identity().citizen();
        if (lessons.busy(student) || visitingSchool(student)) return;
        long day = citizens.day();
        if (!state.life().isSomeAnd(life -> CitizenMentorship.learnerEligible(life, day))
                || !availableLessonParticipant(player, settlement, student, rest, learner)) return;
        if (!(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))) return;
        var area = registry.entry(settlement.id()).toOptional().orElse(null);
        if (area != null && !area.matches(settlement, anchor)) return;
        Option<Cuboid> studyBounds = area == null ? none() : some(area.bounds());
        var studentSkills = state.skills().unwrapOr(CitizenSkills.EMPTY);
        // Only a genuinely eligible learner consumes a search slot, even if no mentor is found.
        lessonSearchesRemaining--;
        var nearby = new ArrayList<CitizenEntity>(LESSON_NEARBY_LIMIT);
        // Reserve up to two candidate slots for recorded parents, even if the
        // spatial query's entity order would otherwise hide them.
        if (state.lineage() instanceof Some<CitizenLineage>(var lineage)
                && lineage instanceof CitizenLineage.Parents(var mother, var father)) {
            for (var parent : List.of(mother, father)) {
                if (player.level().getEntityInAnyDimension(parent) instanceof CitizenEntity teacher
                        && teacher != learner && teacher.level() == learner.level() && teacher.isAlive()
                        && lessonDistanceSquared(learner, teacher) <= LESSON_RADIUS * LESSON_RADIUS) {
                    nearby.add(teacher);
                }
            }
        }
        // A saved teacher receives one of the existing bounded candidate slots.
        if (area != null && area.teacher().isPresent()
                && player.level().getEntityInAnyDimension(area.teacher().get()) instanceof CitizenEntity assigned
                && assigned != learner && assigned.isAlive() && assigned.level() == learner.level()
                && !nearby.contains(assigned) && lessonDistanceSquared(learner, assigned) <= LESSON_RADIUS * LESSON_RADIUS) {
            nearby.add(assigned);
        }
        var others = new ArrayList<CitizenEntity>(LESSON_NEARBY_LIMIT - nearby.size());
        player.level().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(CitizenEntity.class),
                learner.getBoundingBox().inflate(LESSON_RADIUS),
                entity -> entity != learner && entity.isAlive() && entity.belongsToProjection(settlement.id())
                        && !nearby.contains(entity),
                others, LESSON_NEARBY_LIMIT - nearby.size());
        nearby.addAll(others);
        ActiveLesson best = null;
        ActiveLesson travelOffer = null;
        CitizenMentorship.MentorPreference preference = null;
        CitizenMentorship.MentorPreference travelPreference = null;
        for (var teacher : nearby) {
            UUID id = teacher.getUUID();
            if (lessons.busy(id) || visitingSchool(id)
                    || !citizens.lifeProfile(id).isSomeAnd(life -> CitizenMentorship.mentorEligible(life, day))) continue;
            var teacherRest = citizens.rest(id);
            if (teacherRest.isNone()) continue;
            var standing = teacherRest.toOptional().orElseThrow();
            if (!availableLessonParticipant(player, settlement, id, standing, teacher)) continue;
            double distance = lessonDistanceSquared(learner, teacher);
            if (distance > LESSON_RADIUS * LESSON_RADIUS) continue;
            boolean parent = CitizenMentorship.isParent(state.lineage(), id);
            boolean direct = CitizenMentorship.lessonAreaAllows(studyBounds, parent, standing.point(), rest.point())
                    && learner.hasLineOfSight(teacher);
            boolean travel = !direct && !parent && area != null && studyVisits.hasRoom(settlement.id())
                    && !(area.bounds().contains(standing.point()) && area.bounds().contains(rest.point()))
                    && standing.offset() == 0 && rest.offset() == 0;
            if (!direct && !travel) continue;
            boolean schoolInstruction = area != null && (!parent
                    || (area.bounds().contains(standing.point()) && area.bounds().contains(rest.point())));
            if (schoolInstruction && (!area.policy().openAt(uiTick) || !area.allowsTeacher(id)
                    || !area.allowsLearner(student))) continue;
            var knowledge = citizens.skills(id).unwrapOr(CitizenSkills.EMPTY);
            var offer = schoolInstruction ? area.policy().bestTrade(knowledge, studentSkills)
                    : CitizenMentorship.bestTrade(knowledge, studentSkills);
            if (offer.isNone()) continue;
            var trade = offer.toOptional().orElseThrow();
            int gain = CitizenMentorship.experience(knowledge, studentSkills, trade);
            var candidate = new CitizenMentorship.MentorPreference(id, parent, gain, distance);
            var proposed = new ActiveLesson(player, settlement, anchor, id, standing, student, rest,
                    trade, day, uiTick + LESSON_TICKS, area);
            if (direct && (preference == null || candidate.compareTo(preference) < 0)) {
                best = proposed;
                preference = candidate;
            } else if (travel && (travelPreference == null || candidate.compareTo(travelPreference) < 0)) {
                travelOffer = proposed;
                travelPreference = candidate;
            }
        }
        if (best != null && lessonCurrent(best)) {
            admitLesson(best);
        } else if (travelOffer != null) {
            startStudyVisit(travelOffer);
        }
    }

    private boolean classroomLesson(ActiveLesson lesson) {
        return lesson.area() != null && lesson.area().bounds().contains(lesson.mentorRest().point())
                && lesson.area().bounds().contains(lesson.learnerRest().point());
    }

    private static void stopCitizenRestVisual(ServerPlayer owner, UUID id) {
        if (owner.level().getEntityInAnyDimension(id) instanceof CitizenEntity entity) {
            entity.stopRestVisual();
            entity.stopGreetingVisual();
        }
    }

    private void admitLesson(ActiveLesson lesson) {
        if (classroomLesson(lesson) && (!lesson.area().policy().openAt(uiTick)
                || !lesson.area().policy().allows(lesson.trade()) || !lesson.area().allowsTeacher(lesson.mentor())
                || !lesson.area().allowsLearner(lesson.learner()))) return;
        if (!lessons.admit(new CitizenLessonSchedule.Lesson<>(lesson.settlement().id(), lesson.mentor(),
                lesson.learner(), lesson.finishes(), lesson))) return;
        stopCitizenRestVisual(lesson.owner(), lesson.mentor());
        stopCitizenRestVisual(lesson.owner(), lesson.learner());
        // Only a new lesson inside a registered classroom can recruit additional
        // students. No mid-session joins or travel reservations share a mentor.
        var area = lesson.area();
        var owner = lesson.owner();
        var settlement = lesson.settlement();
        if (area == null || !area.bounds().contains(lesson.mentorRest().point())
                || !area.bounds().contains(lesson.learnerRest().point())
                || !lessons.hasRoom(settlement.id())
                || !(owner.level().getEntityInAnyDimension(lesson.mentor()) instanceof CitizenEntity teacher)) return;
        var knowledge = citizens.skills(lesson.mentor()).unwrapOr(CitizenSkills.EMPTY);
        var nearby = new ArrayList<CitizenEntity>(CLASS_CANDIDATE_LIMIT);
        owner.level().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(CitizenEntity.class),
                teacher.getBoundingBox().inflate(LESSON_RADIUS),
                entity -> entity != teacher && entity.isAlive() && entity.belongsToProjection(settlement.id())
                        && !lessons.busy(entity.getUUID()) && !visitingSchool(entity.getUUID()),
                nearby, CLASS_CANDIDATE_LIMIT);
        nearby.sort(java.util.Comparator.comparingDouble((CitizenEntity entity) -> lessonDistanceSquared(teacher, entity))
                .thenComparing(CitizenEntity::getUUID));
        int enrolled = 1;
        for (var learner : nearby) {
            if (enrolled >= CLASS_LEARNER_CAPACITY || !lessons.hasRoom(settlement.id())) break;
            UUID id = learner.getUUID();
            if (lessons.busy(id) || visitingSchool(id) || !area.allowsLearner(id)
                    || !citizens.lifeProfile(id).isSomeAnd(life -> CitizenMentorship.learnerEligible(life, lesson.day()))) continue;
            var rest = citizens.rest(id);
            if (rest.isNone()) continue;
            var standing = rest.toOptional().orElseThrow();
            if (!area.bounds().contains(standing.point())
                    || CitizenMentorship.experience(knowledge, citizens.skills(id).unwrapOr(CitizenSkills.EMPTY),
                            lesson.trade()) <= 0) continue;
            var member = new ActiveLesson(owner, settlement, lesson.anchor(), lesson.mentor(), lesson.mentorRest(),
                    id, standing, lesson.trade(), lesson.day(), lesson.finishes(), area);
            if (!lessonCurrent(member)) continue;
            if (lessons.admitGroupMember(new CitizenLessonSchedule.Lesson<>(settlement.id(), lesson.mentor(),
                    id, lesson.finishes(), member), lesson.learner(), lesson, CLASS_LEARNER_CAPACITY)) {
                learner.stopRestVisual();
                learner.stopGreetingVisual();
                enrolled++;
            }
        }
    }

    /** At most one extra local route search, sharing the existing path tick gate.
     * If both participants are outside, route the mentor first, then the pupil. */
    private void startStudyVisit(ActiveLesson offer) {
        if (!studyVisits.hasRoom(offer.settlement().id()) || visitingSchool(offer.mentor())
                || visitingSchool(offer.learner()) || lessons.busy(offer.mentor()) || lessons.busy(offer.learner())
                || lastCitizenPathTick == uiTick || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY
                || !lessonScopeCurrent(offer)) return;
        var settlement = offer.settlement();
        var owner = offer.owner();
        if (offer.area() == null || !offer.area().policy().openAt(uiTick)
                || !offer.area().policy().allows(offer.trade()) || !offer.area().allowsTeacher(offer.mentor())
                || !offer.area().allowsLearner(offer.learner())) return;
        var bounds = offer.area().bounds();
        boolean mentorInside = bounds.contains(offer.mentorRest().point());
        boolean learnerInside = bounds.contains(offer.learnerRest().point());
        if ((mentorInside && learnerInside) || offer.mentorRest().offset() != 0 || offer.learnerRest().offset() != 0) return;
        boolean bothOutside = !mentorInside && !learnerInside;
        boolean mentorTravels = !mentorInside;
        UUID mover = mentorTravels ? offer.mentor() : offer.learner();
        var start = (mentorTravels ? offer.mentorRest() : offer.learnerRest()).point();
        var stationary = (mentorTravels ? offer.learnerRest() : offer.mentorRest()).point();
        var rows = citizens.positionedCitizens(settlement.id());
        var occupied = occupiedRouteCells(rows, mover, start);
        addStudySeats(settlement.dimension(), mover, occupied);
        avoidBuilderOwner(occupied, owner, start);
        var pupilOccupied = occupiedRouteCells(rows, offer.learner(), stationary);
        addStudySeats(settlement.dimension(), offer.learner(), pupilOccupied);
        avoidBuilderOwner(pupilOccupied, owner, stationary);
        var adapter = citizenProjectionAdapter(owner, settlement, offer.anchor());
        var goals = new HashSet<BlockPoint>();
        var pupilGoals = new HashMap<BlockPoint, BlockPoint>();
        var candidates = bothOutside ? CitizenStudyTravel.rendezvousAnchors(bounds, start, stationary)
                : CitizenStudyTravel.goals(bounds, start, stationary);
        for (var point : candidates) {
            if (!studyGoalReady(settlement, adapter, occupied, point)) continue;
            if (bothOutside) {
                var neighbour = CitizenStudyTravel.goals(bounds, stationary, point).stream()
                        .filter(cell -> studyGoalReady(settlement, adapter, pupilOccupied, cell))
                        .findFirst().orElse(null);
                if (neighbour == null) continue;
                pupilGoals.put(point, neighbour);
            }
            goals.add(point);
        }
        var goal = findStudyGoal(offer, start, goals, occupied);
        if (goal == null) return;
        var visit = new StudyVisit(offer, mentorTravels, goal, uiTick, pupilGoals.get(goal));
        if (!studyVisits.admit(new CitizenLessonSchedule.Lesson<>(settlement.id(), offer.mentor(),
                offer.learner(), uiTick, visit))) return;
        boolean accepted = false;
        try {
            accepted = enqueueCitizenRoute(owner, settlement, offer.anchor(), mover,
                    CitizenRouteTask.start(start, goal), false) != 0;
        } finally {
            if (!accepted) studyVisits.cancel(offer.learner(), visit);
        }
    }

    /** Seat claims are dimension-scoped and apply to the existing owner-thread motion gate. */
    private boolean studySeatBlocked(NamespacedId dimension, UUID citizen, BlockPoint point) {
        if (studyVisits == null) return false;
        for (var visit : studyVisits.snapshot()) {
            if (!visit.offer.settlement().dimension().equals(dimension)) continue;
            if (!visit.mover().equals(citizen) && CitizenStudyTravel.seatsOverlap(visit.goal, point)) return true;
            if (visit.pupilGoal != null && !visit.offer.learner().equals(citizen)
                    && CitizenStudyTravel.seatsOverlap(visit.pupilGoal, point)) return true;
        }
        return false;
    }

    private void addStudySeats(NamespacedId dimension, UUID citizen, Set<BlockPoint> occupied) {
        if (studyVisits == null) return;
        for (var visit : studyVisits.snapshot()) {
            if (!visit.offer.settlement().dimension().equals(dimension)) continue;
            if (!visit.mover().equals(citizen)) occupied.addAll(CitizenStudyTravel.blockedSeatCells(visit.goal));
            if (visit.pupilGoal != null && !visit.offer.learner().equals(citizen)) {
                occupied.addAll(CitizenStudyTravel.blockedSeatCells(visit.pupilGoal));
            }
        }
    }

    private boolean studyGoalReady(SettlementRegistry.Settlement settlement, MinecraftCitizenProjection adapter,
            Set<BlockPoint> occupied, BlockPoint point) {
        return !occupied.contains(point) && !citizenMotionReservations.covers(settlement.dimension(), point)
                && activeCitizenRoutes.values().stream().noneMatch(route ->
                        route.settlement().dimension().equals(settlement.dimension())
                                && CitizenStudyTravel.seatsOverlap(route.task().goal(), point))
                && adapter.site(settlement.id(), new CitizenPosition.Rest(point, 0)) == CitizenProjectionBatch.Site.READY;
    }

    private BlockPoint findStudyGoal(ActiveLesson offer, BlockPoint start, Set<BlockPoint> goals, Set<BlockPoint> occupied) {
        if (goals.isEmpty() || lastCitizenPathTick == uiTick) return null;
        lastCitizenPathTick = uiTick;
        var path = CitizenPathSearch.findAny(offer.settlement().territory(), start, goals, activeWorldBudget,
                new MinecraftCitizenPathProbe(offer.owner().level(), offer.owner(), occupied));
        if (path.isErr()) return null;
        var chosen = path.ok().toOptional().orElseThrow();
        return chosen.route().distance() <= CitizenRouteTask.MAX_STEPS ? chosen.goal() : null;
    }

    /** The first arrival remains reserved while the second route awaits the shared tick gate. */
    private void startSecondStudyLeg(StudyVisit visit, CitizenPosition.Rest mentorRest) {
        var offer = visit.offer;
        if (lastCitizenPathTick == uiTick || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) return;
        var settlement = offer.settlement();
        var owner = offer.owner();
        var start = offer.learnerRest().point();
        var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), offer.learner(), start);
        addStudySeats(settlement.dimension(), offer.learner(), occupied);
        avoidBuilderOwner(occupied, owner, start);
        var adapter = citizenProjectionAdapter(owner, settlement, offer.anchor());
        var goals = new HashSet<BlockPoint>();
        if (visit.pupilGoal != null && CitizenStudyTravel.goals(offer.area().bounds(), start, mentorRest.point())
                .contains(visit.pupilGoal) && studyGoalReady(settlement, adapter, occupied, visit.pupilGoal)) {
            goals.add(visit.pupilGoal);
        }
        var goal = findStudyGoal(offer, start, goals, occupied);
        if (goal == null || enqueueCitizenRoute(owner, settlement, offer.anchor(), offer.learner(),
                CitizenRouteTask.start(start, goal), false) == 0) {
            finishStudyVisit(visit);
            return;
        }
        visit.offer = new ActiveLesson(owner, settlement, offer.anchor(), offer.mentor(), mentorRest,
                offer.learner(), offer.learnerRest(), offer.trade(), offer.day(), offer.finishes(), offer.area());
        visit.mentorTravels = false;
        visit.goal = goal;
        visit.routeStartedAt = uiTick;
        visit.needsSecondLeg = false;
    }

    private boolean ownsStudyRoute(StudyVisit visit, ActiveCitizenRoute route) {
        var offer = visit.offer;
        return route != null && route.player() == offer.owner() && route.settlement().equals(offer.settlement())
                && route.citizen().equals(visit.mover()) && route.startedAt() == visit.routeStartedAt
                && route.task().goal().equals(visit.goal);
    }

    private void finishStudyVisit(StudyVisit visit) {
        if (!studyVisits.cancel(visit.offer.learner(), visit)) return;
        var route = activeCitizenRoutes.get(visit.mover());
        if (ownsStudyRoute(visit, route) && activeCitizenRoutes.remove(route.citizen(), route)) {
            cancelCitizenRouteStep(activeServer, route.citizen());
        }
    }

    private void tickStudyVisit(StudyVisit visit) {
        var offer = visit.offer;
        var owner = offer.owner();
        var settlement = offer.settlement();
        if (!lessonScopeCurrent(offer) || !offer.area().policy().openAt(uiTick)
                || !offer.area().policy().allows(offer.trade()) || !offer.area().allowsTeacher(offer.mentor())
                || !offer.area().allowsLearner(offer.learner()) || uiTick - visit.startedAt >= ROUTE_TIMEOUT_TICKS
                || !(owner.level().getEntityInAnyDimension(offer.mentor()) instanceof CitizenEntity teacher)
                || !(owner.level().getEntityInAnyDimension(offer.learner()) instanceof CitizenEntity student)
                || !teacher.isAlive() || teacher.level() != owner.level() || !teacher.belongsToProjection(settlement.id())
                || !student.isAlive() || student.level() != owner.level() || !student.belongsToProjection(settlement.id())
                || (visit.mentorTravels
                        ? !availableLessonParticipant(owner, settlement, offer.learner(), offer.learnerRest(), student)
                        : !availableLessonParticipant(owner, settlement, offer.mentor(), offer.mentorRest(), teacher))
                || !citizens.lifeProfile(offer.learner()).isSomeAnd(life -> CitizenMentorship.learnerEligible(life, offer.day()))
                || !citizens.lifeProfile(offer.mentor()).isSomeAnd(life -> CitizenMentorship.mentorEligible(life, offer.day()))) {
            finishStudyVisit(visit);
            return;
        }
        var route = activeCitizenRoutes.get(visit.mover());
        if (ownsStudyRoute(visit, route)) return;
        // A missing route may be arrival, cancellation or failure. Only the exact
        // saved destination and physical projection can begin a fresh lesson.
        var rest = new CitizenPosition.Rest(visit.goal, 0);
        if (route != null || !availableLessonParticipant(owner, settlement, visit.mover(), rest,
                visit.mentorTravels ? teacher : student)) {
            finishStudyVisit(visit);
            return;
        }
        if (citizens.isDirty() || settlements.isDirty()) return;
        if (visit.needsSecondLeg) {
            startSecondStudyLeg(visit, rest);
            return;
        }
        if (!lessons.hasCapacity(settlement.id())) return;
        finishStudyVisit(visit);
        var lesson = new ActiveLesson(owner, settlement, offer.anchor(), offer.mentor(),
                visit.mentorTravels ? rest : offer.mentorRest(), offer.learner(),
                visit.mentorTravels ? offer.learnerRest() : rest,
                offer.trade(), offer.day(), uiTick + LESSON_TICKS, offer.area());
        if (lessonCurrent(lesson)) admitLesson(lesson);
    }

    private static double lessonDistanceSquared(CitizenEntity a, CitizenEntity b) {
        double dx = a.getX() - b.getX(), dy = a.getY() - b.getY(), dz = a.getZ() - b.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private boolean availableLessonParticipant(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            UUID citizen, CitizenPosition.Rest rest, CitizenEntity entity) {
        return entity.isAlive() && entity.level() == owner.level() && entity.getUUID().equals(citizen)
                && entity.belongsToProjection(settlement.id())
                && !activeCitizenSteps.containsKey(citizen) && !busyOutsideLesson(citizen)
                && settlement.territory().contains(rest.point())
                && citizens.matchesRest(settlement.id(), citizen, rest)
                && MinecraftCitizenProjection.atFeet(entity, rest.feet());
    }

    private boolean lessonScopeCurrent(ActiveLesson lesson) {
        var owner = lesson.owner();
        var settlement = lesson.settlement();
        if (!ExperimentalFeatures.enabled() || !(studyAreas instanceof Some<MinecraftStudyAreas>(var registry))
                || registry.entry(settlement.id()).toOptional().orElse(null) != lesson.area()
                || (lesson.area() != null && !lesson.area().matches(settlement, lesson.anchor()))
                || citizens.day() != lesson.day() || !currentUiPlayer(owner)
                || owner.isSpectator() || !owner.mayBuild() || !dimension(owner.level()).equals(settlement.dimension())) return false;
        var pos = owner.blockPosition();
        if (!settlements.at(settlement.dimension(), new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                .isSomeAnd(settlement::equals)) return false;
        var members = settlements.ownedPolityMembers(owner.getUUID());
        return !members.isEmpty() && foundingMarkerAvailable(owner, lesson.anchor(),
                members.getFirst().id().equals(settlement.id()));
    }

    private boolean lessonCurrent(ActiveLesson lesson) {
        if (!lessonScopeCurrent(lesson)
                || (classroomLesson(lesson) && (!lesson.area().policy().allows(lesson.trade())
                        || !lesson.area().allowsTeacher(lesson.mentor()) || !lesson.area().allowsLearner(lesson.learner())))) return false;
        var owner = lesson.owner();
        var settlement = lesson.settlement();
        if (!(owner.level().getEntityInAnyDimension(lesson.mentor()) instanceof CitizenEntity teacher)
                || !(owner.level().getEntityInAnyDimension(lesson.learner()) instanceof CitizenEntity learner)) return false;
        return citizens.lifeProfile(lesson.mentor()).isSomeAnd(life -> CitizenMentorship.mentorEligible(life, lesson.day()))
                && citizens.lifeProfile(lesson.learner()).isSomeAnd(life -> CitizenMentorship.learnerEligible(life, lesson.day()))
                && CitizenMentorship.experience(citizens.skills(lesson.mentor()).unwrapOr(CitizenSkills.EMPTY),
                        citizens.skills(lesson.learner()).unwrapOr(CitizenSkills.EMPTY), lesson.trade()) > 0
                && availableLessonParticipant(owner, settlement, lesson.mentor(), lesson.mentorRest(), teacher)
                && availableLessonParticipant(owner, settlement, lesson.learner(), lesson.learnerRest(), learner)
                && lessonDistanceSquared(teacher, learner) <= LESSON_RADIUS * LESSON_RADIUS
                && learner.hasLineOfSight(teacher);
    }

    private void tickMentorship() {
        for (var visit : studyVisits.snapshot()) tickStudyVisit(visit);
        // Validate every admitted lesson every tick. The hard capacity bounds
        // this pass; all completed leases are consumed before any ECS awards.
        var completed = lessons.poll(uiTick, this::lessonCurrent);
        for (var lesson : completed) {
            if (citizens.teachSkill(lesson.settlement().id(), lesson.mentor(), lesson.learner(), lesson.trade())
                    instanceof Err(var failure)) {
                if (diagnostics.allow(DiagnosticRateLimit.Source.LESSON)) {
                    LOGGER.warn("Cannot record citizen lesson for {}: {}", lesson.learner(), failure);
                }
            }
        }
        if (!completed.isEmpty() && citizens.isDirty()) requestSave();
    }

    /** Keep the existing one-row projection rate, but do not start walking on the projection beat. */
    private void offerIdleCitizenStep(ServerPlayer player, WorldSpatialCitizenSession.ProjectionCandidate candidate,
            BlockPoint anchor, boolean capital, CitizenEntity projection) {
        if (!canRoamNow(candidate.state(), projection)) return;
        var citizen = projection.getUUID();
        long turn = uiTick / CITIZEN_PROJECTION_INTERVAL_TICKS;
        var startsAt = uiTick + CitizenIdleRoam.startDelay(citizen, turn);
        idleSteps.offer(citizen, startsAt, new PendingIdleStep(player, candidate, anchor, capital, projection));
    }

    private boolean canRoamNow(CitizenPosition.State state, CitizenEntity projection) {
        var citizen = state.identity().citizen();
        // Ordinary resident life is part of the default gameplay loop, not a debug feature.
        return CitizenIdleRoam.eligible(state.restOffset(), projection.idleRoamReady(uiTick),
                activeCitizenSteps.containsKey(citizen) || busyForWork(citizen));
    }

    /** No scans before the due tick. Recheck actual authority, body and route after the pause. */
    private void tickIdleCitizenStep(MinecraftServer server) {
        var offer = idleSteps.poll(uiTick, server == activeServer && !settlements.isDirty()
                && !citizens.isDirty() && lastCitizenPathTick != uiTick).toOptional().orElse(null);
        if (offer == null) return;
        var player = offer.player();
        var candidate = offer.candidate();
        var settlement = candidate.settlement();
        var state = candidate.state();
        var projection = offer.projection();
        if (server != activeServer || settlements.isDirty() || citizens.isDirty()
                || lastCitizenPathTick == uiTick || !currentUiPlayer(player) || player.isSpectator() || !player.mayBuild()
                || !dimension(player.level()).equals(settlement.dimension())
                || !settlements.markerAt(settlement.dimension(), offer.anchor()).isSomeAnd(settlement::equals)
                || !foundingMarkerAvailable(player, offer.anchor(), offer.capital())
                || !citizens.projectionLocationCurrent(candidate)
                || !projection.isAlive() || projection.level() != player.level()
                || !projection.belongsToProjection(settlement.id())
                || !state.rest().isSomeAnd(rest -> MinecraftCitizenProjection.atFeet(projection, rest.feet()))
                || !canRoamNow(state, projection)) return;
        if (!residentLifeScope(player, settlement)) return;
        var anchor = offer.anchor();
        var citizen = state.identity().citizen();
        // A teacher at school stays available. Outside, ordinary local roaming
        // remains possible until a pupil-driven attendance route is offered.
        if (schoolDuty(citizen) && studyAreas instanceof Some<MinecraftStudyAreas>(var registry)
                && registry.entry(settlement.id()).isSomeAnd(area -> state.position().isSomeAnd(area.bounds()::contains))) return;
        var stage = projection.hasAppearance() ? projection.visualStage() : CitizenLifeProfile.Stage.ADULT;
        boolean night = MinecraftCitizenDaylight.night(player.level());
        if (!night) projection.stopRestVisual();
        projection.deferIdleRoamUntil(uiTick + CitizenIdleRoam.pause(citizen, uiTick, stage, night));
        if (CitizenIdleRoam.socialTurn(citizen, uiTick, night) && !schoolDuty(citizen)
                && offerIdleGreeting(player, settlement, projection)) return;
        lastCitizenPathTick = uiTick;
        var adapter = citizenProjectionAdapter(player, settlement, anchor, false, true);
        var start = state.position().toOptional().orElseThrow();
        var residents = citizens.positionedCitizens(settlement.id());
        var occupied = occupiedRouteCells(residents, citizen, start);
        addStudySeats(settlement.dimension(), citizen, occupied);
        var path = new MinecraftCitizenPathProbe(player.level(), player, occupied);
        if (night && offerHomeRest(player, settlement, anchor, projection, start, residents, occupied, path)) return;
        projection.stopRestVisual();
        CitizenIdleRoam.choose(citizen, uiTick / CITIZEN_PROJECTION_INTERVAL_TICKS, anchor, start, settlement.territory(),
                point -> !citizenMotionReservations.covers(settlement.dimension(), point)
                        && activeCitizenRoutes.values().stream().noneMatch(route ->
                                route.settlement().dimension().equals(settlement.dimension())
                                        && route.task().goal().equals(point))
                        && path.read(start, point) == CitizenPathSearch.Edge.PASSABLE)
                .inspect(goal -> CitizenStepMotion.between(start, goal).inspect(motion ->
                        startCitizenMotion(player, settlement, anchor, citizen, adapter, motion, true)));
    }

    /** A local visual greeting spends an idle turn but never reserves either worker.
     * Work, teaching, danger and ordinary routes retain priority. */
    private boolean offerIdleGreeting(ServerPlayer player, SettlementRegistry.Settlement settlement,
            CitizenEntity initiator) {
        var nearby = new ArrayList<CitizenEntity>(CitizenIdleRoam.SOCIAL_CANDIDATES);
        player.level().getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(CitizenEntity.class),
                initiator.getBoundingBox().inflate(CitizenIdleRoam.SOCIAL_RADIUS),
                entity -> entity != initiator && entity.isAlive() && entity.belongsToProjection(settlement.id()),
                nearby, CitizenIdleRoam.SOCIAL_CANDIDATES);
        var stage = initiator.hasAppearance() ? initiator.visualStage() : CitizenLifeProfile.Stage.ADULT;
        nearby.sort(java.util.Comparator.comparingInt((CitizenEntity entity) ->
                        entity.hasAppearance() && CitizenIdleRoam.playPeers(stage, entity.visualStage()) ? 0 : 1)
                .thenComparingDouble(entity -> lessonDistanceSquared(initiator, entity))
                .thenComparing(CitizenEntity::getUUID));
        for (var other : nearby) {
            UUID id = other.getUUID();
            if (!other.idleRoamReady(uiTick) || busyForWork(id)
                    || !CitizenIdleRoam.socialDistance(lessonDistanceSquared(initiator, other))
                    || !initiator.hasLineOfSight(other) || !other.hasLineOfSight(initiator)) continue;
            var rest = citizens.rest(id).toOptional().orElse(null);
            if (rest == null || rest.offset() != 0 || !availableLessonParticipant(player, settlement, id, rest, other)) continue;
            boolean play = other.hasAppearance() && CitizenIdleRoam.playPeers(stage, other.visualStage());
            initiator.greet(other, false, play);
            other.greet(initiator, true, play);
            other.deferIdleRoamUntil(uiTick + CitizenIdleRoam.SOCIAL_PAUSE);
            return true;
        }
        return false;
    }

    /** Reuse one existing idle turn and one path search. No new resident scheduler or permanent bed claim. */
    private boolean offerHomeRest(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            CitizenEntity projection, BlockPoint start, List<CitizenPosition.State> residents, Set<BlockPoint> occupied,
            MinecraftCitizenPathProbe path) {
        UUID citizen = projection.getUUID();
        if (!(completedHomes instanceof Some<MinecraftHomes>(var registry))) return false;
        // An existing exact lease is renewed by maintenance. Do not select a
        // different bed or begin another search while already resting.
        var existingBed = bedReservations.get(citizen).orElse(null);
        if (existingBed != null) {
            if (projection.restingAtBed(existingBed)) return true;
            if (activeCitizenRoutes.containsKey(citizen)) return true;
            bedReservations.release(citizen);
            projection.stopRestVisual();
        }
        var nearby = registry.current(settlement, anchor).stream()
                .filter(home -> !CitizenHomeRest.goals(home.bedLayer(), start).isEmpty())
                .sorted(java.util.Comparator.comparingLong((MinecraftHomes.Home home) -> {
                    var p = home.bedLayer().min();
                    return Math.abs((long) p.x() + 1 - start.x()) + Math.abs((long) p.z() + 1 - start.z());
                }).thenComparingInt(home -> home.origin().getX()).thenComparingInt(home -> home.origin().getZ()))
                .limit(CitizenHomeRest.MAX_HOME_CHECKS).toList();
        var goals = new java.util.LinkedHashMap<BlockPoint, MinecraftHomes.Home>();
        var bedsByGoal = new java.util.HashMap<BlockPoint, io.github.f000nkkk.livingrealms.core.settlement.CitizenBedReservations.Bed>();
        var preferred = new HashSet<BlockPoint>();
        var family = CitizenHomeRest.family(settlement.id(), citizen, residents);
        for (var home : nearby) {
            var layer = home.bedLayer();
            var freeBeds = MinecraftDemographicSupplyReader.freeHomeBeds(player, home);
            if (freeBeds.isEmpty()) continue;
            var users = homeUserIds(settlement, layer, residents, citizen);
            boolean familyInside = users.stream().anyMatch(family::contains);
            for (var bed : freeBeds) {
                if (!bedReservations.available(citizen, bed)) continue;
                for (var point : CitizenHomeRest.goals(layer, start)) {
                    if (!bed.adjacent(point) || occupied.contains(point)
                            || !bedReservations.stanceAvailable(citizen, settlement.dimension(), point)
                            || citizenMotionReservations.covers(settlement.dimension(), point)
                            || activeCitizenRoutes.values().stream().anyMatch(route ->
                                    route.settlement().dimension().equals(settlement.dimension()) && route.task().goal().equals(point))
                            || path.standing(point) != CitizenPathSearch.Edge.PASSABLE) continue;
                    if (point.equals(start)) {
                        if (bedReservations.reserve(citizen, bed, point)) {
                            bedReservations.get(citizen).ifPresent(projection::beginBedRestVisual);
                            return true;
                        }
                    } else if (goals.putIfAbsent(point, home) == null) {
                        bedsByGoal.put(point, bed);
                        if (familyInside) preferred.add(point);
                    }
                }
            }
        }
        if (goals.isEmpty() || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) return false;
        var result = CitizenPathSearch.findPreferred(settlement.territory(), start, goals.keySet(),
                preferred, activeWorldBudget, path);
        if (result.ok() instanceof Some<CitizenPathSearch.GoalRoute>(var reached)
                && reached.route().distance() > 0 && reached.route().distance() <= CitizenRouteTask.MAX_STEPS) {
            var goal = reached.goal();
            if (bedReservations.reserve(citizen, bedsByGoal.get(goal), goal)) {
                if (enqueueCitizenRoute(player, settlement, anchor, citizen, CitizenRouteTask.start(start, goal),
                        false, goals.get(goal)) != 1) bedReservations.release(citizen);
            }
        }
        return true; // A failed home search spends this idle turn; no second search.
    }

    /** One bounded lease check per tick. No chunk loads, sleep teleport or native bed writes. */
    private void maintainBedReservations(MinecraftServer server) {
        var candidate = bedReservations.next().orElse(null);
        if (candidate == null) return;
        var id = candidate.resident();
        var entity = server.overworld().getEntityInAnyDimension(id);
        boolean valid = entity instanceof CitizenEntity resident && resident.isAlive() && !resident.isRemoved()
                && resident.level() instanceof ServerLevel level
                && dimension(level).equals(candidate.bed().dimension()) && MinecraftCitizenDaylight.night(level);
        var route = activeCitizenRoutes.get(id);
        if (valid && route != null) {
            valid = route.home() != null && route.task().goal().equals(candidate.stance())
                    && MinecraftDemographicSupplyReader.freeHomeBeds(route.player(), route.home()).contains(candidate.bed());
        } else if (valid) {
            var resident = (CitizenEntity) entity;
            // Keep the reservation only while the original stable bedside rest is
            // still occupied by this idle resident. Never hold a bed during work.
            var settlement = settlements.at(candidate.bed().dimension(), candidate.bed().head()).toOptional().orElse(null);
            var owner = settlement == null ? null : server.getPlayerList().getPlayer(settlement.founder());
            valid = settlement != null && owner != null && resident.belongsToProjection(settlement.id())
                    && owner.level() == resident.level() && residentLifeScope(owner, settlement)
                    && !busyForWork(id) && !activeCitizenSteps.containsKey(id)
                    && citizens.rest(id).isSomeAnd(rest -> rest.point().equals(candidate.stance())
                            && MinecraftCitizenProjection.atFeet(resident, rest.feet()))
                    && completedHomes instanceof Some<MinecraftHomes>(var homes)
                    && settlements.ownedPolityMembers(owner.getUUID()).stream()
                            .filter(member -> member.id().equals(settlement.id()))
                            .anyMatch(member -> homes.current(settlement, member.anchor()).stream().anyMatch(home ->
                                    home.bedLayer().contains(candidate.bed().head())
                                    && MinecraftDemographicSupplyReader.freeHomeBeds(owner, home).contains(candidate.bed())));
        }
        if (!valid) {
            bedReservations.release(id);
            if (entity instanceof CitizenEntity resident) resident.stopRestVisual();
        } else if (route == null && entity instanceof CitizenEntity resident) {
            // Stable arrival: publish only at a still-valid native bed.
            if (!resident.restingAtBed(candidate)) resident.beginBedRestVisual(candidate);
            if (!resident.restingAtBed(candidate)) {
                bedReservations.release(id);
                resident.stopRestVisual();
            }
        }
    }

    /** Count each other resident once, including residents already walking to this interior. */
    private int homeUsers(SettlementRegistry.Settlement settlement, Cuboid layer,
            List<CitizenPosition.State> residents, UUID excluded) {
        return homeUserIds(settlement, layer, residents, excluded).size();
    }

    private Set<UUID> homeUserIds(SettlementRegistry.Settlement settlement, Cuboid layer,
            List<CitizenPosition.State> residents, UUID excluded) {
        var users = new HashSet<UUID>();
        for (var row : residents) {
            if (!row.identity().citizen().equals(excluded) && row.position().isSomeAnd(layer::contains)) {
                users.add(row.identity().citizen());
            }
        }
        for (var route : activeCitizenRoutes.values()) {
            if (!route.citizen().equals(excluded) && route.settlement().dimension().equals(settlement.dimension())
                    && layer.contains(route.task().goal())) users.add(route.citizen());
        }
        return users;
    }

    private void recoverCitizenRest(WorldSpatialCitizenSession.ProjectionCandidate candidate,
            MinecraftCitizenProjection adapter, CitizenEntity existing) {
        var settlement = candidate.settlement();
        var citizen = candidate.state().identity().citizen();
        // Never reinterpret a live work or movement position as an idle blocked rest.
        // An ordinary blocked resident may recover without a diagnostic switch.
        if (activeCitizenSteps.containsKey(citizen) || activeCitizenRoutes.containsKey(citizen)
                || (transportRoutes != null && transportRoutes.owns(citizen))
                || (transportOrders != null && transportOrders.ownsWorker(citizen))
                || busyOutsideLesson(citizen) || (lessons != null && lessons.busy(citizen))
                || visitingSchool(citizen) || schoolDuty(citizen)) return;
        var expected = candidate.state().rest().toOptional().orElseThrow();
        var occupied = new java.util.HashSet<BlockPoint>();
        for (var state : citizens.positionedCitizens(settlement.id())) {
            if (!state.identity().citizen().equals(citizen)) state.position().inspect(occupied::add);
        }
        adapter.recoveryRest(citizen, settlement.id(), expected, existing,
                cell -> occupied.contains(cell) || citizenMotionReservations.covers(settlement.dimension(), cell))
                .inspect(rest -> {
                    var recovered = citizens.recoverRest(citizen, settlement.dimension(), expected, rest,
                            WorldSpatialCitizenSession.MIGRATION_CHUNK_CAPACITY);
                    if (recovered.isErr()) return;
                    requestSave();
                    if (existing != null) MinecraftCitizenProjection.settleInPlace(existing, rest);
                });
    }

    private int reportCrewPlacement(ServerPlayer player, UUID settlement, BlockPoint anchor) {
        var report = placeWaitingCitizens(player, settlement, anchor);
        player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "crew_placed",
                report.placed(), report.remaining()));
        return 1;
    }

    private CitizenWorldContracts.PlacementReport placeWaitingCitizens(ServerPlayer player, UUID settlement, BlockPoint anchor) {
        var report = citizens.placeUnassigned(settlement, anchor, citizenSpawnReader(player, anchor),
                WorldSpatialCitizenSession.MIGRATION_CHUNK_CAPACITY);
        if (report.placed() > 0) {
            requestSave();
        }
        return report;
    }

    private static CitizenSpawnSearch.Reader citizenSpawnReader(ServerPlayer player, BlockPoint anchor) {
        var level = player.level();
        var probe = new MinecraftCitizenSpawnProbe(level);
        return feet -> {
            // The marker column is excluded identically before and after placement.
            if (feet.x() == anchor.x() && feet.z() == anchor.z()) {
                return CitizenSpawnSearch.Observation.BLOCKED;
            }
            var position = new BlockPos(feet.x(), feet.y(), feet.z());
            if (!level.getWorldBorder().isWithinBounds(position) || !level.mayInteract(player, position)
                    || !level.mayInteract(player, position.above()) || !level.mayInteract(player, position.below())) {
                return CitizenSpawnSearch.Observation.BLOCKED;
            }
            return probe.read(feet);
        };
    }

    /** Read-only owner interaction at the actual founding block, not the player's feet. */
    public boolean inspectFoundingMarker(ServerPlayer player, Level level, BlockPos position, boolean capital) {
        if (!isAvailable() || settlements == null || citizens == null
                || !activeServer.isSameThread() || !currentUiPlayer(player) || player.level() != level
                || player.isSpectator() || !(level instanceof ServerLevel serverLevel)
                || !serverLevel.mayInteract(player, position)) {
            return false;
        }
        var world = dimension(serverLevel);
        var anchor = new BlockPoint(position.getX(), position.getY(), position.getZ());
        if (settlements.markerAt(world, anchor).isNone()) {
            return false;
        }
        if (!uiIngress.admit(player.getUUID())) {
            settlementFeedback(player, "busy");
            return true;
        }
        settlements.inspectMarker(world, anchor, player.getUUID(), capital).match(view -> {
            showSettlement(player, view, anchor, 0);
            return 1;
        }, () -> settlementFeedback(player, "marker_access_denied"));
        return true;
    }

    private java.util.Optional<SettlementDialog.SupplyStatus> starterSupplyStatus(HeldShelter held) {
        if (held.phase() != BuilderPhase.BUILDING_HOME || build == null || !build.job.equals(held.job().token())) {
            return java.util.Optional.empty();
        }
        return build.supply.filter(plan -> plan.dispatch() > 0).map(plan -> {
            var id = net.minecraft.resources.Identifier.parse(plan.scope().item().toString());
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
            return new SettlementDialog.SupplyStatus(item.getDefaultInstance().getHoverName(), plan.dispatch(), plan.buffer());
        }).toOptional();
    }

    private void showSettlement(ServerPlayer player, SettlementRegistry.MarkerView view, BlockPoint anchor, int page) {
        var held = stagedShelters.get(view.settlement().id());
        var builder = held != null && held.player() == player
                ? java.util.Optional.of(new SettlementDialog.BuilderStatus(held.job().token(), held.destination(),
                        switch (held.phase()) {
                            case APPROACHING -> "shelter_scaffold_approach";
                            case AT_SCAFFOLD, SAVING_INTENT, APPLYING_SCAFFOLD -> "shelter_scaffold_stance";
                            case INTENT_FAILED, MUTATION_STOPPED, SCAFFOLD_UNAVAILABLE -> "shelter_scaffold_paused";
                            case INTENT_SAVED -> "shelter_scaffold_intent_ready";
                            case VERIFYING_SCAFFOLD -> "shelter_scaffold_verifying";
                            case SCAFFOLDS_CONFIRMED -> "shelter_scaffold_supports_saved";
                            case BUILDING_HOME -> "shelter_home_building";
                            case HOME_COMPLETE -> "shelter_home_finished";
                            case HOME_STOPPED -> "shelter_home_stopped";
                            default -> held.job().phase() == MinecraftShelterStaging.Phase.WAITING
                                    ? "shelter_builder_waiting" : "shelter_builder_walking";
                        }, held.job().phase() == MinecraftShelterStaging.Phase.WAITING,
                        approvalPending(held.job()), held.approved(), starterSupplyStatus(held)))
                : java.util.Optional.<SettlementDialog.BuilderStatus>empty();
        var workshop = selectionBounds(player).filter(bounds -> bounds.min().equals(bounds.max())).toOptional();
        boolean markedBench = workshop.stream().anyMatch(bounds ->
                constructionStocks.andThen(stock -> stock.source(view.settlement()))
                        .isSomeAnd(stock -> MinecraftStarterWorkshop.installed(player,
                                view.settlement().territory(), stock, bounds.min())));
        boolean markedStone = workshop.stream().anyMatch(bounds ->
                constructionStocks.andThen(stock -> stock.source(view.settlement()))
                        .isSomeAnd(stock -> MinecraftStarterStone.visibleRock(player,
                                view.settlement().territory(), stock, bounds.min()) != null));
        SettlementDialog.open(player, COMMAND, view, anchor, settlements.polityMembers(player.getUUID(), view.polity()),
                citizens.placementBySettlement(),
                settlements.namesFor(player.getUUID(), view.settlement().id()).unwrapOr(SettlementNames.EMPTY).settlement(),
                settlements.namesFor(player.getUUID(), view.polity()).unwrapOr(SettlementNames.EMPTY).polity(), page,
                constructionStocks.andThen(stock -> stock.source(view.settlement())).toOptional(),
                constructionStocks.isSome() ? singleSelectedStock(player, view.settlement()).toOptional()
                        : java.util.Optional.empty(), builder,
                selectionBounds(player).filter(TrailStrip::validSelection).toOptional(),
                selectionBounds(player).filter(bounds -> StarterWoodSearch.rootCount(bounds) > 0).toOptional(),
                workshop, markedBench, markedStone, selectionBounds(player)
                        .filter(area -> held != null && held.player() == player
                                && held.phase() == BuilderPhase.BUILDING_HOME
                                && supplyQuarryAllowed(held.job(), area)).toOptional());
    }

    /** Owner actions for shelter readiness and staging; none grants placement authority. */
    private int previewStarterShelter(CommandContext<CommandSourceStack> context, StarterShelterCheck check)
            throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        UUID id;
        try {
            id = UUID.fromString(StringArgumentType.getString(context, TARGET_ID));
        } catch (IllegalArgumentException invalid) {
            return settlementFeedback(player, "marker_access_denied");
        }
        long revision = LongArgumentType.getLong(context, TARGET_REVISION);
        return withOwnedFoundingMarker(player, (settlement, anchor) -> {
            if (!id.equals(settlement.id()) || revision != settlement.revision().value()) {
                return settlementFeedback(player, "marker_access_denied");
            }
            if (check == StarterShelterCheck.SUPPLY_QUARRY) {
                var selected = selectionBounds(player).filter(bounds ->
                        SettlementDialog.trailArgument(bounds).equals(StringArgumentType.getString(context, TRAIL_SELECTION)));
                return selected.match(bounds -> assignSupplyQuarry(player, settlement, bounds),
                        () -> settlementFeedback(player, "shelter_supply_quarry_invalid"));
            }
            if (check == StarterShelterCheck.FOOD_REGISTER) {
                if (!selectionBounds(player).isSomeAnd(bounds -> SettlementDialog.trailArgument(bounds)
                        .equals(StringArgumentType.getString(context, TRAIL_SELECTION)))) {
                    return settlementFeedback(player, "development_food_selection_changed");
                }
                return registerSupplyAt(player, settlement, anchor);
            }
            if (check == StarterShelterCheck.RATION_ENABLE) return enableFoodRations(player, settlement, anchor,
                    StringArgumentType.getString(context, STOCK_SOURCE));
            if (check == StarterShelterCheck.BAKERY_STOP) return configureBakery(player, settlement, anchor, null, null, 0);
            if (check == StarterShelterCheck.BAKERY_SET) return configureBakery(player, settlement, anchor,
                    StringArgumentType.getString(context, TRAIL_SELECTION),
                    StringArgumentType.getString(context, STOCK_SOURCE), IntegerArgumentType.getInteger(context, "bread_target"));
            if (check == StarterShelterCheck.FARM_AUTO_MENU) return farmMaintenanceMenu(player, settlement, anchor);
            if (check == StarterShelterCheck.FARM_AUTO_STOP) return configureFarmMaintenance(player, settlement, anchor, null, null, null);
            if (check == StarterShelterCheck.FARM_AUTO_SET) {
                var crop = StarterFarm.Crop.fromId(StringArgumentType.getString(context, "farm_crop"));
                return crop.isEmpty() ? settlementFeedback(player, "farm_crop_unknown")
                        : configureFarmMaintenance(player, settlement, anchor, crop.orElseThrow(),
                                StringArgumentType.getString(context, TRAIL_SELECTION), StringArgumentType.getString(context, STOCK_SOURCE));
            }
            if (check == StarterShelterCheck.FARM_COLLECT) return startFarmCollection(player, settlement, anchor);
            if (check == StarterShelterCheck.FARM_HARVEST) return startFarmOrder(player, settlement, anchor, null);
            if (check == StarterShelterCheck.FARM_PLANT) {
                var crop = StarterFarm.Crop.fromId(StringArgumentType.getString(context, "farm_crop"));
                return crop.isPresent() ? startFarmOrder(player, settlement, anchor, crop.orElseThrow())
                        : settlementFeedback(player, "farm_crop_unknown");
            }
            if (check == StarterShelterCheck.FARM_REGISTER) {
                if (!selectionBounds(player).isSomeAnd(bounds -> SettlementDialog.trailArgument(bounds)
                        .equals(StringArgumentType.getString(context, TRAIL_SELECTION)))) {
                    return settlementFeedback(player, "development_food_selection_changed");
                }
                return registerFarmAt(player, settlement, anchor);
            }
            if (check == StarterShelterCheck.DEVELOPMENT) return showDevelopment(player, settlement, anchor);
            if (check == StarterShelterCheck.SUGGEST_SITE) return suggestShelterExpansion(player, settlement, anchor);
            if (check == StarterShelterCheck.VANILLA_MATERIALS) return reportVanillaHome(player, settlement);
            if (check == StarterShelterCheck.STARTER_CRAFT) {
                return startStarterCraft(player, settlement, anchor, StringArgumentType.getString(context, STOCK_SOURCE));
            }
            if (check == StarterShelterCheck.STARTER_WORKSHOP || check == StarterShelterCheck.STARTER_PICKAXE
                    || check == StarterShelterCheck.STARTER_STONE || check == StarterShelterCheck.STARTER_STONE_PICKAXE
                    || check == StarterShelterCheck.BREAD_CRAFT) {
                var selected = selectionBounds(player).filter(bounds -> bounds.min().equals(bounds.max()));
                var task = switch (check) {
                    case STARTER_WORKSHOP -> WorkshopTask.INSTALL;
                    case STARTER_STONE -> WorkshopTask.MINE_STONE;
                    case STARTER_STONE_PICKAXE -> WorkshopTask.STONE_PICKAXE;
                    case BREAD_CRAFT -> WorkshopTask.BREAD;
                    default -> WorkshopTask.WOODEN_PICKAXE;
                };
                return selected.filter(bounds -> SettlementDialog.trailArgument(bounds)
                                .equals(StringArgumentType.getString(context, TRAIL_SELECTION)))
                        .match(bounds -> startStarterWorkshop(player, settlement, anchor, bounds.min(), task),
                                () -> settlementFeedback(player, workshopMessage(task, "select")));
            }
            if (check == StarterShelterCheck.WOOD_SURVEY || check == StarterShelterCheck.WOOD_HARVEST) {
                var selected = selectionBounds(player).toOptional();
                if (selected.isEmpty() || !SettlementDialog.trailArgument(selected.orElseThrow())
                        .equals(StringArgumentType.getString(context, TRAIL_SELECTION))) {
                    return settlementFeedback(player, "wood_selection");
                }
                if (check == StarterShelterCheck.WOOD_HARVEST && woodRefill != null
                        && woodRefill.owner() == player) woodRefill = null;
                return surveyStarterWood(player, settlement, anchor, selected.orElseThrow(),
                        check == StarterShelterCheck.WOOD_HARVEST, false);
            }
            if (check == StarterShelterCheck.TRAIL) {
                var selected = selectionBounds(player).filter(TrailStrip::validSelection).toOptional();
                if (selected.isEmpty() || !SettlementDialog.trailArgument(selected.orElseThrow())
                        .equals(StringArgumentType.getString(context, TRAIL_SELECTION))) {
                    return settlementFeedback(player, "trail_selection_changed");
                }
                return assignTrail(player, settlement, anchor, selected.orElseThrow());
            }
            var held = stagedShelters.get(settlement.id());
            if (check == StarterShelterCheck.CANCEL_STAGING || check == StarterShelterCheck.APPROVE_STAGING) {
                if (held == null || held.player() != player
                        || !held.job().token().toString().equals(StringArgumentType.getString(context, "stage_token"))) {
                    return settlementFeedback(player, "shelter_stage_stale");
                }
                if (approvalPending(held.job())) return settlementFeedback(player, "shelter_approval_pending");
                if (check == StarterShelterCheck.APPROVE_STAGING) {
                    return approveStagedShelter(player, settlement, held);
                }
                releaseShelterStaging(held, activeServer);
                settlementFeedback(player, "shelter_stage_released");
                return 1;
            }
            if (check == StarterShelterCheck.BUILD_HOME && !privateScaffoldOwner(player)) {
                return settlementFeedback(player, "unavailable");
            }
            if ((check == StarterShelterCheck.STAGE_BUILDER || check == StarterShelterCheck.BUILD_HOME) && held != null) {
                return settlementFeedback(player, "shelter_stage_already");
            }
            if (check == StarterShelterCheck.BARREL) return previewStarterStock(player, settlement);
            if (check == StarterShelterCheck.ASSIGN_STOCK) {
                return assignStarterStock(player, settlement, StringArgumentType.getString(context, STOCK_SOURCE));
            }
            if (!(selectionBounds(player) instanceof Some<Cuboid>(var floor))) {
                return settlementFeedback(player, "shelter_selection");
            }
            int side = StarterShelterBlueprint.SIDE;
            var checked = ShelterSiteSearch.findSelectedTerrace(floor, side, side, StarterShelterBlueprint.WALL_HEIGHT,
                    settlement.territory(), cell -> shelterSiteCell(player, cell));
            if (checked.isErr()) {
                return settlementFeedback(player, switch (checked.err().toOptional().orElseThrow()) {
                    case INVALID_CANDIDATES -> "shelter_selection";
                    case INCOMPLETE -> "shelter_incomplete";
                    default -> "shelter_blocked";
                });
            }
            var plan = checked.ok().toOptional().orElseThrow();
            int level = plan.bounds().min().y();
            if (level != floor.min().y() || level != floor.max().y()) {
                settlementFeedback(player, "shelter_floor_level", level);
            }
            if (check == StarterShelterCheck.ROUTE || check == StarterShelterCheck.STAGE_BUILDER
                    || check == StarterShelterCheck.BUILD_HOME) {
                int result = checkShelterAccess(player, settlement, anchor, plan, check != StarterShelterCheck.ROUTE);
                if (result == 1 && check == StarterShelterCheck.BUILD_HOME) {
                    var staged = stagedShelters.get(settlement.id());
                    if (staged != null && staged.player() == player) automaticShelterApprovals.add(staged.job().token());
                }
                return result;
            }
            if (!showPersonalShelterSupplies(player, plan)) {
                settlementFeedback(player, "shelter_ready", StarterShelterBlueprint.solidCount(plan));
            }
            return 1;
        });
    }

    private BlockPoint foodProductionStock(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker) {
        var ledger = foodRations.toOptional().orElse(null);
        return ledger == null ? null : ledger.productionStock(settlement, authorizedMealStock(player, settlement, marker),
                constructionStocks.andThen(stocks -> stocks.source(settlement)).toOptional().orElse(null));
    }

    private BlockPoint recoveryStock(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, ItemStack held) {
        return MinecraftWorkCargo.food(held) ? foodProductionStock(player, settlement, marker)
                : constructionStocks.andThen(stocks -> stocks.source(settlement)).toOptional().orElse(null);
    }

    private int farmMaintenanceMenu(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor) {
        var field = farmRegions.toOptional().map(registry -> registry.get(settlement.id())).orElse(null);
        if (!privateScaffoldOwner(player) || field == null || !field.matches(settlement, anchor))
            return settlementFeedback(player, "farm_selection");
        var stock = java.util.Optional.ofNullable(foodProductionStock(player, settlement, anchor))
                .filter(point -> MinecraftStarterWorkshop.sameChunk(point, field.bounds().min())
                        && MinecraftStarterWorkshop.sameChunk(point, field.bounds().max())
                        && new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(point) != null);
        SettlementDialog.farmMaintenance(player, COMMAND, settlement.id(), settlement.revision().value(),
                field.bounds(), stock, field.maintenance().flatMap(policy -> StarterFarm.Crop.fromId(policy.crop())));
        return 1;
    }

    private int configureFarmMaintenance(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor,
            StarterFarm.Crop crop, String expectedField, String expectedStock) {
        if (!privateScaffoldOwner(player) || !(farmRegions instanceof Some<MinecraftFarmRegions>(var registry)))
            return settlementFeedback(player, "farm_work_unavailable");
        var field = registry.get(settlement.id());
        if (field == null || !field.matches(settlement, anchor)) return settlementFeedback(player, "farm_selection");
        if (crop == null) {
            if (!registry.configure(settlement, anchor, java.util.Optional.empty())) return settlementFeedback(player, "farm_selection");
            registry.queueSave(activeServer);
            if (farmAutoJob && farmOrder != null && farmOrder.settlement().id().equals(settlement.id())) finishFarmOrder(farmOrder, false);
            return farmMaintenanceMenu(player, settlement, anchor);
        }
        var stock = java.util.Optional.ofNullable(foodProductionStock(player, settlement, anchor)).orElse(null);
        if (stock == null || !SettlementDialog.stockArgument(stock).equals(expectedStock)
                || !SettlementDialog.trailArgument(field.bounds()).equals(expectedField)
                || new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(stock) == null)
            return settlementFeedback(player, "farm_auto_stock");
        var observed = MinecraftDemographicSupplyReader.farm(player, field.bounds(), settlement.territory());
        if (observed.status() == StarterFarm.Status.UNKNOWN || observed.status() == StarterFarm.Status.INVALID)
            return settlementFeedback(player, "farm_selection");
        var policy = new MinecraftFarmRegions.Maintenance(crop.id(), new BlockPos(stock.x(), stock.y(), stock.z()));
        if (!registry.configure(settlement, anchor, java.util.Optional.of(policy))) return settlementFeedback(player, "farm_auto_stock");
        registry.queueSave(activeServer);
        if (farmAutoJob && farmOrder != null && farmOrder.settlement().id().equals(settlement.id())) finishFarmOrder(farmOrder, false);
        farmAutoPhase = 0;
        return farmMaintenanceMenu(player, settlement, anchor);
    }

    /** One candidate phase per interval, only for the owner's current settlement. */
    private void tickFarmMaintenance(MinecraftServer server) {
        if (uiTick % FARM_AUTO_INTERVAL != 0 || farmOrder != null || citizens == null || settlements == null
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || server.getPlayerList().getPlayers().size() != 1
                || !(farmRegions instanceof Some<MinecraftFarmRegions>(var registry))) return;
        var player = server.getPlayerList().getPlayers().getFirst();
        if (!privateScaffoldOwner(player) || !player.mayBuild() || player.isSpectator()) return;
        var pos = player.blockPosition();
        var settlement = settlements.at(dimension(player.level()), new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                .filter(value -> value.founder().equals(player.getUUID())).toOptional().orElse(null);
        if (settlement == null) return;
        var field = registry.get(settlement.id());
        if (field == null || !field.matches(settlement, field.anchor()) || field.maintenance().isEmpty()
                || !foundingMarkerAvailable(player, field.anchor(), field.capital())) return;
        var policy = field.maintenance().orElseThrow();
        if (!policy.source().equals(foodProductionStock(player, settlement, field.anchor()))) return;
        var barrel = new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(policy.source());
        if (barrel == null) return;
        var crop = StarterFarm.Crop.fromId(policy.crop()).orElse(null);
        if (crop == null) return;
        int phase = farmAutoPhase;
        farmAutoPhase = (farmAutoPhase + 1) % 3;
        farmAutoDispatch = true;
        try {
            switch (phase) {
                case 0 -> startFarmCollection(player, settlement, field.anchor());
                case 1 -> startFarmOrder(player, settlement, field.anchor(), crop);
                case 2 -> {
                    int empty = 0;
                    for (int i = 0; i < barrel.getContainerSize(); i++) if (barrel.getItem(i).isEmpty()) empty++;
                    if (empty >= 3) startFarmOrder(player, settlement, field.anchor(), null);
                }
                default -> throw new IllegalStateException("Invalid farm phase");
            }
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot dispatch automatic farm work", error);
        } finally {
            farmAutoDispatch = false;
            farmAutoJob = farmOrder != null;
        }
    }

    private int farmFeedback(ServerPlayer player, String suffix, Object... args) {
        return farmAutoDispatch || farmAutoJob ? 0 : settlementFeedback(player, suffix, args);
    }

    private int startFarmOrder(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor, StarterFarm.Crop crop) {
        boolean plant = crop != null;
        if (!privateScaffoldOwner(player) || (!plant && !MinecraftStarterWoodSurvey.dropsEnabled(player))
                || farmOrder != null || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) {
            return farmFeedback(player, "farm_work_unavailable");
        }
        var field = farmRegions.toOptional().map(registry -> registry.get(settlement.id())).orElse(null);
        if (field == null || !field.matches(settlement, anchor)) return farmFeedback(player, "farm_selection");
        var offers = plant ? MinecraftDemographicSupplyReader.plantingOffers(player, field.bounds(), settlement.territory(), crop)
                : MinecraftDemographicSupplyReader.farmOffers(player, field.bounds(), settlement.territory());
        if (offers.isEmpty()) return farmFeedback(player, plant ? "farm_no_empty" : "farm_no_crop");
        var stock = plant ? java.util.Optional.ofNullable(foodProductionStock(player, settlement, anchor)).orElse(null) : null;
        var seedSlot = stock == null ? null : MinecraftStarterSeeding.reserve(
                new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(stock), crop).orElse(null);
        if (plant && seedSlot == null) return farmFeedback(player, "farm_seed_missing");
        var memory = activeWorldBudget.reserve(CRAFT_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return farmFeedback(player, "busy");
        try {
            var residents = citizens.positionedCitizens(settlement.id());
            var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
            int attempts = 0;
            lastCitizenPathTick = uiTick;
            for (var work : offers) {
                if (!survey.safeBerth(work.stance())) continue;
                if (plant && !MinecraftStarterWorkshop.sameChunk(stock, work.crop())) continue;
                var stops = new ArrayList<BlockPoint>(4);
                if (plant) {
                    for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                        var berth = new BlockPoint(stock.x() + side.getStepX(), work.stance().y(), stock.z() + side.getStepZ());
                        if (Math.abs((long) stock.y() - berth.y()) <= 1 && !field.bounds().contains(berth)
                                && survey.safeBerth(berth)) stops.add(berth);
                    }
                } else stops.add(work.stance());
                for (var stop : stops) {
                    if (++attempts > MAX_WOOD_ROUTE_CHECKS) return farmFeedback(player, "farm_work_route");
                    var choice = CitizenWorkDispatch.inspectLandingForTrade(settlement.id(), settlement.territory(),
                            stop, citizens.day(), residents, worker -> busyForWork(worker)
                                    || activeCitizenSteps.containsKey(worker)
                                    || !(player.level().getEntityInAnyDimension(worker) instanceof CitizenEntity entity)
                                    || !entity.workCargo().getItem(0).isEmpty(),
                            CitizenSkills.Trade.FARMER);
                    if (choice.isErr()) continue;
                    var assigned = choice.ok().toOptional().orElseThrow();
                    var start = assigned.route().expected();
                    var occupied = occupiedRouteCells(residents, assigned.citizen(), start, CitizenPathSearch.CONSTRUCTION_RADIUS);
                    avoidBuilderOwner(occupied, player, start);
                    if (field.bounds().contains(start)) continue;
                    blockFarmCells(occupied, field.bounds());
                    var route = findWoodTravel(player, settlement, start, stop, occupied);
                    if (route.isErr() || !workshopFirstStep(player, settlement, anchor, assigned.citizen(),
                            start, route.ok().toOptional().orElseThrow())) continue;
                    if (plant && findWoodTravel(player, settlement, stop, work.stance(), occupied).isErr()) continue;
                    if (!start.equals(stop) && enqueueCitizenRoute(player, settlement, anchor,
                            assigned.citizen(), assigned.route(), false) == 0) continue;
                    stopCitizenRestVisual(player, assigned.citizen());
                    farmOrder = new FarmOrder(player, settlement, anchor, field, work, assigned.citizen(),
                            uiTick + CRAFT_TIMEOUT_TICKS, admitted.value(), plant ? new FarmSeed(stock, stop, seedSlot) : null, null);
                    farmStrikeAt = 0;
                    farmFetchingSeed = plant;
                    farmFeedback(player, plant ? "farm_plant_started" : "farm_work_started");
                    return 1;
                }
            }
            return farmFeedback(player, "farm_work_route");
        } finally {
            if (farmOrder == null) admitted.value().close();
        }
    }

    private static void blockFarmCells(Set<BlockPoint> occupied, Cuboid field) {
        for (long z = field.min().z(); z <= field.max().z(); z++) {
            for (long x = field.min().x(); x <= field.max().x(); x++) {
                occupied.add(new BlockPoint((int) x, field.min().y(), (int) z));
            }
        }
    }

    private int startFarmCollection(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor) {
        if (!privateScaffoldOwner(player) || farmOrder != null || citizens.isDirty() || settlements.isDirty()
                || lastCitizenPathTick == uiTick || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) {
            return farmFeedback(player, "farm_work_unavailable");
        }
        var field = farmRegions.toOptional().map(registry -> registry.get(settlement.id())).orElse(null);
        if (field == null || !field.matches(settlement, anchor)) return farmFeedback(player, "farm_selection");
        var stock = java.util.Optional.ofNullable(foodProductionStock(player, settlement, anchor)).orElse(null);
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = stock == null ? null : survey.barrel(stock);
        if (barrel == null) return farmFeedback(player, "farm_collect_stock");
        var offers = MinecraftDemographicSupplyReader.collectionOffers(player, field.bounds(), settlement.territory());
        var memory = activeWorldBudget.reserve(CRAFT_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return farmFeedback(player, "busy");
        try {
            var residents = citizens.positionedCitizens(settlement.id());
            int attempts = 0;
            lastCitizenPathTick = uiTick;
            for (var work : offers) {
                if (!survey.safeBerth(work.stance())) continue;
                var drop = MinecraftFarmCargo.nearby(player, field.bounds(), settlement.territory(), work.stance())
                        .stream().filter(candidate -> MinecraftFarmCargo.room(barrel, candidate.expected())).findFirst().orElse(null);
                if (drop == null) continue;
                if (++attempts > MAX_WOOD_ROUTE_CHECKS) break;
                var choice = CitizenWorkDispatch.inspectLandingForTrade(settlement.id(), settlement.territory(),
                        work.stance(), citizens.day(), residents, worker -> busyForWork(worker)
                                || activeCitizenSteps.containsKey(worker)
                                || !(player.level().getEntityInAnyDimension(worker) instanceof CitizenEntity entity)
                                || !entity.workCargo().getItem(0).isEmpty(), CitizenSkills.Trade.FARMER);
                if (choice.isErr()) continue;
                var assigned = choice.ok().toOptional().orElseThrow();
                var start = assigned.route().expected();
                if (field.bounds().contains(start)) continue;
                var occupied = occupiedRouteCells(residents, assigned.citizen(), start, CitizenPathSearch.CONSTRUCTION_RADIUS);
                avoidBuilderOwner(occupied, player, start);
                blockFarmCells(occupied, field.bounds());
                var approach = findWoodTravel(player, settlement, start, work.stance(), occupied);
                if (approach.isErr() || !workshopFirstStep(player, settlement, anchor, assigned.citizen(),
                        start, approach.ok().toOptional().orElseThrow())) continue;
                var berth = new BlockPoint[1];
                if (woodBerth(player, settlement, survey, work.stance(), stock, occupied,
                        point -> berth[0] = point) != StarterWoodSearch.Access.REACHABLE) continue;
                if (!start.equals(work.stance()) && enqueueCitizenRoute(player, settlement, anchor,
                        assigned.citizen(), assigned.route(), false) == 0) continue;
                stopCitizenRestVisual(player, assigned.citizen());
                farmOrder = new FarmOrder(player, settlement, anchor, field, work, assigned.citizen(),
                        uiTick + CRAFT_TIMEOUT_TICKS, admitted.value(), null, new FarmDelivery(stock, berth[0], drop));
                farmCarrier = null;
                farmStrikeAt = 0;
                farmFetchingSeed = false;
                farmFeedback(player, "farm_collect_started");
                return 1;
            }
            return farmFeedback(player, "farm_collect_none");
        } finally {
            if (farmOrder == null) admitted.value().close();
        }
    }

    private void tickFarmOrder() {
        var job = farmOrder;
        if (job == null) return;
        var player = job.owner();
        var settlement = job.settlement();
        var field = farmRegions.toOptional().map(registry -> registry.get(settlement.id())).orElse(null);
        var pos = player.blockPosition();
        if (uiTick >= job.expires() || !privateScaffoldOwner(player) || player.isSpectator() || !player.mayBuild()
                || !citizens.canWork(settlement.id(), job.worker())
                || !dimension(player.level()).equals(settlement.dimension())
                || !settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                || !settlements.markerAt(settlement.dimension(), job.marker()).isSomeAnd(settlement::equals)
                || !job.field().equals(field) || !foundingMarkerAvailable(player, job.marker(), job.field().capital())
                || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker)
                || worker.level() != player.level() || !worker.isAlive() || !worker.belongsToProjection(settlement.id())) {
            finishFarmOrder(job, false);
            return;
        }
        if (farmAutoJob && (field.maintenance().isEmpty()
                || !field.maintenance().orElseThrow().source().equals(foodProductionStock(player, settlement, job.marker())))) {
            finishFarmOrder(job, false);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick) return;
        if (job.delivery() != null) {
            tickFarmCollection(job, worker);
            return;
        }
        var seed = job.seed();
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        if (seed != null && (!seed.stock().equals(foodProductionStock(player, settlement, job.marker()))
                || (farmFetchingSeed
                        ? !MinecraftStarterSeeding.current(survey.barrel(seed.stock()), seed.slot())
                        : !MinecraftStarterSeeding.carried(worker.workCargo(), seed.slot().crop())))) {
            finishFarmOrder(job, false);
            return;
        }
        var stance = farmFetchingSeed && seed != null ? seed.berth() : job.work().stance();
        if (!survey.safeBerth(stance)
                || !MinecraftCitizenProjection.atFeet(worker, new CitizenPosition.Rest(stance, 0).feet())
                || citizens.positionedCitizens(settlement.id()).stream().noneMatch(row ->
                        row.identity().citizen().equals(job.worker()) && row.rest().isSomeAnd(rest ->
                            rest.equals(new CitizenPosition.Rest(stance, 0))))) {
            finishFarmOrder(job, false);
            return;
        }
        if (farmFetchingSeed && seed != null) {
            farmFetchingSeed = false;
            if (!stance.equals(job.work().stance()) && enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                    CitizenRouteTask.start(stance, job.work().stance()), false) == 0) {
                finishFarmOrder(job, false);
                return;
            }
            if (!worker.prepareWorkCargo()
                    || !MinecraftStarterSeeding.pickup(survey.barrel(seed.stock()), seed.slot(), worker.workCargo())) {
                finishFarmOrder(job, false);
                return;
            }
            worker.showWorkItem(worker.workCargo().getItem(0));
            return;
        }
        if (farmStrikeAt == 0) {
            var crop = job.work().crop();
            worker.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                    new net.minecraft.world.phys.Vec3(crop.x() + .5, crop.y() + .5, crop.z() + .5));
            worker.animateWorkStroke();
            farmStrikeAt = uiTick + skilledWorkTicks(job.settlement().id(), job.worker(), CitizenSkills.Trade.FARMER, 12, 4);
            return;
        }
        if (uiTick < farmStrikeAt) return;
        farmOrder = null; // Spend the one attempt before native mutation.
        boolean harvested = false;
        try {
            harvested = seed == null ? MinecraftDemographicSupplyReader.harvestCrop(player, job.field().bounds(),
                    settlement.territory(), job.work()) : MinecraftStarterSeeding.plant(player, settlement.territory(),
                    job.field().bounds(), job.work(), seed.stock(), seed.slot(), worker.workCargo());
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot confirm farm work at {}", job.work().crop(), error);
        } finally {
            finishFarmOrder(job, harvested);
        }
        if (harvested) awardCompletedWork(settlement.id(), job.worker(), seed == null ? CitizenWorkExperience.HARVEST : CitizenWorkExperience.PLANT, 1);
    }

    private void blockRecoveryField(Set<BlockPoint> occupied, SettlementRegistry.Settlement settlement, BlockPoint start) {
        var field = farmRegions.toOptional().map(registry -> registry.get(settlement.id())).orElse(null);
        if (field != null && field.matches(settlement, field.anchor())) {
            blockFarmCells(occupied, field.bounds());
            occupied.remove(start); // Permit leaving a crop cell; never route through other crop cells.
        }
    }

    /** Reuse one existing projection candidate; no separate population scan for idle cargo. */
    private boolean offerCargoRecovery(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker,
            CitizenPosition.State state, CitizenEntity worker, CitizenPosition.Rest rest) {
        var held = worker.workCargo().getItem(0);
        if (!MinecraftWorkCargo.recoverable(held)) return false;
        UUID id = state.identity().citizen();
        // Keep loaded cargo carriers out of idle activity while they wait for a safe delivery.
        if (cargoRecovery != null || lastCitizenPathTick == uiTick || !privateScaffoldOwner(player)
                || busyForWorkIgnoringCargo(id) || !citizens.canWork(settlement.id(), id)
                || !MinecraftCitizenProjection.atFeet(worker, rest.feet())
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) return true;
        var stock = recoveryStock(player, settlement, marker, held);
        if (stock == null) return true;
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(stock);
        if (!MinecraftWorkCargo.room(barrel, held)) return true;
        var start = rest.point();
        var memory = activeWorldBudget.reserve(CRAFT_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return true;
        try {
            var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), id, start,
                    CitizenPathSearch.CONSTRUCTION_RADIUS);
            avoidBuilderOwner(occupied, player, start);
            blockRecoveryField(occupied, settlement, start);
            lastCitizenPathTick = uiTick;
            for (int dy : new int[]{0, 1, -1}) {
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var berth = new BlockPoint(stock.x() + side.getStepX(), stock.y() + dy, stock.z() + side.getStepZ());
                    if (occupied.contains(berth) || !survey.safeBerth(berth)) continue;
                    var route = findWoodTravel(player, settlement, start, berth, occupied);
                    if (route.isErr() || !workshopFirstStep(player, settlement, marker, id, start,
                            route.ok().toOptional().orElseThrow())) continue;
                    if (!start.equals(berth) && enqueueCitizenRoute(player, settlement, marker, id,
                            CitizenRouteTask.start(start, berth), false) == 0) continue;
                    cargoRecovery = new CargoRecovery(player, settlement, marker, stock, berth, id,
                            held.copy(), uiTick + CRAFT_TIMEOUT_TICKS, admitted.value());
                    worker.showWorkItem(held);
                    return true;
                }
            }
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot dispatch cargo recovery", error);
        } finally {
            if (cargoRecovery == null) admitted.value().close();
        }
        return true;
    }

    /** Current explicit stock authorization, shared by meal admission and arrival. */
    private MinecraftFoodRations.Receipt mealReceipt(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, UUID citizen, long day) {
        if (!citizens.lifeProfile(citizen).isSomeAnd(life -> CitizenMealPolicy.independentVisit(life, day)))
            return null;
        return mealStockReceipt(player, settlement, marker, citizen, day);
    }

    private MinecraftFoodRations.Receipt mealStockReceipt(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, UUID citizen, long day) {
        if (mealDebitUncertain || day != citizens.day() || !citizens.isResident(settlement.id(), citizen))
            return null;
        var receipt = authorizedMealStock(player, settlement, marker);
        if (receipt == null || !foodRations.toOptional().orElseThrow().due(receipt, day, citizen)) return null;
        return receipt;
    }

    private MinecraftFoodRations.Receipt authorizedMealStock(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker) {
        if (!privateScaffoldOwner(player) || player.isSpectator() || !player.mayBuild()
                || !dimension(player.level()).equals(settlement.dimension())
                || !settlements.markerAt(settlement.dimension(), marker).isSomeAnd(settlement::equals)) return null;
        var pos = player.blockPosition();
        if (!settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))) return null;
        var supply = supplyRegion(settlement.id());
        if (supply == null || !supply.matches(settlement, marker)
                || !foundingMarkerAvailable(player, marker, supply.capital())
                || !(foodRations instanceof Some<MinecraftFoodRations>(var ledger))) return null;
        var receipt = ledger.get(settlement.id());
        if (receipt == null || !receipt.matches(settlement, receipt.point())
                || !settlement.territory().contains(receipt.point())
                || !supply.bounds().contains(receipt.point())) return null;
        return receipt;
    }

    /** Reconcile visual-only carry cue from confirmed custody, including recreated projections. */
    private void syncMealCarryVisual(CitizenEntity carrier, UUID settlement) {
        try {
            var ledger = foodRations.toOptional().orElse(null);
            var held = ledger == null ? null : ledger.visibleCargo(carrier.getUUID(), settlement);
            if (held == null || !carrier.workCargo().getItem(0).isEmpty()) {
                carrier.stopCarriedMeal();
            } else {
                carrier.showCarriedMeal(new ItemStack(held.portions().getFirst().food().item()));
            }
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot show carried food", error);
        }
    }

    /** Visuals are best effort only; no failure may undo a committed meal. */
    private void showConfirmedFeeding(CitizenEntity parent, CitizenEntity child, ItemStack food) {
        if (food.isEmpty()) return;
        try {
            parent.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, child.getEyePosition());
            child.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, parent.getEyePosition());
            parent.showFeedingMeal(food);
            child.showMealItem(food);
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot show confirmed feeding", error);
        }
    }

    /** Existing durable custody takes precedence over new work, even after restart. */
    private boolean offerMealRecovery(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker,
            CitizenPosition.State state, CitizenEntity carrier, CitizenPosition.Rest rest) {
        UUID id = state.identity().citizen();
        var ledger = foodRations.toOptional().orElse(null);
        var held = ledger == null ? null : ledger.cargo(id);
        if (held == null) return false;
        if (!held.settlement().equals(settlement.id()) || ledger.returnBlocked(id) || mealVisits.full()
                || lastCitizenPathTick == uiTick || busyOutsideMealCargo(id)
                || (lessons != null && lessons.busy(id)) || visitingSchool(id)
                || !carrier.workCargo().getItem(0).isEmpty()
                || !MinecraftCitizenProjection.atFeet(carrier, rest.feet())
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) return true;
        var receipt = authorizedMealStock(player, settlement, marker);
        if (receipt == null || !citizens.isResident(settlement.id(), id)) return true;
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var stock = receipt.point();
        var child = mealRecipient(player, settlement, receipt, held);
        boolean canReturn = MinecraftMealReturn.prepare(survey.barrel(stock), held) != null;
        if (child == null && !canReturn) return true;
        var childRest = child == null ? null : citizens.rest(held.beneficiary()).toOptional().orElse(null);
        var memory = activeWorldBudget.reserve(CRAFT_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return true;
        boolean retained = false;
        try {
            var start = rest.point();
            var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), id, start,
                    CitizenPathSearch.CONSTRUCTION_RADIUS);
            avoidBuilderOwner(occupied, player, start);
            blockRecoveryField(occupied, settlement, start);
            lastCitizenPathTick = uiTick;
            // A reachable eligible child gets priority; otherwise try the authorized stock.
            for (var destination : new CitizenPosition.Rest[]{childRest, null}) {
                if (destination == null && !canReturn) continue;
                var target = destination == null ? stock : destination.point();
                for (int dy : destination == null ? new int[]{0, 1, -1} : new int[]{0}) {
                    for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                        var berth = new BlockPoint(target.x() + side.getStepX(), target.y() + dy, target.z() + side.getStepZ());
                        if (occupied.contains(berth) || !survey.safeBerth(berth)
                                || citizenMotionReservations.covers(settlement.dimension(), berth)
                                || studySeatBlocked(settlement.dimension(), id, berth)
                                || mealVisits.reserved(settlement.dimension(), id, berth)
                                || activeCitizenRoutes.values().stream().anyMatch(route ->
                                    route.settlement().dimension().equals(settlement.dimension())
                                            && route.task().goal().equals(berth))) continue;
                        if (destination != null && start.equals(berth)
                                && (carrier.distanceToSqr(child) > 4.0 || !carrier.hasLineOfSight(child))) continue;
                        var route = findWoodTravel(player, settlement, start, berth, occupied);
                        if (route.isErr() || !workshopFirstStep(player, settlement, marker, id, start,
                                route.ok().toOptional().orElseThrow())) continue;
                        var job = new MealVisit(player, settlement, marker, stock, berth, id,
                                citizens.day(), uiTick + CRAFT_TIMEOUT_TICKS, admitted.value(), new MealVisual(), held, destination, null);
                        if (!mealVisits.admit(id, settlement.dimension(), berth, job)) continue;
                        try {
                            if (!start.equals(berth) && enqueueCitizenRoute(player, settlement, marker, id,
                                    CitizenRouteTask.start(start, berth), false) == 0) continue;
                            if (start.equals(berth)) interruptIdleStep(id);
                            retained = true;
                            return true;
                        } finally {
                            if (!retained) mealVisits.remove(id, job);
                        }
                    }
                }
                if (childRest == null) break; // No duplicate stock search.
            }
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot dispatch meal recovery", error);
        } finally {
            if (!retained) admitted.value().close();
        }
        return true;
    }

    /** Direct ECS and native checks; never infer kinship from a projection or load a chunk. */
    private CitizenEntity mealRecipient(ServerPlayer player, SettlementRegistry.Settlement settlement,
            MinecraftFoodRations.Receipt receipt, MinecraftMealCargo held) {
        long day = citizens.day();
        UUID child = held.beneficiary(), parent = held.carrier();
        if (day < held.pickupDay() || day < receipt.day() || receipt.units(child, day) >= 0
                || !citizens.isResident(settlement.id(), child) || !citizens.isResident(settlement.id(), parent)
                || !citizens.lifeProfile(child).isSomeAnd(life -> CitizenMealPolicy.requiresCare(life, day))
                || !citizens.lifeProfile(parent).isSomeAnd(life -> CitizenMealPolicy.caregiverAge(life, day))
                || !citizens.lineage(child).isSomeAnd(lineage -> CitizenMealPolicy.recordedParent(child, lineage, parent))
                || activeCitizenSteps.containsKey(child) || activeCitizenRoutes.containsKey(child)
                || !(player.level().getEntityInAnyDimension(child) instanceof CitizenEntity infant)
                || infant.level() != player.level() || !infant.isAlive() || !infant.belongsToProjection(settlement.id()))
            return null;
        var rest = citizens.rest(child).toOptional().orElse(null);
        return rest != null && settlement.territory().contains(rest.point())
                && MinecraftCitizenProjection.atFeet(infant, rest.feet()) ? infant : null;
    }

    private void tickMealRecovery(MealVisit job) {
        var player = job.owner();
        var settlement = job.settlement();
        var ledger = foodRations.toOptional().orElse(null);
        var receipt = authorizedMealStock(player, settlement, job.marker());
        if (ledger == null || ledger.cargo(job.worker()) != job.returning() || ledger.returnBlocked(job.worker())
                || uiTick >= job.expires() || receipt == null || !receipt.point().equals(job.stock())
                || !citizens.isResident(settlement.id(), job.worker())
                || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity carrier)
                || carrier.level() != player.level() || !carrier.isAlive() || !carrier.belongsToProjection(settlement.id())
                || !carrier.workCargo().getItem(0).isEmpty()) {
            finishMealVisit(job);
            return;
        }
        CitizenEntity child = null;
        if (job.recipient() != null) {
            child = mealRecipient(player, settlement, receipt, job.returning());
            if (child == null || !citizens.matchesRest(settlement.id(), child.getUUID(), job.recipient())) {
                finishMealVisit(job); // Retain custody and plan again from current positions.
                return;
            }
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty()) return;
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var rest = new CitizenPosition.Rest(job.berth(), 0);
        try {
            if (survey.safeBerth(job.berth()) && citizens.matchesRest(settlement.id(), job.worker(), rest)
                    && MinecraftCitizenProjection.atFeet(carrier, rest.feet())) {
                if (child != null) {
                    if (carrier.distanceToSqr(child) <= 4.0 && carrier.hasLineOfSight(child)) {
                        ledger.prepareDelivery(receipt, citizens.day(), job.returning()).publish();
                        ledger.queueSave(activeServer);
                        showConfirmedFeeding(carrier, child, new ItemStack(job.returning().portions().getFirst().food().item()));
                    }
                } else if (ledger.returnToStock(receipt, job.returning(), survey.barrel(job.stock()))) {
                    ledger.queueSave(activeServer);
                    carrier.stopCarriedMeal();
                }
            }
        } catch (RuntimeException error) {
            ledger.queueSave(activeServer);
            LOGGER.error("Cannot confirm portable meal recovery", error);
        } finally {
            try { syncMealCarryVisual(carrier, settlement.id()); }
            finally { finishMealVisit(job); }
        }
    }

    /** Bounded physical meal orders, sharing the normal projection scheduler. */
    private boolean offerMealVisit(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker,
            CitizenPosition.State state, CitizenEntity worker, CitizenPosition.Rest rest) {
        UUID id = state.identity().citizen();
        if (mealVisits.full() || lastCitizenPathTick == uiTick || busyForWork(id)
                || !MinecraftCitizenProjection.atFeet(worker, rest.feet())
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) return false;
        long day = citizens.day();
        if (citizens.lifeProfile(id).isSomeAnd(life -> CitizenMealPolicy.requiresCare(life, day)))
            return offerInfantMeal(player, settlement, marker, state, worker, rest, day);
        var receipt = mealReceipt(player, settlement, marker, id, day);
        if (receipt == null) return false;
        return offerStockMealRoute(player, settlement, marker, id, rest, receipt, day, null);
    }

    /** Independent meal or parent collection uses the same bounded berth and route admission. */
    private boolean offerStockMealRoute(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, UUID id, CitizenPosition.Rest rest, MinecraftFoodRations.Receipt receipt,
            long day, UUID pickupBeneficiary) {
        var stock = receipt.point();
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        if (survey.barrel(stock) == null) return false;
        var start = rest.point();
        var memory = activeWorldBudget.reserve(CRAFT_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return false;
        boolean retained = false;
        try {
            var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), id, start,
                    CitizenPathSearch.CONSTRUCTION_RADIUS);
            avoidBuilderOwner(occupied, player, start);
            blockRecoveryField(occupied, settlement, start);
            lastCitizenPathTick = uiTick;
            for (int dy : new int[]{0, 1, -1}) {
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var berth = new BlockPoint(stock.x() + side.getStepX(), stock.y() + dy, stock.z() + side.getStepZ());
                    if (occupied.contains(berth) || !survey.safeBerth(berth)
                            || citizenMotionReservations.covers(settlement.dimension(), berth)
                            || studySeatBlocked(settlement.dimension(), id, berth)
                            || mealVisits.reserved(settlement.dimension(), id, berth)
                            || activeCitizenRoutes.values().stream().anyMatch(route ->
                                route.settlement().dimension().equals(settlement.dimension())
                                        && route.task().goal().equals(berth))) continue;
                    var route = findWoodTravel(player, settlement, start, berth, occupied);
                    if (route.isErr() || !workshopFirstStep(player, settlement, marker, id, start,
                            route.ok().toOptional().orElseThrow())) continue;
                    var job = new MealVisit(player, settlement, marker, stock, berth, id,
                            day, uiTick + CRAFT_TIMEOUT_TICKS, admitted.value(), new MealVisual(), null, null, pickupBeneficiary);
                    if (!mealVisits.admit(id, settlement.dimension(), berth, job)) continue;
                    try {
                        if (!start.equals(berth) && enqueueCitizenRoute(player, settlement, marker, id,
                                CitizenRouteTask.start(start, berth), false) == 0) continue;
                        if (start.equals(berth)) interruptIdleStep(id);
                        retained = true;
                        return true;
                    } finally {
                        if (!retained) mealVisits.remove(id, job);
                    }
                }
            }
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot dispatch meal visit", error);
        } finally {
            if (!retained) admitted.value().close();
        }
        return false;
    }

    /** Prefer direct feeding at stock, otherwise dispatch one recorded parent to collect a meal. */
    private boolean offerInfantMeal(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker,
            CitizenPosition.State state, CitizenEntity infant, CitizenPosition.Rest rest, long day) {
        UUID id = state.identity().citizen();
        var lineage = state.lineage().toOptional().orElse(null);
        if (lineage == null || !infant.isAlive() || infant.level() != player.level()
                || !infant.belongsToProjection(settlement.id()) || activeCitizenSteps.containsKey(id)
                || !citizens.matchesRest(settlement.id(), id, rest)
                || mealVisits.snapshot().stream().anyMatch(job -> id.equals(job.pickupBeneficiary()))) return false;
        var receipt = mealStockReceipt(player, settlement, marker, id, day);
        if (receipt == null) return false;
        var stock = receipt.point();
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(stock);
        if (barrel == null) return false;
        var caregiver = CitizenMealPolicy.caregiver(id, lineage, day, parentId -> {
            if (!citizens.isResident(settlement.id(), parentId) || busyForWork(parentId)
                    || activeCitizenSteps.containsKey(parentId)
                    || !citizens.lifeProfile(parentId).isSomeAnd(life -> CitizenMealPolicy.caregiverAge(life, day))
                    || !(player.level().getEntityInAnyDimension(parentId) instanceof CitizenEntity parent)
                    || parent.level() != player.level() || !parent.isAlive() || !parent.belongsToProjection(settlement.id())
                    || !parent.workCargo().getItem(0).isEmpty()
                    || infant.distanceToSqr(stock.x() + .5, stock.y() + .5, stock.z() + .5) > 6.25
                    || parent.distanceToSqr(infant) > 4.0 || !parent.hasLineOfSight(infant)) return false;
            var pos = parent.blockPosition();
            var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
            // Use the same adjacent safe berth geometry as independent meals.
            long dx = Math.abs((long) point.x() - stock.x()), dz = Math.abs((long) point.z() - stock.z());
            if (dx + dz != 1 || Math.abs((long) point.y() - stock.y()) > 1 || !survey.safeBerth(point)
                    || mealVisits.reserved(settlement.dimension(), parentId, point)
                    || studySeatBlocked(settlement.dimension(), parentId, point)) return false;
            var parentRest = new CitizenPosition.Rest(point, 0);
            return citizens.matchesRest(settlement.id(), parentId, parentRest)
                    && MinecraftCitizenProjection.atFeet(parent, parentRest.feet());
        });
        // The child's receipt owns the debit, never the parent's own daily ration.
        if (caregiver.isPresent()) {
            var plan = confirmMealDebit(barrel, receipt, day, id);
            if (plan != null && player.level().getEntityInAnyDimension(caregiver.orElseThrow()) instanceof CitizenEntity parent)
                showConfirmedFeeding(parent, infant, plan.firstFood());
            return plan != null;
        }
        var ledger = foodRations.toOptional().orElseThrow();
        // Selection tests no more than two recorded parents; the shared search gate
        // prevents a second terrain search in the same scheduler tick.
        return CitizenMealPolicy.caregiver(id, lineage, day, parentId -> {
            if (lastCitizenPathTick == uiTick || busyForWork(parentId)
                    || activeCitizenSteps.containsKey(parentId)
                    || !ledger.pickupAllowed(receipt, day, parentId, id)
                    || !citizens.isResident(settlement.id(), parentId)
                    || !citizens.lifeProfile(parentId).isSomeAnd(life -> CitizenMealPolicy.caregiverAge(life, day))
                    || !(player.level().getEntityInAnyDimension(parentId) instanceof CitizenEntity parent)
                    || parent.level() != player.level() || !parent.isAlive() || !parent.belongsToProjection(settlement.id())
                    || !parent.workCargo().getItem(0).isEmpty()) return false;
            var parentRest = citizens.rest(parentId).toOptional().orElse(null);
            return parentRest != null && settlement.territory().contains(parentRest.point())
                    && MinecraftCitizenProjection.atFeet(parent, parentRest.feet())
                    && offerStockMealRoute(player, settlement, marker, parentId, parentRest, receipt, day, id);
        }).isPresent();
    }

    private void tickMealPickup(MealVisit job) {
        var player = job.owner();
        var settlement = job.settlement();
        var parent = job.worker();
        var child = job.pickupBeneficiary();
        var receipt = mealStockReceipt(player, settlement, job.marker(), child, job.day());
        var ledger = foodRations.toOptional().orElse(null);
        if (ledger == null || receipt == null || uiTick >= job.expires() || !receipt.point().equals(job.stock())
                || !ledger.pickupAllowed(receipt, job.day(), parent, child)
                || !citizens.isResident(settlement.id(), parent)
                || !citizens.lifeProfile(parent).isSomeAnd(life -> CitizenMealPolicy.caregiverAge(life, job.day()))
                || !citizens.lifeProfile(child).isSomeAnd(life -> CitizenMealPolicy.requiresCare(life, job.day()))
                || !citizens.lineage(child).isSomeAnd(lineage -> CitizenMealPolicy.recordedParent(child, lineage, parent))
                || !(player.level().getEntityInAnyDimension(child) instanceof CitizenEntity infant)
                || infant.level() != player.level() || !infant.isAlive() || !infant.belongsToProjection(settlement.id())
                || !(player.level().getEntityInAnyDimension(parent) instanceof CitizenEntity carrier)
                || carrier.level() != player.level() || !carrier.isAlive() || !carrier.belongsToProjection(settlement.id())
                || !carrier.workCargo().getItem(0).isEmpty()) {
            finishMealVisit(job);
            return;
        }
        if (activeCitizenRoutes.containsKey(parent) || activeCitizenSteps.containsKey(parent)
                || citizens.isDirty() || settlements.isDirty()) return;
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(job.stock());
        var rest = new CitizenPosition.Rest(job.berth(), 0);
        try {
            if (barrel == null || !survey.safeBerth(job.berth()) || !citizens.matchesRest(settlement.id(), parent, rest)
                    || !MinecraftCitizenProjection.atFeet(carrier, rest.feet())) return;
            var plan = MinecraftDailyFood.planMeal(barrel,
                    io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN);
            if (plan.consumed() == 0) {
                // Confirm observed shortage, not a fictional carried ration.
                confirmMealDebit(barrel, receipt, job.day(), child);
            } else if (ledger.pickupFromStock(receipt, job.day(), parent, child, barrel, plan)) {
                ledger.queueSave(activeServer);
            }
        } catch (RuntimeException error) {
            ledger.queueSave(activeServer);
            LOGGER.error("Cannot confirm portable meal pickup", error);
        } finally {
            // Successful custody is picked up by the normal bounded recovery pass.
            try { syncMealCarryVisual(carrier, settlement.id()); }
            finally { finishMealVisit(job); }
        }
    }

    private void tickMealVisit() {
        // Sequential owner-thread commits: every arrival observes the latest real stock.
        for (var job : mealVisits.snapshot()) tickMealVisit(job);
    }

    private void tickMealVisit(MealVisit job) {
        if (job.pickupBeneficiary() != null) {
            tickMealPickup(job);
            return;
        }
        if (job.returning() != null) {
            tickMealRecovery(job);
            return;
        }
        var player = job.owner();
        var settlement = job.settlement();
        if (job.visual().until >= 0) {
            // A confirmed meal is never debited again. Hold the berth only for the short visual.
            if (uiTick >= job.visual().until || !privateScaffoldOwner(player)
                    || job.day() != citizens.day()
                    || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity eating)
                    || !eating.isAlive() || !eating.belongsToProjection(settlement.id())
                    || eating.level() != player.level()
                    || !MinecraftCitizenProjection.atFeet(eating, new CitizenPosition.Rest(job.berth(), 0).feet())
                    || eating.workProp() != CitizenEntity.WorkProp.EATING) finishMealVisit(job);
            return;
        }
        var receipt = mealReceipt(player, settlement, job.marker(), job.worker(), job.day());
        if (uiTick >= job.expires() || job.day() != citizens.day() || receipt == null
                || !receipt.point().equals(job.stock())
                || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker)
                || worker.level() != player.level() || !worker.isAlive() || !worker.belongsToProjection(settlement.id())
                || !worker.workCargo().getItem(0).isEmpty()) {
            finishMealVisit(job);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty()) return;
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(job.stock());
        var rest = new CitizenPosition.Rest(job.berth(), 0);
        if (barrel == null || !survey.safeBerth(job.berth()) || !citizens.matchesRest(settlement.id(), job.worker(), rest)
                || !MinecraftCitizenProjection.atFeet(worker, rest.feet())) {
            finishMealVisit(job);
            return;
        }
        try {
            var plan = confirmMealDebit(barrel, receipt, job.day(), job.worker());
            if (plan != null) {
                var food = plan.firstFood();
                if (!food.isEmpty()) {
                    worker.showMealItem(food);
                    job.visual().until = uiTick + MEAL_VISUAL_TICKS;
                }
            }
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot show confirmed meal", error);
        } finally {
            if (job.visual().until < 0) finishMealVisit(job);
        }
    }

    /** Common owner-thread debit; no caller may infer success from a plan alone. */
    private MinecraftDailyFood.Plan confirmMealDebit(net.minecraft.world.level.block.entity.BarrelBlockEntity barrel,
            MinecraftFoodRations.Receipt receipt, long day, UUID beneficiary) {
        boolean mutationAttempted = false;
        try {
            var ledger = foodRations.toOptional().orElseThrow();
            var plan = MinecraftDailyFood.planMeal(barrel,
                    io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN);
            var prepared = ledger.prepareMeal(receipt, day, beneficiary, plan.consumed());
            mutationAttempted = true;
            if (!MinecraftDailyFood.apply(barrel, plan)) return null;
            prepared.publish();
            ledger.queueSave(activeServer);
            return plan;
        } catch (RuntimeException error) {
            // Never replay an uncertain native debit in this server session.
            if (mutationAttempted) {
                mealDebitUncertain = true;
                LOGGER.error("Uncertain meal debit; physical food service suspended for this session", error);
            } else if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot prepare meal visit", error);
            return null;
        }
    }

    private static void clearMealVisual(MealVisit job) {
        if (job.owner().level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker
                && worker.belongsToProjection(job.settlement().id())) worker.stopMealVisual();
    }

    private void finishMealVisit(MealVisit job) {
        if (!mealVisits.remove(job.worker(), job)) return;
        try {
            clearMealVisual(job);
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner()
                    && route.settlement().id().equals(job.settlement().id())
                    && route.task().goal().equals(job.berth())
                    && route.startedAt() == job.expires() - CRAFT_TIMEOUT_TICKS
                    && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
        } finally {
            job.memory().close();
        }
    }

    private void tickCargoRecovery() {
        var job = cargoRecovery;
        if (job == null) return;
        var player = job.owner();
        var settlement = job.settlement();
        var pos = player.blockPosition();
        if (uiTick >= job.expires() || !privateScaffoldOwner(player) || player.isSpectator() || !player.mayBuild()
                || !citizens.canWork(settlement.id(), job.worker())
                || !dimension(player.level()).equals(settlement.dimension())
                || !settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                || !settlements.markerAt(settlement.dimension(), job.marker()).isSomeAnd(settlement::equals)
                || !(foundingMarkerAvailable(player, job.marker(), true) || foundingMarkerAvailable(player, job.marker(), false))
                || !job.stock().equals(recoveryStock(player, settlement, job.marker(), job.expected()))
                || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker)
                || worker.level() != player.level() || !worker.isAlive() || !worker.belongsToProjection(settlement.id())
                || !net.minecraft.world.item.ItemStack.matches(worker.workCargo().getItem(0), job.expected())) {
            finishCargoRecovery(job);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty()) return;
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(job.stock());
        var rest = new CitizenPosition.Rest(job.berth(), 0);
        if (!survey.safeBerth(job.berth()) || !citizens.matchesRest(settlement.id(), job.worker(), rest)
                || !MinecraftCitizenProjection.atFeet(worker, rest.feet())
                || !MinecraftWorkCargo.room(barrel, worker.workCargo().getItem(0))) {
            finishCargoRecovery(job);
            return;
        }
        try {
            MinecraftWorkCargo.deposit(worker.workCargo(), barrel);
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot confirm cargo recovery", error);
        } finally {
            finishCargoRecovery(job); // Any untransferred remainder stays in the real cargo slot.
        }
    }

    private void finishCargoRecovery(CargoRecovery job) {
        cargoRecovery = null;
        try {
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            if (job.owner().level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker) {
                worker.showWorkProp(CitizenEntity.WorkProp.NONE);
                worker.releaseEmptyWorkCargo();
            }
        } finally {
            job.memory().close();
        }
    }

    private void tickFarmCollection(FarmOrder job, CitizenEntity worker) {
        var delivery = job.delivery();
        var player = job.owner();
        var settlement = job.settlement();
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(delivery.stock());
        if (!delivery.stock().equals(foodProductionStock(player, settlement, job.marker()))
                || barrel == null) {
            finishFarmOrder(job, false);
            return;
        }
        var stance = farmCarrier == null ? job.work().stance() : delivery.berth();
        if (!survey.safeBerth(stance)
                || !MinecraftCitizenProjection.atFeet(worker, new CitizenPosition.Rest(stance, 0).feet())
                || citizens.positionedCitizens(settlement.id()).stream().noneMatch(row ->
                    row.identity().citizen().equals(job.worker()) && row.rest().isSomeAnd(rest ->
                        rest.equals(new CitizenPosition.Rest(stance, 0))))) {
            finishFarmOrder(job, false);
            return;
        }
        if (farmCarrier != null) {
            var held = worker.workCargo().getItem(0);
            if (farmCarrier != worker || !MinecraftFarmCargo.ordinary(held)
                    || !MinecraftFarmCargo.room(barrel, held)) {
                finishFarmOrder(job, false);
                return;
            }
            boolean delivered = false;
            try {
                MinecraftWorkCargo.deposit(worker.workCargo(), barrel);
                delivered = worker.workCargo().getItem(0).isEmpty();
            } catch (RuntimeException error) {
                if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot confirm crop delivery", error);
            } finally {
                finishFarmOrder(job, delivered);
            }
            return;
        }
        var item = MinecraftFarmCargo.current(player, job.field().bounds(), settlement.territory(), delivery.drop());
        if (item == null || item.distanceToSqr(worker) > MinecraftFarmCargo.REACH_SQUARED
                || !MinecraftFarmCargo.room(barrel, item.getItem()) || !worker.workCargo().getItem(0).isEmpty()) {
            finishFarmOrder(job, false);
            return;
        }
        farmCarrier = worker;
        boolean picked = false;
        try {
            picked = worker.prepareWorkCargo() && MinecraftFarmCargo.pickup(worker.workCargo(), item);
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot confirm crop pickup", error);
        }
        if (!picked || !net.minecraft.world.item.ItemStack.matches(worker.workCargo().getItem(0), delivery.drop().expected())) {
            finishFarmOrder(job, false);
            return;
        }
        worker.showWorkItem(worker.workCargo().getItem(0));
        if (!stance.equals(delivery.berth()) && enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                CitizenRouteTask.start(stance, delivery.berth()), false) == 0) finishFarmOrder(job, false);
    }

    private void releaseFarmCargo(FarmOrder job) {
        // The real work slot is persisted. Keep an interrupted crop load for bounded
        // recovery rather than dropping it into the world on cancellation or shutdown.
        farmCarrier = null;
    }

    private void finishFarmOrder(FarmOrder job, boolean harvested) {
        farmOrder = null;
        farmStrikeAt = 0;
        farmFetchingSeed = false;
        boolean automatic = farmAutoJob;
        farmAutoJob = false;
        try {
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            if (job.owner().level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker) {
                worker.showWorkProp(CitizenEntity.WorkProp.NONE);
                worker.releaseEmptyWorkCargo();
            }
            releaseFarmCargo(job);
            if (!automatic && currentUiPlayer(job.owner())) settlementFeedback(job.owner(), job.delivery() != null
                    ? (harvested ? "farm_collect_done" : "farm_collect_stopped")
                    : harvested ? (job.seed() == null ? "farm_work_done" : "farm_plant_done") : "farm_work_stopped");
        } finally {
            job.memory().close();
        }
    }

    private int registerFarmAt(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor) {
        if (!supplyOwnerAllowed(player) || !RealmWandItem.holdingWand(player)
                || !(farmRegions instanceof Some<MinecraftFarmRegions>(var registry))
                || !(selectionBounds(player) instanceof Some<Cuboid>(var field))
                || !StarterFarm.eligible(field, settlement.territory())) {
            return settlementFeedback(player, "farm_selection");
        }
        if (lastShelterRouteCheck == uiTick) return settlementFeedback(player, "busy");
        lastShelterRouteCheck = uiTick;
        var survey = MinecraftDemographicSupplyReader.farm(player, field, settlement.territory());
        if (!survey.founded()) return settlementFeedback(player, "farm_" + survey.status().name().toLowerCase(java.util.Locale.ROOT));
        boolean capital = settlements.ownedPolityMembers(player.getUUID()).getFirst().id().equals(settlement.id());
        if (!registry.assign(settlement, anchor, capital, field)) return settlementFeedback(player, "farm_selection");
        registry.queueSave(activeServer);
        settlementFeedback(player, "farm_registered", survey.planted(), survey.cells());
        return 1;
    }

    private int showDevelopment(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor) {
        if (lastShelterRouteCheck == uiTick) return settlementFeedback(player, "busy");
        lastShelterRouteCheck = uiTick;
        var local = citizens.placementBySettlement().getOrDefault(settlement.id(),
                io.github.f000nkkk.livingrealms.platform.spatial.CitizenWorldContracts.PopulationStatus.EMPTY);
        var homes = observedHomes(player, settlement, anchor, null);
        var held = stagedShelters.get(settlement.id());
        // Even a terminal order remains open until the owner dismisses it.
        // Another house cannot be started while that order is retained.
        boolean active = held != null;
        var housing = new SettlementDevelopment.Housing(local.total(), local.waiting(),
                citizens.pendingBirthsFor(settlement.id()), homes.homes(), homes.additionalBeds(), homes.unknown(),
                constructionStocks.andThen(stock -> stock.source(settlement)).isSome(), active);
        var supply = demographicResources(settlement.id());
        var registered = supplyRegion(settlement.id());
        var food = new SettlementDevelopment.Food(housing.targetBeds(), registered != null && registered.matches(settlement, anchor),
                supply.verified(), supply.foodUnits());
        var farm = farmRegions.toOptional().map(registry -> registry.get(settlement.id()))
                .filter(region -> region.matches(settlement, anchor))
                .map(region -> MinecraftDemographicSupplyReader.farm(player, region.bounds(), settlement.territory()));
        var bakeryStock = java.util.Optional.ofNullable(foodProductionStock(player, settlement, anchor))
                .filter(stock -> breadSupplyCurrent(settlement, anchor, stock)
                        && new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(stock) != null);
        var assignedRation = foodRations.toOptional().map(registry -> registry.get(settlement.id()))
                .filter(receipt -> receipt.matches(settlement, receipt.point()));
        var ration = java.util.Optional.ofNullable(authorizedMealStock(player, settlement, anchor))
                .filter(receipt -> new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(receipt.point()) != null);
        var rationSelection = selectedMealStock(player, settlement, anchor)
                .filter(point -> ration.isEmpty() || !ration.orElseThrow().point().equals(point));
        SettlementDialog.development(player, COMMAND, settlement.id(), settlement.revision().value(), housing,
                food, privateScaffoldOwner(player), supplyOwnerAllowed(player),
                selectionBounds(player).filter(bounds -> DemographicSupplySurvey.eligible(bounds, settlement.territory())).toOptional(),
                farm, selectionBounds(player).filter(bounds -> StarterFarm.eligible(bounds, settlement.territory())).toOptional(),
                selectionBounds(player).filter(bounds -> bounds.min().equals(bounds.max()))
                        .filter(bounds -> bakeryStock.filter(stock -> MinecraftStarterWorkshop.installed(player,
                                 settlement.territory(), stock, bounds.min())).isPresent()).toOptional(),
                bakeryStock, assignedRation.map(MinecraftFoodRations.Receipt::point), rationSelection,
                ration.isPresent(), MinecraftDailyFood.demand((int) local.total()),
                assignedRation.map(MinecraftFoodRations.Receipt::day).orElse(-1L),
                assignedRation.map(MinecraftFoodRations.Receipt::demand).orElse(0L),
                assignedRation.map(MinecraftFoodRations.Receipt::consumed).orElse(0),
                registered == null ? 0 : registered.bakery().map(MinecraftSupplyRegions.Bakery::target).orElse(0));
        return 1;
    }

    /** Nearby advice only: do not replace the wand selection or spend any construction material. */
    private int suggestShelterExpansion(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint anchor) {
        if (lastShelterRouteCheck == uiTick) return settlementFeedback(player, "busy");
        lastShelterRouteCheck = uiTick;
        var observed = demographicResources(settlement.id());
        var region = supplyRegion(settlement.id());
        if (region != null && !region.matches(settlement, anchor)) region = null;
        var homes = observedHomes(player, settlement, anchor, region == null ? null : region.bounds());
        settlementFeedback(player, "housing_completed_homes", homes.homes(), homes.additionalBeds(), homes.unknown());
        var demand = new ShelterExpansion.Demand(citizens.countFor(settlement.id()),
                citizens.pendingBirthsFor(settlement.id()), observed.beds(), observed.verified() && homes.unknown() == 0);
        switch (demand.need()) {
            case UNKNOWN -> settlementFeedback(player, "housing_unknown", demand.requiredBeds());
            case ENOUGH -> settlementFeedback(player, "housing_enough", demand.beds(), demand.requiredBeds());
            case SHORTAGE -> settlementFeedback(player, "housing_shortage", demand.shortage(), demand.beds(), demand.requiredBeds());
        }
        var position = player.blockPosition();
        var near = new BlockPoint(position.getX(), position.getY(), position.getZ());
        int side = StarterShelterBlueprint.SIDE;
        int height = StarterShelterBlueprint.WALL_HEIGHT;
        var origins = ShelterExpansion.origins(near, settlement.territory(), side, height);
        var stock = constructionStocks.andThen(stocks -> stocks.source(settlement));
        var site = ShelterSiteSearch.find(origins, side, side, height, settlement.territory(), cell ->
                stock.isSomeAnd(cell::equals) ? ShelterSiteSearch.Observation.BLOCKED : shelterSiteCell(player, cell));
        if (site.isErr()) return settlementFeedback(player,
                site.err().toOptional().orElseThrow() == ShelterSiteSearch.Failure.INCOMPLETE
                        ? "housing_site_unknown" : "housing_site_missing");
        var bounds = site.ok().toOptional().orElseThrow().bounds();
        var min = bounds.min();
        var max = bounds.max();
        settlementFeedback(player, "housing_site_suggested", min.x(), min.y(), min.z(), max.x(), min.y(), max.z());
        return 1;
    }

    /** Read-only catalogue and site preview; neither prepares terrain nor creates a build order. */
    private int reportVanillaHome(ServerPlayer player, SettlementRegistry.Settlement settlement) {
        if (lastShelterRouteCheck == uiTick) return settlementFeedback(player, "busy");
        lastShelterRouteCheck = uiTick;
        return MinecraftVanillaHome.readPlan().match(plan -> {
            var quote = plan.quote();
            selectionBounds(player).match(selection -> MinecraftVanillaHomeSite.find(plan, selection,
                    settlement.territory(), cell -> shelterSiteCell(player, cell, true)).match(
                            site -> {
                                var proposal = MinecraftVanillaHomeWorkPlan.at(plan, site, settlement.territory());
                                if (proposal.isErr()) return settlementFeedback(player, "shelter_vanilla_site_blocked");
                                var work = proposal.ok().toOptional().orElseThrow();
                                reportVanillaHomeStock(player, settlement, site, quote, work);
                                long elevated = work.slices().stream().filter(slice -> slice.needsElevatedStance(site.landing())).count();
                                settlementFeedback(player, "shelter_vanilla_slices", work.slices().size() - 1, elevated);
                                if (site.terrainEdits() == 0) {
                                    settlementFeedback(player, "shelter_vanilla_site_ready", site.origin().y());
                                    return reportVanillaHomeAccess(player, settlement, site, quote, work);
                                }
                                if (!site.foundation().isEmpty()) {
                                    settlementFeedback(player, "shelter_vanilla_site_foundation", site.origin().y(),
                                            site.foundation().size(), site.maxDepth());
                                }
                                if (!site.excavation().isEmpty()) {
                                    settlementFeedback(player, "shelter_vanilla_site_excavation", site.origin().y(),
                                            site.excavation().size());
                                }
                                return 1;
                            },
                            failure -> settlementFeedback(player, switch (failure) {
                                case INVALID_CANDIDATES -> "shelter_vanilla_site_select";
                                case INCOMPLETE -> "shelter_incomplete";
                                default -> "shelter_vanilla_site_blocked";
                            })),
                    () -> settlementFeedback(player, "shelter_vanilla_site_select"));
            settlementFeedback(player, "shelter_vanilla_quote", quote.width(), quote.height(),
                    quote.depth(), quote.blocks());
            var items = Component.empty();
            for (var need : quote.items()) {
                if (!items.getSiblings().isEmpty()) items.append(Component.literal(", "));
                items.append(Component.translatable(SETTLEMENT_MESSAGE + "shelter_vanilla_item",
                        need.count(), need.item().getDefaultInstance().getHoverName()));
            }
            player.sendSystemMessage(items);
            return 1;
        }, failure -> settlementFeedback(player, "shelter_vanilla_unavailable"));
    }

    /** Read the designated stock once; this checklist neither reserves nor consumes it. */
    private int reportVanillaHomeStock(ServerPlayer player, SettlementRegistry.Settlement settlement,
            MinecraftVanillaHomeSite.Site site, MinecraftVanillaHome.Quote quote, MinecraftVanillaHomeWorkPlan work) {
        var source = constructionStocks.andThen(stock -> stock.source(settlement)).toOptional().orElse(null);
        if (source == null) return settlementFeedback(player, "shelter_readiness_needs_stock");
        var origin = site.origin();
        if (source.x() >= origin.x() && (long) source.x() < (long) origin.x() + quote.width()
                && source.z() >= origin.z() && (long) source.z() < (long) origin.z() + quote.depth()) {
            return settlementFeedback(player, "shelter_readiness_stock_in_site");
        }
        var probe = new MinecraftShelterPlacementProbe(player.level(), player, settlement.territory(),
                step -> false, source::equals);
        return probe.inspectBarrel(work.demand(), source,
                activeWorldBudget.child(SHELTER_PREVIEW_BUDGET)).match(lines -> {
                    var missing = Component.empty();
                    for (var line : lines) {
                        if (line.missing() == 0) continue;
                        if (!missing.getSiblings().isEmpty()) missing.append(Component.literal(", "));
                        var id = net.minecraft.resources.Identifier.parse(line.item().toString());
                        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
                        missing.append(Component.translatable(SETTLEMENT_MESSAGE + "shelter_vanilla_item",
                                line.missing(), item.getDefaultInstance().getHoverName()));
                    }
                    return missing.getSiblings().isEmpty()
                            ? settlementFeedback(player, "shelter_vanilla_stock_ready")
                            : settlementFeedback(player, "shelter_vanilla_stock_missing", missing);
                }, failure -> settlementFeedback(player, "shelter_barrel_unavailable"));
    }

    /** A loaded adult can approach the west landing and retreat without entering the footprint. */
    private int reportVanillaHomeAccess(ServerPlayer player, SettlementRegistry.Settlement settlement,
            MinecraftVanillaHomeSite.Site site, MinecraftVanillaHome.Quote quote, MinecraftVanillaHomeWorkPlan work) {
        var residents = citizens.positionedCitizens(settlement.id());
        var candidate = CitizenWorkDispatch.inspectLandingForTrade(settlement.id(), settlement.territory(), site.landing(),
                citizens.day(), residents, id -> busyForWork(id) || activeCitizenSteps.containsKey(id)
                        || !(player.level().getEntityInAnyDimension(id) instanceof CitizenEntity), CitizenSkills.Trade.BUILDER);
        if (candidate.isErr()) return settlementFeedback(player, "shelter_vanilla_access_worker");
        var selected = candidate.ok().toOptional().orElseThrow();
        var start = selected.route().expected();
        var worker = player.level().getEntityInAnyDimension(selected.citizen());
        if (!(worker instanceof CitizenEntity resident) || resident.level() != player.level() || !resident.isAlive()
                || !resident.belongsToProjection(settlement.id())
                || !MinecraftCitizenProjection.atFeet(resident, new CitizenPosition.Rest(start, 0).feet())) {
            return settlementFeedback(player, "shelter_vanilla_access_worker");
        }
        var occupied = occupiedRouteCells(residents, selected.citizen(), start,
                CitizenPathSearch.CONSTRUCTION_RADIUS * 2);
        avoidBuilderOwner(occupied, player, start);
        var origin = site.origin();
        var footprint = new Cuboid(origin, new BlockPoint(origin.x() + quote.width() - 1, origin.y(),
                origin.z() + quote.depth() - 1));
        var terrain = new MinecraftCitizenPathProbe(player.level(), player, occupied);
        var bodies = new MinecraftShelterBuildSnapshot.NativeOccupancy();
        var area = MinecraftVanillaHomeAccess.searchArea(settlement.territory(), start, site.landing());
        int top = (int) Math.min(settlement.territory().max().y(),
                Math.max(area.max().y(), (long) site.landing().y() + quote.height() + 1));
        var siteAndAir = new Cuboid(area.min(), new BlockPoint(area.max().x(), top, area.max().z()));
        if (!bodies.capture(player.level(), worker, siteAndAir)) return settlementFeedback(player, "shelter_incomplete");
        CitizenPathSearch.Reader unoccupied = (from, to) -> {
            var next = new BlockPos(to.x(), to.y(), to.z());
            if (bodies.intersects(next) || bodies.intersects(next.above())) return CitizenPathSearch.Edge.BLOCKED;
            return from.equals(to) ? terrain.standing(to) : terrain.read(from, to);
        };
        return MinecraftVanillaHomeAccess.inspect(settlement.territory(), footprint, start, site.landing(),
                activeWorldBudget.child(SHELTER_PREVIEW_BUDGET), unoccupied).match(
                        result -> {
                            settlementFeedback(player, "shelter_vanilla_access_ready",
                                    result.approachSteps(), result.retreatSteps());
                            var sight = MinecraftVanillaHomeSight.forWorker(player.level(), player, worker.getEyeHeight());
                            previewVanillaRoofScaffold(player, settlement, site, footprint, work,
                                    unoccupied, bodies, resident, sight);
                            var groups = MinecraftVanillaHomeFirstPlacement.groups(work);
                            var proof = MinecraftVanillaHomeFirstPlacement.inspectPrefix(settlement.territory(),
                                    site.landing(), groups, activeWorldBudget.child(SHELTER_PREVIEW_BUDGET), unoccupied,
                                    point -> !bodies.intersects(new BlockPos(point.x(), point.y(), point.z())),
                                    sight);
                            return proof.verified() == proof.planned()
                                    ? settlementFeedback(player, "shelter_vanilla_prefix_ready", proof.verified())
                                    : settlementFeedback(player, "shelter_vanilla_prefix_stopped",
                                            proof.verified(), proof.planned());
                        },
                        failure -> settlementFeedback(player, switch (failure) {
                            case INCOMPLETE, MEMORY_REFUSED -> "shelter_incomplete";
                            default -> "shelter_vanilla_access_blocked";
                        }));
    }

    private void previewVanillaRoofScaffold(ServerPlayer player, SettlementRegistry.Settlement settlement,
            MinecraftVanillaHomeSite.Site site, Cuboid footprint, MinecraftVanillaHomeWorkPlan work,
            CitizenPathSearch.Reader walk, MinecraftShelterBuildSnapshot.NativeOccupancy bodies, CitizenEntity worker,
            MinecraftVanillaHomeFirstPlacement.StanceSight sight) {
        if (worker.getBbWidth() >= 1.0F || worker.getBbHeight() > 2.0F) return;
        var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(RealmScaffolding.BLOCK_KEY.identifier());
        if (!(block instanceof RealmScaffolding scaffold)) return;
        var territory = settlement.territory();
        var proposal = MinecraftVanillaHomeScaffolds.inspect(work, footprint, territory, site.landing(),
                activeWorldBudget.child(SHELTER_PREVIEW_BUDGET), walk,
                pos -> MinecraftShelterBuildSnapshot.loadedState(player.level(), player, territory::contains,
                        pos, new BlockPoint(pos.getX(), pos.getY(), pos.getZ())),
                cell -> !bodies.intersects(new BlockPos(cell.x(), cell.y(), cell.z())), scaffold, sight);
        if (proposal.isEmpty()) return;
        var result = proposal.orElseThrow();
        settlementFeedback(player, "shelter_vanilla_scaffold_preview", result.towers().size(), result.install().size(),
                result.covered(), result.elevatedGroups(), result.groundApproach(), result.groundRetreat());
        if (result.extendedTowers() > 0) {
            settlementFeedback(player, "shelter_vanilla_scaffold_extensions", result.extendedTowers());
        }
    }

    private int beginShelterRoutePreview(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, Cuboid site, BlockPoint refuge, BlockPoint source, MaterializedShelter blueprint,
            ShelterMaterialRequirements requirement) {
        if (pendingShelterPreview != null) return settlementFeedback(player, "shelter_route_calculating");
        var selected = selectionBounds(player).toOptional().orElse(null);
        if (selected == null) return settlementFeedback(player, "shelter_selection");
        var scope = new ShelterSitePlanning.Scope(UUID.randomUUID(), settlement.revision(), site, refuge);
        var preview = new PendingShelterPreview(player, settlement, marker, foundingMarkerAvailable(player, marker, true),
                selected, source, blueprint, requirement, scope, uiTick + SHELTER_PREVIEW_TICKS);
        var admission = admitShelterPreview(preview);
        if (admission != ShelterSitePlanning.Admission.CAPTURING) {
            return settlementFeedback(player, admission == ShelterSitePlanning.Admission.BUSY
                    || admission == ShelterSitePlanning.Admission.MEMORY_REFUSED ? "busy" : "shelter_route_unknown");
        }
        pendingShelterPreview = preview;
        return settlementFeedback(player, "shelter_route_calculating");
    }

    private ShelterSitePlanning.Admission admitShelterPreview(PendingShelterPreview preview) {
        return MinecraftShelterBuildSnapshot.beginAutomaticAccess(shelterPlanning, preview.player().level(),
                preview.player(), preview.settlement().territory(), preview.blueprint(), preview.scope(),
                SHELTER_PREVIEW_ATTEMPTS, activeWorldBudget.child(SHELTER_PREVIEW_BUDGET), 4);
    }

    private boolean shelterPreviewOwnerCurrent(PendingShelterPreview preview) {
        var player = preview.player();
        var settlement = preview.settlement();
        var pos = player.blockPosition();
        return uiTick < preview.expires() && currentUiPlayer(player) && player.mayBuild() && !player.isSpectator()
                && settlement.dimension().equals(dimension(player.level()))
                && settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                && settlements.markerAt(settlement.dimension(), preview.marker()).isSomeAnd(settlement::equals)
                && foundingMarkerAvailable(player, preview.marker(), preview.capital())
                && selectionBounds(player).isSomeAnd(preview.selection()::equals)
                && constructionStocks.andThen(stock -> stock.source(settlement)).isSomeAnd(preview.stock()::equals);
    }

    private void tickShelterPlanning(MinecraftServer server) {
        var preview = pendingShelterPreview;
        if (server != activeServer) return;
        if (cancelledShelterPreview != null) {
            shelterPlanning.poll(cancelledShelterPreview, at -> ShelterBuildSite.Sample.UNKNOWN);
            if (shelterPlanning.pulse(cancelledShelterPreview, at -> ShelterBuildSite.Sample.UNKNOWN)
                    == ShelterSitePlanning.Pulse.IDLE) cancelledShelterPreview = null;
        }
        if (preview == null) return;
        if (!shelterPreviewOwnerCurrent(preview)) {
            pendingShelterPreview = null;
            cancelledShelterPreview = preview.scope();
            shelterPlanning.invalidate();
            return;
        }
        var site = preview.scope().site();
        var player = preview.player();
        var territory = preview.settlement().territory();
        var reader = new ShelterBuildSite.Reader() {
            private ShelterBuildSite.Reader captured;

            @Override
            public ShelterBuildSite.Sample read(BlockPoint at) {
                if (captured == null) {
                    var occupied = new HashSet<BlockPoint>();
                    for (var state : citizens.positionedCitizens(preview.settlement().id())) {
                        state.position().filter(site::contains).inspect(point -> {
                            occupied.add(point);
                            if (point.y() < site.max().y()) {
                                occupied.add(new BlockPoint(point.x(), point.y() + 1, point.z()));
                            }
                        });
                    }
                    captured = MinecraftShelterBuildSnapshot.automaticOwnerReader(
                            player.level(), player, territory, site, occupied, player);
                }
                return captured.read(at);
            }
        };
        var state = shelterPlanning.pulse(preview.scope(), reader);
        if (state == ShelterSitePlanning.Pulse.CAPTURING) return;
        if (state == ShelterSitePlanning.Pulse.STALE || state == ShelterSitePlanning.Pulse.IDLE) {
            var admission = admitShelterPreview(preview);
            if (admission == ShelterSitePlanning.Admission.CAPTURING || admission == ShelterSitePlanning.Admission.BUSY) return;
        }
        if (state == ShelterSitePlanning.Pulse.VALIDATING || state == ShelterSitePlanning.Pulse.WORKING) {
            var outcome = shelterPlanning.poll(preview.scope(), reader);
            if (outcome.isNone()) return;
            pendingShelterPreview = null;
            var schedule = outcome.toOptional().orElseThrow().plan().ok().toOptional().orElse(null);
            if (schedule == null || !MinecraftShelterBuildSnapshot.prepareScaffolds(
                    player.level(), player, territory, site, schedule).isOk()) {
                settlementFeedback(player, "shelter_route_unknown");
                return;
            }
            var stock = inspectStarterStock(player, preview.settlement(), preview.stock(), preview.requirement());
            if (!(stock instanceof Some<PlacementMaterialAvailability.Line>(var line))) {
                settlementFeedback(player, "shelter_barrel_unavailable");
                return;
            }
            var quote = StarterShelterBlueprint.quote(line.required(), line.available());
            if (quote.missing() != 0) {
                settlementFeedback(player, "shelter_readiness_shortage", schedule.permanent().size(), schedule.install().size(),
                        quote.required(), quote.available(), quote.missing());
            } else {
                settlementFeedback(player, "shelter_readiness_ready", schedule.permanent().size(), schedule.install().size(),
                        quote.required(), quote.available());
            }
            return;
        }
        pendingShelterPreview = null;
        settlementFeedback(player, "shelter_route_unknown");
    }

    /** Check the full plan before staging a builder. Sending the worker does not approve any block writes. */
    private int checkShelterAccess(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, ShelterPlan plan, boolean stageBuilder) {
        if (lastShelterRouteCheck == uiTick) return settlementFeedback(player, "busy");
        lastShelterRouteCheck = uiTick;
        var bounds = plan.bounds();
        var remembered = constructionStocks.andThen(stock -> stock.source(settlement));
        if (!(remembered instanceof Some<BlockPoint>(var source))) {
            return settlementFeedback(player, "shelter_readiness_needs_stock");
        }
        if (bounds.contains(source)) {
            return settlementFeedback(player, "shelter_readiness_stock_in_site");
        }
        var pos = player.blockPosition();
        var refuge = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
        if (bounds.contains(refuge)
                || Math.abs((long) refuge.x() - bounds.min().x()) > 10
                || Math.abs((long) refuge.z() - bounds.min().z()) > 10
                || Math.abs((long) refuge.y() - bounds.min().y()) > 2) {
            return settlementFeedback(player, "shelter_route_refuge");
        }
        var allowed = settlement.territory();
        if (stageBuilder) {
            var standing = new MinecraftCitizenSpawnProbe(player.level());
            // Use an adjacent refuge: the founder must not occupy the worker's destination.
            refuge = List.of(new BlockPoint(refuge.x() - 1, refuge.y(), refuge.z()),
                    new BlockPoint(refuge.x() + 1, refuge.y(), refuge.z()),
                    new BlockPoint(refuge.x(), refuge.y(), refuge.z() - 1),
                    new BlockPoint(refuge.x(), refuge.y(), refuge.z() + 1)).stream()
                    .filter(point -> !bounds.contains(point) && allowed.contains(point))
                    .filter(point -> !point.equals(source))
                    .filter(point -> standing.readTravel(point) == CitizenSpawnSearch.Observation.CANDIDATE)
                    .findFirst().orElse(null);
            if (refuge == null) return settlementFeedback(player, "shelter_stage_refuge");
        }
        var min = new BlockPoint((int) Math.max(allowed.min().x(), Math.min((long) bounds.min().x() - 2, refuge.x())),
                (int) Math.max(allowed.min().y(), Math.min((long) bounds.min().y() - 2, (long) refuge.y() - 1)),
                (int) Math.max(allowed.min().z(), Math.min((long) bounds.min().z() - 2, refuge.z())));
        var max = new BlockPoint((int) Math.min(allowed.max().x(), Math.max((long) bounds.max().x() + 2, refuge.x())),
                (int) Math.min(allowed.max().y(), Math.max((long) bounds.max().y() + 2, (long) refuge.y() + 1)),
                (int) Math.min(allowed.max().z(), Math.max((long) bounds.max().z() + 2, refuge.z())));
        var site = new Cuboid(min, max);
        var model = StarterShelterBlueprint.materialize(plan);
        if (model.isErr()) return settlementFeedback(player, "shelter_route_unknown");
        var snapshot = model.ok().toOptional().orElseThrow();
        var requirements = ShelterMaterialRequirements.resolve(snapshot, MinecraftPlacementMaterials::resolve,
                activeWorldBudget.child(SHELTER_PREVIEW_BUDGET));
        if (requirements.isErr()) return settlementFeedback(player, "shelter_barrel_cost_unknown");
        var materials = inspectStarterStock(player, settlement, source, requirements.ok().toOptional().orElseThrow());
        if (!(materials instanceof Some<PlacementMaterialAvailability.Line>(var stock))) {
            return settlementFeedback(player, "shelter_barrel_unavailable");
        }
        if (!stageBuilder) {
            return beginShelterRoutePreview(player, settlement, anchor, site, refuge, source, snapshot,
                    requirements.ok().toOptional().orElseThrow());
        }
        var residents = citizens.positionedCitizens(settlement.id());
        CitizenWorkDispatch.Assignment assignment = null;
        CitizenEntity atRefuge = null;
        if (stageBuilder) {
            var candidate = CitizenWorkDispatch.inspectLandingForTrade(settlement.id(), allowed, refuge,
                    citizens.day(), residents, id -> busyForWork(id) || activeCitizenSteps.containsKey(id)
                            || !(player.level().getEntityInAnyDimension(id) instanceof CitizenEntity), CitizenSkills.Trade.BUILDER);
            if (candidate.isErr()) return settlementFeedback(player, "shelter_stage_no_worker");
            assignment = candidate.ok().toOptional().orElseThrow();
            if (assignment.route().arrived()) {
                var alreadyThere = assignment.citizen();
                var rest = new CitizenPosition.Rest(refuge, 0);
                if (!(player.level().getEntityInAnyDimension(alreadyThere) instanceof CitizenEntity worker)
                        || !worker.isAlive() || worker.level() != player.level()
                        || !worker.belongsToProjection(settlement.id())
                        || !MinecraftCitizenProjection.atFeet(worker, rest.feet())) {
                    return settlementFeedback(player, "shelter_stage_no_worker");
                }
                atRefuge = worker;
            }
        }
        var occupying = new java.util.HashSet<BlockPoint>();
        for (var state : residents) {
            if (atRefuge != null && atRefuge.getUUID().equals(state.identity().citizen())) continue;
            state.position().filter(site::contains).inspect(point -> {
                occupying.add(point);
                if (point.y() < site.max().y()) {
                    occupying.add(new BlockPoint(point.x(), point.y() + 1, point.z()));
                }
            });
        }
        var route = MinecraftShelterBuildSnapshot.inspectAutomaticAccess(player.level(), player, allowed, site,
                refuge, snapshot, 512, activeWorldBudget.child(SHELTER_PREVIEW_BUDGET), occupying, 4,
                atRefuge == null ? player : atRefuge);
        if (route.isErr()) return settlementFeedback(player, "shelter_route_unknown");
        var schedule = route.ok().toOptional().orElseThrow();
        var quote = StarterShelterBlueprint.quote(stock.required(), stock.available());
        // Known shortage is demand, not a reason to prevent an order from creating that demand.
        int started = stageShelterBuilder(player, settlement, anchor, refuge, source, plan, site, schedule,
                residents, java.util.Objects.requireNonNull(assignment));
        if (started == 1 && quote.missing() != 0) {
            settlementFeedback(player, "shelter_stage_shortage", quote.required(), quote.available(), quote.missing());
        }
        return started;
    }

    /** Bound worker staging to an actual saved resident and a loaded, verified walking route. */
    private int stageShelterBuilder(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint anchor, BlockPoint refuge, BlockPoint stock, ShelterPlan plan, Cuboid site,
            ShelterBuildSite.Schedule schedule, List<CitizenPosition.State> residents,
            CitizenWorkDispatch.Assignment assignment) {
        if (lastCitizenPathTick == uiTick || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY
                || stagedShelters.size() >= CitizenMotionReservations.CAPACITY) {
            return settlementFeedback(player, "busy");
        }
        // The shared tick waits for the authoritative checkpoint before moving.
        if (settlements.isDirty() || citizens.isDirty()) requestSave();
        lastCitizenPathTick = uiTick;
        var resident = residents.stream().filter(state -> state.identity().citizen().equals(assignment.citizen()))
                .findFirst().orElseThrow();
        var start = assignment.route().expected();
        if (!assignment.route().arrived()) {
            var tested = findCitizenRoute(player, settlement, anchor, resident, refuge,
                    occupiedRouteCells(residents, assignment.citizen(), start));
            if (!(tested.ok() instanceof Some<CitizenPathSearch.Route>(var route))
                    || route.distance() > CitizenRouteTask.MAX_STEPS) {
                return settlementFeedback(player, "shelter_stage_no_route");
            }
            var adapter = citizenProjectionAdapter(player, settlement, anchor);
            var next = route.next();
            var firstMotion = start.x() == next.x() && start.z() == next.z()
                    ? adapter.scaffoldMotion(resident.rest().toOptional().orElseThrow(), next)
                    : CitizenStepMotion.between(start, next).ok();
            if (!firstMotion.isSomeAnd(motion -> adapter.movable(assignment.citizen(), settlement.id(), motion, 0) != null)) {
                return settlementFeedback(player, "shelter_stage_no_route");
            }
        }
        var job = new MinecraftShelterStaging(UUID.randomUUID(), assignment.citizen(), settlement,
                anchor, foundingMarkerAvailable(player, anchor, true), stock, plan, site, refuge, schedule,
                uiTick + ROUTE_TIMEOUT_TICKS,
                MinecraftShelterStaging.Phase.WALKING);
        var lease = activeWorldBudget.reserve(job.retainedBytes());
        if (lease.isErr()) return settlementFeedback(player, "busy");
        var memory = lease.ok().toOptional().orElseThrow();
        boolean registered = false;
        try {
            // The ordinary arrival handler still checks the exact saved and native stance.
            // Suppress the walking message when this task has no movement step.
            boolean walking = !assignment.route().arrived();
            int started = enqueueCitizenRoute(player, settlement, anchor, assignment.citizen(), assignment.route(), walking);
            if (started == 0) return walking ? 0 : settlementFeedback(player, "dispatch_reserved");
            stagedShelters.put(settlement.id(), new HeldShelter(player, job, memory, BuilderPhase.UNAPPROVED));
            registered = true;
            if (walking) settlementFeedback(player, "shelter_stage_started");
            return 1;
        } finally {
            if (!registered) memory.close();
        }
    }

    private boolean approvalPending(MinecraftShelterStaging job) {
        return pendingShelterApproval != null && pendingShelterApproval.approval().stage().token().equals(job.token());
    }

    private int approveStagedShelter(ServerPlayer player, SettlementRegistry.Settlement settlement, HeldShelter held) {
        var job = held.job();
        if (held.approved() || job.phase() != MinecraftShelterStaging.Phase.WAITING || !workerAtShelterPoint(held, job.refuge())) {
            return settlementFeedback(player, "shelter_stage_stale");
        }
        if (shelterApprovals.isOccupied()) return settlementFeedback(player, "busy");
        if (!constructionStocks.andThen(stock -> stock.source(settlement)).isSomeAnd(source ->
                job.matches(settlement, source, uiTick))) {
            return settlementFeedback(player, "shelter_stage_stale");
        }
        if (!ShelterSiteSearch.find(List.of(job.plan().bounds().min()), StarterShelterBlueprint.SIDE,
                StarterShelterBlueprint.SIDE, StarterShelterBlueprint.WALL_HEIGHT, settlement.territory(),
                cell -> shelterSiteCell(player, cell)).isOk()) {
            return settlementFeedback(player, "shelter_stage_stale");
        }
        var demand = starterShelterRequirements(job.plan());
        if (!(demand instanceof Some<ShelterMaterialRequirements>(var requirements))) {
            return settlementFeedback(player, "shelter_barrel_cost_unknown");
        }
        // Approval archives geometry and costs; it does not reserve stock or authorize a debit.
        // An unreadable or unauthorized depot still refuses admission, but a known empty one can
        // supply an active demand. Each paid placement independently prepares its native debit.
        if (inspectStarterStock(player, settlement, job.stock(), requirements).isNone()) {
            return settlementFeedback(player, "shelter_barrel_unavailable");
        }
        var budget = activeWorldBudget.reserve(APPROVAL_IO_BUDGET);
        if (!(budget instanceof Ok<MemoryReservation, ?> admitted)) return settlementFeedback(player, "busy");
        var approval = new MinecraftStarterApproval(job, requirements);
        var root = shelterApprovalRoot;
        var sync = shelterApprovalSync;
        boolean accepted = false;
        try {
            accepted = shelterApprovals.submit(() -> {
                try {
                    return new ApprovalResult(job, java.util.Optional.empty(), approval.publish(root, sync));
                } catch (IOException failure) {
                    return new ApprovalResult(job, java.util.Optional.of(failure), java.util.Optional.empty());
                } catch (RuntimeException failure) {
                    return new ApprovalResult(job, java.util.Optional.of(
                            new IOException("Unexpected starter approval failure", failure)), java.util.Optional.empty());
                }
            });
            if (!accepted) return settlementFeedback(player, "busy");
            automaticShelterApprovals.remove(job.token());
            pendingShelterApproval = new ApprovalWork(approval, admitted.value());
            settlementFeedback(player, "shelter_approval_pending");
            return 1;
        } finally {
            if (!accepted) admitted.value().close();
        }
    }

    private void tickShelterApproval() {
        shelterApprovals.poll().inspect(result -> {
            var pending = pendingShelterApproval;
            pendingShelterApproval = null;
            var job = result.stage();
            var held = stagedShelters.get(job.settlement().id());
            boolean transferred = false;
            try {
                if (result.failure().isPresent()) {
                    LOGGER.warn("Cannot publish starter approval {}: {}", job.token(), result.failure().orElseThrow().toString());
                    if (held != null && held.job().equals(job)) settlementFeedback(held.player(), "shelter_approval_failed");
                } else if (held != null && held.job().equals(job)) {
                    var memory = result.selection().map(_ -> pending.memory());
                    var saved = new HeldShelter(held.player(), job, held.memory(), BuilderPhase.SAVED, 0,
                            result.selection(), java.util.Optional.empty(), memory, java.util.Optional.empty());
                    stagedShelters.put(job.settlement().id(), saved);
                    transferred = memory.isPresent();
                    settlementFeedback(held.player(), "shelter_approval_saved");
                }
            } finally {
                if (!transferred) pending.memory().close();
            }
        });
    }

    /** Route the already assigned worker. Approval permits travel, never material removal. */
    private void approachScaffold(HeldShelter held, BlockPoint stance) {
        var job = held.job();
        var player = held.player();
        var start = held.destination();
        var rows = citizens.positionedCitizens(job.settlement().id());
        var atStart = rows.stream().filter(state -> job.worker().equals(state.identity().citizen())
                && state.rest().isSomeAnd(rest -> rest.equals(new CitizenPosition.Rest(start, 0)))).findFirst();
        if (atStart.isEmpty() || !workerAtShelterPoint(held, start)
                || activeCitizenRoutes.containsKey(job.worker())
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY
                || activeCitizenRoutes.values().stream().anyMatch(route ->
                        route.settlement().dimension().equals(job.settlement().dimension())
                                && route.task().goal().equals(stance))) {
            return;
        }
        if (stance.equals(start)) {
            markScaffoldArrival(held.in(BuilderPhase.APPROACHING));
            return;
        }
        lastCitizenPathTick = uiTick;
        var occupied = occupiedRouteCells(rows, job.worker(), start, CitizenPathSearch.CONSTRUCTION_RADIUS);
        avoidBuilderOwner(occupied, player, start);
        var route = findCitizenRoute(player, job.settlement(), job.marker(), atStart.orElseThrow(), stance, occupied, true);
        if (!route.ok().isSomeAnd(path -> path.distance() <= CitizenRouteTask.MAX_STEPS)
                || enqueueCitizenRoute(player, job.settlement(), job.marker(), job.worker(),
                        CitizenRouteTask.start(start, stance)) == 0) {
            return;
        }
        stagedShelters.put(job.settlement().id(), held.in(BuilderPhase.APPROACHING));
    }

    private static void avoidBuilderOwner(Set<BlockPoint> occupied, ServerPlayer player, BlockPoint start) {
        var box = player.getBoundingBox();
        if (box.minY < start.y() + 2.0 && box.maxY > start.y()) {
            for (int x = net.minecraft.util.Mth.floor(box.minX); x < box.maxX; x++) {
                for (int z = net.minecraft.util.Mth.floor(box.minZ); z < box.maxZ; z++) {
                    occupied.add(new BlockPoint(x, start.y(), z));
                }
            }
        }
    }

    private void markScaffoldArrival(HeldShelter held) {
        var job = held.job();
        var stance = held.nextScaffold().stance();
        stagedShelters.put(job.settlement().id(), held.in(BuilderPhase.AT_SCAFFOLD));
        settlementFeedback(held.player(), "shelter_scaffold_arrived", stance.x(), stance.y(), stance.z());
    }

    /** Journal the exact next scaffold only from its selected live stance. */
    private void prepareScaffoldIntent(HeldShelter held) {
        var job = held.job();
        var selected = held.selection().orElseThrow();
        var settlement = job.settlement();
        var player = held.player();
        var rows = citizens.positionedCitizens(settlement.id());
        if (rows.stream().noneMatch(row -> job.worker().equals(row.identity().citizen())
                && row.rest().isSomeAnd(rest -> rest.equals(new CitizenPosition.Rest(held.destination(), 0))))) return;
        var reserved = held.confirmed().isPresent() ? scaffoldSaveBudget.reserve(SCAFFOLD_SAVE_BYTES)
                : activeWorldBudget.reserve(APPROVAL_IO_BUDGET);
        if (!(reserved instanceof Ok<MemoryReservation, ?> admitted)) return;
        boolean accepted = false;
        try {
            lastCitizenPathTick = uiTick;
            var probe = new MinecraftShelterPlacementProbe(player.level(), player, settlement.territory(),
                    step -> false, source -> false, some(citizenProjectionAdapter(player, settlement, job.marker())));
            var occupied = occupiedRouteCells(rows, job.worker(), held.destination());
            var retreat = new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied,
                    activeWorldBudget.child(SHELTER_PREVIEW_BUDGET));
            if (!probe.canInstallScaffold(held.nextScaffold(), job.worker(), settlement.id(), retreat)) {
                return;
            }
            var token = UUID.randomUUID();
            var sync = shelterApprovalSync;
            var prior = held.confirmed();
            var dimension = settlement.dimension();
            var target = held.nextScaffold().point();
            var chunks = scaffoldIntentChunks(held);
            var savedPoints = prior.map(proof -> job.schedule().install().subList(0, proof.installed())
                    .stream().map(ShelterBuildSite.SupportAction::point).collect(java.util.stream.Collectors.toUnmodifiableSet()))
                    .orElseGet(Set::of);
            var level = player.level();
            var scanner = level.getChunkSource().chunkScanner();
            // The target may be in a different, newly loaded or recently
            // edited chunk. A save of the previous support does not cover it.
            // If queuing fails no journal has started, so waiting is safe.
            if (prior.isPresent() && (!(scanner instanceof IOWorker)
                    || !MinecraftStorageChunkSave.queueScaffoldObservation(level, dimension, target))) return;
            var version = SharedConstants.getCurrentVersion().dataVersion().version();
            accepted = scaffoldIntents.submit(() -> {
                try {
                    var planned = prior.isEmpty() ? java.util.Optional.of(selected.publishInstall(token, sync))
                            : MinecraftStorageSaveLane.verifyChunks((IOWorker) scanner, dimension, chunks, region ->
                                    selected.publishFollowingInstall(region, version, prior.orElseThrow(), point ->
                                            savedPoints.contains(point) ? ShelterScaffoldOrder.Observation.OWNED
                                                    : target.equals(point) ? ShelterScaffoldOrder.Observation.ABSENT
                                                    : ShelterScaffoldOrder.Observation.UNKNOWN, token, sync))
                                    .join().toOptional();
                    return new ScaffoldIntentResult(job, planned, java.util.Optional.empty(),
                            planned.isEmpty() && prior.isPresent() && selected.installIntentUnused(prior.orElseThrow().installed()));
                } catch (IOException | RuntimeException failure) {
                    return new ScaffoldIntentResult(job, java.util.Optional.empty(),
                            java.util.Optional.of(new IOException("Cannot verify scaffold intent", failure)), false);
                }
            });
            if (accepted) {
                intentReservation = admitted.value();
                stagedShelters.put(settlement.id(), held.in(BuilderPhase.SAVING_INTENT));
            }
        } finally {
            if (!accepted) admitted.value().close();
        }
    }

    private static List<ShelterPlacementSaveCoverage.Chunk> scaffoldIntentChunks(HeldShelter held) {
        int next = held.confirmed().map(MinecraftStarterApproval.ConfirmedScaffold::installed).orElse(0);
        return held.job().schedule().install().subList(0, next + 1).stream()
                .map(action -> ShelterPlacementSaveCoverage.chunkAt(held.job().settlement().dimension(), action.point()))
                .distinct().toList();
    }

    private void tickScaffoldIntent() {
        scaffoldIntents.poll().inspect(result -> {
            intentReservation.close();
            intentReservation = null;
            var job = result.stage();
            var held = stagedShelters.get(job.settlement().id());
            if (result.failure().isPresent()) {
                LOGGER.warn("Cannot confirm scaffold intent {}: {}", job.token(), result.failure().orElseThrow().toString());
            }
            if (held == null || !held.job().equals(job) || held.phase() != BuilderPhase.SAVING_INTENT) return;
            if (result.retryable()) {
                stagedShelters.put(job.settlement().id(), held.in(BuilderPhase.AT_SCAFFOLD).retry(uiTick + 20));
                return;
            }
            if (result.installation().isEmpty()) {
                stagedShelters.put(job.settlement().id(), held.in(BuilderPhase.INTENT_FAILED));
                settlementFeedback(held.player(), "shelter_scaffold_intent_failed");
                return;
            }
            // Readback is an intent, not the physical effect or permission to replay.
            stagedShelters.put(job.settlement().id(), new HeldShelter(held.player(), job, held.memory(),
                    BuilderPhase.INTENT_SAVED, 0, held.selection(), result.installation(), held.approvalMemory(), held.confirmed()));
            settlementFeedback(held.player(), privateScaffoldOwner(held.player())
                    ? "shelter_scaffold_intent_saved" : "shelter_scaffold_placement_unavailable");
        });
    }

    /**
     * No loader-neutral permission fallback. Even on a trusted launcher the
     * only admitted case is this authenticated, unpublished, one-player world.
     * The native probe additionally checks border, the
     * exact target/stock/worker and the simulated retreat before it writes.
     */
    private boolean privateScaffoldOwner(ServerPlayer player) {
        return privateScaffoldMutationSupported && activeServer != null && activeServer.isSameThread()
                && activeServer.isSingleplayer() && !activeServer.isDedicatedServer() && !activeServer.isPublished()
                && activeServer.getPlayerList().getPlayers().size() == 1
                && currentUiPlayer(player) && activeServer.isSingleplayerOwner(
                        new net.minecraft.server.players.NameAndId(player.getGameProfile()));
    }

    /** A placement terminal leaves the journal inspectable but never holds the resident. */
    private void markScaffoldUnavailable(HeldShelter held) {
        if (stagedShelters.replace(held.job().settlement().id(), held, held.in(BuilderPhase.SCAFFOLD_UNAVAILABLE))) {
            settlementFeedback(held.player(), "shelter_scaffold_placement_unavailable");
        }
    }

    /** Consume the live in-memory ticket at most once. Never infer one from a pending file on disk. */
    private void applyScaffoldStep(HeldShelter held) {
        var job = held.job();
        var settlement = job.settlement();
        var player = held.player();
        var request = held.installation().orElseThrow();
        if (!privateScaffoldOwner(player) || !job.token().equals(request.permit().orderId())
                || !workerAtShelterPoint(held, held.destination())) return;
        var rows = citizens.positionedCitizens(settlement.id());
        if (rows.stream().noneMatch(row -> job.worker().equals(row.identity().citizen())
                && row.rest().isSomeAnd(rest -> rest.equals(new CitizenPosition.Rest(held.destination(), 0))))) return;

        lastCitizenPathTick = uiTick;
        var probe = new MinecraftShelterPlacementProbe(player.level(), player, settlement.territory(),
                step -> false, source -> false, some(citizenProjectionAdapter(player, settlement, job.marker())));
        var occupied = occupiedRouteCells(rows, job.worker(), held.destination());
        var retreat = new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied,
                activeWorldBudget.child(SHELTER_PREVIEW_BUDGET));
        if (scaffoldSaves.isOccupied()) return;
        var level = player.level();
        var chunks = scaffoldIntentChunks(held);
        var target = ShelterPlacementSaveCoverage.chunkAt(settlement.dimension(), request.permit().target());
        var save = MinecraftStorageChunkSave.prepare(level, settlement.dimension(), List.of(target));
        if (save == null || !(level.getChunkSource().chunkScanner() instanceof IOWorker terrain)) {
            markScaffoldUnavailable(held);
            return;
        }
        var reserved = scaffoldSaveBudget.reserve(SCAFFOLD_SAVE_BYTES);
        if (!(reserved instanceof Ok<MemoryReservation, ?> admitted)) return;
        var lease = admitted.value();
        var applying = held.in(BuilderPhase.APPLYING_SCAFFOLD);
        var verifying = held.in(BuilderPhase.VERIFYING_SCAFFOLD);
        boolean submitted = false;
        try {
            if (!stagedShelters.replace(settlement.id(), held, applying)) return;
            var applied = probe.applyScaffoldInstall(request, retreat, candidate -> candidate == request
                    && stagedShelters.get(settlement.id()) == applying && privateScaffoldOwner(player));
            if (applied == ShelterWorkReservations.NativeOutcome.NO_EFFECT) {
                // A changed target/route before any write does not consume the saved intent.
                stagedShelters.replace(settlement.id(), applying, held);
                return;
            }
            if (applied != ShelterWorkReservations.NativeOutcome.APPLIED || !save.getAsBoolean()) return;
            var selection = held.selection().orElseThrow();
            var sync = shelterApprovalSync;
            var version = SharedConstants.getCurrentVersion().dataVersion().version();
            var world = settlement.dimension();
            submitted = scaffoldSaves.submit(() -> {
                try (lease) {
                    var proof = MinecraftStorageSaveLane.verifyChunks(terrain, world, chunks,
                            region -> selection.confirmInstall(region, version, request, verifying.confirmed(), sync)).join();
                    return new ScaffoldSaveResult(verifying, proof);
                } catch (RuntimeException failure) {
                    if (diagnostics.allow(DiagnosticRateLimit.Source.SCAFFOLD)) {
                        LOGGER.warn("Cannot confirm scaffold save, order {}", job.token(), failure);
                    }
                    return new ScaffoldSaveResult(verifying, none());
                }
            });
        } catch (RuntimeException failure) {
            LOGGER.warn("Scaffold install must be reconciled, order {}", job.token(), failure);
        } finally {
            if (!submitted) lease.close();
            stagedShelters.replace(settlement.id(), applying,
                    submitted ? verifying : applying.in(BuilderPhase.MUTATION_STOPPED));
        }
    }

    private void tickScaffoldSave() {
        scaffoldSaves.poll().inspect(result -> {
            var held = result.held();
            var job = held.job();
            if (stagedShelters.get(job.settlement().id()) != held) return;
            var player = held.player();
            boolean durable = result.proof().isSome() && privateScaffoldOwner(player) && currentShelterJob(held, activeServer);
            if (!durable) {
                if (stagedShelters.replace(job.settlement().id(), held, held.in(BuilderPhase.MUTATION_STOPPED))) {
                    settlementFeedback(player, "shelter_scaffold_install_stopped");
                }
                return;
            }
            var proof = result.proof().toOptional().orElseThrow();
            boolean last = proof.installed() == job.schedule().install().size();
            var continued = new HeldShelter(player, job, held.memory(),
                    last ? BuilderPhase.SCAFFOLDS_CONFIRMED : BuilderPhase.SAVED, 0, held.selection(),
                    java.util.Optional.empty(), held.approvalMemory(), java.util.Optional.of(proof));
            if (stagedShelters.replace(job.settlement().id(), held, continued) && last) {
                settlementFeedback(player, "shelter_scaffold_installed", proof.installed());
            }
        });
    }

    /** Restore one previously confirmed section per I/O turn, without advancing the order or touching stock. */
    private boolean restoreStarterSupports(HeldShelter held, BlockPoint from) {
        var proof = held.confirmed().orElse(null);
        if (proof == null) return false;
        var job = held.job();
        var settlement = job.settlement();
        var level = held.player().level();
        var probe = new MinecraftShelterPlacementProbe(level, held.player(), settlement.territory(),
                step -> false, source -> false);
        var claims = proof.claims();
        if (scaffoldRepair != null && !scaffoldRepair.order().equals(job.token())) {
            if (scaffoldRepairSaves.isOccupied()) return true;
            scaffoldRepair = null;
        }
        int ordinal = scaffoldRepair == null ? 0 : scaffoldRepair.ordinal();
        if (scaffoldRepair == null) {
            // Recover from the first lost support, so dependent sections can regain footing.
            while (ordinal < claims.size() && probe.matchesAnchoredInstallations(List.of(claims.get(ordinal)))) ordinal++;
            if (ordinal == claims.size()) {
                if (held.phase() == BuilderPhase.BUILDING_HOME && build != null) {
                    build.repairApproach.repaired();
                    build.failedRepairStance = null;
                }
                return false;
            }
        }
        if (!privateScaffoldOwner(held.player()) || scaffoldRepairSaves.isOccupied() || scaffoldSaves.isOccupied()
                || scaffoldIntents.isOccupied() || buildWrites.isOccupied()) return true;
        var claim = claims.get(ordinal);
        var position = claim.position();
        var target = new BlockPoint(position.getX(), position.getY(), position.getZ());
        var run = held.phase() == BuilderPhase.BUILDING_HOME ? build : null;
        boolean placed = probe.matchesAnchoredInstallations(List.of(claim));
        if (!placed && !probe.clearedScaffoldPosition(target)) return true;
        if (!placed && run != null && (from.equals(run.failedRepairStance)
                || !probe.canReachRepairFrom(from, target, job.worker(), settlement.id()))) {
            var authored = job.schedule().install().get(ordinal).stance();
            var alternative = run.repairApproach.next(target, authored, from,
                    point -> probe.canReachRepairFrom(point, target, job.worker(), settlement.id()));
            if (alternative != null) {
                routeStarterRepair(held, run, from, alternative);
            } else {
                run.failedRepairStance = null; // Recheck the current position when terrain has changed.
            }
            return true;
        }
        var dimension = settlement.dimension();
        var chunks = List.of(ShelterPlacementSaveCoverage.chunkAt(dimension, target));
        var queue = MinecraftStorageChunkSave.prepare(level, dimension, chunks);
        if (queue == null || !(level.getChunkSource().chunkScanner() instanceof IOWorker terrain)) return true;
        var reserved = scaffoldSaveBudget.reserve(SCAFFOLD_SAVE_BYTES);
        if (!(reserved instanceof Ok<MemoryReservation, ?> admitted)) return true;
        var lease = admitted.value();
        boolean submitted = false;
        try {
            if (!placed) {
                var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), job.worker(), from);
                avoidBuilderOwner(occupied, held.player(), from);
                var retreat = new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied,
                        activeWorldBudget.child(SHELTER_PREVIEW_BUDGET));
                lastCitizenPathTick = uiTick;
                var repairingProbe = new MinecraftShelterPlacementProbe(level, held.player(), settlement.territory(),
                        step -> false, source -> false, some(citizenProjectionAdapter(held.player(), settlement, job.marker())));
                var outcome = repairingProbe.restoreConfirmedScaffold(proof, ordinal, from, retreat);
                if (outcome != ShelterWorkReservations.NativeOutcome.APPLIED) {
                    if (run != null && outcome == ShelterWorkReservations.NativeOutcome.NO_EFFECT) {
                        run.failedRepairStance = from;
                    }
                    return true;
                }
            }
            // Keep the worker and exact cursor while the replacement is being saved.
            // If save admission fails, retry observation, not the physical placement.
            var repair = new ScaffoldRepair(job.token(), claim, ordinal);
            boolean firstSave = scaffoldRepair == null;
            scaffoldRepair = repair;
            if (firstSave && level.getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker) {
                worker.animateWorkStroke();
            }
            if (!queue.getAsBoolean()) return true;
            var selection = held.selection().orElseThrow();
            var sync = shelterApprovalSync;
            int version = SharedConstants.getCurrentVersion().dataVersion().version();
            submitted = scaffoldRepairSaves.submit(() -> {
                try (lease) {
                    var saved = MinecraftStorageSaveLane.verifyChunks(terrain, dimension, chunks, regions -> {
                        selection.verifyConfirmedScaffold(proof);
                        return MinecraftSavedShelterObservation.forceRestoredScaffold(
                                regions, version, dimension, claim, sync) ? some(Boolean.TRUE) : none();
                    }).join();
                    return new ScaffoldRepairSave(repair, saved.isSome());
                } catch (RuntimeException failure) {
                    if (diagnostics.allow(DiagnosticRateLimit.Source.SCAFFOLD)) {
                        LOGGER.warn("Cannot confirm repaired scaffold, order {}", repair.order(), failure);
                    }
                    return new ScaffoldRepairSave(repair, false);
                }
            });
        } catch (RuntimeException failure) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SCAFFOLD)) {
                LOGGER.warn("Could not restore a needed scaffold, order {}", job.token(), failure);
            }
        } finally {
            if (!submitted) lease.close();
        }
        return true;
    }

    private void tickScaffoldRepairSave() {
        scaffoldRepairSaves.poll().inspect(result -> {
            if (scaffoldRepair == result.repair() && result.confirmed()) scaffoldRepair = null;
        });
    }

    /** Follow the saved order, using only confirmed anchored scaffolds as temporary footing. */
    private void beginStarterBuild(HeldShelter held) {
        var job = held.job();
        var selection = held.selection().orElseThrow();
        var approved = selection.approval().requirements().plan();
        if (!privateScaffoldOwner(held.player())) return;
        var scaffold = held.confirmed();
        int required = job.schedule().install().size();
        if (scaffold.map(MinecraftStarterApproval.ConfirmedScaffold::installed).orElse(0) != required
                || (required != 0 && held.phase() != BuilderPhase.SCAFFOLDS_CONFIRMED)) {
            stopStarterBuild(held);
            return;
        }
        var placements = job.schedule().permanent();
        if (placements.size() != StarterShelterBlueprint.solidCount(job.plan()) || placements.stream().anyMatch(placement ->
                (required == 0 && placement.stance().y() != job.refuge().y())
                        || approved.cellAt(placement.cellIndex()).block().isNone())) {
            stopStarterBuild(held);
            return;
        }
        var pending = new StarterBuild(selection, scaffold, placements.size(), uiTick + SHELTER_BUILD_TICKS);
        if (!buildPrefixStillPlaced(held, pending)) {
            stopStarterBuild(held);
            return;
        }
        // A prior explicit quarry designation may serve a later approved plan.
        if (privateScaffoldOwner(held.player())) {
            constructionStocks.andThen(stocks -> stocks.quarry(job.settlement()))
                    .filter(area -> supplyQuarryAllowed(job, area))
                    .inspect(area -> pending.quarry = new StarterSupplyQuarry(area));
        }
        build = pending;
        setBuilderProp(held, true);
        stagedShelters.put(job.settlement().id(), held.in(BuilderPhase.BUILDING_HOME));
        settlementFeedback(held.player(), "shelter_home_started");
    }

    private void setBuilderProp(HeldShelter held, boolean carrying) {
        if (held.player().level().getEntityInAnyDimension(held.job().worker()) instanceof CitizenEntity worker
                && worker.belongsToProjection(held.job().settlement().id())) {
            worker.showWorkProp(carrying ? CitizenEntity.WorkProp.BUILD_BLOCK : CitizenEntity.WorkProp.NONE);
        }
    }

    private void stopStarterBuild(HeldShelter held) {
        finishStarterBuild(held, BuilderPhase.HOME_STOPPED);
        settlementFeedback(held.player(), "shelter_home_paused");
    }

    /** Keep the terminal result inspectable, without keeping the builder occupied. */
    private boolean finishStarterBuild(HeldShelter held, BuilderPhase outcome) {
        return finishStarterBuild(held, held.in(outcome));
    }

    private boolean finishStarterBuild(HeldShelter held, HeldShelter terminal) {
        if (stagedShelters.get(held.job().settlement().id()) != held) return false;
        setBuilderProp(held, false);
        if (build != null) build.releaseRetreatScan();
        build = null;
        return stagedShelters.replace(held.job().settlement().id(), held, terminal);
    }

    private void recordStarterObstruction(HeldShelter held, StarterBuild run, StarterBuildStall.Obstruction reason) {
        if (reason == StarterBuildStall.Obstruction.WORLD_CHANGED) run.editReported = true;
        if (run.stall.firstNotice(reason)) settlementFeedback(held.player(), reason.message(), run.ordinal, run.count);
    }

    /** Retry transient placement conflicts, without opening, mining or adopting any inventory. */
    private boolean waitForStarterStorage(HeldShelter held, StarterBuild run,
            MinecraftShelterPlacementProbe probe, ShelterConstructionOrder.Step step) {
        if (!probe.blockingStorage(step)) return false;
        if (!run.storageReported) {
            var point = step.cell().point();
            settlementFeedback(held.player(), "shelter_home_waiting_for_storage", point.x(), point.y(), point.z());
            run.storageReported = true;
        }
        run.releaseRetreatScan();
        return true;
    }

    private static void retryWithoutRetreat(StarterBuild run, BlockPoint stance) {
        run.releaseRetreatScan();
        run.workApproach.reject(stance);
    }

    /** Use the current resident position and normal bounded navigation. Do not advance the construction cursor. */
    private void routeStarterRepair(HeldShelter held, StarterBuild run, BlockPoint start, BlockPoint goal) {
        var job = held.job();
        var rows = citizens.positionedCitizens(job.settlement().id());
        var worker = rows.stream().filter(row -> job.worker().equals(row.identity().citizen())
                && row.rest().isSomeAnd(rest -> rest.point().equals(start))).findFirst().orElse(null);
        if (worker == null || !workerAtShelterPoint(held, start) || lastCitizenPathTick == uiTick) return;
        lastCitizenPathTick = uiTick;
        var occupied = occupiedRouteCells(rows, job.worker(), start, ConstructionRetreatSnapshot.MAX_RADIUS);
        avoidBuilderOwner(occupied, held.player(), start);
        var route = findCitizenRoute(held.player(), job.settlement(), job.marker(), worker, goal, occupied, true);
        if (route.ok().isSomeAnd(path -> path.distance() <= CitizenRouteTask.MAX_STEPS)
                && enqueueCitizenRoute(held.player(), job.settlement(), job.marker(), job.worker(),
                        CitizenRouteTask.start(start, goal), false) != 0) {
            run.stance = goal;
            run.walking = true;
            run.repairTravel = true;
        }
    }

    private static boolean supplyQuarryAllowed(MinecraftShelterStaging job, Cuboid area) {
        return StarterSupplyQuarry.allows(area, job.settlement().territory(), job.plan().bounds(),
                job.stock(), job.marker(), job.refuge())
                && job.schedule().install().stream().noneMatch(step -> StarterSupplyQuarry.touchesColumn(area, step.point())
                        || StarterSupplyQuarry.touchesColumn(area, step.stance()))
                && job.schedule().permanent().stream().noneMatch(step -> StarterSupplyQuarry.touchesColumn(area, step.stance()))
                && job.schedule().remove().stream().noneMatch(step -> StarterSupplyQuarry.touchesColumn(area, step.point())
                        || StarterSupplyQuarry.touchesColumn(area, step.stance()));
    }

    private int assignSupplyQuarry(ServerPlayer player, SettlementRegistry.Settlement settlement, Cuboid area) {
        var held = stagedShelters.get(settlement.id());
        var run = build;
        if (held == null || held.phase() != BuilderPhase.BUILDING_HOME || held.player() != player
                || run == null || !run.job.equals(held.job().token()) || !privateScaffoldOwner(player)
                || !currentShelterJob(held, activeServer) || !supplyQuarryAllowed(held.job(), area)) {
            return settlementFeedback(player, "shelter_supply_quarry_invalid");
        }
        if (starterWorkshop != null && run.job.equals(starterWorkshop.supplyOrder())) {
            return settlementFeedback(player, "busy");
        }
        var registry = constructionStocks.toOptional().orElse(null);
        if (registry == null) return settlementFeedback(player, "shelter_stock_unavailable");
        switch (registry.assignQuarry(settlement, area)) {
            case REFUSED -> { return settlementFeedback(player, "shelter_supply_quarry_invalid"); }
            case ASSIGNED -> registry.queueSave(activeServer);
            case SAME -> { }
        }
        run.quarry = new StarterSupplyQuarry(area);
        run.nextQuarryCheck = uiTick;
        return settlementFeedback(player, "shelter_supply_quarry_set");
    }

    private static boolean supplyRockClear(ServerPlayer owner, BlockPoint point) {
        return owner.level().getEntities((net.minecraft.world.entity.Entity) null, new net.minecraft.world.phys.AABB(
                new BlockPos(point.x(), point.y(), point.z())).expandTowards(0, 1.0, 0),
                entity -> entity instanceof net.minecraft.world.entity.LivingEntity && entity.isAlive()).isEmpty();
    }

    private void tickStarterSupply() {
        var run = build;
        if (starterWorkshop != null || wood != null || woodHaul != null || starterCraft != null
                || lastCitizenPathTick == uiTick || settlements.isDirty() || citizens.isDirty()) return;
        if (run == null || run.quarry == null || run.ordinal >= run.count) {
            tickStarterReserve();
            return;
        }
        if (uiTick < run.nextQuarryCheck) return;
        var held = stagedShelters.get(run.supplyScope.settlement());
        if (held == null || held.phase() != BuilderPhase.BUILDING_HOME || !held.job().token().equals(run.job)
                || !currentShelterJob(held, activeServer) || !privateScaffoldOwner(held.player())) return;
        run.nextQuarryCheck = uiTick + 20;
        if (!currentSupplyQuarry(held.job(), run.quarry)) {
            run.quarry = null;
            return;
        }
        refreshStarterSupply(held, run, true);
        if (run.supply.isSomeAnd(plan -> plan.dispatch() > 0)) run.renewForSupply(uiTick);
        if (!run.supplyStockObserved || !run.supply.isSomeAnd(plan -> plan.dispatch() > 0) || run.ordinal >= run.count) return;
        dispatchSupplyStone(held, run.quarry);
    }

    private boolean currentSupplyQuarry(MinecraftShelterStaging job, StarterSupplyQuarry quarry) {
        return supplyQuarryAllowed(job, quarry.area())
                && constructionStocks.andThen(stocks -> stocks.quarry(job.settlement()))
                        .isSomeAnd(quarry.area()::equals);
    }

    private boolean starterReserveCurrent(StarterReserveOrder reserve) {
        if (reserve == null || uiTick >= reserve.expires()) return false;
        var held = reserve.finished();
        var job = held.job();
        var settlement = job.settlement();
        var owner = held.player();
        return privateScaffoldOwner(owner) && owner.mayBuild() && !owner.isSpectator()
                && settlement.dimension().equals(dimension(owner.level()))
                && settlement.territory().contains(new BlockPoint(owner.blockPosition().getX(),
                        owner.blockPosition().getY(), owner.blockPosition().getZ()))
                && settlements.markerAt(settlement.dimension(), job.marker()).isSomeAnd(settlement::equals)
                && foundingMarkerAvailable(owner, job.marker(), job.capital())
                && constructionStocks.andThen(stock -> stock.source(settlement)).isSomeAnd(job.stock()::equals)
                && currentSupplyQuarry(job, reserve.quarry());
    }

    /** Finish a previously requested buffer after the builder is released. */
    private void tickStarterReserve() {
        var reserve = starterReserve;
        if (reserve == null || uiTick < nextStarterReserveCheck) return;
        nextStarterReserveCheck = uiTick + 20;
        if (!starterReserveCurrent(reserve)) {
            starterReserve = null;
            return;
        }
        var held = reserve.finished();
        var job = held.job();
        var remaining = inspectStarterStock(held.player(), job.settlement(), job.stock(),
                held.selection().orElseThrow().approval().requirements()).toOptional().orElse(null);
        if (remaining == null) return;
        if (remaining.available() >= reserve.reserve()) starterReserve = null;
        else dispatchSupplyStone(held, reserve.quarry());
    }

    private void dispatchSupplyStone(HeldShelter held, StarterSupplyQuarry quarry) {
        var job = held.job();
        var target = quarry.next(point -> matchingSupplyRock(held, point));
        if (target == null) return;
        var owner = held.player();
        var settlement = job.settlement();
        var barrel = new MinecraftStarterWoodSurvey(owner, settlement.territory()).barrel(job.stock());
        if (MinecraftWorkTools.forBlock(barrel, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 1).isNone()) {
            // Craft only for a real pending extraction need, and keep the wooden
            // bootstrap's two-log reserve. Never spend construction cobblestone.
            if (barrel == null) return;
            var bench = constructionStocks.andThen(stocks -> stocks.workshop(settlement))
                    .filter(point -> MinecraftStarterWorkshop.installed(owner, settlement.territory(), job.stock(), point))
                    .toOptional().orElse(null);
            if (bench == null) return;
            if (MinecraftStarterTools.needsStarterPickaxe(barrel)) {
                startStarterWorkshop(owner, settlement, job.marker(), bench,
                        WorkshopTask.WOODEN_PICKAXE, job.token(), true);
            } else {
                var survey = new MinecraftStarterWoodSurvey(owner, settlement.territory());
                if (survey.stock(job.stock()).isSomeAnd(stock -> MinecraftStarterTools.needsStarterLogs(stock, false))) {
                    constructionStocks.andThen(stocks -> stocks.grove(settlement))
                            .filter(grove -> supplyGroveAllowed(held, grove))
                            .inspect(grove -> surveyStarterWood(owner, settlement, job.marker(), grove, true, true,
                                    new WoodSupply(job.token(), target, bench)));
                }
            }
            return;
        }
        startStarterWorkshop(owner, settlement, job.marker(), target, WorkshopTask.MINE_STONE, job.token());
    }

    private static boolean matchingSupplyRock(HeldShelter held, BlockPoint point) {
        var job = held.job();
        var rock = MinecraftStarterStone.visibleRock(held.player(), job.settlement().territory(), job.stock(), point);
        if (rock == null || !supplyRockClear(held.player(), point)) return false;
        var drop = MinecraftStarterStone.dropFor(rock);
        if (drop == null) return false;
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(drop);
        return StarterShelterBlueprint.MATERIAL.namespace().equals(id.getNamespace())
                && StarterShelterBlueprint.MATERIAL.path().equals(id.getPath());
    }

    private static boolean groveAvoidsShelter(MinecraftShelterStaging job, Cuboid grove) {
        return !MinecraftConstructionStocks.overlapsColumns(grove, job.plan().bounds())
                && !StarterSupplyQuarry.touchesColumn(grove, job.marker())
                && !StarterSupplyQuarry.touchesColumn(grove, job.refuge())
                && job.schedule().install().stream().noneMatch(step -> StarterSupplyQuarry.touchesColumn(grove, step.point())
                        || StarterSupplyQuarry.touchesColumn(grove, step.stance()))
                && job.schedule().permanent().stream().noneMatch(step -> StarterSupplyQuarry.touchesColumn(grove, step.stance()))
                && job.schedule().remove().stream().noneMatch(step -> StarterSupplyQuarry.touchesColumn(grove, step.point())
                        || StarterSupplyQuarry.touchesColumn(grove, step.stance()));
    }

    /** Saved designations are not permission to fell trees in other active land uses. */
    private boolean supplyGroveAllowed(HeldShelter held, Cuboid grove) {
        var job = held.job();
        return groveAvoidsShelter(job, grove)
                && groveLandUseAllowed(job.settlement(), job.marker(), job.stock(), grove);
    }

    private boolean groveLandUseAllowed(SettlementRegistry.Settlement settlement, BlockPoint marker,
            BlockPoint stock, Cuboid grove) {
        if (StarterSupplyQuarry.touchesColumn(grove, marker)
                || !constructionStocks.andThen(stocks -> stocks.source(settlement)).isSomeAnd(stock::equals)
                || !constructionStocks.andThen(stocks -> stocks.grove(settlement)).isSomeAnd(grove::equals)
                || !(completedHomes instanceof Some<MinecraftHomes>(var homes))
                || !(farmRegions instanceof Some<MinecraftFarmRegions>(var farms))
                || !(supplyRegions instanceof Some<MinecraftSupplyRegions>(var supplies))
                || !(studyAreas instanceof Some<MinecraftStudyAreas>(var schools))) return false;
        var active = stagedShelters.get(settlement.id());
        if (active != null && !groveAvoidsShelter(active.job(), grove)) return false;
        var farm = farms.get(settlement.id());
        var food = supplies.get(settlement.id());
        var school = schools.entry(settlement.id()).toOptional().orElse(null);
        return homes.current(settlement, marker).stream().noneMatch(home ->
                        MinecraftConstructionStocks.overlapsColumns(grove, home.bounds()))
                && (farm == null || !farm.matches(settlement, marker)
                        || !MinecraftConstructionStocks.overlapsColumns(grove, farm.bounds()))
                && (food == null || !food.matches(settlement, marker)
                        || !MinecraftConstructionStocks.overlapsColumns(grove, food.bounds()))
                && (school == null || !school.matches(settlement, marker)
                        || !MinecraftConstructionStocks.overlapsColumns(grove, school.bounds()));
    }

    /** One current settlement demand per live order; refresh from the authorized stock, not failed attempts. */
    private void refreshStarterSupply(HeldShelter held, StarterBuild run, boolean fresh) {
        if ((!fresh && uiTick < run.nextSupplyCheck) || run.ordinal >= run.count) return;
        run.nextSupplyCheck = uiTick + 20;
        var job = held.job();
        var available = inspectStarterStock(held.player(), job.settlement(), job.stock(),
                run.selection.approval().requirements()).map(PlacementMaterialAvailability.Line::available);
        run.supplyStockObserved = available.isSome();
        int inTransit = starterWorkshop != null && run.job.equals(starterWorkshop.supplyOrder())
                && starterWorkshop.materials() instanceof StoneMaterials ? 1 : 0;
        ConstructionSupplyDemand.reconcile(run.supplyScope, run.count - run.ordinal, available, inTransit, run.supply)
                .ok().inspect(current -> run.supply = some(current));
    }

    /** Retain the accepted construction and any pending debit while only travel is retried. */
    private void finishStarterTravelAttempt(HeldShelter held, StarterBuild run,
            StarterBuildStall.TravelArrival arrival) {
        run.walking = false;
        if (run.repairTravel) {
            run.repairTravel = false;
            run.retryAt = uiTick + SHELTER_BUILD_RETRY_TICKS;
            return;
        }
        if (arrival == StarterBuildStall.TravelArrival.REACHED) {
            return;
        }
        run.retryAt = uiTick + SHELTER_BUILD_RETRY_TICKS;
        if (arrival == StarterBuildStall.TravelArrival.WAIT_FOR_PROJECTION) {
            run.releaseRetreatScan();
            return;
        }
        if (run.ordinal == run.count) {
            run.exit.rejected(run.stance, held.job().refuge());
            run.repairOnReturn = run.scaffold.isPresent();
            if (!run.repairOnReturn) {
                recordStarterObstruction(held, run, StarterBuildStall.Obstruction.RETREAT);
            }
        } else {
            retryWithoutRetreat(run, run.stance);
        }
    }

    private void tickStarterBuild(HeldShelter held) {
        var run = build;
        refreshStarterSupply(held, run, false);
        if (run.quarry != null && currentSupplyQuarry(held.job(), run.quarry)
                && run.supply.isSomeAnd(plan -> plan.dispatch() > 0)) run.renewForSupply(uiTick);
        boolean returning = run.ordinal == run.count;
        var job = held.job();
        var player = held.player();
        var settlement = job.settlement();
        if (run.walking) {
            if (!activeCitizenRoutes.containsKey(job.worker())) {
                // A route may expire just after the last logical step committed.
                // Recheck the authoritative rest instead of rejecting an already reached goal.
                var logical = citizens.positionedCitizens(settlement.id()).stream()
                        .filter(row -> job.worker().equals(row.identity().citizen()))
                        .findFirst().map(row -> row.rest().map(CitizenPosition.Rest::point)).orElseGet(() -> none());
                var arrival = run.repairTravel ? StarterBuildStall.TravelArrival.UNREACHED
                        : StarterBuildStall.arrival(run.stance, logical, point -> workerAtShelterPoint(held, point));
                finishStarterTravelAttempt(held, run, arrival);
            }
            return;
        }
        if (run.pending != null) {
            if (run.writeGate.ready()) applyStarterBuildIntent(held, run, run.pending);
            return;
        }
        if (buildWrites.isOccupied()) return;
        if (returning) setBuilderProp(held, false);
        run.retryAt = uiTick + SHELTER_BUILD_RETRY_TICKS;
        var placement = returning ? null : job.schedule().permanent().get(run.ordinal);
        var authored = returning ? job.refuge() : placement.stance();
        var stance = returning ? authored : run.workApproach.stance(authored);
        var rows = citizens.positionedCitizens(settlement.id());
        var worker = rows.stream().filter(row -> job.worker().equals(row.identity().citizen()))
                .findFirst().orElse(null);
        if (worker == null || worker.rest().isNone()) {
            // currentShelterJob still checks worker eligibility and authority.
            // Let the normal bounded projection pass restore a temporarily missing rest.
            run.releaseRetreatScan();
            return;
        }
        var start = worker.rest().toOptional().orElseThrow().point();
        if (!workerAtShelterPoint(held, start)) {
            // No placement, stock debit or route admission until the native
            // projection agrees with a current logical rest again.
            run.releaseRetreatScan();
            return;
        }
        if ((!returning || (run.repairOnReturn && !start.equals(job.refuge()))) && restoreStarterSupports(held, start)) {
            run.releaseRetreatScan();
            return;
        }
        run.repairOnReturn = false;
        lastCitizenPathTick = uiTick;
        var occupied = occupiedRouteCells(rows, job.worker(), start, ConstructionRetreatSnapshot.MAX_RADIUS);
        avoidBuilderOwner(occupied, player, start);
        if (!returning && (stance == null || run.workApproach.canPreferCurrent(authored, start))) {
            var target = run.selection.approval().requirements().plan().cellAt(placement.cellIndex()).point();
            var reach = new MinecraftShelterPlacementProbe(player.level(), player, settlement.territory(),
                    step -> false, source -> false);
            java.util.function.Predicate<BlockPoint> usable = point -> !occupied.contains(point)
                    && reach.canWorkFrom(point, target, job.worker(), settlement.id());
            stance = run.workApproach.preferCurrent(authored, start, usable);
            if (stance == null) {
                stance = run.workApproach.choose(target, authored, start, usable);
                if (stance == null) return;
            }
        }
        if (!start.equals(stance)) {
            var destination = returning ? run.exit.destination(start, stance) : stance;
            var task = CitizenRouteTask.start(start, destination);
            boolean provisional = CitizenTravelPlanning.prefersInitialSnapshot(task);
            // Long flat candidates get their first search through the existing
            // resident scheduler. Other moves still preflight native scaffolds.
            boolean usable = provisional || findCitizenRoute(player, settlement, job.marker(), worker,
                    destination, occupied, true).ok().isSomeAnd(task::fits);
            if (returning && !usable) {
                run.exit.rejected(destination, stance);
                run.repairOnReturn = run.scaffold.isPresent();
                // Check the former supports before counting this as a failed return.
                if (run.repairOnReturn && !buildScaffoldsStillPlaced(held, run)) return;
            }
            if (usable && enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                    task, false, null, provisional) != 0) {
                run.stance = destination;
                run.walking = true;
            } else {
                if (returning) recordStarterObstruction(held, run, StarterBuildStall.Obstruction.RETREAT);
                else retryWithoutRetreat(run, stance);
            }
            return;
        }
        if (returning) {
            if (!completedStarterSite(held, run)) {
                recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
                return;
            }
            if (run.scaffold.isPresent()) submitStarterCompletion(held, run);
            else completeStarterBuild(held, run, held.in(BuilderPhase.HOME_COMPLETE));
            return;
        }
        var approved = run.selection.approval().requirements().plan();
        var step = new ShelterConstructionOrder.Step(job.token(), settlement.id(), job.worker(), settlement.revision(),
                placement.cellIndex(), approved.cellAt(placement.cellIndex()));
        if (!step.cell().block().isSomeAnd(StarterShelterBlueprint.MATERIAL::equals)) {
            stopStarterBuild(held);
            return;
        }
        var pending = new ShelterWorkReservations.PendingStep(step,
                some(new PlacementMaterialDemand.Cost(StarterShelterBlueprint.MATERIAL, 1)));
        var probe = new MinecraftShelterPlacementProbe(player.level(), player, settlement.territory(),
                step::equals, job.stock()::equals, some(citizenProjectionAdapter(player, settlement, job.marker())));
        if (waitForStarterStorage(held, run, probe, step)) return;
        var room = activeWorldBudget.child(SHELTER_PREVIEW_BUDGET);
        var retreat = new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied, room, true);
        var witness = run.retreatSnapshot == null && run.retreatResult == null
                ? probe.scaffoldRetreat(job.worker(), settlement.id(), stance, step.cell().point(), retreat, run.claims)
                : List.<BlockPoint>of();
        if (witness.isEmpty()) {
            if (run.retreatResult != null) {
                witness = run.retreatResult;
                run.releaseRetreatScan();
                if (witness.isEmpty() || !probe.canRetreat(job.worker(), settlement.id(), stance, step.cell().point(),
                        new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied, room, true, witness))) {
                    retryWithoutRetreat(run, stance);
                    return;
                }
            } else {
                if (!run.retreatSubmitted) {
                    if (run.retreatSnapshot == null) {
                        run.retreatSnapshot = ConstructionRetreatSnapshot.start(settlement.territory(), stance,
                                job.refuge(), run.count, room).toOptional().orElse(null);
                    }
                    var snapshot = run.retreatSnapshot;
                    if (snapshot == null || snapshot.expired()) {
                        retryWithoutRetreat(run, stance);
                        return;
                    }
                    if (probe.captureRetreat(snapshot, job.worker(), settlement.id(), step.cell().point(), retreat)
                            && !buildRetreats.isOccupied()) {
                        var jobId = run.job;
                        int ordinal = run.ordinal;
                        run.retreatSubmitted = buildRetreats.submit(() -> {
                            try (snapshot) {
                                return new BuildRetreatResult(jobId, ordinal, snapshot.solve());
                            } catch (RuntimeException failure) {
                                if (diagnostics.allow(DiagnosticRateLimit.Source.RETREAT)) {
                                    LOGGER.warn("Detached retreat search refused for house {}", jobId, failure);
                                }
                                return new BuildRetreatResult(jobId, ordinal, List.of());
                            }
                        });
                    }
                }
                run.retryAt = uiTick + 1;
                return;
            }
        }
        if (!buildPrefixStillPlaced(held, run)) {
            recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
            return;
        }
        if (probe.inspectPrefixCell(settlement.dimension(), step.cell())
                == io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal.PrefixObservation.MATCH) {
            // An already correct exact state is an observation, not a stock mutation.
            submitStarterBuildWrite(run, new BuildRequest(job.token(), run.ordinal, stance, pending,
                    java.util.Optional.empty(), witness));
            return;
        }
        var preparation = probe.prepare(pending, stance, job.stock());
        if (preparation.isErr()) {
            switch (preparation.err().toOptional().orElseThrow()) {
                case STOCK -> {
                    if (!run.materialReported) {
                        run.materialReported = true;
                        settlementFeedback(player, "shelter_home_waiting_for_material", run.ordinal, run.count);
                    }
                    run.retryAt = uiTick + 20;
                }
                case TARGET -> {
                    var proof = new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied, room, true, witness);
                    if (!clearStarterObstruction(held, run, probe, step, stance, proof)) {
                        recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
                    }
                }
                case WORKER, UNAVAILABLE -> retryWithoutRetreat(run, stance);
                default -> stopStarterBuild(held);
            }
            return;
        }
        submitStarterBuildWrite(run, new BuildRequest(job.token(), run.ordinal, stance, pending,
                preparation.ok().toOptional(), witness));
    }

    private void submitStarterBuildWrite(StarterBuild run, BuildRequest request) {
        var reserved = activeWorldBudget.reserve(APPROVAL_IO_BUDGET);
        if (!(reserved instanceof Ok<MemoryReservation, ?> admitted)) return;
        var selected = run.selection;
        var scaffold = run.scaffold;
        var sync = shelterApprovalSync;
        boolean accepted = false;
        try {
            accepted = buildWrites.submit(() -> {
                try {
                    if (request.superseded().isPresent()) {
                        MinecraftStarterApproval.journalSupersededPlacement(selected, scaffold, request.ordinal(),
                                request.superseded().orElseThrow(), sync);
                    } else if (request.intent().isPresent()) {
                        MinecraftStarterApproval.journalPlacement(selected, scaffold, request.ordinal(), request.intent().orElseThrow(), sync);
                    } else {
                        MinecraftStarterApproval.journalExistingBlock(selected, scaffold, request.ordinal(), request.step().step().index(), sync);
                    }
                    return new BuildWrite(request, java.util.Optional.empty());
                } catch (IOException | RuntimeException failure) {
                    return new BuildWrite(request, java.util.Optional.of(new IOException("Cannot confirm shelter placement intent", failure)));
                }
            });
            if (accepted) {
                buildWriteReservation = admitted.value();
                run.pending = request;
                if (request.superseded().isPresent()) run.writeGate.superseding();
                else run.writeGate.saving();
            }
        } finally {
            if (!accepted) admitted.value().close();
        }
    }

    /** Clearance is separate from the durable placement and does not advance its cursor. */
    private boolean clearStarterObstruction(HeldShelter held, StarterBuild run, MinecraftShelterPlacementProbe probe,
            ShelterConstructionOrder.Step step, BlockPoint stance, MinecraftShelterPlacementProbe.Retreat proof) {
        if (!privateScaffoldOwner(held.player()) || build != run || !currentShelterJob(held, activeServer)) return false;
        try {
            var outcome = probe.clearWrongTarget(step, stance, proof);
            if (outcome == MinecraftShelterPlacementProbe.TargetClearance.CLEARED) {
                if (held.player().level().getEntityInAnyDimension(step.worker()) instanceof CitizenEntity worker) {
                    worker.animateWorkStroke();
                }
                run.retryAt = uiTick + SHELTER_BUILD_RETRY_TICKS;
                return true; // Re-read terrain, entities, stock and retreat on the next beat.
            }
            if (outcome != MinecraftShelterPlacementProbe.TargetClearance.UNCERTAIN) return false;
        } catch (RuntimeException failure) {
            LOGGER.warn("Shelter clearance must be reconciled, order {}", run.job, failure);
        }
        stopStarterBuild(held);
        return true;
    }

    private static boolean buildScaffoldsStillPlaced(HeldShelter held, StarterBuild run) {
        var probe = new MinecraftShelterPlacementProbe(held.player().level(), held.player(), held.job().settlement().territory(),
                step -> false, source -> false);
        return probe.matchesAnchoredInstallations(run.claims);
    }

    private boolean buildPrefixStillPlaced(HeldShelter held, StarterBuild run) {
        var job = held.job();
        var settlement = job.settlement();
        var approved = run.selection.approval().requirements().plan();
        var probe = new MinecraftShelterPlacementProbe(held.player().level(), held.player(), settlement.territory(),
                step -> false, source -> false);
        if (!probe.matchesAnchoredInstallations(run.claims)) return false;
        for (int ordinal = 0; ordinal < run.ordinal; ordinal++) {
            var cell = approved.cellAt(job.schedule().permanent().get(ordinal).cellIndex());
            if (probe.inspectPrefixCell(settlement.dimension(), cell)
                    != io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal.PrefixObservation.MATCH) {
                return false;
            }
        }
        return true;
    }

    /** Check the permanent footprint at the refuge, including its deliberate air cells. */
    private boolean completedStarterSite(HeldShelter held, StarterBuild run) {
        var job = held.job();
        var settlement = job.settlement();
        var plan = run.selection.approval().requirements().plan();
        var probe = new MinecraftShelterPlacementProbe(held.player().level(), held.player(), settlement.territory(),
                step -> false, source -> false);
        if (!probe.matchesCompletionScaffolds(run.claims)) return false;
        for (int i = 0; i < plan.cellCount(); i++) {
            if (probe.inspectPrefixCell(settlement.dimension(), plan.cellAt(i))
                    != io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal.PrefixObservation.MATCH) {
                return false;
            }
        }
        return true;
    }

    private void tickBuildRetreat() {
        buildRetreats.poll().inspect(result -> {
            var run = build;
            if (run == null || !run.retreatSubmitted || !run.job.equals(result.job()) || run.ordinal != result.ordinal()) return;
            run.retreatSnapshot = null; // Ownership returned by the worker's close.
            run.retreatSubmitted = false;
            run.retreatResult = result.witness();
        });
    }

    private void completeStarterBuild(HeldShelter held, StarterBuild run, HeldShelter terminal) {
        // Consume ownership before awarding experience.
        var job = held.job();
        if (finishStarterBuild(held, terminal)) {
            if (completedHomes instanceof Some<MinecraftHomes>(var registry)
                    && registry.recordCompleted(job.settlement(), job.marker(), job.plan())) {
                registry.queueSave(activeServer);
                settlementFeedback(held.player(), "housing_home_registered");
            }
            if (run.quarry != null && run.supply.isSomeAnd(plan -> plan.buffer() > 0)) {
                starterReserve = new StarterReserveOrder(terminal, run.quarry,
                        run.supply.toOptional().orElseThrow().buffer(), uiTick + SHELTER_WAIT_TICKS);
                nextStarterReserveCheck = uiTick;
            }
            awardCompletedWork(job.settlement().id(), job.worker(), CitizenWorkExperience.SHELTER, run.count);
            settlementFeedback(held.player(), "shelter_home_done", run.count);
        }
    }

    /** Verify the exact house chunks off the game tick before completing a scaffolded order. */
    private void submitStarterCompletion(HeldShelter held, StarterBuild run) {
        var stage = held.job();
        var dimension = stage.settlement().dimension();
        var bounds = stage.plan().bounds();
        var chunks = new java.util.ArrayList<>(MinecraftSavedShelterObservation.footprintChunks(dimension, bounds));
        var probe = new MinecraftShelterPlacementProbe(held.player().level(), held.player(), stage.settlement().territory(),
                step -> false, source -> false);
        var cleared = new java.util.ArrayList<BlockPoint>();
        for (var action : stage.schedule().remove()) {
            var point = action.point();
            if (!probe.clearedScaffoldPosition(point)) break;
            var chunk = ShelterPlacementSaveCoverage.chunkAt(dimension, point);
            if (!chunks.contains(chunk)) {
                if (chunks.size() == 4) break; // House proof must remain available.
                chunks.add(chunk);
            }
            cleared.add(point);
        }
        var observed = List.copyOf(cleared); // No live objects enter the native lane.
        var level = held.player().level();
        var flush = MinecraftStorageChunkSave.prepare(level, dimension, chunks);
        if (!(level.getChunkSource().chunkScanner() instanceof IOWorker scanner) || flush == null) {
            recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
            return;
        }
        var reserved = scaffoldSaveBudget.reserve(SCAFFOLD_SAVE_BYTES);
        if (!(reserved instanceof Ok<MemoryReservation, ?> admitted)) return;
        var selected = run.selection;
        var installed = run.scaffold.orElseThrow();
        var sync = shelterApprovalSync;
        var token = stage.token();
        int version = SharedConstants.getCurrentVersion().dataVersion().version();
        boolean accepted = false;
        try {
            if (!flush.getAsBoolean()) {
                recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
                return;
            }
            accepted = buildWrites.submit(() -> {
                try {
                    var proof = MinecraftStorageSaveLane.verifyChunks(scanner, dimension, chunks, region ->
                            selected.publishCompletedScaffold(region, version, installed, observed, sync)).join();
                    return new StarterCompletionWrite(token, proof, java.util.Optional.empty());
                } catch (RuntimeException failure) {
                    return new StarterCompletionWrite(token, none(), java.util.Optional.of(
                            new IOException("Cannot verify completed starter footprint", failure)));
                }
            });
            if (accepted) buildWriteReservation = admitted.value();
        } finally {
            if (!accepted) admitted.value().close();
        }
    }

    private void confirmStarterCompletion(StarterCompletionWrite result) {
        var run = build;
        if (run == null || !run.job.equals(result.job()) || run.ordinal != run.count) return;
        var stage = run.selection.approval().stage();
        var held = stagedShelters.get(stage.settlement().id());
        if (held == null || held.phase() != BuilderPhase.BUILDING_HOME || !held.job().equals(stage)) return;
        if (!privateScaffoldOwner(held.player()) || !currentShelterJob(held, activeServer)) {
            stopStarterBuild(held);
            return;
        }
        if (result.failure().isPresent()) {
            LOGGER.warn("Shelter completion verification stopped, order {}", run.job, result.failure().orElseThrow());
            stopStarterBuild(held);
            return;
        }
        if (!(result.proof() instanceof Some<MinecraftStarterApproval.CompletedScaffold>(var proof))) {
            recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
            return;
        }
        if (run.scaffold.filter(selected -> selected == proof.installation()).isEmpty()
                || !workerAtShelterPoint(held, stage.refuge()) || !completedStarterSite(held, run)
                || !clearedStarterSupportsStillMatch(held, proof.checkpoint().progress().removed())) {
            // The archive is evidence of an earlier observation. Do not retry
            // that exclusive publication or use it to authorize demolition.
            stopStarterBuild(held);
            return;
        }
        if (!prepareStarterCleanup(held, run, proof)) completeStarterBuild(held, run, held.completedWith(proof));
    }

    private boolean prepareStarterCleanup(HeldShelter held, StarterBuild run,
            MinecraftStarterApproval.CompletedScaffold completion) {
        var stage = held.job();
        var claims = completion.installation().claims();
        if (claims.size() != 1 || completion.checkpoint().progress().removed() != 0) return false;
        var probe = new MinecraftShelterPlacementProbe(held.player().level(), held.player(), stage.settlement().territory(),
                step -> false, source -> false);
        var claim = claims.getFirst();
        if (!probe.canRemoveIsolatedScaffold(claim, stage.plan().bounds(), stage.refuge(),
                stage.worker(), stage.settlement().id())) return false;
        var target = new BlockPoint(claim.position().getX(), claim.position().getY(), claim.position().getZ());
        return submitStarterCleanup(held, run, target, completion, null);
    }

    /** Exactly the house and one approved support on the same limited native lane. */
    private boolean submitStarterCleanup(HeldShelter held, StarterBuild run, BlockPoint target,
            MinecraftStarterApproval.CompletedScaffold original, MinecraftStarterApproval.PendingCleanup pending) {
        var stage = held.job();
        var dimension = stage.settlement().dimension();
        var chunks = new java.util.ArrayList<>(MinecraftSavedShelterObservation.footprintChunks(dimension, stage.plan().bounds()));
        var support = ShelterPlacementSaveCoverage.chunkAt(dimension, target);
        if (!chunks.contains(support)) chunks.add(support);
        var level = held.player().level();
        var flush = MinecraftStorageChunkSave.prepare(level, dimension, chunks);
        if (!(level.getChunkSource().chunkScanner() instanceof IOWorker scanner) || flush == null) return false;
        var reserved = scaffoldSaveBudget.reserve(SCAFFOLD_SAVE_BYTES);
        if (!(reserved instanceof Ok<MemoryReservation, ?> admitted)) return false;
        var sync = shelterApprovalSync;
        var selection = run.selection;
        var token = stage.token();
        int version = SharedConstants.getCurrentVersion().dataVersion().version();
        boolean accepted = false;
        try {
            accepted = flush.getAsBoolean() && buildWrites.submit(() -> {
                try {
                    if (pending == null) {
                        var prepared = MinecraftStorageSaveLane.verifyChunks(scanner, dimension, chunks,
                                region -> selection.prepareCleanup(region, version, original, sync)).join();
                        return new StarterCleanupPreparation(token, original, prepared);
                    }
                    var verified = MinecraftStorageSaveLane.verifyChunks(scanner, dimension, chunks,
                            region -> selection.confirmCleanup(region, version, pending, sync)).join();
                    return new StarterCleanupConfirmation(token, original, verified);
                } catch (RuntimeException failure) {
                    if (diagnostics.allow(DiagnosticRateLimit.Source.CLEANUP)) {
                        LOGGER.warn("Selected starter scaffold cleanup stopped, order {}", token, failure);
                    }
                    return pending == null ? new StarterCleanupPreparation(token, original, none())
                            : new StarterCleanupConfirmation(token, original, none());
                }
            });
            if (accepted) buildWriteReservation = admitted.value();
        } finally {
            if (!accepted) admitted.value().close();
        }
        return accepted;
    }

    private HeldShelter cleanupOwner(UUID token, StarterBuild run,
            MinecraftStarterApproval.CompletedScaffold original) {
        if (run == null || !run.job.equals(token) || run.ordinal != run.count
                || run.scaffold.filter(selected -> selected == original.installation()).isEmpty()) return null;
        var stage = run.selection.approval().stage();
        var held = stagedShelters.get(stage.settlement().id());
        if (held == null || held.phase() != BuilderPhase.BUILDING_HOME || !held.job().equals(stage)) return null;
        if (!privateScaffoldOwner(held.player()) || !currentShelterJob(held, activeServer)
                || !workerAtShelterPoint(held, stage.refuge()) || !completedStarterSite(held, run)
                || !clearedStarterSupportsStillMatch(held, original.checkpoint().progress().removed())) {
            stopStarterBuild(held);
            return null;
        }
        return held;
    }

    private void applyStarterCleanup(StarterCleanupPreparation result, StarterBuild run) {
        var held = cleanupOwner(result.job(), run, result.original());
        if (held == null) return;
        var stage = held.job();
        if (result.pending() instanceof Some<MinecraftStarterApproval.PendingCleanup>(var pending)) {
            var probe = new MinecraftShelterPlacementProbe(held.player().level(), held.player(), stage.settlement().territory(),
                    step -> false, source -> false);
            var effect = probe.removeIsolatedScaffold(pending, stage.plan().bounds(), stage.refuge(),
                    stage.worker(), stage.settlement().id());
            if (effect == ShelterWorkReservations.NativeOutcome.APPLIED
                    && submitStarterCleanup(held, run, pending.target(), result.original(), pending)) return;
            if (effect == ShelterWorkReservations.NativeOutcome.UNCERTAIN || !completedStarterSite(held, run)) {
                stopStarterBuild(held);
                return;
            }
        }
        // The house was finished even if a safe automatic cleanup was unavailable.
        completeStarterBuild(held, run, held.completedWith(result.original()));
    }

    private void finishStarterCleanup(StarterCleanupConfirmation result, StarterBuild run) {
        var held = cleanupOwner(result.job(), run, result.original());
        if (held == null) return;
        var completion = result.confirmed().filter(proof -> proof.installation() == result.original().installation()
                && clearedStarterSupportsStillMatch(held, proof.checkpoint().progress().removed()))
                .toOptional().orElse(result.original());
        completeStarterBuild(held, run, held.completedWith(completion));
    }

    private static boolean clearedStarterSupportsStillMatch(HeldShelter held, int count) {
        var stage = held.job();
        var reverse = stage.schedule().remove();
        if (count < 0 || count > reverse.size()) return false;
        var probe = new MinecraftShelterPlacementProbe(held.player().level(), held.player(), stage.settlement().territory(),
                step -> false, source -> false);
        for (int i = 0; i < count; i++) {
            if (!probe.clearedScaffoldPosition(reverse.get(i).point())) return false;
        }
        return true;
    }

    private void tickBuildWrite() {
        buildWrites.poll().inspect(result -> {
            buildWriteReservation.close();
            buildWriteReservation = null;
            var run = build;
            if (result instanceof StarterCompletionWrite completion) {
                confirmStarterCompletion(completion);
                return;
            }
            if (result instanceof StarterCleanupPreparation cleanup) {
                applyStarterCleanup(cleanup, run);
                return;
            }
            if (result instanceof StarterCleanupConfirmation cleanup) {
                finishStarterCleanup(cleanup, run);
                return;
            }
            var written = (BuildWrite) result;
            var request = written.request();
            if (run == null || run.pending != request || !run.job.equals(request.job())) return;
            var job = run.selection.approval().stage();
            var settlement = job.settlement();
            var held = stagedShelters.get(settlement.id());
            if (held == null || held.phase() != BuilderPhase.BUILDING_HOME || !held.job().equals(job)) return;
            if (written.failure().isPresent()) {
                written.failure().ifPresent(failure -> LOGGER.warn("Shelter placement journal stopped, order {}", job.token(), failure));
                stopStarterBuild(held);
                return;
            }
            run.writeGate.confirmed();
            applyStarterBuildIntent(held, run, request);
        });
    }

    /** Retry only a known pre-write refusal, with exactly the same saved intent. */
    private void applyStarterBuildIntent(HeldShelter held, StarterBuild run, BuildRequest request) {
        var job = held.job();
        var settlement = job.settlement();
        var player = held.player();
        if (!privateScaffoldOwner(player) || !currentShelterJob(held, activeServer)) {
            stopStarterBuild(held);
            return;
        }
        run.retryAt = uiTick + SHELTER_BUILD_RETRY_TICKS;
        var current = citizens.positionedCitizens(settlement.id()).stream()
                .filter(row -> job.worker().equals(row.identity().citizen()))
                .findFirst().flatMap(row -> row.rest().toOptional()).map(CitizenPosition.Rest::point).orElse(null);
        if (current == null || !workerAtShelterPoint(held, current)) return;
        if (restoreStarterSupports(held, current)) return;
        if (!buildPrefixStillPlaced(held, run)) {
            recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
            return;
        }

        var step = request.step().step();
        var probe = new MinecraftShelterPlacementProbe(player.level(), player, settlement.territory(),
                step::equals, job.stock()::equals, some(citizenProjectionAdapter(player, settlement, job.marker())));
        if (waitForStarterStorage(held, run, probe, step)) return;
        var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), job.worker(), current,
                ConstructionRetreatSnapshot.MAX_RADIUS);
        avoidBuilderOwner(occupied, player, current);
        var room = activeWorldBudget.child(SHELTER_PREVIEW_BUDGET);
        var witness = request.retreatWitness();
        if (!current.equals(request.stance())) {
            // The stance and retreat witness are not part of the durable debit.
            // Rebind only a READY attempt and only after proving the new escape.
            var fresh = run.writeGate.alternateWitness(current, point ->
                    !occupied.contains(point) && probe.canWorkFrom(point, step.cell().point(), job.worker(), settlement.id()),
                    point -> probe.scaffoldRetreat(job.worker(), settlement.id(), point, step.cell().point(),
                            new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied, room, true), run.claims));
            if (fresh.isEmpty()) {
                routePendingStarterApproach(held, run, request, current, occupied, probe);
                return;
            }
            request = request.atVerifiedApproach(current, fresh);
            run.pending = request;
            witness = fresh;
        } else if (run.editReported) {
            // Only after a refusal, try a different corridor. apply() always
            // performs the final native check, so do not scan the same path twice.
            var alternative = probe.scaffoldRetreat(job.worker(), settlement.id(), request.stance(), step.cell().point(),
                    new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied, room, true), run.claims);
            if (!alternative.isEmpty()) witness = alternative;
            else if (!probe.canWorkFrom(current, step.cell().point(), job.worker(), settlement.id())
                    || !probe.canRetreat(job.worker(), settlement.id(), current, step.cell().point(),
                            new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied, room, true, witness))) {
                routePendingStarterApproach(held, run, request, current, occupied, probe);
                return;
            }
        }
        var retreat = new MinecraftShelterPlacementProbe.Retreat(job.refuge(), occupied, room, true, witness);
        var existing = probe.inspectPrefixCell(settlement.dimension(), step.cell());
        if (existing == io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal.PrefixObservation.MATCH
                && request.intent().isPresent()) {
            // The debit has not started: READY is also restored only after
            // a guaranteed pre-write NO_EFFECT. Keep the paid record inert.
            if (!run.writeGate.ready() || !probe.canRetreat(job.worker(), settlement.id(), request.stance(),
                    step.cell().point(), retreat)) {
                recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
                return;
            }
            submitStarterBuildWrite(run, request.observeInsteadOfDebit(witness));
            return;
        }
        if (request.intent().isEmpty()) {
            if (existing != io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal.PrefixObservation.MATCH
                    || !probe.canRetreat(job.worker(), settlement.id(), request.stance(), step.cell().point(), retreat)) {
                recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
                return;
            }
            run.writeGate.enter();
            run.writeGate.outcome(ShelterWorkReservations.NativeOutcome.APPLIED);
            completeStarterBuildStep(held, run, witness);
            return;
        }
        if (run.editReported && clearStarterObstruction(held, run, probe, step, request.stance(), retreat)) return;
        // The native adapter guarantees NO_EFFECT only before the first write.
        // Consume admission across the callback and restore it only for that result.
        run.writeGate.enter();
        lastCitizenPathTick = uiTick;
        try {
            var intent = request.intent().orElseThrow();
            var outcome = probe.apply(intent, request.step(), request.stance(), retreat,
                    candidate -> candidate == intent && build == run && privateScaffoldOwner(player));
            run.writeGate.outcome(outcome);
            switch (outcome) {
                case NO_EFFECT -> {
                    recordStarterObstruction(held, run, StarterBuildStall.Obstruction.WORLD_CHANGED);
                    return;
                }
                case UNCERTAIN -> {
                    stopStarterBuild(held);
                    return;
                }
                case APPLIED -> { }
            }
            // The live ordinal is not a durable cursor. The exclusive
            // journal remains on disk and no build is replayed on startup.
            if (player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker) {
                worker.animateWorkStroke();
            }
            completeStarterBuildStep(held, run, witness);
        } catch (RuntimeException failure) {
            LOGGER.warn("Shelter placement must be reconciled, order {}", job.token(), failure);
            stopStarterBuild(held);
        }
    }

    /** Rotate through a bounded set of stances without replacing the paid intent. */
    private void routePendingStarterApproach(HeldShelter held, StarterBuild run, BuildRequest request,
            BlockPoint current, java.util.Set<BlockPoint> occupied, MinecraftShelterPlacementProbe probe) {
        if (!run.writeGate.ready()) return;
        var job = held.job();
        var target = request.step().step().cell().point();
        var next = run.pendingApproach.next(target, request.stance(), current, point ->
                !occupied.contains(point) && probe.canWorkFrom(point, target, job.worker(), job.settlement().id()));
        if (next != null) routeStarterRepair(held, run, current, next);
    }

    private void completeStarterBuildStep(HeldShelter held, StarterBuild run, List<BlockPoint> witness) {
        run.pending = null;
        run.pendingApproach.repaired();
        run.workApproach.placed();
        run.ordinal++;
        run.renewForSupply(uiTick);
        run.editReported = false;
        run.storageReported = false;
        run.materialReported = false;
        if (run.ordinal == run.count) run.exit.planned(witness);
        if (run.ordinal == StarterShelterBlueprint.SIDE * StarterShelterBlueprint.SIDE) {
            settlementFeedback(held.player(), "shelter_floor_done", run.ordinal);
        }
        run.retryAt = uiTick + (run.ordinal == run.count ? 8
                : skilledWorkTicks(held.job().settlement().id(), held.job().worker(), CitizenSkills.Trade.BUILDER, 4, 3));
    }

    /** A cold UI check of wood demand, native observations and both travel legs. */
    private int surveyStarterWood(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, Cuboid grove, boolean harvest, boolean followup) {
        return surveyStarterWood(player, settlement, marker, grove, harvest, followup, null);
    }

    private int surveyStarterWood(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, Cuboid grove, boolean harvest, boolean followup, WoodSupply supply) {
        if (harvest && (!privateScaffoldOwner(player) || !player.mayBuild() || player.isSpectator()
                || !MinecraftStarterWoodSurvey.dropsEnabled(player))) return woodFeedback(player, supply, "wood_private");
        if (lastCitizenPathTick == uiTick || (harvest && (wood != null || woodHaul != null || starterCraft != null || starterWorkshop != null || settlements.isDirty() || citizens.isDirty()
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY))) return woodFeedback(player, supply, "busy");
        if (StarterWoodSearch.rootCount(grove) == 0 || !settlement.territory().contains(grove.min())
                || !settlement.territory().contains(grove.max())) return woodFeedback(player, supply, "wood_selection");
        var roots = StarterWoodSearch.roots(grove, woodSurveySweep++);
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var stock = constructionStocks.andThen(stocks -> stocks.source(settlement)).andThen(survey::stock);
        var residents = citizens.positionedCitizens(settlement.id());
        lastCitizenPathTick = uiTick;
        var checks = new int[1];
        var approach = new WoodRoute[1];
        return StarterWoodSearch.find(roots, grove, settlement.territory(), stock, woodTarget(supply),
                survey::terrain, (stance, destination) -> {
                    if (checks[0]++ >= MAX_WOOD_ROUTE_CHECKS) return StarterWoodSearch.Access.UNAVAILABLE;
                    return surveyWoodAccess(player, settlement, marker, residents, survey, stance, destination, approach);
                }).match(work -> harvest ? startWoodWork(player, settlement, marker, grove, work, approach[0], followup, supply)
                        : settlementFeedback(player, "wood_survey_ready", work.logCount(),
                        work.root().x(), work.root().y(), work.root().z(), work.stock().x(), work.stock().y(), work.stock().z()),
                        failure -> woodFeedback(player, supply, "wood_" + failure.name().toLowerCase(java.util.Locale.ROOT)));
    }

    private static int woodTarget(WoodSupply supply) {
        return supply == null ? MinecraftStarterWoodSurvey.TARGET_LOGS : MinecraftStarterTools.AUTOMATIC_LOG_TARGET;
    }

    private static int woodFeedback(ServerPlayer player, WoodSupply supply, String message) {
        return supply == null ? settlementFeedback(player, message) : 0;
    }

    private StarterWoodSearch.Access surveyWoodAccess(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, List<CitizenPosition.State> residents, MinecraftStarterWoodSurvey survey,
            BlockPoint stance, BlockPoint stock, WoodRoute[] approach) {
        var assignment = CitizenWorkDispatch.selectForTrade(settlement.id(), settlement.territory(), stance,
                citizens.day(), residents, worker -> busyForWork(worker) || activeCitizenSteps.containsKey(worker)
                        || !(player.level().getEntityInAnyDimension(worker) instanceof CitizenEntity), CitizenSkills.Trade.WOODWORKER)
                .ok().toOptional();
        if (assignment.isEmpty() || Math.abs((long) stock.y() - stance.y()) > 1) return StarterWoodSearch.Access.BLOCKED;
        var selected = assignment.orElseThrow();
        var resident = residents.stream().filter(row -> row.identity().citizen().equals(selected.citizen()))
                .findFirst().orElseThrow();
        var start = selected.route().expected();
        var occupied = occupiedRouteCells(residents, selected.citizen(), start, CitizenPathSearch.CONSTRUCTION_RADIUS);
        avoidBuilderOwner(occupied, player, start);
        var first = findCitizenRoute(player, settlement, marker, resident, stance, occupied);
        if (first.isErr()) return woodRouteFailure(first.err().toOptional().orElseThrow());
        var access = woodBerth(player, settlement, survey, stance, stock, occupied);
        if (access == StarterWoodSearch.Access.REACHABLE) {
            approach[0] = new WoodRoute(selected.citizen(), selected.route());
        }
        return access;
    }

    private StarterWoodSearch.Access woodBerth(ServerPlayer player, SettlementRegistry.Settlement settlement,
            MinecraftStarterWoodSurvey survey, BlockPoint stance, BlockPoint stock, Set<BlockPoint> occupied) {
        return woodBerth(player, settlement, survey, stance, stock, occupied, ignored -> { });
    }

    private StarterWoodSearch.Access woodBerth(ServerPlayer player, SettlementRegistry.Settlement settlement,
            MinecraftStarterWoodSurvey survey, BlockPoint stance, BlockPoint stock, Set<BlockPoint> occupied,
            java.util.function.Consumer<BlockPoint> acceptBerth) {
        boolean incomplete = false;
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var berth = new BlockPoint(stock.x() + side.getStepX(), stance.y(), stock.z() + side.getStepZ());
            if (!StarterWoodSearch.stockAdjacent(berth, stock) || !survey.safeBerth(berth) || occupied.contains(berth)) continue;
            var returnLeg = findWoodTravel(player, settlement, stance, berth, occupied);
            if (returnLeg.isOk()) {
                acceptBerth.accept(berth);
                return StarterWoodSearch.Access.REACHABLE;
            }
            incomplete |= woodRouteFailure(returnLeg.err().toOptional().orElseThrow()) == StarterWoodSearch.Access.UNAVAILABLE;
        }
        return incomplete ? StarterWoodSearch.Access.UNAVAILABLE : StarterWoodSearch.Access.BLOCKED;
    }

    private Result<CitizenPathSearch.Route, CitizenPathSearch.Failure> findWoodTravel(ServerPlayer player,
            SettlementRegistry.Settlement settlement, BlockPoint from, BlockPoint to, Set<BlockPoint> occupied) {
        return CitizenPathSearch.findConstruction(settlement.territory(), from, to,
                activeWorldBudget.child(SHELTER_PREVIEW_BUDGET), new MinecraftCitizenPathProbe(player.level(), player, occupied),
                (source, destination) -> CitizenPathSearch.Edge.BLOCKED);
    }

    private static StarterWoodSearch.Access woodRouteFailure(CitizenPathSearch.Failure failure) {
        return failure == CitizenPathSearch.Failure.INCOMPLETE || failure == CitizenPathSearch.Failure.MEMORY_REFUSED
                ? StarterWoodSearch.Access.UNAVAILABLE : StarterWoodSearch.Access.BLOCKED;
    }

    private int startWoodWork(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker,
            Cuboid grove, StarterWoodSearch.Work work, WoodRoute approach, boolean followup, WoodSupply supply) {
        if (approach == null) return woodFeedback(player, supply, "wood_incomplete");
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var axe = MinecraftWorkTools.forBlock(survey.barrel(work.stock()),
                net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState(), work.logCount());
        var start = approach.approach().expected();
        Option<WoodTool> tool = none();
        var route = approach.approach();
        if (axe.isSome()) {
            var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), approach.citizen(),
                    start, CitizenPathSearch.CONSTRUCTION_RADIUS);
            avoidBuilderOwner(occupied, player, start);
            for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var berth = new BlockPoint(work.stock().x() + side.getStepX(), work.stance().y(),
                        work.stock().z() + side.getStepZ());
                if (occupied.contains(berth) || !StarterWoodSearch.stockAdjacent(berth, work.stock())
                        || !survey.safeBerth(berth) || findWoodTravel(player, settlement, start, berth, occupied).isErr()
                        || findWoodTravel(player, settlement, berth, work.stance(), occupied).isErr()) continue;
                tool = axe.map(selected -> new WoodTool(berth, selected));
                route = CitizenRouteTask.start(start, berth);
                break;
            }
            if (tool.isNone()) return woodFeedback(player, supply, "wood_no_route");
        }
        var memory = activeWorldBudget.reserve(WOOD_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return woodFeedback(player, supply, "busy");
        try {
            if (!route.expected().equals(route.goal())
                    && enqueueCitizenRoute(player, settlement, marker, approach.citizen(), route, false) == 0) {
                return woodFeedback(player, supply, "busy");
            }
            wood = new WoodOrder(player, settlement, marker, approach.citizen(), grove, work, tool,
                    uiTick + TRAIL_TIMEOUT_TICKS, admitted.value(), followup, supply);
            woodFetchingTool = tool.isSome();
            woodStrikeAt = 0;
            woodStrikes = 0;
            return settlementFeedback(player, "wood_started");
        } finally {
            if (wood == null) admitted.value().close();
        }
    }

    private java.util.Optional<CitizenEntity> woodWorker(WoodOrder job) {
        return job.owner().level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker
                && worker.level() == job.owner().level() && worker.isAlive()
                && worker.belongsToProjection(job.settlement().id())
                ? java.util.Optional.of(worker) : java.util.Optional.empty();
    }

    private void tickWoodWork() {
        var job = wood;
        if (job == null) return;
        var player = job.owner();
        var settlement = job.settlement();
        var work = job.work();
        var physical = woodWorker(job);
        if (!liveWoodOrder(job) || !MinecraftStarterWoodSurvey.dropsEnabled(player) || physical.isEmpty()) {
            finishWoodWork(job, 0);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick) return;
        var worker = physical.orElseThrow();
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var tool = job.tool().toOptional().orElse(null);
        var barrel = tool == null ? null : survey.barrel(work.stock());
        if (tool != null && (!constructionStocks.andThen(stocks -> stocks.source(settlement)).isSomeAnd(work.stock()::equals)
                || !tool.axe().matches(barrel))) {
            finishWoodWork(job, 0);
            return;
        }
        if (woodFetchingTool && tool != null) {
            var berth = tool.berth();
            if (!survey.safeBerth(berth)
                    || !MinecraftCitizenProjection.atFeet(worker, new CitizenPosition.Rest(berth, 0).feet())
                    || (!berth.equals(work.stance()) && enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                            CitizenRouteTask.start(berth, work.stance()), false) == 0)) {
                finishWoodWork(job, 0);
                return;
            }
            woodFetchingTool = false;
            worker.showWorkItem(tool.axe().expected());
            return;
        }
        var feet = new CitizenPosition.Rest(work.stance(), 0).feet();
        if (!MinecraftCitizenProjection.atFeet(worker, feet)
                || citizens.positionedCitizens(settlement.id()).stream().noneMatch(row ->
                        row.identity().citizen().equals(job.worker()) && row.position().isSomeAnd(work.stance()::equals))) {
            finishWoodWork(job, 0);
            return;
        }
        if (uiTick < woodStrikeAt) return;
        if (woodStrikes < work.logCount()) {
            if (survey.terrain(work.root()) != StarterWoodSearch.Cell.OAK_TRUNK) {
                finishWoodWork(job, 0);
                return;
            }
            var root = work.root();
            worker.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                    new net.minecraft.world.phys.Vec3(root.x() + .5, root.y() + 1, root.z() + .5));
            if (tool == null) worker.showWorkProp(CitizenEntity.WorkProp.BARE_HAND);
            worker.animateWorkStroke();
            woodStrikeWorld = player.level();
            woodStrikeEntity = worker.getId();
            var pos = new BlockPos(root.x(), root.y(), root.z());
            int cracks = ++woodStrikes * 9 / work.logCount();
            woodStrikeWorld.destroyBlockProgress(woodStrikeEntity, pos, cracks);
            var sound = net.minecraft.world.level.block.SoundType.WOOD;
            woodStrikeWorld.playSound(null, pos, sound.getHitSound(), net.minecraft.sounds.SoundSource.BLOCKS,
                    sound.getVolume() * .28F, sound.getPitch());
            float speed = tool == null ? 1 : tool.axe().expected().getDestroySpeed(
                    net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState());
            long baseSwing = Math.max(5, (long) Math.ceil(WOOD_SWING_TICKS * 4 / speed));
            woodStrikeAt = uiTick + skilledWorkTicks(job.settlement().id(), job.worker(), CitizenSkills.Trade.WOODWORKER, baseSwing, 5);
            return;
        }

        var stock = constructionStocks.andThen(stocks -> stocks.source(settlement)).filter(work.stock()::equals)
                .andThen(survey::stock);
        var occupied = occupiedRouteCells(citizens.positionedCitizens(settlement.id()), job.worker(), work.stance(),
                CitizenPathSearch.CONSTRUCTION_RADIUS);
        avoidBuilderOwner(occupied, player, work.stance());
        lastCitizenPathTick = uiTick;
        boolean exact = (job.supply() == null || currentWoodSupply(job, survey))
                && StarterWoodSearch.matches(work, job.grove(), settlement.territory(), stock,
                woodTarget(job.supply()), survey::terrain, (stance, destination) ->
                        survey.safeBerth(stance) && !occupied.contains(stance)
                                ? woodBerth(player, settlement, survey, stance, destination, occupied)
                                : StarterWoodSearch.Access.BLOCKED);
        if (!exact) {
            finishWoodWork(job, 0);
            return;
        }
        // Consume before invoking Minecraft callbacks. No save/load replay and no stock credit.
        clearWoodCracks(job);
        wood = null;
        int felled = -1;
        try {
            var receipt = survey.fell(work);
            felled = receipt.logs();
            if (felled > 0 && tool != null && tool.axe().matches(barrel)) {
                barrel.getItem(tool.axe().index()).hurtAndBreak(felled, player.level(), null, ignored -> { });
                barrel.setChanged();
            }
            if (holdWoodDrops(player, receipt.looseLogs())) {
                woodHaul = new WoodHaul(job, receipt.looseLogs(), uiTick + WOOD_SETTLE_TICKS);
                worker.showWorkProp(CitizenEntity.WorkProp.NONE);
                settlementFeedback(player, "wood_felled", felled, work.logCount());
            }
        } catch (RuntimeException failure) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) {
                LOGGER.warn("Starter timber harvest interrupted at {}", work.root(), failure);
            }
        } finally {
            if (woodHaul == null) finishWoodWork(job, felled);
        }
        // The harvest attempt was consumed before the native call. Credit
        // only the confirmed receipt, not swings, expected logs or later hauling.
        if (felled > 0) awardCompletedWork(settlement.id(), job.worker(), CitizenWorkExperience.TIMBER, felled);
    }

    private boolean liveWoodOrder(WoodOrder job) {
        return uiTick < job.expires() && citizens.canWork(job.settlement().id(), job.worker())
                && (job.supply() == null ? liveWoodScope(job.owner(), job.settlement(), job.marker(), job.grove())
                        : liveWoodAuthority(job.owner(), job.settlement(), job.marker()));
    }

    private boolean liveWoodScope(ServerPlayer owner, SettlementRegistry.Settlement settlement,
            BlockPoint marker, Cuboid grove) {
        return liveWoodAuthority(owner, settlement, marker) && selectionBounds(owner).isSomeAnd(grove::equals);
    }

    private boolean liveWoodAuthority(ServerPlayer owner, SettlementRegistry.Settlement settlement, BlockPoint marker) {
        var pos = owner.blockPosition();
        return privateScaffoldOwner(owner) && owner.mayBuild() && !owner.isSpectator()
                && dimension(owner.level()).equals(settlement.dimension())
                && settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                && settlements.markerAt(settlement.dimension(), marker).isSomeAnd(settlement::equals)
                && (foundingMarkerAvailable(owner, marker, true) || foundingMarkerAvailable(owner, marker, false));
    }

    /** Only pre-felling work depends on demand. Already materialized cargo retains its return path. */
    private boolean currentWoodSupply(WoodOrder job, MinecraftStarterWoodSurvey survey) {
        var supply = job.supply();
        var stock = job.work().stock();
        var barrel = survey.barrel(stock);
        if (barrel == null || !survey.stock(stock).isSomeAnd(value -> MinecraftStarterTools.needsStarterLogs(value,
                MinecraftWorkTools.forBlock(barrel, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 1).isSome()))
                || !constructionStocks.andThen(stocks -> stocks.workshop(job.settlement())).isSomeAnd(supply.bench()::equals)
                || !MinecraftStarterWorkshop.installed(job.owner(), job.settlement().territory(), stock, supply.bench())) return false;
        return currentStoneDemand(supply.order(), job.settlement(), (held, quarry) ->
                held.job().stock().equals(stock) && quarry.area().contains(supply.rock())
                        && matchingSupplyRock(held, supply.rock()) && supplyGroveAllowed(held, job.grove()));
    }

    /** Consume at most one continuation after a verified delivery. No replay or speculative stock credit. */
    private void tickWoodRefill() {
        var refill = woodRefill;
        if (refill == null) return;
        if (uiTick >= refill.expires() || !liveWoodScope(refill.owner(), refill.settlement(), refill.marker(), refill.grove())
                || !MinecraftStarterWoodSurvey.dropsEnabled(refill.owner())
                || !constructionStocks.andThen(stocks -> stocks.source(refill.settlement())).isSomeAnd(refill.stock()::equals)) {
            woodRefill = null;
            return;
        }
        if (wood != null || woodHaul != null || starterCraft != null || starterWorkshop != null
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) return;
        var survey = new MinecraftStarterWoodSurvey(refill.owner(), refill.settlement().territory());
        var stock = survey.stock(refill.stock());
        // Consume before dispatch. A failed survey is not an unlimited retry loop.
        woodRefill = null;
        if (!stock.isSomeAnd(value -> StarterWoodSearch.needsRestock(value, MinecraftStarterWoodSurvey.TARGET_LOGS))) return;
        surveyStarterWood(refill.owner(), refill.settlement(), refill.marker(), refill.grove(), true, true);
    }

    private static net.minecraft.world.entity.item.ItemEntity looseLog(ServerPlayer owner, UUID id) {
        return owner.level().getEntityInAnyDimension(id) instanceof net.minecraft.world.entity.item.ItemEntity item
                && item.level() == owner.level() && MinecraftStarterWoodSurvey.singleLog(item) ? item : null;
    }

    private static net.minecraft.world.entity.item.ItemEntity heldWoodLog(ServerPlayer owner, UUID id,
            MinecraftStarterWoodSurvey survey) {
        var item = looseLog(owner, id);
        return item instanceof StarterTimberDrop drop && drop.livingRealms$isHeld() && survey.allowedItem(item)
                ? item : null;
    }

    private static boolean holdWoodDrops(ServerPlayer owner, List<UUID> ids) {
        if (ids.isEmpty() || ids.stream().anyMatch(id ->
                !(looseLog(owner, id) instanceof StarterTimberDrop))) {
            return false;
        }
        for (var id : ids) {
            var item = (StarterTimberDrop) looseLog(owner, id);
            item.livingRealms$hold(true);
        }
        return true;
    }

    private static void releaseWoodDrops(WoodHaul haul) {
        for (var id : haul.looseLogs) {
            if (haul.order.owner().level().getEntityInAnyDimension(id)
                    instanceof StarterTimberDrop drop) {
                drop.livingRealms$hold(false);
            }
        }
    }

    /**
     * The drop remains in the world until pickup, then its actual stack stays
     * in the worker's inventory until vanilla transfers it to the barrel.
     */
    private void tickWoodHaul() {
        var haul = woodHaul;
        if (haul == null) return;
        var job = haul.order;
        var player = job.owner();
        var work = job.work();
        var physical = woodWorker(job);
        if (!liveWoodOrder(job) || physical.isEmpty()) {
            finishWoodHaul(haul, false);
            return;
        }
        var worker = physical.orElseThrow();
        var survey = new MinecraftStarterWoodSurvey(player, job.settlement().territory());
        var stock = constructionStocks.andThen(stocks -> stocks.source(job.settlement())).filter(work.stock()::equals)
                .andThen(survey::stock);
        if (!stock.isSomeAnd(s -> s.freeLogSpace() > 0)) {
            finishWoodHaul(haul, false);
            return;
        }
        if (haul.returning) {
            var position = worker.blockPosition();
            if (worker != haul.carrier || !MinecraftStarterWoodSurvey.oakCargo(worker.workCargo().getItem(0))
                    || !job.settlement().territory().contains(
                            new BlockPoint(position.getX(), position.getY(), position.getZ()))) {
                finishWoodHaul(haul, false);
                return;
            }
            if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())) return;
            var feet = new CitizenPosition.Rest(haul.berth, 0).feet();
            if (!MinecraftCitizenProjection.atFeet(worker, feet)) {
                finishWoodHaul(haul, false);
                return;
            }
            try {
                haul.stored += survey.deposit(work.stock(), haul.berth, worker.workCargo());
            } catch (RuntimeException failure) {
                if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) {
                    LOGGER.warn("Cannot confirm timber transfer at {}", work.stock(), failure);
                }
            }
            if (worker.workCargo().getItem(0).isEmpty()) {
                haul.carrier = null;
                haul.looseOrigin = null;
            }
            finishWoodHaul(haul, haul.stored == haul.looseLogs.size());
            return;
        }
        if (uiTick < haul.settleBy || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())) return;
        var standing = haul.pickup == null ? haul.origin : haul.pickup;
        if (!MinecraftCitizenProjection.atFeet(worker, new CitizenPosition.Rest(standing, 0).feet())
                || !survey.safeBerth(standing)) {
            finishWoodHaul(haul, false);
            return;
        }
        var occupied = occupiedRouteCells(citizens.positionedCitizens(job.settlement().id()), job.worker(),
                standing, CitizenPathSearch.CONSTRUCTION_RADIUS);
        avoidBuilderOwner(occupied, player, standing);
        lastCitizenPathTick = uiTick;
        if (haul.pickup == null) {
            planWoodPickup(haul, worker, survey, occupied);
            return;
        }
        var candidate = heldWoodLog(player, haul.reservedDrop, survey);
        if (candidate == null || !candidate.onGround() || candidate.distanceToSqr(worker) > WOOD_REACH_SQUARED
                || (haul.carrier != null && haul.carrier != worker)
                || (haul.carrier == null && !worker.workCargo().getItem(0).isEmpty())) {
            finishWoodHaul(haul, false);
            return;
        }
        // Pick up everything within reach at this stance. Walk to other drops before unloading.
        if (!worker.prepareWorkCargo()) {
            finishWoodHaul(haul, false);
            return;
        }
        for (var id : haul.looseLogs) {
            var nearby = heldWoodLog(player, id, survey);
            if (nearby == null || !nearby.onGround() || nearby.distanceToSqr(worker) > WOOD_REACH_SQUARED) continue;
            var origin = nearby.position();
            if (net.minecraft.world.level.block.entity.HopperBlockEntity.addItem(worker.workCargo(), nearby)) {
                if (haul.looseOrigin == null) haul.looseOrigin = origin;
                haul.carrier = worker;
            }
        }
        if (haul.carrier == null) {
            finishWoodHaul(haul, false);
            return;
        }
        worker.showWorkItem(worker.workCargo().getItem(0));
        haul.origin = standing;
        haul.pickup = null;
        haul.reservedDrop = null;
        if (worker.workCargo().getItem(0).getCount() == haul.looseLogs.size()) {
            returnWoodBatch(haul, worker, survey, occupied);
        }
    }

    /** Survey current terrain, not a saved list of felled trees. A planting job holds only its live target. */
    private void tickGroveMaintenance(MinecraftServer server) {
        if (uiTick % GROVE_MAINTENANCE_INTERVAL != GROVE_MAINTENANCE_PHASE
                || grovePlant != null || wood != null || woodHaul != null
                || citizens == null || settlements == null || citizens.isDirty() || settlements.isDirty()
                || lastCitizenPathTick == uiTick || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY
                || server.getPlayerList().getPlayers().size() != 1) return;
        var player = server.getPlayerList().getPlayers().getFirst();
        if (!privateScaffoldOwner(player) || !player.mayBuild() || player.isSpectator()) return;
        var pos = player.blockPosition();
        var settlement = settlements.at(dimension(player.level()), new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                .filter(value -> value.founder().equals(player.getUUID())).toOptional().orElse(null);
        if (settlement == null) return;
        var members = settlements.ownedPolityMembers(player.getUUID());
        for (var member : members) {
            if (!member.id().equals(settlement.id())
                    || !foundingMarkerAvailable(player, member.anchor(), members.getFirst().id().equals(settlement.id()))) continue;
            var stock = constructionStocks.andThen(stocks -> stocks.source(settlement)).toOptional().orElse(null);
            var grove = constructionStocks.andThen(stocks -> stocks.grove(settlement)).toOptional().orElse(null);
            if (stock == null || grove == null || !groveLandUseAllowed(settlement, member.anchor(), stock, grove)) return;
            try {
                startGrovePlant(player, settlement, member.anchor(), stock, grove);
            } catch (RuntimeException error) {
                if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot dispatch grove planting", error);
            }
            return;
        }
    }

    private void startGrovePlant(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker,
            BlockPoint stock, Cuboid grove) {
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var seed = MinecraftStarterReplant.reserve(survey.barrel(stock)).orElse(null);
        if (seed == null) return;
        var roots = StarterWoodSearch.roots(grove, groveSurveySweep++);
        if (roots.isEmpty()) return;
        var memory = activeWorldBudget.reserve(WOOD_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return;
        try {
            var residents = citizens.positionedCitizens(settlement.id());
            int attempts = 0;
            lastCitizenPathTick = uiTick;
            for (var root : roots) {
                if (!MinecraftStarterReplant.rootAvailable(root, grove, survey::terrain) || !supplyRockClear(player, root)) continue;
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var stance = new BlockPoint(root.x() + side.getStepX(), root.y(), root.z() + side.getStepZ());
                    var site = new MinecraftStarterReplant.Site(root, stance);
                    if (!survey.safeBerth(stance)) continue;
                    for (var depotSide : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                        var berth = new BlockPoint(stock.x() + depotSide.getStepX(), stance.y(), stock.z() + depotSide.getStepZ());
                        if (!StarterWoodSearch.stockAdjacent(berth, stock) || !survey.safeBerth(berth)) continue;
                        if (++attempts > MAX_WOOD_ROUTE_CHECKS) return;
                        var choice = CitizenWorkDispatch.inspectLandingForTrade(settlement.id(), settlement.territory(),
                                berth, citizens.day(), residents, worker -> busyForWork(worker)
                                        || activeCitizenSteps.containsKey(worker)
                                        || !(player.level().getEntityInAnyDimension(worker) instanceof CitizenEntity),
                                CitizenSkills.Trade.WOODWORKER);
                        if (choice.isErr()) continue;
                        var assigned = choice.ok().toOptional().orElseThrow();
                        var start = assigned.route().expected();
                        if (start.equals(root)) continue;
                        var occupied = occupiedRouteCells(residents, assigned.citizen(), start, CitizenPathSearch.CONSTRUCTION_RADIUS);
                        avoidBuilderOwner(occupied, player, start);
                        occupied.add(root);
                        if (occupied.contains(stance) || occupied.contains(berth)) continue;
                        var approach = findWoodTravel(player, settlement, start, berth, occupied);
                        if (approach.isErr() || !workshopFirstStep(player, settlement, marker, assigned.citizen(),
                                start, approach.ok().toOptional().orElseThrow())
                                || findWoodTravel(player, settlement, berth, stance, occupied).isErr()) continue;
                        if (!start.equals(berth) && enqueueCitizenRoute(player, settlement, marker, assigned.citizen(),
                                assigned.route(), false) == 0) continue;
                        grovePlant = new GrovePlantOrder(player, settlement, marker, grove, stock, site, berth,
                                assigned.citizen(), seed, uiTick + CRAFT_TIMEOUT_TICKS, admitted.value());
                        groveFetchingSeed = true;
                        stopCitizenRestVisual(player, assigned.citizen());
                        return;
                    }
                }
            }
        } finally {
            if (grovePlant == null) admitted.value().close();
        }
    }

    private void tickGrovePlant() {
        var job = grovePlant;
        if (job == null) return;
        var player = job.owner();
        var settlement = job.settlement();
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        if (uiTick >= job.expires() || !liveWoodAuthority(player, settlement, job.marker())
                || !citizens.canWork(settlement.id(), job.worker())
                || !groveLandUseAllowed(settlement, job.marker(), job.stock(), job.grove())
                || !MinecraftStarterReplant.site(job.site(), job.grove(), survey::terrain)
                || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker)
                || worker.level() != player.level() || !worker.isAlive() || !worker.belongsToProjection(settlement.id())) {
            finishGrovePlant(job);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick) return;
        var position = groveFetchingSeed ? job.berth() : job.site().stance();
        var rest = new CitizenPosition.Rest(position, 0);
        if (!survey.safeBerth(position) || !citizens.matchesRest(settlement.id(), job.worker(), rest)
                || !MinecraftCitizenProjection.atFeet(worker, rest.feet())) {
            finishGrovePlant(job);
            return;
        }
        try {
            if (groveFetchingSeed) {
                var barrel = survey.barrel(job.stock());
                if (!StarterWoodSearch.stockAdjacent(position, job.stock()) || !worker.prepareWorkCargo()
                        || !MinecraftStarterReplant.pickup(barrel, job.seed(), worker.workCargo())) {
                    finishGrovePlant(job);
                    return;
                }
                groveFetchingSeed = false;
                worker.showWorkItem(worker.workCargo().getItem(0));
                if (!position.equals(job.site().stance()) && enqueueCitizenRoute(player, settlement, job.marker(),
                        job.worker(), CitizenRouteTask.start(position, job.site().stance()), false) == 0) finishGrovePlant(job);
                return;
            }
            if (supplyRockClear(player, job.site().root()) && MinecraftStarterReplant.carried(worker.workCargo())) {
                worker.animateWorkStroke();
                MinecraftStarterReplant.plant(player, job.site(), worker.workCargo());
            }
            finishGrovePlant(job);
        } catch (RuntimeException error) {
            try {
                if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot confirm grove planting", error);
            } finally {
                if (grovePlant == job) finishGrovePlant(job);
            }
        }
    }

    private void finishGrovePlant(GrovePlantOrder job) {
        grovePlant = null;
        groveFetchingSeed = false;
        try {
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            if (job.owner().level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker) {
                worker.showWorkProp(CitizenEntity.WorkProp.NONE);
                worker.releaseEmptyWorkCargo();
            }
            // Unspent cargo returns via existing recovery.
        } finally {
            job.memory().close();
        }
    }

    private void returnWoodBatch(WoodHaul haul, CitizenEntity worker, MinecraftStarterWoodSurvey survey,
            Set<BlockPoint> occupied) {
        var job = haul.order;
        var standing = haul.origin;
        if (haul.carrier != worker || woodBerth(job.owner(), job.settlement(), survey, standing,
                    job.work().stock(), occupied, berth -> haul.berth = berth) != StarterWoodSearch.Access.REACHABLE
                || (!standing.equals(haul.berth) && enqueueCitizenRoute(job.owner(), job.settlement(), job.marker(),
                        job.worker(), CitizenRouteTask.start(standing, haul.berth), false) == 0)) {
            finishWoodHaul(haul, false);
            return;
        }
        haul.returning = true;
        settlementFeedback(job.owner(), "wood_carry_started");
    }

    private void planWoodPickup(WoodHaul haul, CitizenEntity worker, MinecraftStarterWoodSurvey survey,
            Set<BlockPoint> occupied) {
        var job = haul.order;
        var start = haul.origin;
        var root = job.work().root();
        var center = new net.minecraft.world.phys.Vec3(root.x() + .5, root.y(), root.z() + .5);
        var settled = haul.looseLogs.stream().map(id -> heldWoodLog(job.owner(), id, survey))
                .filter(java.util.Objects::nonNull).filter(net.minecraft.world.entity.Entity::onGround)
                .filter(item -> item.distanceToSqr(center) <= WOOD_FALL_RADIUS_SQUARED)
                .sorted(java.util.Comparator.<net.minecraft.world.entity.item.ItemEntity>comparingDouble(
                        item -> item.distanceToSqr(worker)).thenComparing(net.minecraft.world.entity.Entity::getUUID))
                .toList();
        for (var item : settled) {
            var position = item.position();
            for (var pickup : StarterWoodSearch.pickupStances(start, position.x(), position.y(), position.z(),
                    WOOD_REACH_SQUARED)) {
                if (!survey.safeBerth(pickup) || occupied.contains(pickup)
                        || (!pickup.equals(start) && findWoodTravel(job.owner(), job.settlement(), start, pickup, occupied).isErr())
                        || woodBerth(job.owner(), job.settlement(), survey, pickup, job.work().stock(), occupied)
                                != StarterWoodSearch.Access.REACHABLE) continue;
                if (!pickup.equals(start) && enqueueCitizenRoute(job.owner(), job.settlement(), job.marker(), job.worker(),
                        CitizenRouteTask.start(start, pickup), false) == 0) continue;
                haul.pickup = pickup;
                haul.reservedDrop = item.getUUID();
                return;
            }
        }
        if (haul.carrier == worker) returnWoodBatch(haul, worker, survey, occupied);
        else finishWoodHaul(haul, false);
    }

    /** Return a cancelled cargo stack exactly once, at its verified original drop, not at the resident's feet. */
    private static void releaseCarriedWood(WoodHaul haul) {
        if (haul.carrier == null || haul.looseOrigin == null
                || !(haul.carrier.level() instanceof ServerLevel world)) return;
        var inventory = haul.carrier.workCargo();
        var item = inventory.getItem(0);
        if (!MinecraftStarterWoodSurvey.oakCargo(item)) return;
        MinecraftWorkCargo.release(inventory, world, haul.looseOrigin);
    }

    private void finishWoodHaul(WoodHaul haul, boolean arrived) {
        woodHaul = null;
        var job = haul.order;
        try {
            woodWorker(job).ifPresent(worker -> {
                worker.showWorkProp(CitizenEntity.WorkProp.NONE);
                worker.releaseEmptyWorkCargo();
            });
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            releaseCarriedWood(haul);
            if (haul.carrier != null) haul.carrier.releaseEmptyWorkCargo();
            releaseWoodDrops(haul);
            if (arrived && haul.stored == job.work().logCount() && !job.followup()
                    && liveWoodScope(job.owner(), job.settlement(), job.marker(), job.grove())) {
                constructionStocks.inspect(registry -> {
                    if (registry.source(job.settlement()).isSomeAnd(job.work().stock()::equals)
                            && registry.assignGrove(job.settlement(), job.grove()) == MinecraftConstructionStocks.Change.ASSIGNED) {
                        registry.queueSave(activeServer);
                    }
                });
                woodRefill = new WoodRefill(job.owner(), job.settlement(), job.marker(), job.grove(),
                        job.work().stock(), uiTick + 200);
            }
            if (currentUiPlayer(job.owner())) settlementFeedback(job.owner(),
                    arrived ? "wood_carry_arrived" : "wood_carry_stopped", haul.stored, haul.looseLogs.size());
        } finally {
            job.memory().close();
        }
    }

    private void clearWoodCracks(WoodOrder job) {
        if (woodStrikeWorld == null) return;
        var root = job.work().root();
        woodStrikeWorld.destroyBlockProgress(woodStrikeEntity, new BlockPos(root.x(), root.y(), root.z()), -1);
        woodStrikeWorld = null;
    }

    private void finishWoodWork(WoodOrder job, int felled) {
        woodFetchingTool = false;
        clearWoodCracks(job);
        wood = null;
        try {
            woodWorker(job).ifPresent(worker -> worker.showWorkProp(CitizenEntity.WorkProp.NONE));
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            if (currentUiPlayer(job.owner())) {
                if (felled < 0) settlementFeedback(job.owner(), "wood_interrupted");
                else if (felled == 0) settlementFeedback(job.owner(), "wood_stopped");
                else settlementFeedback(job.owner(), "wood_felled", felled, job.work().logCount());
            }
        } finally {
            job.memory().close();
        }
    }

    private int startStarterCraft(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, String expected) {
        if (!privateScaffoldOwner(player) || wood != null || woodHaul != null || starterCraft != null
                || starterWorkshop != null || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) {
            return settlementFeedback(player, "craft_unavailable");
        }
        var stock = constructionStocks.andThen(stocks -> stocks.source(settlement))
                .filter(point -> SettlementDialog.stockArgument(point).equals(expected)).toOptional();
        if (stock.isEmpty()) return settlementFeedback(player, "craft_stock");
        var source = stock.orElseThrow();
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(source);
        if (barrel == null) return settlementFeedback(player, "craft_stock");
        var plan = MinecraftStarterCraft.plan(player.level(), barrel);
        if (plan.isEmpty()) return settlementFeedback(player, "craft_material");
        var memory = activeWorldBudget.reserve(CRAFT_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return settlementFeedback(player, "busy");
        try {
            var residents = citizens.positionedCitizens(settlement.id());
            lastCitizenPathTick = uiTick;
            for (int dy : new int[]{0, 1, -1}) {
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var berth = new BlockPoint(source.x() + side.getStepX(), source.y() + dy, source.z() + side.getStepZ());
                    if (!survey.safeBerth(berth)) continue;
                    var offer = CitizenWorkDispatch.selectForTrade(settlement.id(), settlement.territory(), berth,
                            citizens.day(), residents, worker -> busyForWork(worker) || activeCitizenSteps.containsKey(worker)
                                    || !(player.level().getEntityInAnyDimension(worker) instanceof CitizenEntity), CitizenSkills.Trade.CRAFTER)
                            .ok().toOptional();
                    if (offer.isEmpty()) continue;
                    var selected = offer.orElseThrow();
                    var start = selected.route().expected();
                    var occupied = occupiedRouteCells(residents, selected.citizen(), start, CitizenPathSearch.CONSTRUCTION_RADIUS);
                    avoidBuilderOwner(occupied, player, start);
                    if (occupied.contains(berth)
                            || findWoodTravel(player, settlement, start, berth, occupied).isErr()
                            || enqueueCitizenRoute(player, settlement, marker, selected.citizen(), selected.route(), false) == 0) continue;
                    starterCraft = new StarterCraftOrder(player, settlement, marker, source, berth, selected.citizen(),
                            plan.orElseThrow(), uiTick + CRAFT_TIMEOUT_TICKS, admitted.value());
                    craftFinishedAt = 0;
                    return settlementFeedback(player, "craft_started");
                }
            }
            return settlementFeedback(player, "craft_unavailable");
        } finally {
            if (starterCraft == null) admitted.value().close();
        }
    }

    private static String workshopMessage(WorkshopTask task, String reason) {
        return switch (task) {
            case INSTALL -> "workshop_";
            case WOODEN_PICKAXE -> "pickaxe_";
            case STONE_PICKAXE -> "stone_pickaxe_";
            case MINE_STONE -> "stone_order_";
            case BREAD -> "bread_";
        } + reason;
    }

    private int startStarterWorkshop(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint selected, WorkshopTask task) {
        return startStarterWorkshop(player, settlement, marker, selected, task, null);
    }

    private int startStarterWorkshop(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint selected, WorkshopTask task, UUID supplyOrder) {
        return startStarterWorkshop(player, settlement, marker, selected, task, supplyOrder, false);
    }

    private int startStarterWorkshop(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, BlockPoint selected, WorkshopTask task, UUID supplyOrder, boolean automaticTool) {
        if (!privateScaffoldOwner(player) || !player.mayBuild() || player.isSpectator()
                || wood != null || woodHaul != null || starterCraft != null || starterWorkshop != null
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) {
            return workshopFeedback(player, supplyOrder, "workshop_unavailable");
        }
        boolean install = task == WorkshopTask.INSTALL;
        if (install && selected.y() >= (long) player.level().getMinY() + player.level().getHeight() - 1) {
            return workshopFeedback(player, supplyOrder, "workshop_select");
        }
        var target = install ? new BlockPoint(selected.x(), selected.y() + 1, selected.z()) : selected;
        var stock = task == WorkshopTask.BREAD ? foodProductionStock(player, settlement, marker)
                : constructionStocks.andThen(stocks -> stocks.source(settlement)).toOptional().orElse(null);
        if (stock == null) return workshopFeedback(player, supplyOrder,
                task == WorkshopTask.BREAD ? "bread_supply" : "craft_stock");
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        var barrel = survey.barrel(stock);
        if (barrel == null) return workshopFeedback(player, supplyOrder, "craft_stock");
        if (task == WorkshopTask.BREAD) {
            var supply = supplyRegion(settlement.id());
            if (supply == null || !supply.matches(settlement, marker) || !supply.bounds().contains(stock)) {
                return workshopFeedback(player, supplyOrder, "bread_supply");
            }
        }
        if (automaticTool && (task != WorkshopTask.WOODEN_PICKAXE || !MinecraftStarterTools.needsStarterPickaxe(barrel))) return 0;

        var markedRock = task == WorkshopTask.MINE_STONE
                ? MinecraftStarterStone.visibleRock(player, settlement.territory(), stock, target) : null;
        var validSite = switch (task) {
            case INSTALL -> MinecraftStarterWorkshop.siteAvailable(player, settlement.territory(), stock, target);
            case WOODEN_PICKAXE, STONE_PICKAXE, BREAD -> MinecraftStarterWorkshop.installed(player, settlement.territory(), stock, target);
            case MINE_STONE -> MinecraftStarterWoodSurvey.dropsEnabled(player)
                    && markedRock != null;
        };
        if (!validSite) return workshopFeedback(player, supplyOrder, workshopMessage(task, "select"));
        var memory = activeWorldBudget.reserve(install ? CRAFT_RETAINED_BYTES : WORKSHOP_TOOL_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return workshopFeedback(player, supplyOrder, "busy");
        try {

            Option<WorkshopStock> materials = switch (task) {
                case INSTALL -> MinecraftStarterWorkshop.reserve(barrel).map(WorkbenchMaterial::new);
                case WOODEN_PICKAXE, STONE_PICKAXE -> {
                    var tier = task == WorkshopTask.STONE_PICKAXE ? MinecraftStarterTools.Tier.STONE
                            : MinecraftStarterTools.Tier.WOODEN;
                    yield MinecraftStarterTools.vanilla(player.level(), tier)
                            .andThen(output -> MinecraftStarterTools.plan(barrel, output, tier)).map(PickaxeMaterials::new);
                }
                case BREAD -> MinecraftStarterBread.vanilla(player.level())
                        .flatMap(output -> MinecraftStarterBread.plan(barrel, output))
                        .<Option<WorkshopStock>>map(plan -> some(new BreadMaterials(plan))).orElseGet(() -> none());
                case MINE_STONE -> MinecraftStarterStone.reserve(barrel, markedRock)
                        .map(StoneMaterials::new);
            };
            if (materials.isNone()) return workshopFeedback(player, supplyOrder, install ? "workshop_missing" : workshopMessage(task, "material"));
            var residents = citizens.positionedCitizens(settlement.id());
            lastCitizenPathTick = uiTick;
            int attempts = 0;
            for (int dy : new int[]{0, 1, -1}) {
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var berth = new BlockPoint(stock.x() + side.getStepX(), stock.y() + dy, stock.z() + side.getStepZ());
                    if (berth.equals(target) || !survey.safeBerth(berth)) continue;
                    var offer = CitizenWorkDispatch.selectForTrade(settlement.id(), settlement.territory(), berth,
                            citizens.day(), residents, worker -> busyForWork(worker) || activeCitizenSteps.containsKey(worker)
                                    || !(player.level().getEntityInAnyDimension(worker) instanceof CitizenEntity), task == WorkshopTask.MINE_STONE ? CitizenSkills.Trade.MINER : CitizenSkills.Trade.CRAFTER)
                            .ok().toOptional();
                    if (offer.isEmpty()) continue;
                    var chosen = offer.orElseThrow();
                    var start = chosen.route().expected();
                    var occupied = occupiedRouteCells(residents, chosen.citizen(), start, CitizenPathSearch.CONSTRUCTION_RADIUS);
                    avoidBuilderOwner(occupied, player, start);
                    if (start.equals(target)) continue;
                    occupied.add(target); // Also admit a way out after the target becomes solid.
                    var approach = findWoodTravel(player, settlement, start, berth, occupied).ok().toOptional();
                    if (approach.isEmpty() || !workshopFirstStep(player, settlement, marker, chosen.citizen(),
                            start, approach.orElseThrow())) continue;
                    for (var face : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                        var stance = new BlockPoint(target.x() + face.getStepX(), target.y(), target.z() + face.getStepZ());
                        if (!survey.safeBerth(stance) || occupied.contains(stance)) continue;
                        if (++attempts > MAX_WOOD_ROUTE_CHECKS) return workshopFeedback(player, supplyOrder, "workshop_route");
                        if (findWoodTravel(player, settlement, berth, stance, occupied).isErr()
                                || findWoodTravel(player, settlement, stance, berth, occupied).isErr()
                                || enqueueCitizenRoute(player, settlement, marker, chosen.citizen(), chosen.route(), false) == 0) continue;
                        starterWorkshop = new StarterWorkshopOrder(player, settlement, marker, stock, target, berth, stance,
                                chosen.citizen(), materials.toOptional().orElseThrow(), uiTick + CRAFT_TIMEOUT_TICKS, admitted.value(), supplyOrder, automaticTool);
                        workshopPhase = WorkshopPhase.TO_STOCK;
                        workshopPlaceAt = 0;
                        workshopStoneSwings = 0;
                        if (supplyOrder == null && !bakeryDispatch) settlementFeedback(player, workshopMessage(task, "started"));
                        return 1;
                    }
                }
            }
            return workshopFeedback(player, supplyOrder, "workshop_route");
        } finally {
            if (starterWorkshop == null) admitted.value().close();
        }
    }

    private int configureBakery(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker,
            String expectedBench, String expectedStock, int target) {
        if (!privateScaffoldOwner(player) || !(supplyRegions instanceof Some<MinecraftSupplyRegions>(var registry)))
            return settlementFeedback(player, "workshop_unavailable");
        var region = registry.get(settlement.id());
        if (region == null || !region.matches(settlement, marker)) return settlementFeedback(player, "bread_supply");
        if (target == 0) {
            if (!registry.configureBakery(settlement, marker, java.util.Optional.empty())) return settlementFeedback(player, "bread_supply");
        } else {
            var stock = foodProductionStock(player, settlement, marker);
            var bench = selectionBounds(player).filter(bounds -> bounds.min().equals(bounds.max())
                    && SettlementDialog.trailArgument(bounds).equals(expectedBench)).toOptional().orElse(null);
            if (stock == null || bench == null || !SettlementDialog.stockArgument(stock).equals(expectedStock)
                    || !region.bounds().contains(stock)
                    || !MinecraftStarterWorkshop.installed(player, settlement.territory(), stock, bench.min()))
                return settlementFeedback(player, "bread_select");
            var policy = new MinecraftSupplyRegions.Bakery(new BlockPos(stock.x(), stock.y(), stock.z()),
                    new BlockPos(bench.min().x(), bench.min().y(), bench.min().z()), target);
            if (!registry.configureBakery(settlement, marker, java.util.Optional.of(policy)))
                return settlementFeedback(player, "bakery_invalid");
        }
        registry.queueSave(activeServer);
        if (bakeryJob != null && starterWorkshop != null && starterWorkshop.settlement().id().equals(settlement.id()))
            finishStarterWorkshop(starterWorkshop, false);
        return showDevelopment(player, settlement, marker);
    }

    /** Stagger bakery work away from the farm scheduler; no world scan or synthetic crafting. */
    private void tickBakery(MinecraftServer server) {
        if (uiTick % 100 != 50 || starterWorkshop != null || citizens == null || settlements == null
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || server.getPlayerList().getPlayers().size() != 1) return;
        var player = server.getPlayerList().getPlayers().getFirst();
        if (!privateScaffoldOwner(player) || !player.mayBuild() || player.isSpectator()) return;
        var pos = player.blockPosition();
        var settlement = settlements.at(dimension(player.level()), new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                .filter(value -> value.founder().equals(player.getUUID())).toOptional().orElse(null);
        if (settlement == null) return;
        var region = supplyRegion(settlement.id());
        if (region == null || !region.matches(settlement, region.anchor()) || region.bakery().isEmpty()
                || !foundingMarkerAvailable(player, region.anchor(), region.capital())) return;
        var policy = region.bakery().orElseThrow();
        if (!policy.usesStock(foodProductionStock(player, settlement, region.anchor()))
                || !MinecraftStarterWorkshop.installed(player, settlement.territory(), policy.source(), policy.workplace())) return;
        var stock = new MinecraftStarterWoodSurvey(player, settlement.territory()).barrel(policy.source());
        if (!MinecraftStarterBread.needsRestock(stock, policy.target())) return;
        bakeryDispatch = true;
        try {
            startStarterWorkshop(player, settlement, region.anchor(), policy.workplace(), WorkshopTask.BREAD);
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) LOGGER.warn("Cannot dispatch bakery work", error);
        } finally {
            bakeryDispatch = false;
            bakeryJob = starterWorkshop != null ? policy : null;
        }
    }

    private boolean bakeryCurrent(StarterWorkshopOrder job) {
        if (bakeryJob == null) return true;
        var region = supplyRegion(job.settlement().id());
        return region != null && region.matches(job.settlement(), job.marker())
                && region.bakery().filter(bakeryJob::equals).isPresent()
                && bakeryJob.source().equals(job.stock()) && bakeryJob.workplace().equals(job.target());
    }

    private boolean breadSupplyCurrent(SettlementRegistry.Settlement settlement, BlockPoint marker, BlockPoint stock) {
        var supply = supplyRegion(settlement.id());
        return supply != null && supply.matches(settlement, marker) && supply.bounds().contains(stock);
    }

    private int workshopFeedback(ServerPlayer player, UUID supplyOrder, String message) {
        return supplyOrder == null && !bakeryDispatch ? settlementFeedback(player, message) : 0;
    }

    /** The logical path alone cannot prove a native swept move out of the selected resident's pose. */
    private boolean workshopFirstStep(ServerPlayer player, SettlementRegistry.Settlement settlement,
            BlockPoint marker, UUID worker, BlockPoint start, CitizenPathSearch.Route route) {
        if (route.distance() == 0) return true;
        var adapter = citizenProjectionAdapter(player, settlement, marker);
        return CitizenStepMotion.between(start, route.next()).ok().isSomeAnd(motion ->
                adapter.movable(worker, settlement.id(), motion, 0) != null);
    }

    private boolean supplyWorkshopTargetCurrent(StarterWorkshopOrder job, StarterSupplyQuarry quarry) {
        if (job.materials() instanceof StoneMaterials) return quarry.area().contains(job.target());
        return job.automaticTool() && job.materials() instanceof PickaxeMaterials
                && constructionStocks.andThen(stocks -> stocks.workshop(job.settlement()))
                        .isSomeAnd(job.target()::equals);
    }

    /** Fresh demand at the actual craft boundary, not the earlier route admission. */
    private boolean supplyPickaxeDemandCurrent(StarterWorkshopOrder job) {
        if (job.supplyOrder() == null) return true; // Explicitly authorized bootstrap.
        return currentStoneDemand(job.supplyOrder(), job.settlement(),
                (held, quarry) -> supplyWorkshopTargetCurrent(job, quarry));
    }

    private boolean currentStoneDemand(UUID order, SettlementRegistry.Settlement settlement,
            java.util.function.BiPredicate<HeldShelter, StarterSupplyQuarry> targetCurrent) {
        var held = stagedShelters.get(settlement.id());
        var run = build;
        if (run != null && order.equals(run.job) && run.quarry != null
                && held != null && held.phase() == BuilderPhase.BUILDING_HOME
                && held.job().token().equals(run.job) && run.ordinal < run.count
                && currentShelterJob(held, activeServer) && currentSupplyQuarry(held.job(), run.quarry)
                && targetCurrent.test(held, run.quarry)) {
            var available = inspectStarterStock(held.player(), held.job().settlement(), held.job().stock(),
                    run.selection.approval().requirements()).map(PlacementMaterialAvailability.Line::available);
            return ConstructionSupplyDemand.reconcile(run.supplyScope, run.count - run.ordinal,
                    available, 0, run.supply).ok().isSomeAnd(plan -> plan.dispatch() > 0);
        }
        var reserve = starterReserve;
        if (!starterReserveCurrent(reserve) || !order.equals(reserve.finished().job().token())
                || !reserve.finished().job().settlement().equals(settlement)
                || !targetCurrent.test(reserve.finished(), reserve.quarry())) return false;
        var finished = reserve.finished();
        return inspectStarterStock(finished.player(), finished.job().settlement(), finished.job().stock(),
                finished.selection().orElseThrow().approval().requirements())
                .isSomeAnd(stock -> stock.available() < reserve.reserve());
    }

    private void tickStarterWorkshop() {
        var job = starterWorkshop;
        if (job == null) return;
        // Only a returning miner already carries the physical output. A pickaxe
        // is not crafted until arrival at the depot; it still needs authority.
        if (job.supplyOrder() != null && (workshopPhase != WorkshopPhase.RETURNING || job.automaticTool())) {
            var held = stagedShelters.get(job.settlement().id());
            boolean current = build != null && job.supplyOrder().equals(build.job) && build.quarry != null
                    && held != null && held.job().token().equals(build.job)
                    && currentSupplyQuarry(held.job(), build.quarry)
                    && supplyWorkshopTargetCurrent(job, build.quarry);
            boolean reserve = starterReserveCurrent(starterReserve)
                    && job.supplyOrder().equals(starterReserve.finished().job().token())
                    && supplyWorkshopTargetCurrent(job, starterReserve.quarry());
            if (!current && !reserve) {
                finishStarterWorkshop(job, false);
                return;
            }
        }
        var player = job.owner();
        var settlement = job.settlement();
        var pos = player.blockPosition();
        if (!citizens.canWork(settlement.id(), job.worker()) || uiTick >= job.expires() || !privateScaffoldOwner(player) || player.isSpectator() || !player.mayBuild()
                || !dimension(player.level()).equals(settlement.dimension())
                || !settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                || !settlements.markerAt(settlement.dimension(), job.marker()).isSomeAnd(settlement::equals)
                || !(foundingMarkerAvailable(player, job.marker(), true) || foundingMarkerAvailable(player, job.marker(), false))
                || !(job.materials() instanceof BreadMaterials
                        ? job.stock().equals(foodProductionStock(player, settlement, job.marker()))
                        : constructionStocks.andThen(stocks -> stocks.source(settlement)).isSomeAnd(job.stock()::equals))
                || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker)
                || worker.level() != player.level() || !worker.isAlive() || !worker.belongsToProjection(settlement.id())) {
            finishStarterWorkshop(job, false);
            return;
        }
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        if (workshopStoneCarrier != null && (!(job.materials() instanceof StoneMaterials mined)
                || workshopStoneCarrier != worker
                || !MinecraftWorkCargo.ordinary(worker.workCargo().getItem(0), mined.order().drop(), 1))) {
            finishStarterWorkshop(job, false);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick) return;
        var barrel = survey.barrel(job.stock());
        var standing = workshopPhase == WorkshopPhase.TO_SITE ? job.stance() : job.berth();
        var residents = citizens.positionedCitizens(settlement.id());
        var valid = switch (job.materials()) {
            case WorkbenchMaterial material -> MinecraftStarterWorkshop.stillInStock(barrel, material.slot())
                    && MinecraftStarterWorkshop.siteAvailable(player, settlement.territory(), job.stock(), job.target());
            case PickaxeMaterials material -> MinecraftStarterTools.current(barrel, material.plan())
                    && (!job.automaticTool() || MinecraftStarterTools.needsStarterPickaxe(barrel))
                    && MinecraftStarterWorkshop.installed(player, settlement.territory(), job.stock(), job.target());
            case BreadMaterials material -> bakeryCurrent(job)
                    && breadSupplyCurrent(settlement, job.marker(), job.stock())
                    && MinecraftStarterWorkshop.installed(player, settlement.territory(), job.stock(), job.target())
                    && (workshopPhase == WorkshopPhase.RETURNING
                            || bakeryJob == null || MinecraftStarterBread.needsRestock(barrel, bakeryJob.target()))
                    && switch (workshopPhase) {
                        case TO_STOCK -> worker.workCargo().getItem(0).isEmpty()
                                && MinecraftStarterBread.current(barrel, material.plan());
                        case TO_SITE -> MinecraftStarterBread.ingredients(worker.workCargo());
                        case RETURNING -> MinecraftStarterBread.product(worker.workCargo())
                                && MinecraftWorkCargo.room(barrel, worker.workCargo().getItem(0));
                    };
            case StoneMaterials material -> workshopPhase == WorkshopPhase.RETURNING ? workshopStoneCarrier == worker
                    : MinecraftStarterWoodSurvey.dropsEnabled(player) && MinecraftStarterStone.current(barrel, material.order())
                    && material.order().target().equals(
                            MinecraftStarterStone.visibleRock(player, settlement.territory(), job.stock(), job.target()));
        };
        if (!valid
                || !survey.safeBerth(standing) || !MinecraftCitizenProjection.atFeet(worker, new CitizenPosition.Rest(standing, 0).feet())
                || residents.stream().noneMatch(row -> row.identity().citizen().equals(job.worker())
                        && row.position().isSomeAnd(standing::equals))) {
            finishStarterWorkshop(job, false);
            return;
        }
        var occupied = occupiedRouteCells(residents, job.worker(), standing, CitizenPathSearch.CONSTRUCTION_RADIUS);
        avoidBuilderOwner(occupied, player, standing);
        occupied.add(job.target());
        lastCitizenPathTick = uiTick;
        if (findWoodTravel(player, settlement, job.stance(), job.berth(), occupied).isErr()) {
            finishStarterWorkshop(job, false);
            return;
        }
        if (workshopPhase == WorkshopPhase.TO_STOCK) {
            if (findWoodTravel(player, settlement, job.berth(), job.stance(), occupied).isErr()
                    || enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                            CitizenRouteTask.start(job.berth(), job.stance()), false) == 0) {
                finishStarterWorkshop(job, false);
                return;
            }
            workshopPhase = WorkshopPhase.TO_SITE;
            if (job.materials() instanceof StoneMaterials mined) {
                worker.showWorkItem(mined.order().pick().expected());
                return;
            }
            if (job.materials() instanceof BreadMaterials bread) {
                if (!worker.prepareWorkCargo()
                        || !MinecraftStarterBread.pickup(player.level(), barrel, bread.plan(), worker.workCargo())) {
                    finishStarterWorkshop(job, false);
                    return;
                }
                worker.showWorkItem(worker.workCargo().getItem(0));
                return;
            }
            worker.showWorkProp(switch (job.materials()) {
                case WorkbenchMaterial ignored -> CitizenEntity.WorkProp.CRAFTING_TABLE;
                case PickaxeMaterials material -> material.plan().tier() == MinecraftStarterTools.Tier.STONE
                        ? CitizenEntity.WorkProp.BUILD_BLOCK : CitizenEntity.WorkProp.OAK_PLANKS;
                case StoneMaterials ignored -> throw new IllegalStateException("mining uses the selected stock item");
                case BreadMaterials ignored -> throw new IllegalStateException("bread uses the selected ingredient");
            });
            return;
        }
        if (workshopPhase == WorkshopPhase.TO_SITE && job.materials() instanceof StoneMaterials stone) {
            tickWorkshopStone(job, stone, worker, barrel);
            return;
        }
        if (workshopPhase == WorkshopPhase.TO_SITE && workshopPlaceAt == 0) {
            worker.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                    new net.minecraft.world.phys.Vec3(job.target().x() + .5, job.target().y() + .5, job.target().z() + .5));
            worker.animateWorkStroke();
            long baseWork = job.materials() instanceof WorkbenchMaterial ? WORKSHOP_PLACE_TICKS : WORKSHOP_TOOL_TICKS;
            workshopPlaceAt = uiTick + skilledWorkTicks(job.settlement().id(), job.worker(), CitizenSkills.Trade.CRAFTER, baseWork, 4);
            return;
        }
        if (uiTick < workshopPlaceAt) return;
        if (workshopPhase == WorkshopPhase.TO_SITE && job.materials() instanceof PickaxeMaterials material) {
            if (enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                    CitizenRouteTask.start(job.stance(), job.berth()), false) == 0) {
                finishStarterWorkshop(job, false);
                return;
            }
            workshopPhase = WorkshopPhase.RETURNING;
            worker.showWorkProp(material.plan().tier() == MinecraftStarterTools.Tier.STONE
                    ? CitizenEntity.WorkProp.STONE_PICKAXE : CitizenEntity.WorkProp.WOODEN_PICKAXE);
            return;
        }
        if (workshopPhase == WorkshopPhase.TO_SITE && job.materials() instanceof BreadMaterials) {
            if (enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                    CitizenRouteTask.start(job.stance(), job.berth()), false) == 0) {
                finishStarterWorkshop(job, false);
                return;
            }
            if (!MinecraftStarterBread.craft(player.level(), worker.workCargo())) {
                finishStarterWorkshop(job, false);
                return;
            }
            workshopPhase = WorkshopPhase.RETURNING;
            worker.showWorkItem(worker.workCargo().getItem(0));
            return;
        }
        starterWorkshop = null; // Spend the one attempt before invoking the native path.
        boolean placed = false;
        try {
            placed = switch (job.materials()) {
                case WorkbenchMaterial material -> MinecraftStarterWorkshop.place(player, settlement.territory(), job.stock(),
                        job.target(), barrel, material.slot());
                case PickaxeMaterials material -> barrel != null
                        && (!job.automaticTool() || MinecraftStarterTools.automaticPlanCurrent(
                                barrel, material.plan(), supplyPickaxeDemandCurrent(job)))
                        && MinecraftStarterTools.apply(player.level(), barrel, material.plan());
                case BreadMaterials ignored -> MinecraftStarterBread.deliver(barrel, worker.workCargo());
                case StoneMaterials material -> workshopStoneCarrier == worker
                        && MinecraftStarterStone.deposit(barrel, worker.workCargo(), material.order().drop());
            };
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) {
                LOGGER.warn("Cannot confirm starter workshop task at {}", job.target(), error);
            }
        } finally {
            finishStarterWorkshop(job, placed);
        }
        if (placed) {
            // A confirmed player-authorized installation or manual tool order
            // designates the bench for future demand-driven replenishment.
            if (job.materials() instanceof WorkbenchMaterial
                    || (job.materials() instanceof PickaxeMaterials && !job.automaticTool())) {
                constructionStocks.inspect(registry -> {
                    if (registry.assignWorkshop(settlement, job.target()) == MinecraftConstructionStocks.Change.ASSIGNED) {
                        registry.queueSave(activeServer);
                    }
                });
            }
            if (job.materials() instanceof WorkbenchMaterial) {
                starterToolFollowup = new StarterToolFollowup(player, settlement, job.marker(), job.stock(),
                        job.target(), uiTick + 200);
            }
            var work = job.materials() instanceof StoneMaterials
                    ? CitizenWorkExperience.STONE : CitizenWorkExperience.CRAFT;
            awardCompletedWork(settlement.id(), job.worker(), work, 1);
        }
    }

    /** A newly installed bench authorizes one tool preparation, not recurring inventory consumption. */
    private void tickStarterToolFollowup() {
        var request = starterToolFollowup;
        if (request == null) return;
        var owner = request.owner();
        var settlement = request.settlement();
        var pos = owner.blockPosition();
        if (uiTick >= request.expires() || !privateScaffoldOwner(owner) || !owner.mayBuild() || owner.isSpectator()
                || !dimension(owner.level()).equals(settlement.dimension())
                || !settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                || !settlements.markerAt(settlement.dimension(), request.marker()).isSomeAnd(settlement::equals)
                || !(foundingMarkerAvailable(owner, request.marker(), true) || foundingMarkerAvailable(owner, request.marker(), false))
                || !constructionStocks.andThen(stocks -> stocks.source(settlement)).isSomeAnd(request.stock()::equals)
                || !MinecraftStarterWorkshop.installed(owner, settlement.territory(), request.stock(), request.bench())) {
            starterToolFollowup = null;
            return;
        }
        if (wood != null || woodHaul != null || starterCraft != null || starterWorkshop != null
                || citizens.isDirty() || settlements.isDirty() || lastCitizenPathTick == uiTick
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) return;
        starterToolFollowup = null;
        var barrel = new MinecraftStarterWoodSurvey(owner, settlement.territory()).barrel(request.stock());
        if (!MinecraftStarterTools.needsStarterPickaxe(barrel)) return;
        startStarterWorkshop(owner, settlement, request.marker(), request.bench(), WorkshopTask.WOODEN_PICKAXE, null, true);
    }

    private void tickWorkshopStone(StarterWorkshopOrder job, StoneMaterials stone, CitizenEntity worker,
            net.minecraft.world.level.block.entity.BarrelBlockEntity barrel) {
        if (uiTick < workshopPlaceAt) return;
        var target = job.target();
        var pos = new BlockPos(target.x(), target.y(), target.z());
        var world = job.owner().level();
        if (workshopStoneSwings < STONE_SWINGS) {
            worker.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                    net.minecraft.world.phys.Vec3.atCenterOf(pos));
            worker.animateWorkStroke();
            workshopStoneWorld = world;
            workshopStoneBreaker = worker.getId();
            world.destroyBlockProgress(workshopStoneBreaker, pos, ++workshopStoneSwings * 9 / STONE_SWINGS);
            var sound = net.minecraft.world.level.block.SoundType.STONE;
            world.playSound(null, pos, sound.getHitSound(), net.minecraft.sounds.SoundSource.BLOCKS,
                    sound.getVolume() * .28F, sound.getPitch());
            workshopPlaceAt = uiTick + skilledWorkTicks(job.settlement().id(), job.worker(), CitizenSkills.Trade.MINER, STONE_SWING_TICKS, 5);
            return;
        }
        boolean mined;
        try {
            if (!worker.workCargo().getItem(0).isEmpty() || !worker.prepareWorkCargo()) {
                finishStarterWorkshop(job, false);
                return;
            }
            // Retain the worker before the foreign block and tool callbacks.
            workshopStoneCarrier = worker;
            mined = (job.supplyOrder() == null || supplyRockClear(job.owner(), job.target()))
                    && MinecraftStarterStone.mine(job.owner(), job.settlement().territory(),
                    job.stock(), target, barrel, stone.order(), worker);
        } catch (RuntimeException error) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) {
                LOGGER.warn("Cannot confirm starter stone mining at {}", target, error);
            }
            finishStarterWorkshop(job, false);
            return;
        }
        clearStoneCracks(job);
        if (!mined
                || enqueueCitizenRoute(job.owner(), job.settlement(), job.marker(), job.worker(),
                        CitizenRouteTask.start(job.stance(), job.berth()), false) == 0) {
            finishStarterWorkshop(job, false);
            return;
        }
        workshopPhase = WorkshopPhase.RETURNING;
        worker.showWorkItem(worker.workCargo().getItem(0));
    }

    private void clearStoneCracks(StarterWorkshopOrder job) {
        if (workshopStoneWorld == null) return;
        var target = job.target();
        workshopStoneWorld.destroyBlockProgress(workshopStoneBreaker,
                new BlockPos(target.x(), target.y(), target.z()), -1);
        workshopStoneWorld = null;
    }

    private void clearStoneEffects(StarterWorkshopOrder job) {
        clearStoneCracks(job);
        var carrier = workshopStoneCarrier;
        workshopStoneCarrier = null;
        if (carrier != null && carrier.level() instanceof ServerLevel world
                && job.materials() instanceof StoneMaterials mined
                && MinecraftWorkCargo.ordinary(carrier.workCargo().getItem(0), mined.order().drop(), 1)) {
            var site = job.target();
            MinecraftWorkCargo.release(carrier.workCargo(), world,
                    new net.minecraft.world.phys.Vec3(site.x() + .5, site.y() + .4, site.z() + .5));
        }
    }

    private void finishStarterWorkshop(StarterWorkshopOrder job, boolean placed) {
        starterWorkshop = null;
        workshopPhase = null;
        boolean automaticBakery = bakeryJob != null;
        bakeryJob = null;
        try {
            clearStoneEffects(job);
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            if (job.owner().level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker) {
                worker.showWorkProp(CitizenEntity.WorkProp.NONE);
                worker.releaseEmptyWorkCargo();
            }
            if (!automaticBakery && job.supplyOrder() == null && currentUiPlayer(job.owner())) {
                var task = switch (job.materials()) {
                    case WorkbenchMaterial ignored -> WorkshopTask.INSTALL;
                    case PickaxeMaterials material -> material.plan().tier() == MinecraftStarterTools.Tier.STONE
                            ? WorkshopTask.STONE_PICKAXE : WorkshopTask.WOODEN_PICKAXE;
                    case StoneMaterials ignored -> WorkshopTask.MINE_STONE;
                    case BreadMaterials ignored -> WorkshopTask.BREAD;
                };
                settlementFeedback(job.owner(), workshopMessage(task, placed ? "done" : "stopped"));
            }
        } finally {
            job.memory().close();
        }
    }

    private void tickStarterCraft() {
        var job = starterCraft;
        if (job == null) return;
        var player = job.owner();
        var settlement = job.settlement();
        var pos = player.blockPosition();
        if (!citizens.canWork(settlement.id(), job.worker()) || uiTick >= job.expires() || !privateScaffoldOwner(player) || player.isSpectator() || !player.mayBuild()
                || !dimension(player.level()).equals(settlement.dimension())
                || !settlement.territory().contains(new BlockPoint(pos.getX(), pos.getY(), pos.getZ()))
                || !settlements.markerAt(settlement.dimension(), job.marker()).isSomeAnd(settlement::equals)
                || !(foundingMarkerAvailable(player, job.marker(), true) || foundingMarkerAvailable(player, job.marker(), false))
                || !constructionStocks.andThen(stocks -> stocks.source(settlement)).isSomeAnd(job.stock()::equals)
                || !(player.level().getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker)
                || worker.level() != player.level() || !worker.isAlive() || !worker.belongsToProjection(settlement.id())) {
            finishStarterCraft(job, false);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty()) return;
        var survey = new MinecraftStarterWoodSurvey(player, settlement.territory());
        if (!survey.safeBerth(job.berth()) || !StarterWoodSearch.stockAdjacent(job.berth(), job.stock())
                || !MinecraftCitizenProjection.atFeet(worker, new CitizenPosition.Rest(job.berth(), 0).feet())) {
            finishStarterCraft(job, false);
            return;
        }
        if (craftFinishedAt == 0) {
            var point = job.stock();
            worker.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                    new net.minecraft.world.phys.Vec3(point.x() + .5, point.y() + .75, point.z() + .5));
            craftFinishedAt = uiTick + skilledWorkTicks(job.settlement().id(), job.worker(), CitizenSkills.Trade.CRAFTER, CRAFT_WORK_TICKS, 4);
            return;
        }
        if (uiTick < craftFinishedAt) return;
        var barrel = survey.barrel(job.stock());
        boolean crafted = false;
        starterCraft = null; // No repeat after the single native inventory replacement.
        try {
            crafted = barrel != null && MinecraftStarterCraft.apply(player.level(), barrel, job.plan());
        } catch (RuntimeException failure) {
            if (diagnostics.allow(DiagnosticRateLimit.Source.SUPPLY)) {
                LOGGER.warn("Cannot confirm starter crafting at {}", job.stock(), failure);
            }
        } finally {
            finishStarterCraft(job, crafted);
        }
        if (crafted) awardCompletedWork(settlement.id(), job.worker(), CitizenWorkExperience.CRAFT, 1);
    }

    private void finishStarterCraft(StarterCraftOrder job, boolean crafted) {
        starterCraft = null;
        try {
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            if (currentUiPlayer(job.owner())) settlementFeedback(job.owner(), crafted ? "craft_done" : "craft_cancelled");
        } finally {
            job.memory().close();
        }
    }

    /** Assign one bounded player-approved public works order, without borrowing physical inventory. */
    private int assignTrail(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint marker, Cuboid strip) {
        if (!privateScaffoldOwner(player)) return settlementFeedback(player, "trail_private");
        if (trail != null || lastCitizenPathTick == uiTick || settlements.isDirty() || citizens.isDirty()
                || activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY) {
            return settlementFeedback(player, "busy");
        }
        var memory = activeWorldBudget.reserve(TRAIL_RETAINED_BYTES);
        if (!(memory instanceof Ok<MemoryReservation, ?> admitted)) return settlementFeedback(player, "busy");
        try {
            var surface = new MinecraftTrailSurface(player, settlement.territory());
            var residents = citizens.positionedCitizens(settlement.id());
            for (var lane : TrailStrip.lanes(strip, settlement.territory())) {
                var tiles = new ArrayList<TrailTile>(TrailStrip.MAX_TILES);
                for (var work : lane) {
                    var before = surface.workable(work);
                    if (before == null) break;
                    tiles.add(new TrailTile(work, before));
                }
                if (tiles.size() != lane.size()) continue;
                // Start from whichever end has a reachable free resident.
                for (var ordered : List.of(tiles, tiles.reversed())) {
                    var goal = ordered.getFirst().work().stance();
                    var assignment = CitizenWorkDispatch.selectForTrade(settlement.id(), settlement.territory(), goal,
                            citizens.day(), residents, worker -> busyForWork(worker) || activeCitizenSteps.containsKey(worker)
                                    || !(player.level().getEntityInAnyDimension(worker) instanceof CitizenEntity), CitizenSkills.Trade.BUILDER)
                            .ok().toOptional();
                    if (assignment.isEmpty()) continue;
                    var selected = assignment.orElseThrow();
                    var state = residents.stream().filter(row -> row.identity().citizen().equals(selected.citizen()))
                            .findFirst().orElseThrow();
                    var occupied = occupiedRouteCells(residents, selected.citizen(), selected.route().expected());
                    avoidBuilderOwner(occupied, player, selected.route().expected());
                    lastCitizenPathTick = uiTick;
                    if (findCitizenRoute(player, settlement, marker, state, goal, occupied).isErr()) continue;
                    if (enqueueCitizenRoute(player, settlement, marker, selected.citizen(), selected.route(), false) == 0) continue;
                    trail = new TrailOrder(player, settlement, marker, selected.citizen(), List.copyOf(ordered),
                            uiTick + TRAIL_TIMEOUT_TICKS, admitted.value());
                    trailOrdinal = 0;
                    trailStrikeAt = 0;
                    trailWorker(trail).ifPresent(worker -> worker.showWorkProp(CitizenEntity.WorkProp.SHOVEL));
                    return settlementFeedback(player, "trail_started", tiles.size());
                }
            }
            return settlementFeedback(player, "trail_no_work");
        } finally {
            if (trail == null) admitted.value().close();
        }
    }

    private java.util.Optional<CitizenEntity> trailWorker(TrailOrder job) {
        var world = job.owner().level();
        return world.getEntityInAnyDimension(job.worker()) instanceof CitizenEntity worker && worker.level() == world
                && worker.isAlive() && worker.belongsToProjection(job.settlement().id())
                ? java.util.Optional.of(worker) : java.util.Optional.empty();
    }

    /** Motion remains owned by the shared citizen route. Only this tick owns the stroke and tile change. */
    private void tickTrailWork() {
        var job = trail;
        if (job == null) return;
        var player = job.owner();
        var settlement = job.settlement();
        var ownerCell = player.blockPosition();
        var entity = trailWorker(job);
        if (!citizens.canWork(settlement.id(), job.worker()) || uiTick >= job.expires() || !privateScaffoldOwner(player) || !player.mayBuild() || player.isSpectator()
                || !dimension(player.level()).equals(settlement.dimension())
                || !settlement.territory().contains(new BlockPoint(ownerCell.getX(), ownerCell.getY(), ownerCell.getZ()))
                || !settlements.markerAt(settlement.dimension(), job.marker()).isSomeAnd(settlement::equals)
                || !(foundingMarkerAvailable(player, job.marker(), true) || foundingMarkerAvailable(player, job.marker(), false))
                || entity.isEmpty()) {
            finishTrail(job, false);
            return;
        }
        if (activeCitizenRoutes.containsKey(job.worker()) || activeCitizenSteps.containsKey(job.worker())
                || citizens.isDirty() || settlements.isDirty()) return;
        var tile = job.tiles().get(trailOrdinal);
        var worker = entity.orElseThrow();
        var expectedFeet = new CitizenPosition.Rest(tile.work().stance(), 0);
        var surface = new MinecraftTrailSurface(player, settlement.territory());
        if (!MinecraftCitizenProjection.atFeet(worker, expectedFeet.feet()) || surface.workable(tile.work()) != tile.before()) {
            finishTrail(job, false);
            return;
        }
        if (trailStrikeAt == 0) {
            var ground = tile.work().soil();
            worker.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                    new net.minecraft.world.phys.Vec3(ground.x() + .5, ground.y() + 1, ground.z() + .5));
            worker.animateWorkStroke();
            trailStrikeAt = uiTick + skilledWorkTicks(job.settlement().id(), job.worker(), CitizenSkills.Trade.BUILDER, SHOVEL_STRIKE_TICKS, 3);
            return;
        }
        if (uiTick < trailStrikeAt) return;
        if (!surface.flatten(tile.work(), tile.before(), worker)) {
            finishTrail(job, false);
            return;
        }
        trailOrdinal++;
        trailStrikeAt = 0;
        if (trailOrdinal == job.tiles().size()) {
            finishTrail(job, true);
            return;
        }
        var next = job.tiles().get(trailOrdinal).work().stance();
        if (activeCitizenRoutes.size() >= CitizenMotionReservations.CAPACITY
                || enqueueCitizenRoute(player, settlement, job.marker(), job.worker(),
                        CitizenRouteTask.start(tile.work().stance(), next), false) == 0) finishTrail(job, false);
    }

    private void finishTrail(TrailOrder job, boolean completed) {
        if (trail != job) return;
        trail = null;
        try {
            trailWorker(job).ifPresent(worker -> worker.showWorkProp(CitizenEntity.WorkProp.NONE));
            var route = activeCitizenRoutes.get(job.worker());
            if (route != null && route.player() == job.owner() && activeCitizenRoutes.remove(job.worker(), route)) {
                cancelCitizenRouteStep(activeServer, job.worker());
            }
            if (currentUiPlayer(job.owner())) {
                settlementFeedback(job.owner(), completed ? "trail_done" : "trail_stopped",
                        trailOrdinal, job.tiles().size());
            }
        } finally {
            job.memory().close();
        }
        if (completed) awardCompletedWork(job.settlement().id(), job.worker(),
                CitizenWorkExperience.TRAIL, job.tiles().size());
    }

    private Option<ShelterMaterialRequirements> starterShelterRequirements(ShelterPlan plan) {
        return StarterShelterBlueprint.materialize(plan).ok().andThen(model -> ShelterMaterialRequirements
                .resolve(model, MinecraftPlacementMaterials::resolve,
                        activeWorldBudget.child(SHELTER_PREVIEW_BUDGET)).ok());
    }

    private Option<BlockPoint> singleSelectedStock(ServerPlayer player, SettlementRegistry.Settlement settlement) {
        return selectionBounds(player).filter(bounds -> bounds.min().equals(bounds.max())
                && settlement.territory().contains(bounds.min())).map(Cuboid::min);
    }

    /** Read one selected or remembered block, never a region or another player's inventory. */
    private int previewStarterStock(ServerPlayer player, SettlementRegistry.Settlement settlement) {
        var selected = selectionBounds(player).filter(bounds -> bounds.min().equals(bounds.max())).map(Cuboid::min);
        return selected.orElse(() -> constructionStocks.andThen(stock -> stock.source(settlement)))
                .match(source -> reportStarterStock(player, settlement, source, false),
                        () -> settlementFeedback(player, "shelter_barrel_selection"));
    }

    private int assignStarterStock(ServerPlayer player, SettlementRegistry.Settlement settlement, String expected) {
        return singleSelectedStock(player, settlement)
                .filter(source -> SettlementDialog.stockArgument(source).equals(expected))
                .match(source -> reportStarterStock(player, settlement, source, true),
                        () -> settlementFeedback(player, "shelter_stock_stale"));
    }

    private Option<PlacementMaterialAvailability.Line> inspectStarterStock(ServerPlayer player,
            SettlementRegistry.Settlement settlement, BlockPoint source, ShelterMaterialRequirements requirements) {
        var probe = new MinecraftShelterPlacementProbe(player.level(), player, settlement.territory(),
                step -> false, source::equals);
        return probe.inspectBarrel(requirements, source, activeWorldBudget.child(SHELTER_PREVIEW_BUDGET)).ok()
                .filter(lines -> lines.size() == 1 && lines.getFirst().item().equals(StarterShelterBlueprint.MATERIAL))
                .map(List::getFirst);
    }

    private int reportStarterStock(ServerPlayer player, SettlementRegistry.Settlement settlement, BlockPoint source,
            boolean designate) {
        if (!settlement.territory().contains(source)) {
            return settlementFeedback(player, "shelter_barrel_outside");
        }
        var requirements = starterShelterRequirements(StarterShelterBlueprint.reference());
        if (requirements.isNone()) return settlementFeedback(player, "shelter_barrel_cost_unknown");
        var stock = inspectStarterStock(player, settlement, source, requirements.toOptional().orElseThrow());
        if (!(stock instanceof Some<PlacementMaterialAvailability.Line>(var line))) {
            return settlementFeedback(player, "shelter_barrel_unavailable");
        }
        if (designate) {
            if (!(constructionStocks instanceof Some<MinecraftConstructionStocks>(var registry))) {
                return settlementFeedback(player, "shelter_stock_unavailable");
            }
            switch (registry.assign(settlement, source)) {
                case REFUSED -> { return settlementFeedback(player, "shelter_stock_unavailable"); }
                case ASSIGNED -> registry.queueSave(activeServer);
                case SAME -> { }
            }
            settlementFeedback(player, "shelter_stock_assigned", source.x(), source.y(), source.z());
        }
        settlementFeedback(player, "shelter_barrel_stock", source.x(), source.y(), source.z(),
                Items.COBBLESTONE.getDefaultInstance().getHoverName(), line.required(), line.available(), line.missing());
        return 1;
    }

    /** Personal inventory checklist only: no container reads, reservations or transfers. */
    private boolean showPersonalShelterSupplies(ServerPlayer player, ShelterPlan plan) {
        var requirements = starterShelterRequirements(plan);
        if (requirements.isNone()) return false;
        var demand = requirements.toOptional().orElseThrow().demand();
        if (demand.size() != 1 || !demand.getFirst().item().equals(StarterShelterBlueprint.MATERIAL)) return false;
        int available = 0;
        for (var stack : player.getInventory().getNonEquipmentItems()) {
            if (stack.is(Items.COBBLESTONE) && !stack.isEmpty() && stack.getComponentsPatch().isEmpty()) {
                available += stack.getCount();
            }
        }
        int required = demand.getFirst().count();
        settlementFeedback(player, "shelter_personal_supplies", Items.COBBLESTONE.getDefaultInstance().getHoverName(),
                required, available, Math.max(0, required - available));
        return true;
    }

    private static ShelterSiteSearch.Observation shelterSiteCell(ServerPlayer player, BlockPoint cell) {
        return shelterSiteCell(player, cell, false);
    }

    private static ShelterSiteSearch.Observation shelterSiteCell(ServerPlayer player, BlockPoint cell, boolean terrainPreview) {
        var level = player.level();
        var position = new BlockPos(cell.x(), cell.y(), cell.z());
        if (cell.y() < level.getMinY() || (long) cell.y() >= (long) level.getMinY() + level.getHeight()
                || !level.getWorldBorder().isWithinBounds(position) || !level.mayInteract(player, position)) {
            return ShelterSiteSearch.Observation.BLOCKED;
        }
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(cell.x(), CHUNK_BLOCKS),
                Math.floorDiv(cell.z(), CHUNK_BLOCKS));
        if (chunk == null) return ShelterSiteSearch.Observation.UNAVAILABLE;
        var state = chunk.getBlockState(position);
        if (!state.getFluidState().isEmpty()) return ShelterSiteSearch.Observation.BLOCKED;
        if (MinecraftCitizenSpawnProbe.isClear(state.getBlock())) return ShelterSiteSearch.Observation.CLEAR;
        if (terrainPreview && MinecraftVanillaHomeSite.excavatable(state)) {
            return ShelterSiteSearch.Observation.CLEARABLE;
        }
        return MinecraftCitizenSpawnProbe.isSupport(state.getBlock())
                ? ShelterSiteSearch.Observation.SUPPORT : ShelterSiteSearch.Observation.BLOCKED;
    }

    /** Navigation is a new authenticated read, never a cached or client-selected foreign roster. */
    private int openSettlementPage(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        if (!isAvailable() || settlements == null || citizens == null
                || !activeServer.isSameThread() || !currentUiPlayer(player) || player.isSpectator()) {
            return settlementFeedback(player, "unavailable");
        }
        if (!uiIngress.admit(player.getUUID())) {
            return settlementFeedback(player, "busy");
        }
        UUID id;
        try {
            id = UUID.fromString(StringArgumentType.getString(context, TARGET_ID));
        } catch (IllegalArgumentException invalid) {
            return settlementFeedback(player, "marker_access_denied");
        }
        int page = IntegerArgumentType.getInteger(context, PAGE_ARGUMENT);
        var position = player.blockPosition();
        var world = dimension(player.level());
        return settlements.at(world, new BlockPoint(position.getX(), position.getY(), position.getZ()))
                .filter(value -> value.id().equals(id) && value.founder().equals(player.getUUID()))
                .match(value -> {
                    var members = settlements.ownedPolityMembers(player.getUUID());
                    for (var member : members) {
                        if (member.id().equals(id)) {
                            var anchor = member.anchor();
                            var marker = new BlockPos(anchor.x(), anchor.y(), anchor.z());
                            var chunk = player.level().getChunkSource().getChunkNow(Math.floorDiv(anchor.x(), CHUNK_BLOCKS),
                                    Math.floorDiv(anchor.z(), CHUNK_BLOCKS));
                            if (chunk == null || !player.level().mayInteract(player, marker)) {
                                break;
                            }
                            boolean capital = members.getFirst().id().equals(id);
                            if (!FoundingBlocks.isMarkerKind(chunk.getBlockState(marker).getBlock(), capital)) {
                                break;
                            }
                            return settlements.inspectMarker(world, anchor, player.getUUID(), capital).match(view -> {
                                showSettlement(player, view, anchor, page);
                                return 1;
                            }, () -> settlementFeedback(player, "marker_access_denied"));
                        }
                    }
                    return settlementFeedback(player, "marker_access_denied");
                }, () -> settlementFeedback(player, "marker_access_denied"));
    }

    private int beginMarkerPickup(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        UUID id;
        try {
            id = UUID.fromString(StringArgumentType.getString(context, TARGET_ID));
        } catch (IllegalArgumentException invalid) {
            return settlementFeedback(player, "marker_access_denied");
        }
        var expected = new Revision(LongArgumentType.getLong(context, TARGET_REVISION));
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!value.id().equals(id) || !value.revision().equals(expected)
                    || !withinPickupReach(player, anchor)) {
                return settlementFeedback(player, "pickup_stale");
            }
            if (!pendingMarkerPickups.containsKey(player.getUUID())
                    && pendingMarkerPickups.size() >= MAX_SELECTIONS) {
                return settlementFeedback(player, "busy");
            }
            var members = settlements.ownedPolityMembers(player.getUUID());
            boolean capital = members.getFirst().id().equals(id);
            var pending = new PendingMarkerPickup(player, UUID.randomUUID(), id, expected,
                    value.dimension(), anchor, capital, uiTick + PICKUP_CONFIRM_TICKS);
            pendingMarkerPickups.put(player.getUUID(), pending);
            SettlementDialog.confirmPickup(player, COMMAND, pending.token());
            return 1;
        });
    }

    private int finishMarkerPickup(CommandContext<CommandSourceStack> context, boolean confirm)
            throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        if (!isAvailable() || !currentUiPlayer(player) || !activeServer.isSameThread()) {
            return settlementFeedback(player, "unavailable");
        }
        var pending = pendingMarkerPickups.get(player.getUUID());
        if (pending == null || pending.player() != player || uiTick >= pending.expires()
                || !pending.token().toString().equals(StringArgumentType.getString(context, TARGET_ID))) {
            return settlementFeedback(player, "pickup_stale");
        }
        pendingMarkerPickups.remove(player.getUUID());
        if (!confirm) {
            return 1;
        }
        return withOwnedFoundingMarker(player, (value, anchor) -> {
            if (!value.id().equals(pending.settlement()) || !value.revision().equals(pending.revision())
                    || !value.dimension().equals(pending.dimension()) || !anchor.equals(pending.anchor())
                    || !withinPickupReach(player, anchor) || !foundingMarkerAvailable(player, anchor, pending.capital())) {
                return settlementFeedback(player, "pickup_stale");
            }
            var inventory = player.getInventory();
            int slot = inventory.getFreeSlot();
            if (slot < 0) {
                return settlementFeedback(player, "pickup_inventory_full");
            }
            var level = player.level();
            var pos = new BlockPos(anchor.x(), anchor.y(), anchor.z());
            var block = level.getBlockState(pos).getBlock();
            var item = new ItemStack(block.asItem());
            // No vanilla drops. The archived settlement and its citizens are deliberately unchanged.
            if (!level.removeBlock(pos, false)) {
                return settlementFeedback(player, "pickup_stale");
            }
            inventory.setItem(slot, item);
            inventory.setChanged();
            player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "pickup_done"));
            return 1;
        });
    }

    private static boolean withinPickupReach(ServerPlayer player, BlockPoint anchor) {
        return player.distanceToSqr(anchor.x() + 0.5, anchor.y() + 0.5, anchor.z() + 0.5) <= PICKUP_REACH_SQUARED;
    }

    private record NameEditTarget(UUID id, Revision revision) {}

    private LiteralArgumentBuilder<CommandSourceStack> nameEditCommand(String literal, SettlementRegistry.NameTarget target) {
        return Commands.literal(literal).then(Commands.argument(TARGET_ID, StringArgumentType.word())
                .then(Commands.argument(TARGET_REVISION, LongArgumentType.longArg(0))
                        .then(Commands.argument(NAME_ARGUMENT, StringArgumentType.greedyString())
                                .executes(context -> applyNameEdit(context, target)))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> autosaveNameCommand(
            String literal, SettlementRegistry.NameTarget target) {
        return Commands.literal(literal).then(Commands.argument(TARGET_ID, StringArgumentType.word())
                .then(Commands.argument(TARGET_REVISION, LongArgumentType.longArg(0))
                        .then(Commands.argument(AUTOSAVE_REQUEST, StringArgumentType.word())
                                .then(Commands.argument(NAME_ARGUMENT, StringArgumentType.greedyString())
                                        .executes(context -> applyAutosaveName(context, target))))));
    }

    private int applyAutosaveName(CommandContext<CommandSourceStack> context, SettlementRegistry.NameTarget target)
            throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        UUID request;
        UUID id;
        try {
            request = UUID.fromString(StringArgumentType.getString(context, AUTOSAVE_REQUEST));
            id = UUID.fromString(StringArgumentType.getString(context, TARGET_ID));
        } catch (IllegalArgumentException invalid) {
            return 0;
        }
        var expected = new NameEditTarget(id, new Revision(LongArgumentType.getLong(context, TARGET_REVISION)));
        return renameSettlement(player, target, StringArgumentType.getString(context, NAME_ARGUMENT), some(expected),
                (result, revision) -> SettlementDialog.nameReceipt(player, request, result, revision));
    }

    private int applyNameEdit(CommandContext<CommandSourceStack> context, SettlementRegistry.NameTarget target)
            throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        UUID id;
        try {
            id = UUID.fromString(StringArgumentType.getString(context, TARGET_ID));
        } catch (IllegalArgumentException invalid) {
            return settlementFeedback(player, "name_target_changed");
        }
        var expected = new NameEditTarget(id, new Revision(LongArgumentType.getLong(context, TARGET_REVISION)));
        return renameSettlement(player, target, StringArgumentType.getString(context, NAME_ARGUMENT), some(expected));
    }

    private int renameSettlement(ServerPlayer player, SettlementRegistry.NameTarget target, String name,
            Option<NameEditTarget> expected) {
        return renameSettlement(player, target, name, expected, null);
    }

    private int renameSettlement(ServerPlayer player, SettlementRegistry.NameTarget target, String name,
            Option<NameEditTarget> expected, java.util.function.ObjLongConsumer<String> receipt) {
        if (!isAvailable() || settlements == null || !activeServer.isSameThread()
                || !currentUiPlayer(player) || player.isSpectator()) {
            return nameFeedback(player, receipt, "unavailable");
        }
        if (!uiIngress.admit(player.getUUID())) {
            return nameFeedback(player, receipt, "busy");
        }
        var position = player.blockPosition();
        return settlements.at(dimension(player.level()), new BlockPoint(position.getX(), position.getY(), position.getZ()))
                .match(value -> {
                    if (expected.isSomeAnd(snapshot -> !snapshot.id().equals(value.id()))) {
                        return nameFeedback(player, receipt, "name_target_changed");
                    }
                    var revision = expected.map(NameEditTarget::revision).unwrapOr(value.revision());
                    return settlements.rename(player.getUUID(), value.id(), revision, target, name).match(updated -> {
                        requestSave();
                        if (receipt == null) {
                            player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "name_changed", name));
                        } else {
                            long current = settlements.at(dimension(player.level()), new BlockPoint(position.getX(), position.getY(), position.getZ()))
                                    .map(found -> found.revision().value())
                                    .unwrapOr(revision.value());
                            receipt.accept("saved", current);
                        }
                        return 1;
                    }, error -> error == SettlementRegistry.NameFailure.STALE_REVISION
                            ? nameFeedback(player, receipt, "name_target_changed")
                            : nameFeedback(player, receipt, "name_rejected", error.toString()));
                }, () -> nameFeedback(player, receipt, "unavailable"));
    }

    private static int nameFeedback(ServerPlayer player, java.util.function.ObjLongConsumer<String> receipt,
            String failure, Object... args) {
        if (receipt == null) return settlementFeedback(player, failure, args);
        receipt.accept(failure, -1);
        return 0;
    }

    /** Owner-only lookup; no inventory permission or world protection is implied. */
    private int inspectSettlement(ServerPlayer player) {
        if (settlements == null || citizens == null || !currentUiPlayer(player) || !activeServer.isSameThread()) {
            return settlementFeedback(player, "unavailable");
        }
        if (!uiIngress.admit(player.getUUID())) {
            return settlementFeedback(player, "busy");
        }
        var position = player.blockPosition();
        return settlements.at(dimension(player.level()), new BlockPoint(position.getX(), position.getY(), position.getZ()))
                .filter(value -> value.founder().equals(player.getUUID()))
                .match(value -> reportSettlement(player, value), () -> settlementFeedback(player, "unavailable"));
    }

    private int reportSettlement(ServerPlayer player, SettlementRegistry.Settlement value) {
        player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "here",
                value.id().toString(), value.revision().value(),
                value.territory().min().toString(), value.territory().max().toString()));
        player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + "population", citizens.countFor(value.id())));
        return 1;
    }

    private static int settlementFeedback(ServerPlayer player, String suffix, Object... args) {
        player.sendSystemMessage(Component.translatable(SETTLEMENT_MESSAGE + suffix, args));
        return 0;
    }

    private boolean storageScope(ServerPlayer player) {
        return isAvailable() && currentUiPlayer(player) && RealmWandItem.holdingWand(player)
                && mode(player) == RealmWandMode.VIEW;
    }

    private boolean storageAuthorized(ServerPlayer player, SpatialZone expected) {
        return storageScope(player) && currentEditTarget(player).isSomeAnd(expected::equals);
    }

    /** Explicit diagnostic only; ownership of a zone does not grant inventory rights. */
    int beginStorageDiscovery(ServerPlayer player) {
        if (!storageScope(player)) {
            return storageFeedback(player, "storage_unavailable");
        }
        if (activeStorageSurvey != null) {
            return storageFeedback(player, "storage_busy");
        }
        if (!(currentEditTarget(player) instanceof Some<SpatialZone>(var zone))) {
            return storageFeedback(player, "storage_unavailable");
        }
        return StorageDiscoverySession.create(zone, activeWorldBudget.child(StorageDiscoverySession.RESERVED_BYTES))
                .match(discovery -> {
                    activeStorageSurvey = new ActiveStorageSurvey(player, discovery);
                    completedStorageSurvey = null;
                    player.sendSystemMessage(Component.translatable("message.livingrealms.realm.storage_started",
                            discovery.progress().total()));
                    return 1;
                }, error -> storageFeedback(player, "storage_rejected", error.toString()));
    }

    int cancelStorageDiscovery(ServerPlayer player) {
        if (!currentUiPlayer(player) || activeStorageSurvey == null
                || activeStorageSurvey.player() != player) {
            return storageFeedback(player, "storage_unavailable");
        }
        retireStorageDiscovery();
        player.sendSystemMessage(Component.translatable("message.livingrealms.realm.storage_cancelled"));
        return 1;
    }

    Option<StorageDiscoverySession.Completed> completedStorageDiscovery(ServerPlayer player) {
        var completed = completedStorageSurvey;
        if (completed == null || completed.player() != player) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        if (!storageAuthorized(player, completed.discovery().zone())) {
            completedStorageSurvey = null;
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(completed.discovery());
    }

    private void retireStorageDiscovery() {
        var active = activeStorageSurvey;
        activeStorageSurvey = null;
        active.discovery().close();
    }

    private void tickStorageSurvey() {
        if (completedStorageSurvey != null && !storageAuthorized(completedStorageSurvey.player(),
                completedStorageSurvey.discovery().zone())) {
            completedStorageSurvey = null;
        }
        var active = activeStorageSurvey;
        if (active == null) {
            return;
        }
        var player = active.player();
        if (!storageScope(player)) {
            retireStorageDiscovery();
            return;
        }
        try {
            var progress = active.discovery().advance(StorageDiscovery.MAX_READS,
                    zone -> storageAuthorized(player, zone), new MinecraftStorageDiscovery(player.level()));
            progress.match(value -> {
                if (value.next() == value.total()) {
                    var completed = active.discovery().completed(zone -> storageAuthorized(player, zone));
                    retireStorageDiscovery();
                    completed.match(result -> {
                        completedStorageSurvey = new CompletedStorageSurvey(player, result);
                        player.sendSystemMessage(Component.translatable("message.livingrealms.realm.storage_complete",
                                result.candidates().size()));
                        return 1;
                    }, error -> storageFeedback(player, "storage_rejected", error.toString()));
                }
                return 1;
            }, error -> {
                retireStorageDiscovery();
                return storageFeedback(player, "storage_rejected", error.toString());
            });
        } catch (RuntimeException failure) {
            if (activeStorageSurvey != null) {
                try {
                    retireStorageDiscovery();
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    private static int storageFeedback(ServerPlayer player, String suffix, Object... args) {
        player.sendSystemMessage(Component.translatable("message.livingrealms.realm." + suffix, args));
        return 0;
    }

    PlayerZoneAccess access(ServerPlayer player) {
        return session.access(player.getUUID(), dimension(player.level()));
    }

    Set<NamespacedId> layerCatalog() {
        return layers.catalog();
    }

    boolean setLayerVisible(ServerPlayer player, NamespacedId layer, boolean visible) {
        deleteConfirmations.cancel(player.getUUID());
        return layers.set(player.getUUID(), layer, visible);
    }

    boolean layerVisible(ServerPlayer player, NamespacedId layer) {
        return layers.visible(player.getUUID(), layer);
    }

    void resetLayers(ServerPlayer player) {
        deleteConfirmations.cancel(player.getUUID());
        layers.reset(player.getUUID());
    }

    boolean isLayerVisible(ServerPlayer player, SpatialZone zone) {
        return layerVisible(player, TYPES.get(zone.definition().type()).layer());
    }

    Option<RealmZoneTargets.Target> overlayTarget(ServerPlayer player) {
        if (mode(player) == RealmWandMode.CREATE) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        return targets.get(player.getUUID(), dimension(player.level()));
    }

    Option<Cuboid> selectionBounds(ServerPlayer player) {
        return selection.bounds(player.getUUID(), dimension(player.level()));
    }

    Option<Cuboid> selectionPreview(ServerPlayer player) {
        var world = dimension(player.level());
        return switch (mode(player)) {
            case CREATE -> selection.preview(player.getUUID(), world);
            case VIEW -> io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
            case EDIT -> currentEditTarget(player).andThen(zone -> editDraft.bounds(player.getUUID(), world));
        };
    }

    Option<SpatialZone> currentEditTarget(ServerPlayer player) {
        return targets.get(player.getUUID(), dimension(player.level())).andThen(target ->
                access(player).inspect(target.id()).filter(zone -> zone.revision().equals(target.revision())
                        && isLayerVisible(player, zone)));
    }

    /** Keep native air-use fallback until a compatible HUD is established. */
    boolean hasLiveHud(ServerPlayer player) {
        return isAvailable() && currentUiPlayer(player) && uiPeers.ready(player.getUUID(), player.connection)
                && uiRequests.scope(player.getUUID()).isSomeAnd(scope -> scope.hud()
                        && scope.player() == player && scope.dimension().equals(dimension(player.level())));
    }

    /** Legacy air-use opening; refreshes cannot reopen a closed screen. */
    void openWandMenu(ServerPlayer player) {
        if (isAvailable()) {
            if (!currentUiPlayer(player)) {
                return;
            }
            deleteConfirmations.cancel(player.getUUID());
        }
        var scope = new WandRefreshContext(player, dimension(player.level()), UUID.randomUUID(), false);
        if (wandUiTransport.publish(player, () -> captureUiState(scope)
                .map(state -> new WandUiDelivery(true, scope.sessionId(), state,
                        io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(), ++uiDeliverySequence)))) {
            uiRefresh.cancel(player.getUUID());
            uiFeedback.cancel(player.getUUID());
            return;
        }
        RealmWandMenu.open(player, this);
    }

    /** Capture the displayed state and issue its ticket as one server-owner-thread operation. */
    private Option<WandUiState> captureUiState(WandRefreshContext scope) {
        var player = scope.player();
        if (!isAvailable() || !currentUiPlayer(player) || !RealmWandItem.holdingWand(player)
                || !scope.dimension().equals(dimension(player.level()))
                || !uiPeers.ready(player.getUUID(), player.connection)) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        if (!uiRequests.canIssue(player.getUUID(), uiTick)) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        var context = uiContext(scope);
        var world = dimension(player.level());
        var token = UUID.randomUUID();
        if (!uiRequests.issue(player.getUUID(), scope, token, context, uiTick)) {
            return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none();
        }
        var types = zoneTypes().stream().sorted().toList();
        var layers = layerCatalog().stream().sorted()
                .map(layer -> new WandUiState.Layer(layer, context.visibleLayers().contains(layer))).toList();
        var target = context.target().map(WandUiState.Target::from);
        var draft = target.andThen(zone -> context.draftBounds().andThen(bounds ->
                context.draftType().map(type -> new WandUiState.Draft(type, bounds))));
        var order = switch (context.mode()) {
            case CREATE -> context.selectionOrder();
            case EDIT -> draft.isSome() ? context.draftOrder() : CornerOrder.NORMAL;
            case VIEW -> CornerOrder.NORMAL;
        };
        return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(new WandUiState(token, world,
                context.mode(), context.type(), types, layers, context.selectionPreview(),
                context.selectionBounds().isSome(), target, draft, context.deleteConfirmation(), order));
    }

    /** Reject a replay or changed screen before calling the domain action dispatcher. */
    public int handleUiRequest(ServerPlayer player, UiRequest<WandUiAction> request)
            throws CommandSyntaxException {
        // Reject stale callbacks before ingress, HELLO, CLOSE or any world/context access.
        if (!isAvailable() || !currentUiPlayer(player)) {
            return 0;
        }
        var id = player.getUUID();
        if (request.action() == WandUiAction.Simple.HELLO) {
            // Capability only: no ticket, world access or domain mutation is granted.
            if (request.ticket().equals(WandUiAction.HELLO_TICKET) && uiIngress.admit(id)) {
                uiPeers.mark(id, player.connection, activeServer.getPlayerList().getPlayer(id).connection);
            }
            return 0;
        }
        var world = dimension(player.level());
        if (request.action() == WandUiAction.Simple.CLOSE) {
            // CLOSE carries the stable subscription ID, not a single-use action ticket.
            if (uiRequests.scope(id).isSomeAnd(scope -> scope.player() == player
                    && scope.dimension().equals(world) && scope.sessionId().equals(request.ticket())
                    && uiRequests.close(id, scope))) {
                uiRefresh.cancel(id);
                uiFeedback.cancel(id);
                deleteConfirmations.cancel(id);
            }
            return 0;
        }
        if (!uiIngress.admit(id)) {
            return 0;
        }
        var source = player.createCommandSourceStack();
        if (!RealmWandItem.holdingWand(player)) {
            // Read-only automatic subscription traffic may arrive before the vanilla slot update.
            // Do not spam the user; authorization is still denied until the server sees the wand.
            if (request.action() == WandUiAction.Simple.HUD_OPEN
                    || request.action() == WandUiAction.Simple.RECOVER) {
                return 0;
            }
            return uiReject(source, "ui_wand_required");
        }
        var current = uiRequests.scope(id).filter(scope ->
                scope.player() == player && scope.dimension().equals(world));
        if (request.action() == WandUiAction.Simple.HUD_OPEN) {
            // The client nonce correlates an opening only; the action ticket remains server generated.
            if (!request.ticket().equals(WandUiAction.HELLO_TICKET)
                    && uiPeers.ready(id, player.connection)) {
                var hud = new WandRefreshContext(player, world, request.ticket(), true);
                if (wandUiTransport.publish(player, () -> captureUiState(hud).map(state ->
                        new WandUiDelivery(WandUiDelivery.Kind.HUD_OPEN, hud.sessionId(), state,
                                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(), ++uiDeliverySequence)))) {
                    uiRefresh.cancel(id);
                    uiFeedback.cancel(id);
                    deleteConfirmations.cancel(id);
                }
            }
            return 0;
        }
        if (request.action() == WandUiAction.Simple.ADVANCED_OPEN) {
            // Only a live HUD may request a transition. The client nonce correlates the
            // opening; captureUiState still issues a fresh server-owned action ticket.
            if (!request.ticket().equals(WandUiAction.HELLO_TICKET)
                    && current.isSomeAnd(scope -> scope.hud() && !scope.sessionId().equals(request.ticket()))
                    && uiPeers.ready(id, player.connection)) {
                var advanced = new WandRefreshContext(player, world, request.ticket(), false);
                if (wandUiTransport.publish(player, () -> captureUiState(advanced).map(state ->
                        new WandUiDelivery(WandUiDelivery.Kind.ADVANCED_OPEN, advanced.sessionId(), state,
                                io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none(), ++uiDeliverySequence)))) {
                    uiRefresh.cancel(id);
                    uiFeedback.cancel(id);
                    deleteConfirmations.cancel(id);
                }
            }
            return 0;
        }
        if (current.isNone()) {
            // A revoked scope cannot be recovered; the client will open a fresh HUD scope.
            return request.action() == WandUiAction.Simple.RECOVER ? 0 : uiReject(source, "ui_stale");
        }
        var scope = current.unwrapOrElse(() -> { throw new IllegalStateException("Missing UI scope"); });
        if (request.action() == WandUiAction.Simple.RECOVER) {
            // A read-only recovery uses the stable session ID, never a spent mutation ticket.
            if (scope.sessionId().equals(request.ticket())) {
                uiRefresh.schedule(id, scope, uiTick);
            }
            return 0;
        }
        var admission = uiRequests.consumeResult(id, scope, request.ticket(), () -> uiContext(scope), uiTick);
        if (admission.isErrAnd(error -> error == UiError.REQUEST_TICKET)) {
            // Unknown and replayed tickets cannot occupy the authoritative feedback slot.
            uiRefresh.schedule(id, scope, uiTick);
            return uiReject(source, "ui_stale");
        }
        var outcome = UiActionFeedback.Outcome.FAILED;
        try {
            if (admission.isErr()) {
                outcome = UiActionFeedback.Outcome.STALE;
                return uiReject(source, "ui_stale");
            }
            int result = handleUiAction(scope, request.action());
            outcome = result > 0 ? UiActionFeedback.Outcome.ACCEPTED : UiActionFeedback.Outcome.REJECTED;
            return result;
        } finally {
            // Preserve the first result until publication; replay must not overwrite it.
            if (uiRequests.hasScope(id, scope)) {
                uiFeedback.record(id, scope, request.ticket(), outcome);
                uiRefresh.schedule(id, scope, uiTick);
            }
        }
    }

    private UiContext uiContext(WandRefreshContext scope) {
        var player = scope.player();
        var world = dimension(player.level());
        var id = player.getUUID();
        var visible = layerCatalog().stream().filter(layer -> layerVisible(player, layer))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var mode = mode(player);
        var target = currentEditTarget(player);
        var draft = editDraft.bounds(id, world);
        var eligible = target.filter(zone -> mode == RealmWandMode.VIEW && draft.isNone())
                .map(zone -> new RealmZoneTargets.Target(zone.id(), world, zone.revision()));
        boolean confirmation = deleteConfirmations.active(id, scope, eligible, uiTick);
        return new UiContext(mode, selectedType(player), selection.preview(id, world),
                selection.bounds(id, world), target, draft, activeDraftType(player), visible, confirmation,
                selection.order(id, world), editDraft.order(id, world));
    }

    /**
     * Server-thread entry point for typed UI requests. The player must come from the connection.
     * CommandSourceStack is used only for localized feedback, not command parsing or execution.
     */
    private int handleUiAction(WandRefreshContext scope, WandUiAction action) throws CommandSyntaxException {
        var player = scope.player();
        var source = player.createCommandSourceStack();
        if (!isAvailable() || !RealmWandItem.holdingWand(player)) {
            return uiReject(source, "ui_wand_required");
        }
        if (scope.hud() && !WandHudControls.allows(action)) {
            return uiReject(source, "ui_action_unavailable");
        }
        if (!WandUiActionPolicy.allows(mode(player), action)) {
            return uiReject(source, "ui_action_unavailable");
        }
        // Any accepted non-confirmation action dismisses the pending destructive intent.
        if (!(action instanceof WandUiAction.Target target
                && target.operation() == WandUiAction.Operation.DELETE)) {
            deleteConfirmations.cancel(player.getUUID());
        }
        return switch (action) {
            case WandUiAction.Simple simple -> switch (simple) {
                case OPEN -> 1; // Refresh the existing typed session; never open a native dialog.
                case CLOSE, HELLO, RECOVER, HUD_OPEN, ADVANCED_OPEN -> uiReject(source, "ui_action_unavailable");
                case CREATE -> createSelected(source);
                case CLEAR_SELECTION -> clear(source);
                case CLEAR_TARGET -> clearTarget(source);
                case RESET_LAYERS -> {
                    resetLayers(player);
                    yield 1;
                }
            };
            case WandUiAction.Mode change -> setMode(player, change.mode())
                    ? 1 : uiReject(source, "mode_capacity");
            case WandUiAction.Type type -> applyUiType(player, source, type);
            case WandUiAction.Layer layer -> {
                if (!layerCatalog().contains(layer.id())) {
                    yield uiReject(source, "invalid_layer");
                }
                yield setLayerVisible(player, layer.id(), layer.visible())
                        ? 1 : uiReject(source, "layer_capacity");
            }
            case WandUiAction.Target target -> applyUiTarget(scope, source, target);
            case WandUiAction.Coordinates coordinates -> applyCoordinates(player, source, coordinates);
        };
    }

    private int applyCoordinates(ServerPlayer player, CommandSourceStack source, WandUiAction.Coordinates action) {
        var level = player.level();
        var world = dimension(level);
        var bounds = Cuboid.between(action.first(), action.second());
        if (!WandCoordinateLimits.allows(bounds, level.getMinY(), level.getMinY() + level.getHeight() - 1)) {
            return uiReject(source, "coordinates_bounds");
        }
        var mode = mode(player);
        if (mode == RealmWandMode.EDIT && !hasEditDraft(player)) {
            return uiReject(source, "edit_begin_required");
        }
        var destination = mode == RealmWandMode.EDIT ? editDraft : selection;
        return destination.replace(player.getUUID(), world, action.first(), action.second())
                ? 1 : uiReject(source, "coordinates_capacity");
    }

    private int applyUiType(ServerPlayer player, CommandSourceStack source, WandUiAction.Type type) {
        if (!zoneTypes().contains(type.id())) {
            return uiReject(source, "invalid_type");
        }
        if (!type.draft()) {
            return setSelectedType(player, type.id()) ? 1 : uiReject(source, "type_capacity");
        }
        if (!hasEditDraft(player)) {
            return uiReject(source, "edit_begin_required");
        }
        return targets.setDraftType(player.getUUID(), dimension(player.level()), type.id(), zoneTypes())
                ? 1 : uiReject(source, "target_invalid");
    }

    private int applyUiTarget(WandRefreshContext scope, CommandSourceStack source, WandUiAction.Target action)
            throws CommandSyntaxException {
        var player = scope.player();
        var world = dimension(player.level());
        if (!targets.get(player.getUUID(), world).isSomeAnd(target -> WandUiActionPolicy.matches(target, action))
                || currentEditTarget(player).isNone()) {
            return uiReject(source, "target_invalid");
        }
        return switch (action.operation()) {
            case INSPECT -> describeTarget(source);
            case BEGIN_EDIT -> beginEdit(source);
            case CANCEL_EDIT -> cancelEdit(source);
            case CONFIRM_EDIT -> confirmEdit(source);
            case REFRESH -> targets.mutate(player.getUUID(), world, access(player),
                    new RealmZoneTargets.Target(action.id(), world, action.expectedRevision()),
                    zone -> isLayerVisible(player, zone), false).match(zone -> {
                        editDraft.clear(player.getUUID());
                        source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.content_refreshed",
                                zone.revision().value()), false);
                        return 1;
                    }, error -> {
                        source.sendFailure(Component.translatable("message.livingrealms.realm.mutation_rejected",
                                error.name()));
                        return 0;
                    });
            case CAPTURE_SAMPLE -> {
                if (editDraft.bounds(player.getUUID(), world).isSome()) {
                    yield uiReject(source, "ui_action_unavailable");
                }
                yield captureSample(player, new RealmZoneTargets.Target(action.id(), world, action.expectedRevision()))
                        .match(zone -> {
                            source.sendSuccess(() -> Component.translatable(
                                    "message.livingrealms.realm.sample_captured", zone.definition().bounds().volume(),
                                    zone.revision().value()), false);
                            return 1;
                        }, failure -> uiReject(source, sampleFailureKey(failure)));
            }
            case REQUEST_DELETE -> {
                if (editDraft.bounds(player.getUUID(), world).isSome()) {
                    yield uiReject(source, "ui_action_unavailable");
                }
                yield deleteConfirmations.arm(player.getUUID(), scope,
                        new RealmZoneTargets.Target(action.id(), world, action.expectedRevision()), uiTick)
                        ? 1 : uiReject(source, "target_capacity");
            }
            case DELETE -> {
                var expected = new RealmZoneTargets.Target(action.id(), world, action.expectedRevision());
                if (!deleteConfirmations.consume(player.getUUID(), scope, expected, uiTick)) {
                    yield uiReject(source, "ui_action_unavailable");
                }
                yield targets.mutate(player.getUUID(), world, access(player), expected,
                        zone -> isLayerVisible(player, zone), true).match(zone -> {
                            editDraft.clear(player.getUUID());
                            source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.erased",
                                    zone.id().toString()), false);
                            return 1;
                        }, error -> {
                            source.sendFailure(Component.translatable("message.livingrealms.realm.mutation_rejected",
                                    error.name()));
                            return 0;
                        });
            }
        };
    }

    private static String sampleFailureKey(SampleCaptureService.Failure failure) {
        return switch (failure) {
            case SampleCaptureService.StoreFailure(var cause) -> switch (cause) {
                case CAPACITY -> "sample_repository_full";
                case STALE_REVISION -> "sample_refresh_required";
            };
            case SampleCaptureService.CaptureFailure(var cause) -> switch (cause) {
                case SampleCaptureGate.AdmissionError error -> switch (error) {
                    case NOT_FOUND, STALE_REVISION, SOURCE_CHANGED -> "target_invalid";
                    case VOLUME_EXCEEDED -> "sample_volume";
                    case TICK_CAPACITY -> "sample_tick_capacity";
                };
                case SampleCaptureGate.CaptureFailure(var error) -> switch (error) {
                    case VOLUME_EXCEEDED -> "sample_volume";
                    case MEMORY_CAPACITY -> "sample_memory";
                    case BLOCK_UNAVAILABLE -> "sample_unavailable";
                    case PALETTE_CAPACITY, METADATA_CAPACITY -> "sample_metadata";
                };
            };
        };
    }

    private static int uiReject(CommandSourceStack source, String suffix) {
        source.sendFailure(Component.translatable("message.livingrealms.realm." + suffix));
        return 0;
    }

    private int beginEdit(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable()) {
            return reject(source, "Zone session unavailable");
        }
        if (mode(player) != RealmWandMode.EDIT) {
            source.sendFailure(Component.translatable("message.livingrealms.realm.edit_mode_required"));
            return 0;
        }
        return currentEditTarget(player).match(zone -> {
            if (!editDraft.replace(player.getUUID(), dimension(player.level()), zone.definition().bounds())) {
                source.sendFailure(Component.translatable("message.livingrealms.realm.edit_capacity"));
                return 0;
            }
            targets.setDraftType(player.getUUID(), dimension(player.level()), zone.definition().type(), zoneTypes());
            source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.edit_started"), false);
            return 1;
        }, () -> {
            source.sendFailure(Component.translatable("message.livingrealms.realm.target_invalid"));
            return 0;
        });
    }

    boolean hasEditDraft(ServerPlayer player) {
        return mode(player) == RealmWandMode.EDIT
                && currentEditTarget(player).isSome()
                && editDraft.bounds(player.getUUID(), dimension(player.level())).isSome();
    }

    Option<NamespacedId> activeDraftType(ServerPlayer player) {
        return targets.draftType(player.getUUID(), dimension(player.level()));
    }

    private int draftType(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable() || !hasEditDraft(player)) {
            source.sendFailure(Component.translatable("message.livingrealms.realm.edit_begin_required"));
            return 0;
        }
        return targets.draftType(player.getUUID(), dimension(player.level())).match(type -> {
            source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.draft_type", type.toString()), false);
            return 1;
        }, () -> 0);
    }

    private int changeDraftType(CommandSourceStack source, String value) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable() || !hasEditDraft(player)) {
            source.sendFailure(Component.translatable("message.livingrealms.realm.edit_begin_required"));
            return 0;
        }
        return NamespacedId.parse(value).match(type -> {
            if (!targets.setDraftType(player.getUUID(), dimension(player.level()), type, zoneTypes())) {
                source.sendFailure(Component.translatable("message.livingrealms.realm.invalid_type"));
                return 0;
            }
            source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.draft_type", type.toString()), false);
            return 1;
        }, error -> {
            source.sendFailure(Component.translatable("message.livingrealms.realm.invalid_type"));
            return 0;
        });
    }

    private LiteralArgumentBuilder<CommandSourceStack> targetAction(String name, TargetAction action) {
        return Commands.literal(name).then(Commands.argument(TARGET_ID, StringArgumentType.word())
                .then(Commands.argument(TARGET_REVISION, LongArgumentType.longArg(0))
                        .executes(context -> applyTargetAction(context, action))));
    }

    private int applyTargetAction(CommandContext<CommandSourceStack> context, TargetAction action)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!isAvailable() || mode(player) != RealmWandMode.VIEW || !RealmWandItem.holdingWand(player)) {
            source.sendFailure(Component.translatable("message.livingrealms.realm.view_wand_required"));
            return 0;
        }
        UUID id;
        try {
            id = UUID.fromString(StringArgumentType.getString(context, TARGET_ID));
        } catch (IllegalArgumentException invalid) {
            source.sendFailure(Component.translatable("message.livingrealms.realm.invalid_id"));
            return 0;
        }
        var world = dimension(player.level());
        var revision = new Revision(LongArgumentType.getLong(context, TARGET_REVISION));
        var expected = new RealmZoneTargets.Target(id, world, revision);
        if (action == TargetAction.REQUEST_DELETE) {
            return currentEditTarget(player).filter(zone -> zone.id().equals(id)
                    && zone.revision().equals(revision)).match(zone -> {
                RealmWandMenu.openDelete(player, zone);
                return 1;
            }, () -> {
                source.sendFailure(Component.translatable("message.livingrealms.realm.target_invalid"));
                return 0;
            });
        }
        return targets.mutate(player.getUUID(), world, access(player), expected,
                zone -> isLayerVisible(player, zone), action == TargetAction.DELETE).match(zone -> {
            editDraft.clear(player.getUUID());
            if (action == TargetAction.DELETE) {
                source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.erased",
                        zone.id().toString()), false);
            } else {
                source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.content_refreshed",
                        zone.revision().value()), false);
            }
            return 1;
        }, error -> {
            source.sendFailure(Component.translatable("message.livingrealms.realm.mutation_rejected", error.name()));
            return 0;
        });
    }

    private int confirmEdit(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable()) {
            return reject(source, "Zone session unavailable");
        }
        if (mode(player) != RealmWandMode.EDIT) {
            source.sendFailure(Component.translatable("message.livingrealms.realm.edit_mode_required"));
            return 0;
        }
        var world = dimension(player.level());
        return editDraft.bounds(player.getUUID(), world).match(bounds ->
                targets.confirm(player.getUUID(), world, access(player), bounds,
                        zone -> isLayerVisible(player, zone)).match(zone -> {
                    editDraft.clear(player.getUUID());
                    source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.edit_confirmed",
                            zone.id().toString(), zone.definition().type().toString(), zone.revision().value()), false);
                    return 1;
                }, error -> {
                    source.sendFailure(Component.translatable("message.livingrealms.realm.mutation_rejected", error.name()));
                    return 0;
                }), () -> {
                    source.sendFailure(Component.translatable("message.livingrealms.realm.edit_begin_required"));
                    return 0;
                });
    }

    private int cancelEdit(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable()) {
            return reject(source, "Zone session unavailable");
        }
        editDraft.clear(player.getUUID());
        source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.edit_cancelled"), false);
        return 1;
    }

    void clearSelection(ServerPlayer player) {
        selection.clear(player.getUUID());
    }

    /** Called only by server-authoritative item interactions. */
    public void selectBlock(ServerPlayer player, BlockPoint point, boolean first) {
        if (selection == null) {
            player.sendSystemMessage(Component.translatable("message.livingrealms.realm.unavailable"));
            return;
        }
        deleteConfirmations.cancel(player.getUUID());
        uiRequests.invalidate(player.getUUID());
        uiRequests.scope(player.getUUID()).inspect(scope -> uiRefresh.schedule(player.getUUID(), scope, uiTick));
        if (!mode(player).selectsCorners()) {
            pickTarget(player, point);
            return;
        }
        var dimension = dimension(player.level());
        if (mode(player) == RealmWandMode.EDIT) {
            if (currentEditTarget(player).isNone() || editDraft.bounds(player.getUUID(), dimension).isNone()) {
                player.sendSystemMessage(Component.translatable("message.livingrealms.realm.edit_begin_required"));
                return;
            }
            boolean moved = first ? editDraft.moveFirst(player.getUUID(), dimension, point)
                    : editDraft.second(player.getUUID(), dimension, point);
            if (moved) {
                player.sendSystemMessage(Component.translatable("message.livingrealms.realm.corner",
                        first ? 1 : 2, point.x(), point.y(), point.z()));
            }
            return;
        }
        boolean accepted = first ? selection.first(player.getUUID(), dimension, point)
                : selection.second(player.getUUID(), dimension, point);
        if (!accepted) {
            player.sendSystemMessage(Component.translatable("message.livingrealms.realm.selection_rejected"));
            return;
        }
        player.sendSystemMessage(Component.translatable("message.livingrealms.realm.corner",
                first ? 1 : 2, point.x(), point.y(), point.z()));
    }

    private void pickTarget(ServerPlayer player, BlockPoint point) {
        RealmZoneTargets.pick(access(player), point, zone -> isLayerVisible(player, zone)).match(zone -> {
            if (!targets.set(player.getUUID(), zone)) {
                player.sendSystemMessage(Component.translatable("message.livingrealms.realm.target_capacity"));
                return false;
            }
            editDraft.clear(player.getUUID());
            player.sendSystemMessage(Component.translatable("message.livingrealms.realm.target_selected",
                    zone.id().toString(), zone.definition().type().toString(), zone.revision().value()));
            return true;
        }, () -> {
            targets.clear(player.getUUID());
            editDraft.clear(player.getUUID());
            player.sendSystemMessage(Component.translatable("message.livingrealms.realm.target_missing"));
            return false;
        });
    }

    private int describeTarget(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable()) {
            return reject(source, "Zone session unavailable");
        }
        return targets.get(player.getUUID(), dimension(player.level())).match(target ->
                access(player).inspect(target.id()).match(zone -> {
                    if (!zone.revision().equals(target.revision())) {
                        source.sendFailure(Component.translatable("message.livingrealms.realm.target_stale"));
                        return 0;
                    }
                    source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.target_selected",
                            zone.id().toString(), zone.definition().type().toString(), target.revision().value()), false);
                    return 1;
                }, () -> {
                    source.sendFailure(Component.translatable("message.livingrealms.realm.target_missing"));
                    return 0;
                }), () -> {
                    source.sendFailure(Component.translatable("message.livingrealms.realm.target_missing"));
                    return 0;
                });
    }

    private int clearTarget(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable()) {
            return reject(source, "Zone session unavailable");
        }
        deleteConfirmations.cancel(player.getUUID());
        targets.clear(player.getUUID());
        editDraft.clear(player.getUUID());
        source.sendSuccess(() -> Component.translatable("message.livingrealms.realm.target_cleared"), false);
        return 1;
    }

    private int select(CommandSourceStack source, boolean first) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        var pos = player.blockPosition();
        var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
        if (selection == null) {
            return reject(source, "Zone session unavailable");
        }
        var dimension = dimension(player.level());
        boolean accepted = first ? selection.first(player.getUUID(), dimension, point)
                : selection.second(player.getUUID(), dimension, point);
        if (!accepted) {
            return reject(source, "Selection rejected; choose the first corner again");
        }
        source.sendSuccess(() -> Component.literal("Realm corner " + (first ? 1 : 2) + ": " + point), false);
        return 1;
    }

    private int clear(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (selection == null) {
            return reject(source, "Zone session unavailable");
        }
        selection.clear(player.getUUID());
        source.sendSuccess(() -> Component.literal("Realm selection cleared"), false);
        return 1;
    }

    private int createSelected(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!isAvailable()) {
            return reject(source, "Zone session unavailable");
        }
        if (mode(player) != RealmWandMode.CREATE) {
            source.sendFailure(Component.translatable("message.livingrealms.realm.create_mode_required"));
            return 0;
        }
        return create(source, selectedType(player).toString());
    }

    private int create(CommandSourceStack source, String type) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (session == null || selection == null) {
            return reject(source, "Zone session unavailable");
        }
        var parsed = NamespacedId.parse(type);
        var dimension = dimension(player.level());
        return parsed.match(validType -> selection.bounds(player.getUUID(), dimension).match(bounds ->
                session.access(player.getUUID(), dimension).create(UUID.randomUUID(), validType, bounds)
                        .match(zone -> {
                            selection.clear(player.getUUID());
                            source.sendSuccess(() -> Component.literal("Created zone " + zone.id()
                                    + " (revision " + zone.revision().value() + ")"), false);
                            return 1;
                        }, error -> reject(source, "Zone rejected: " + error)),
                () -> reject(source, "Select both corners in the current dimension")),
                error -> reject(source, "Use a namespaced type such as livingrealms:roadway"));
    }

    private static int reject(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
