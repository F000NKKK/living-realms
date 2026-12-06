package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalComponentStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.ScratchError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Owner-confined registry of live entities. Component attachment is a separate ECS layer. */
public final class EntityRegistry {

    private final UUID registryId;
    private final GenerationalComponentStorage entities;

    private EntityRegistry(GenerationalComponentStorage entities, UUID registryId) {
        this.entities = entities;
        this.registryId = registryId;
    }

    /** Registry identity is newly generated, not reused from persistent world metadata. */
    public static Result<EntityRegistry, ScratchError> allocate(ArenaStorage arena, int capacity) {
        UUID id = UUID.randomUUID();
        return GenerationalComponentStorage.allocate(arena, capacity, List.of())
                .map(entities -> new EntityRegistry(entities, id));
    }

    public UUID registryId() {
        return registryId;
    }

    public int capacity() {
        return entities.capacity();
    }

    public int size() {
        return entities.size();
    }

    public int availableCount() {
        return entities.availableCount();
    }

    public long byteSize() {
        return entities.byteSize();
    }

    /** Cold boundary API. No per-entity object is stored in the registry. */
    public Option<EntityRef> tryCreate() {
        return tryCreate(EntityRef::new);
    }

    Option<EntityRef> tryCreate(BiFunction<UUID, Long, EntityRef> factory) {
        long handle = entities.tryAcquire();
        if (handle == GenerationalSlots.NO_HANDLE) {
            return none();
        }
        try {
            return some(factory.apply(registryId, handle));
        } catch (RuntimeException | Error failure) {
            entities.release(handle);
            throw failure;
        }
    }

    /** Hot path: packed references are valid only within this registry. */
    public long tryCreateLocal() {
        return entities.tryAcquire();
    }

    public boolean isLiveLocal(long handle) {
        return entities.isLive(handle);
    }

    public boolean isLive(EntityRef ref) {
        entities.size();
        return registryId.equals(requireNonNull(ref).registryId()) && entities.isLive(ref.handle());
    }

    /** Must be called after component detach once component stores are integrated. */
    public boolean destroyLocal(long handle) {
        return entities.release(handle);
    }

    public boolean destroy(EntityRef ref) {
        entities.size();
        return registryId.equals(requireNonNull(ref).registryId()) && entities.release(ref.handle());
    }

    public long handleAt(int row) {
        return entities.handleAt(row);
    }

    public EntityRef referenceAt(int row) {
        return new EntityRef(registryId, handleAt(row));
    }

    public int denseIndexLocal(long handle) {
        return entities.denseIndex(handle);
    }
}
