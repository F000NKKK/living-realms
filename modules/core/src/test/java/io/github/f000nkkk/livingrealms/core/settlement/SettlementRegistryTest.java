package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Map;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.StoragePlacementAdmission;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

final class SettlementRegistryTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static final NamespacedId UNKNOWN = new NamespacedId("test", "unknown");
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID FOUNDER = new UUID(0, 3);
    private static final UUID GUEST = new UUID(0, 4);
    private static final BlockPoint CENTER = new BlockPoint(0, 64, 0);
    private static final Cuboid WORLD_BOUNDS = new Cuboid(new BlockPoint(-224, -64, -224),
            new BlockPoint(223, 319, 223));
    private static final Map<NamespacedId, Cuboid> WORLDS = Map.of(WORLD, WORLD_BOUNDS, OTHER, WORLD_BOUNDS);

    @Test
    void foundingDerivesExclusiveTerritoryAndFounderMembership() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(2));
        SettlementRegistry.Settlement first;
        try (var registry = SettlementRegistry.create(WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            assertEquals(Revision.INITIAL, registry.revision());
            assertEquals(0, registry.count());
            first = registry.found(FIRST, FOUNDER, WORLD, CENTER).ok().toOptional().orElseThrow();
            assertEquals(first.revision(), registry.revision());
            assertEquals(1, registry.count());
            assertEquals(new SettlementRegistry.Settlement(FIRST, FOUNDER, WORLD,
                    new Cuboid(new BlockPoint(-64, -64, -64), new BlockPoint(79, 319, 79)), new Revision(1)), first);
            assertEquals(first, registry.find(FIRST).toOptional().orElseThrow());
            assertEquals(first, registry.at(WORLD, first.territory().min()).toOptional().orElseThrow());
            assertEquals(first, registry.at(WORLD, first.territory().max()).toOptional().orElseThrow());
            assertTrue(registry.at(WORLD, new BlockPoint(80, 64, 0)).isNone());
            assertTrue(registry.at(OTHER, CENTER).isNone());
            assertTrue(registry.find(SECOND).isNone());
            assertTrue(registry.founderMembershipAt(GUEST, WORLD, CENTER).isNone());
            assertTrue(registry.founderMembershipAt(FOUNDER, OTHER, CENTER).isNone());
            var membership = registry.founderMembershipAt(FOUNDER, WORLD, CENTER);
            assertEquals(FIRST, membership.toOptional().orElseThrow());
            assertEquals(FIRST, StoragePlacementAdmission.decide(true, registry.at(WORLD, CENTER)
                    .map(SettlementRegistry.Settlement::id), membership, true, false).ok().toOptional().orElseThrow());
            assertTrue(registry.found(SECOND, GUEST, WORLD, new BlockPoint(32, 64, 0))
                    .isErrAnd(ZoneMutationError.OVERLAP::equals));
            assertTrue(registry.found(FIRST, GUEST, OTHER, CENTER).isErrAnd(ZoneMutationError.DUPLICATE_ID::equals));
            assertEquals(new Revision(2), registry.found(SECOND, GUEST, OTHER, CENTER)
                    .ok().toOptional().orElseThrow().revision());
            assertTrue(registry.found(new UUID(0, 5), FOUNDER, WORLD, new BlockPoint(144, 64, 0))
                    .isErrAnd(ZoneMutationError.CAPACITY_EXCEEDED::equals));
            assertEquals(2, registry.count());
            assertEquals(new Revision(2), registry.revision());
        }
        assertEquals(FIRST, first.id());
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void fullInitialClaimStartsAtChunkEdgesEvenForNegativeCoordinates() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(1));
        try (var registry = SettlementRegistry.create(WORLDS, 1, budget).ok().toOptional().orElseThrow()) {
            var low = registry.foundingBounds(WORLD, new BlockPoint(-16, 40, -1)).ok().toOptional().orElseThrow();
            var high = registry.foundingBounds(WORLD, new BlockPoint(-1, 200, -16)).ok().toOptional().orElseThrow();
            assertEquals(low, high);
            assertEquals(new BlockPoint(-80, -64, -80), low.min());
            assertEquals(new BlockPoint(63, 319, 63), low.max());
            assertEquals(Revision.INITIAL, registry.revision());
        }
    }

    @Test
    void rejectsUnknownDimensionAndAllWorldEdgesBeforePublication() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(1));
        try (var registry = SettlementRegistry.create(WORLDS, 1, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.found(FIRST, FOUNDER, UNKNOWN, CENTER)
                    .isErrAnd(ZoneMutationError.UNKNOWN_DIMENSION::equals));
            for (var point : new BlockPoint[]{new BlockPoint(0, 320, 0), new BlockPoint(-210, 64, 0),
                    new BlockPoint(210, 64, 0), new BlockPoint(0, 64, -210), new BlockPoint(0, 64, 210)}) {
                assertTrue(registry.found(FIRST, FOUNDER, WORLD, point).isErrAnd(ZoneMutationError.OUT_OF_BOUNDS::equals));
            }
            assertTrue(registry.find(FIRST).isNone());
            var value = registry.found(FIRST, FOUNDER, WORLD, new BlockPoint(144, 319, 144))
                    .ok().toOptional().orElseThrow();
            assertEquals(WORLD_BOUNDS.max(), value.territory().max());
            assertEquals(new Revision(1), value.revision());
            assertThrows(NullPointerException.class, () -> registry.found(null, FOUNDER, WORLD, CENTER));
            assertThrows(NullPointerException.class, () -> registry.found(FIRST, null, WORLD, CENTER));
            assertThrows(NullPointerException.class, () -> registry.found(FIRST, FOUNDER, null, CENTER));
            assertThrows(NullPointerException.class, () -> registry.found(FIRST, FOUNDER, WORLD, null));
            assertThrows(NullPointerException.class, () -> registry.founderMembershipAt(null, WORLD, CENTER));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void markerMiningAndRestorationRequireExactOwnerAndKindWithoutMutatingRegistry() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(3));
        var dependent = new BlockPoint(144, 64, 0);
        var diagnostic = new BlockPoint(-144, 64, 0);
        try (var registry = SettlementRegistry.create(WORLDS, 3, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.foundCapital(FIRST, FOUNDER, WORLD, CENTER).isOk());
            assertTrue(registry.foundDependent(SECOND, FOUNDER, WORLD, dependent).isOk());
            assertTrue(registry.found(new UUID(0, 5), GUEST, WORLD, diagnostic).isOk());
            var revision = registry.revision();
            for (var point : new BlockPoint[]{CENTER, dependent}) {
                assertEquals(SettlementRegistry.MarkerRemoval.OWNER, registry.markerRemoval(WORLD, point, some(FOUNDER)));
                assertEquals(SettlementRegistry.MarkerRemoval.DENIED, registry.markerRemoval(WORLD, point, some(GUEST)));
                assertEquals(SettlementRegistry.MarkerRemoval.DENIED, registry.markerRemoval(WORLD, point, none()));
                assertFalse(registry.markerPlacementAllowed(WORLD, point, GUEST, true));
                assertFalse(registry.markerPlacementAllowed(WORLD, point, GUEST, false));
            }
            assertTrue(registry.markerPlacementAllowed(WORLD, CENTER, FOUNDER, true));
            assertFalse(registry.markerPlacementAllowed(WORLD, CENTER, FOUNDER, false));
            assertTrue(registry.markerPlacementAllowed(WORLD, dependent, FOUNDER, false));
            assertFalse(registry.markerPlacementAllowed(WORLD, dependent, FOUNDER, true));
            assertEquals(SettlementRegistry.MarkerRemoval.UNREGISTERED, registry.markerRemoval(OTHER, CENTER, none()));
            assertEquals(SettlementRegistry.MarkerRemoval.UNREGISTERED, registry.markerRemoval(WORLD, diagnostic, some(FOUNDER)));
            assertEquals(SettlementRegistry.MarkerRemoval.UNREGISTERED,
                    registry.markerRemoval(WORLD, new BlockPoint(0, 65, 0), none()));
            assertTrue(registry.markerPlacementAllowed(OTHER, CENTER, GUEST, true));
            assertTrue(registry.markerPlacementAllowed(WORLD, diagnostic, GUEST, false));
            assertEquals(revision, registry.revision());
            assertEquals(3, registry.count());
            assertEquals(FIRST, registry.polityOf(SECOND).toOptional().orElseThrow());
            assertThrows(NullPointerException.class, () -> registry.markerRemoval(WORLD, CENTER, null));
            assertThrows(NullPointerException.class, () -> registry.markerPlacementAllowed(WORLD, CENTER, null, true));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void markerInspectionIsReadOnlyAndRestrictedToExactOwnerAndKind() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(3));
        var dependent = new BlockPoint(144, 64, 0);
        var diagnostic = new BlockPoint(-144, 64, 0);
        try (var registry = SettlementRegistry.create(WORLDS, 3, budget).ok().toOptional().orElseThrow()) {
            var first = registry.foundCapital(FIRST, FOUNDER, WORLD, CENTER).ok().toOptional().orElseThrow();
            var second = registry.foundDependent(SECOND, FOUNDER, WORLD, dependent).ok().toOptional().orElseThrow();
            assertTrue(registry.found(new UUID(0, 5), FOUNDER, WORLD, diagnostic).isOk());
            var revision = registry.revision();
            assertEquals(new SettlementRegistry.MarkerView(first, FIRST),
                    registry.inspectMarker(WORLD, CENTER, FOUNDER, true).toOptional().orElseThrow());
            assertEquals(new SettlementRegistry.MarkerView(second, FIRST),
                    registry.inspectMarker(WORLD, dependent, FOUNDER, false).toOptional().orElseThrow());
            assertTrue(registry.inspectMarker(WORLD, CENTER, GUEST, true).isNone());
            assertTrue(registry.inspectMarker(WORLD, dependent, GUEST, false).isNone());
            assertTrue(registry.inspectMarker(WORLD, CENTER, FOUNDER, false).isNone());
            assertTrue(registry.inspectMarker(WORLD, dependent, FOUNDER, true).isNone());
            assertTrue(registry.inspectMarker(OTHER, CENTER, FOUNDER, true).isNone());
            assertTrue(registry.inspectMarker(WORLD, new BlockPoint(0, 65, 0), FOUNDER, true).isNone());
            assertTrue(registry.inspectMarker(WORLD, diagnostic, FOUNDER, true).isNone());
            assertThrows(NullPointerException.class, () -> registry.inspectMarker(WORLD, CENTER, null, true));
            assertEquals(revision, registry.revision());
            assertEquals(3, registry.count());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void polityRosterIsOwnerOnlyCapitalFirstAndExcludesDiagnosticsAndOtherStates() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(5));
        var capitalId = new UUID(0, 10);
        var otherCapital = new UUID(0, 20);
        var diagnosticId = new UUID(0, 30);
        var dependent = new BlockPoint(144, 64, 0);
        var diagnostic = new BlockPoint(-144, 64, 0);
        try (var registry = SettlementRegistry.create(WORLDS, 5, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.foundCapital(capitalId, FOUNDER, WORLD, CENTER).isOk());
            assertEquals(List.of(new SettlementRegistry.PolityMember(capitalId, WORLD, CENTER, "")),
                    registry.polityMembers(FOUNDER, capitalId));
            assertTrue(registry.foundDependent(SECOND, FOUNDER, WORLD, dependent).isOk());
            assertTrue(registry.foundDependent(FIRST, FOUNDER, OTHER, CENTER).isOk());
            assertTrue(registry.foundCapital(otherCapital, GUEST, OTHER, dependent).isOk());
            assertTrue(registry.found(diagnosticId, FOUNDER, WORLD, diagnostic).isOk());
            var revision = registry.revision();
            var roster = registry.polityMembers(FOUNDER, capitalId);
            assertEquals(List.of(new SettlementRegistry.PolityMember(capitalId, WORLD, CENTER, ""),
                    new SettlementRegistry.PolityMember(FIRST, OTHER, CENTER, ""),
                    new SettlementRegistry.PolityMember(SECOND, WORLD, dependent, "")), roster);
            assertThrows(UnsupportedOperationException.class, roster::clear);
            assertEquals(List.of(new SettlementRegistry.PolityMember(otherCapital, OTHER, dependent, "")),
                    registry.polityMembers(GUEST, otherCapital));
            assertTrue(registry.polityMembers(GUEST, capitalId).isEmpty());
            assertTrue(registry.polityMembers(FOUNDER, otherCapital).isEmpty());
            assertTrue(registry.polityMembers(FOUNDER, diagnosticId).isEmpty());
            assertTrue(registry.polityMembers(FOUNDER, SECOND).isEmpty());
            assertTrue(registry.polityMembers(FOUNDER, new UUID(0, 40)).isEmpty());
            assertThrows(NullPointerException.class, () -> registry.polityMembers(null, capitalId));
            assertThrows(NullPointerException.class, () -> registry.polityMembers(FOUNDER, null));
            assertEquals(revision, registry.revision());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void namesAreIndependentOwnerOnlyAndAdvanceRevisionOnlyOnChange() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(3));
        var diagnosticId = new UUID(0, 5);
        try (var registry = SettlementRegistry.create(WORLDS, 3, budget).ok().toOptional().orElseThrow()) {
            assertTrue(registry.foundCapital(FIRST, FOUNDER, WORLD, CENTER).isOk());
            assertTrue(registry.foundDependent(SECOND, FOUNDER, WORLD, new BlockPoint(144, 64, 0)).isOk());
            assertTrue(registry.found(diagnosticId, FOUNDER, OTHER, CENTER).isOk());
            var town = SettlementRegistry.NameTarget.SETTLEMENT;
            var state = SettlementRegistry.NameTarget.POLITY;
            assertEquals(SettlementNames.EMPTY, registry.namesFor(FOUNDER, FIRST).toOptional().orElseThrow());
            assertTrue(registry.namesFor(GUEST, FIRST).isNone());
            assertTrue(registry.namesFor(FOUNDER, diagnosticId).isNone());
            assertTrue(registry.rename(GUEST, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), town, "Guest").isErrAnd(SettlementRegistry.NameFailure.FORBIDDEN::equals));
            assertTrue(registry.rename(FOUNDER, SECOND, registry.find(SECOND).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), state, "State").isErrAnd(SettlementRegistry.NameFailure.FORBIDDEN::equals));
            assertTrue(registry.rename(FOUNDER, diagnosticId, registry.find(diagnosticId).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), town, "Test").isErrAnd(SettlementRegistry.NameFailure.FORBIDDEN::equals));
            assertTrue(registry.rename(FOUNDER, new UUID(0, 8), registry.find(new UUID(0, 8)).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), town, "Test").isErrAnd(SettlementRegistry.NameFailure.FORBIDDEN::equals));
            for (var invalid : new String[]{null, "", " ", " padded", "padded ", "a\n", "a\u200f", "a\ud800",
                    "a\u2028", "a\u2029", "a".repeat(SettlementNames.MAX_LENGTH + 1)}) {
                assertTrue(registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), town, invalid).isErrAnd(SettlementRegistry.NameFailure.INVALID_NAME::equals));
            }
            var before = registry.revision();
            assertTrue(registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), town, "Столица").isOk());
            assertTrue(registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), state, "Республика").isOk());
            assertTrue(registry.rename(FOUNDER, SECOND, registry.find(SECOND).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), town, "港町").isOk());
            assertEquals(new Revision(before.value() + 3), registry.revision());
            assertEquals(new SettlementNames("Столица", "Республика"), registry.namesFor(FOUNDER, FIRST).toOptional().orElseThrow());
            assertEquals(new SettlementNames("港町", ""), registry.namesFor(FOUNDER, SECOND).toOptional().orElseThrow());
            assertEquals(List.of("Столица", "港町"), registry.polityMembers(FOUNDER, FIRST).stream()
                    .map(SettlementRegistry.PolityMember::name).toList());
            assertTrue(registry.polityMembers(GUEST, FIRST).isEmpty());
            var revision = registry.revision();
            assertTrue(registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), state, "Республика").isOk());
            assertEquals(revision, registry.revision());
            assertThrows(NullPointerException.class, () -> registry.rename(null, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), town, "Name"));
            assertThrows(NullPointerException.class, () -> registry.rename(FOUNDER, FIRST, registry.find(FIRST).map(SettlementRegistry.Settlement::revision).unwrapOr(Revision.INITIAL), null, "Name"));
            assertThrows(NullPointerException.class, () -> registry.namesFor(null, FIRST));
            assertThrows(NullPointerException.class, () -> new SettlementNames(null, ""));
            assertThrows(NullPointerException.class, () -> new SettlementNames("", null));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void staleNameEditsCannotOverwriteAndUnrelatedSettlementDoesNotInvalidate() {
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(2));
        try (var registry = SettlementRegistry.create(WORLDS, 2, budget).ok().toOptional().orElseThrow()) {
            var capital = registry.foundCapital(FIRST, FOUNDER, WORLD, CENTER).ok().toOptional().orElseThrow();
            var dependent = registry.foundDependent(SECOND, FOUNDER, WORLD, new BlockPoint(144, 64, 0))
                    .ok().toOptional().orElseThrow();
            var town = SettlementRegistry.NameTarget.SETTLEMENT;
            var state = SettlementRegistry.NameTarget.POLITY;
            assertTrue(registry.rename(FOUNDER, SECOND, dependent.revision(), town, "Harbor").isOk());
            assertTrue(registry.rename(FOUNDER, FIRST, capital.revision(), town, "Capital").isOk());
            var after = registry.archive();
            assertTrue(registry.rename(FOUNDER, FIRST, capital.revision(), state, "Stale")
                    .isErrAnd(SettlementRegistry.NameFailure.STALE_REVISION::equals));
            assertTrue(registry.rename(FOUNDER, FIRST, capital.revision(), town, "Capital")
                    .isErrAnd(SettlementRegistry.NameFailure.STALE_REVISION::equals));
            assertTrue(registry.rename(GUEST, FIRST, capital.revision(), town, "Guest")
                    .isErrAnd(SettlementRegistry.NameFailure.FORBIDDEN::equals));
            assertEquals(after, registry.archive());
            assertThrows(NullPointerException.class, () -> registry.rename(FOUNDER, FIRST, null, town, "Name"));
            var current = registry.find(FIRST).toOptional().orElseThrow().revision();
            assertTrue(registry.rename(FOUNDER, FIRST, current, state, "Republic").isOk());
            assertEquals(new SettlementNames("Capital", "Republic"), registry.namesFor(FOUNDER, FIRST).toOptional().orElseThrow());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void displayValidationRejectsEmbeddedControlsAndInvalidStoredFields() {
        for (var code : new int[]{0, 10, 0x200f, 0xd800, 0x2028, 0x2029}) {
            var invalid = "A" + Character.toString((char) code) + "B";
            assertFalse(SettlementNames.validName(invalid));
            assertFalse(new SettlementNames(invalid, "").validStored());
            assertFalse(new SettlementNames("", invalid).validStored());
        }
        assertTrue(SettlementNames.validName("A".repeat(SettlementNames.MAX_LENGTH)));
        assertTrue(SettlementNames.validName("港町 🚢"));
        assertTrue(new SettlementNames("", "State").validStored());
        assertTrue(new SettlementNames("Town", "").validStored());
        assertTrue(SettlementNames.EMPTY.validStored());
    }

    @Test
    void liveMetadataAdmissionReservesCapacityAndRollsBackStagedIndex() {
        int capacity = 2;
        long index = io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry.indexMemoryBytes(capacity);
        long total = SettlementRegistry.memoryBytes(capacity);
        assertEquals(index + 512L * capacity, total);
        var parent = new MemoryBudget(total);
        var child = parent.child(total);
        try (var blocking = parent.reserve(1).ok().toOptional().orElseThrow()) {
            assertTrue(SettlementRegistry.create(WORLDS, capacity, child)
                    .isErrAnd(ZoneMutationError.CAPACITY_EXCEEDED::equals));
            assertEquals(0, child.reservedBytes());
            assertEquals(1, parent.reservedBytes());
        }
        SettlementArchive archive;
        var registry = SettlementRegistry.create(WORLDS, capacity, child).ok().toOptional().orElseThrow();
        try (registry) {
            assertEquals(total, child.reservedBytes());
            assertEquals(total, parent.reservedBytes());
            var capital = registry.foundCapital(FIRST, FOUNDER, WORLD, CENTER).ok().toOptional().orElseThrow();
            assertTrue(registry.rename(FOUNDER, FIRST, capital.revision(), SettlementRegistry.NameTarget.SETTLEMENT,
                    "界".repeat(SettlementNames.MAX_LENGTH)).isOk());
            assertEquals(total, child.reservedBytes());
            archive = registry.archive();
        }
        registry.close();
        assertEquals(0, child.reservedBytes());
        assertEquals(0, parent.reservedBytes());
        var shortBudget = new MemoryBudget(total - 1);
        assertTrue(SettlementRegistry.restore(archive, WORLDS, capacity, shortBudget)
                .isErrAnd(ZoneMutationError.CAPACITY_EXCEEDED::equals));
        assertEquals(0, shortBudget.reservedBytes());
        try (var restored = SettlementRegistry.restore(archive, WORLDS, capacity, child).ok().toOptional().orElseThrow()) {
            assertEquals(total, child.reservedBytes());
            assertEquals(archive, restored.archive());
        }
        assertEquals(0, child.reservedBytes());
        assertEquals(0, parent.reservedBytes());
    }

    @Test
    void deniedBudgetAndClosedLifetimeDoNotPublish() {
        var denied = new MemoryBudget(0);
        assertTrue(SettlementRegistry.create(WORLDS, 1, denied).isErr());
        assertEquals(0, denied.reservedBytes());
        var budget = new MemoryBudget(SettlementRegistry.memoryBytes(1));
        var registry = SettlementRegistry.create(WORLDS, 1, budget).ok().toOptional().orElseThrow();
        registry.close();
        registry.close();
        assertThrows(IllegalStateException.class, () -> registry.found(FIRST, FOUNDER, UNKNOWN, CENTER));
        assertThrows(IllegalStateException.class, registry::count);
        assertThrows(IllegalStateException.class, registry::revision);
        assertEquals(0, budget.reservedBytes());
    }
}
