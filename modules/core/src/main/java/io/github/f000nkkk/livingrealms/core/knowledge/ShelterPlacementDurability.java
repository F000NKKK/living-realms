package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.file.Path;

import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

/**
 * Blocking file metadata barrier for an exclusive, pre-existing local journal
 * directory. Successful directory forcing is necessary but not a proof of
 * native world durability. The supplied proof must be detached, independently
 * established by the host, and cover the exact checkpoint's physical and
 * logical effects. Unsupported filesystems must fail closed.
 */
public final class ShelterPlacementDurability implements ShelterPlacementFiles.Durability {
    @FunctionalInterface
    public interface CheckpointProof {
        boolean confirmed(ShelterWorkReservations.AppliedCheckpoint checkpoint);
    }

    private final Path pendingDirectory;
    private final Path receiptDirectory;
    private final CheckpointProof proof;
    private final DirectorySync directorySync;

    public ShelterPlacementDurability(Path pendingPath, Path receiptPath, CheckpointProof proof,
            DirectorySync directorySync) {
        pendingDirectory = parent(pendingPath);
        receiptDirectory = parent(receiptPath);
        this.proof = requireNonNull(proof);
        this.directorySync = requireNonNull(directorySync);
    }

    private static Path parent(Path path) {
        var directory = requireNonNull(path).toAbsolutePath().normalize().getParent();
        if (directory == null) {
            throw new IllegalArgumentException("Placement record must have a parent directory");
        }
        return directory;
    }

    @Override
    public void confirm(ShelterPlacementDispatch.Request request) throws IOException {
        switch (requireNonNull(request)) {
            case ShelterPlacementDispatch.SaveIntent ignored -> force(pendingDirectory);
            case ShelterPlacementDispatch.RemoveIntent ignored -> force(pendingDirectory);
            case ShelterPlacementDispatch.SaveCheckpoint(var checkpoint) -> {
                if (!proof.confirmed(checkpoint)) {
                    throw new IOException("Physical and logical shelter checkpoint is not confirmed");
                }
                force(receiptDirectory);
            }
        }
    }

    private void force(Path directory) throws IOException {
        try {
            if (directorySync.force(directory) != DirectorySync.Outcome.FORCED) {
                throw new IOException("Placement directory durability is unsupported");
            }
        } catch (UnsupportedOperationException failure) {
            throw new IOException("Placement directory durability is unsupported", failure);
        }
    }
}
