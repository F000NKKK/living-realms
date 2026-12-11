package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterRecoveryDirectory;

import io.github.f000nkkk.livingrealms.core.knowledge.PlacementMaterialAvailability;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlacementJournal;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.runtime.ServerSimulationLifecycle;

import static java.util.Objects.requireNonNull;

/** Shared explicit startup bridge for Fabric, Forge and NeoForge. */
public final class MinecraftShelterStartup {
    private MinecraftShelterStartup() {}

    /**
     * Owner-thread opt-in only after simulation start and before construction.
     * The host must authenticate the complete reconciled records and dimension,
     * supply stable authorized stock quantities, and hold native exclusion
     * across recovery and publication. Region files must be quiescent; a
     * normal server-start event alone does not establish that condition.
     * No loader invokes this automatically. On success the lifecycle owns
     * the domain; on rejection or I/O failure no attachment is installed.
     */
    public static Result<ServerSimulationLifecycle.RecoveredShelter, ShelterWorkReservations.Failure>
            attachCatalog(ServerSimulationLifecycle lifecycle,
            Path regionDirectory, int dataVersion, NamespacedId dimension, Path catalogPath,
            MemoryBudget budget, MemoryBackend backend,
            List<ShelterPlacementJournal.ApprovedRecovery> incomplete,
            List<ShelterPlacementJournal.ApprovedRecovery> completed,
            PlacementMaterialAvailability.Reader stock) throws IOException {
        return requireNonNull(lifecycle).attachRecoveredShelter(() ->
                MinecraftSavedShelterObservation.recoverCatalog(regionDirectory, dataVersion,
                        dimension, catalogPath, budget, backend, incomplete, completed, stock));
    }
    /** Cold startup from a dedicated record directory and independently known IDs.
     * Host ownership, completeness and durability requirements are unchanged. */
    public static Result<ServerSimulationLifecycle.RecoveredShelter, ShelterWorkReservations.Failure>
            attachDirectory(ServerSimulationLifecycle lifecycle,
            Path regionDirectory, int dataVersion, NamespacedId dimension, Path catalogPath,
            Path recordDirectory, List<UUID> expectedOrders, MemoryBudget budget, MemoryBackend backend,
            PlacementMaterialAvailability.Reader stock) throws IOException {
        return requireNonNull(lifecycle).attachRecoveredShelter(() -> {
            var records = ShelterRecoveryDirectory.read(recordDirectory, dimension, expectedOrders);
            return MinecraftSavedShelterObservation.recoverCatalog(regionDirectory, dataVersion,
                    dimension, catalogPath, budget, backend, records.incomplete(), records.completed(), stock);
        });
    }
    /** Read a separately published, host-authenticated order inventory before directory admission. */
    public static Result<ServerSimulationLifecycle.RecoveredShelter, ShelterWorkReservations.Failure>
            attachManifest(ServerSimulationLifecycle lifecycle,
            Path regionDirectory, int dataVersion, NamespacedId dimension, Path catalogPath,
            Path recordDirectory, Path orderInventory, MemoryBudget budget, MemoryBackend backend,
            PlacementMaterialAvailability.Reader stock) throws IOException {
        return requireNonNull(lifecycle).attachRecoveredShelter(() -> {
            var expected = ShelterPlacementJournal.loadExpectedOrders(orderInventory);
            if (!dimension.equals(expected.dimension())) {
                throw new IOException("Order inventory outside authenticated dimension");
            }
            var records = ShelterRecoveryDirectory.read(recordDirectory, dimension, expected.orders());
            return MinecraftSavedShelterObservation.recoverCatalog(regionDirectory, dataVersion,
                    dimension, catalogPath, budget, backend, records.incomplete(), records.completed(), stock);
        });
    }
    /** Attach from one explicitly selected combined inventory/catalog generation.
     * The host authenticates the generation and keeps all external records and
     * native state stable. No automatic discovery, fallback or save authority. */
    public static Result<ServerSimulationLifecycle.RecoveredShelter, ShelterWorkReservations.Failure>
            attachGeneration(ServerSimulationLifecycle lifecycle,
            Path regionDirectory, int dataVersion, NamespacedId dimension, Path generationPath,
            long generation, Path recordDirectory, MemoryBudget budget, MemoryBackend backend,
            PlacementMaterialAvailability.Reader stock) throws IOException {
        return requireNonNull(lifecycle).attachRecoveredShelter(() -> {
            var snapshot = ShelterPlacementJournal.loadRecoveryGeneration(generationPath, generation, dimension);
            var records = ShelterRecoveryDirectory.readGeneration(recordDirectory, snapshot);
            var reader = new MinecraftSavedShelterObservation.ColdReader(regionDirectory, dataVersion, dimension);
            return ShelterWorkReservations.recoverDomain(budget, backend, records.incomplete(),
                    records.completed(), reader::prefix, stock);
        });
    }
    /**
     * Cold publication bridge for an explicitly prepared generation. Read the
     * actual saved block prefix of every cleared active and terminal record
     * before requesting independent host confirmation of stock, logical state,
     * approval and durability. No live world access or native save initiation.
     * The host retains exclusive stable region/root ownership for the entire
     * blocking operation; the prefix check alone is not proof of persistence.
     */
    public static void publishSavedGeneration(Path regionDirectory, int dataVersion, NamespacedId dimension,
            Path generationRoot, long previous, long next,
            ShelterPlacementJournal.GenerationSaveAuthority authority) throws IOException {
        requireNonNull(authority);
        var reader = new MinecraftSavedShelterObservation.ColdReader(regionDirectory, dataVersion, dimension);
        ShelterPlacementJournal.publishRecoveryGeneration(generationRoot, dimension, previous, next,
                new ShelterPlacementJournal.GenerationSaveAuthority() {
                    @Override
                    public boolean confirmed(ShelterPlacementJournal.SelectedRecovery candidate) throws IOException {
                        var records = candidate.records();
                        for (var order : records.incomplete()) {
                            var progress = order.evidence().receipt().toOptional().orElseThrow().progress();
                            var prefix = ShelterPlacementJournal.verifyPrefix(order.plan(),
                                    progress.verifiedCells(), reader::prefix);
                            if (prefix.observation() != ShelterPlacementJournal.PrefixObservation.MATCH) {
                                return false;
                            }
                        }
                        for (var building : records.completed()) {
                            if (ShelterWorkReservations.verifyCompleted(building, reader::prefix).isErr()) {
                                return false;
                            }
                        }
                        return authority.confirmed(candidate);
                    }

                    @Override
                    public void forceDirectory(Path directory) throws IOException {
                        authority.forceDirectory(directory);
                    }
                });
    }

    /** Attach from a host-owned selected-generation root; no fallback or native save authority. */
    public static Result<ServerSimulationLifecycle.RecoveredShelter, ShelterWorkReservations.Failure>
            attachSelectedGeneration(ServerSimulationLifecycle lifecycle,
            Path regionDirectory, int dataVersion, NamespacedId dimension, Path generationRoot,
            MemoryBudget budget, MemoryBackend backend, PlacementMaterialAvailability.Reader stock)
            throws IOException {
        return requireNonNull(lifecycle).attachRecoveredShelter(() -> {
            var selected = ShelterPlacementJournal.readSelectedRecovery(generationRoot, dimension);
            var records = selected.records();
            var reader = new MinecraftSavedShelterObservation.ColdReader(regionDirectory, dataVersion, dimension);
            return ShelterWorkReservations.recoverDomain(budget, backend, records.incomplete(),
                    records.completed(), reader::prefix, stock);
        });
    }
}
