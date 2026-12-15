package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

/** A physical identity is not consent. The world registry must match it independently. */
public interface TransportStockIdentity {
    record Stamp(UUID id, BlockPos position, String dimension) {
        public static final Codec<Stamp> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Stamp::id),
                BlockPos.CODEC.fieldOf("position").forGetter(Stamp::position),
                Codec.STRING.fieldOf("dimension").forGetter(Stamp::dimension)
        ).apply(instance, Stamp::new));

        public Stamp {
            Objects.requireNonNull(id);
            position = Objects.requireNonNull(position).immutable();
            Objects.requireNonNull(dimension);
        }

        public boolean at(BlockPos actual) { return position.equals(actual); }
        public boolean matches(BlockPos actual, String world) { return at(actual) && dimension.equals(world); }
    }

    Optional<Stamp> livingRealms$transportStamp();
    boolean livingRealms$bindTransportStamp(Stamp stamp);

    static Optional<UUID> observe(BarrelBlockEntity barrel) {
        if (!(barrel.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || barrel.isRemoved() || !((Object) barrel instanceof TransportStockIdentity identity)) {
            return Optional.empty();
        }
        return identity.livingRealms$transportStamp().filter(stamp -> stamp.matches(barrel.getBlockPos(),
                level.dimension().identifier().toString())).map(Stamp::id);
    }

    /** Only explicit owner-approved designation may allocate a stamp. Never allocate on load or read. */
    static Optional<UUID> bind(BarrelBlockEntity barrel) {
        if (!(barrel.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || barrel.isRemoved() || !((Object) barrel instanceof TransportStockIdentity identity)) {
            return Optional.empty();
        }
        var previous = observe(barrel);
        if (previous.isPresent()) return previous;
        var stamp = new Stamp(UUID.randomUUID(), barrel.getBlockPos(), level.dimension().identifier().toString());
        if (!identity.livingRealms$bindTransportStamp(stamp)) return Optional.empty();
        barrel.setChanged();
        return observe(barrel).filter(stamp.id()::equals);
    }
}
