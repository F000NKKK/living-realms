package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

import static java.util.Objects.requireNonNull;

/** Vanilla item interaction; client prediction never mutates authoritative selections. */
public final class RealmWandItem extends Item {

    public static final String PATH = "realm_wand";
    public static final Identifier ID = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, PATH);
    public static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, ID);

    private final MinecraftRealmZones zones;

    public RealmWandItem(MinecraftRealmZones zones) {
        super(new Item.Properties().setId(KEY).stacksTo(1));
        this.zones = requireNonNull(zones);
    }

    public static boolean holdingWand(Player player) {
        return player.getInventory().getSelectedItem().getItem() instanceof RealmWandItem
                || player.getOffhandItem().getItem() instanceof RealmWandItem;
    }

    /** Air use falls back to the control panel only without a live HUD; sneak-use cycles mode. */
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) {
            if (player.isShiftKeyDown()) {
                zones.cycleMode(serverPlayer);
            } else if (!zones.hasLiveHud(serverPlayer)) {
                zones.openWandMenu(serverPlayer);
            }
        }
        return InteractionResult.SUCCESS;
    }

    /** Right click sets the first corner; sneak-right click sets the second. */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player) {
            var pos = context.getClickedPos();
            zones.selectBlock(player, new BlockPoint(pos.getX(), pos.getY(), pos.getZ()),
                    !player.isShiftKeyDown());
        }
        return InteractionResult.SUCCESS;
    }
}
