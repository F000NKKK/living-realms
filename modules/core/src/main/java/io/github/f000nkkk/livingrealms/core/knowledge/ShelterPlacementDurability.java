package io.github.f000nkkk.livingrealms.core.knowledge;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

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

    @FunctionalInterface
    interface DirectoryBarrier {
        void force(Path directory) throws IOException;
    }

    private final Path pendingDirectory;
    private final Path receiptDirectory;
    private final CheckpointProof proof;
    private final DirectoryBarrier barrier;

    public ShelterPlacementDurability(Path pendingPath, Path receiptPath, CheckpointProof proof) {
        this(pendingPath, receiptPath, proof, ShelterPlacementDurability::forceDirectory);
    }

    ShelterPlacementDurability(Path pendingPath, Path receiptPath, CheckpointProof proof, DirectoryBarrier barrier) {
        pendingDirectory = parent(pendingPath);
        receiptDirectory = parent(receiptPath);
        this.proof = requireNonNull(proof);
        this.barrier = requireNonNull(barrier);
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

    /**
     * Java providers may reject opening directories or forcing metadata.
     * Propagate failure; never fall back to a normal file or a no-op barrier.
     * Host must establish that its local provider and storage honor force.
     */
    private static void forceDirectory(Path directory) throws IOException {
        try (var channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }

    private void force(Path directory) throws IOException {
        try {
            barrier.force(directory);
        } catch (UnsupportedOperationException failure) {
            throw new IOException("Placement directory durability is unsupported", failure);
        }
    }
}
