package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/**
 * Short-lived owner-thread access scope. Construct per request from the
 * authenticated server player and server-resolved dimension, never packet
 * claims. This is not a network handler or an authentication provider.
 */
public final class PlayerZoneAccess {

    private final SpatialZoneRegistry registry;
    private final UUID actor;
    private final NamespacedId dimension;

    public PlayerZoneAccess(SpatialZoneRegistry registry, UUID actor, NamespacedId dimension) {
        this.registry = requireNonNull(registry);
        this.actor = requireNonNull(actor);
        this.dimension = requireNonNull(dimension);
    }

    /** Hidden and nonexistent IDs share the same absence response. */
    public Option<SpatialZone> inspect(UUID id) {
        return registry.find(id).filter(this::visible);
    }

    public List<SpatialZone> intersecting(Cuboid bounds) {
        return registry.intersecting(dimension, bounds).stream().filter(this::visible).toList();
    }

    /** Unordered exact traversal; ownership is enforced before invoking the caller. */
    public void visitIntersecting(Cuboid bounds, Consumer<SpatialZone> visitor) {
        requireNonNull(visitor);
        registry.visitIntersecting(dimension, bounds, zone -> {
            if (visible(zone)) {
                visitor.accept(zone);
            }
        });
    }

    public Result<SpatialZone, ZoneMutationError> create(UUID id, NamespacedId type, Cuboid bounds) {
        return registry.create(actor, id, new ZoneDefinition(dimension, type, bounds));
    }

    public Result<SpatialZone, ZoneMutationError> edit(UUID id, Revision expected,
            NamespacedId type, Cuboid bounds) {
        return inspect(id).okOr(ZoneMutationError.NOT_FOUND)
                .andThen(zone -> registry.edit(actor, zone.id(), expected, new ZoneDefinition(dimension, type, bounds)));
    }

    public Result<SpatialZone, ZoneMutationError> refresh(UUID id, Revision expected) {
        return inspect(id).okOr(ZoneMutationError.NOT_FOUND)
                .andThen(zone -> registry.refresh(actor, zone.id(), expected));
    }

    public Result<SpatialZone, ZoneMutationError> remove(UUID id, Revision expected) {
        return inspect(id).okOr(ZoneMutationError.NOT_FOUND)
                .andThen(zone -> registry.remove(actor, zone.id(), expected));
    }

    private boolean visible(SpatialZone zone) {
        return zone.owner().equals(actor) && zone.definition().dimension().equals(dimension);
    }
}
