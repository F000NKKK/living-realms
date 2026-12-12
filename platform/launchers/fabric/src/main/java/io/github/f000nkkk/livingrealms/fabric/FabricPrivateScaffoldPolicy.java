package io.github.f000nkkk.livingrealms.fabric;

import java.util.Collection;
import java.util.Set;

import net.fabricmc.loader.api.ModContainer;

/** Private vanilla/Fabric baseline only; an unrecognized mod may own a protection policy. */
final class FabricPrivateScaffoldPolicy {
    private static final Set<String> BASELINE = Set.of("java", "minecraft", "fabricloader", "fabric-api",
            "mixinextras", LivingRealmsMod.MOD_ID);

    private FabricPrivateScaffoldPolicy() {}

    static boolean allowed(Collection<ModContainer> mods) {
        boolean foundRealm = false;
        boolean foundApi = false;
        for (ModContainer mod : mods) {
            String id = mod.getMetadata().getId();
            foundRealm |= LivingRealmsMod.MOD_ID.equals(id);
            foundApi |= "fabric-api".equals(id);
            if (BASELINE.contains(id)) continue;
            // Trust bundled Fabric API modules, not arbitrary IDs sharing its prefix.
            if (!mod.getContainingMod().filter(parent -> "fabric-api".equals(parent.getMetadata().getId())).isPresent()) {
                return false;
            }
        }
        return foundRealm && foundApi;
    }
}
