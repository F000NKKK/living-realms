package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;

/** Native server-owned control panel. Buttons reuse the authenticated command adapter. */
final class RealmWandMenu {

    private static final String KEY = "gui.livingrealms.realm.";
    private static final String COMMAND = "/realm ";
    private static final String TYPE_LABEL = "zone_type.";
    private static final String LAYER_LABEL = "layer.";
    private static final String MODE = "mode ";
    private static final String TYPE = "type ";
    private static final String DRAFT_TYPE = "target type ";
    private static final String LAYER_TOGGLE = "layers toggle ";
    private static final String TARGET_REFRESH = "target refresh ";
    private static final String TARGET_REQUEST_DELETE = "target request_delete ";
    private static final String TARGET_DELETE = "target delete ";
    private static final int COLUMNS = 2;
    private static final int BUTTON_WIDTH = 150;
    private static final int BODY_WIDTH = 300;

    private RealmWandMenu() {}

    static void open(ServerPlayer player, MinecraftRealmZones zones) {
        if (!zones.isAvailable()) {
            player.sendSystemMessage(Component.translatable("message.livingrealms.realm.unavailable"));
            return;
        }
        var mode = zones.mode(player);
        var body = new ArrayList<DialogBody>();
        var actions = new ArrayList<ActionButton>();
        for (var candidate : RealmWandMode.values()) {
            if (candidate != mode) {
                actions.add(button(RealmModeCommands.label(candidate), MODE + candidate.name().toLowerCase(Locale.ROOT)));
            }
        }
        switch (mode) {
            case CREATE -> creation(player, zones, body, actions);
            case VIEW -> viewing(player, zones, body, actions);
            case EDIT -> editing(player, zones, body, actions);
        }
        for (var layer : zones.layerCatalog().stream().sorted(Comparator.comparing(NamespacedId::toString)).toList()) {
            var key = zones.layerVisible(player, layer) ? "hide_layer" : "show_layer";
            actions.add(button(Component.translatable(KEY + key, label(LAYER_LABEL, layer)), LAYER_TOGGLE + layer));
        }
        actions.add(button(Component.translatable(KEY + "reset_layers"), "layers reset"));
        var common = new CommonDialogData(Component.translatable(KEY + "mode_title", RealmModeCommands.label(mode)), Optional.empty(), true,
                false, DialogAction.CLOSE, List.copyOf(body), List.of());
        var close = new ActionButton(new CommonButtonData(Component.translatable("gui.done"), BUTTON_WIDTH),
                Optional.empty());
        player.openDialog(Holder.direct(new MultiActionDialog(common, List.copyOf(actions), Optional.of(close), COLUMNS)));
    }

    static boolean holdingWand(ServerPlayer player) {
        return player.getMainHandItem().getItem() instanceof RealmWandItem
                || player.getOffhandItem().getItem() instanceof RealmWandItem;
    }

    static void openDelete(ServerPlayer player, SpatialZone zone) {
        var definition = zone.definition();
        var warning = message(Component.translatable(KEY + "delete_warning", label(TYPE_LABEL, definition.type()),
                definition.bounds().min().toString(), definition.bounds().max().toString()));
        var common = new CommonDialogData(Component.translatable(KEY + "delete_title"), Optional.empty(), true,
                false, DialogAction.CLOSE, List.of(warning), List.of());
        var cancel = new ActionButton(new CommonButtonData(Component.translatable("gui.cancel"), BUTTON_WIDTH),
                Optional.empty());
        var confirm = button(Component.translatable(KEY + "delete_confirm"), TARGET_DELETE + targetArguments(zone));
        player.openDialog(Holder.direct(new MultiActionDialog(common, List.of(confirm), Optional.of(cancel), 1)));
    }

    private static String targetArguments(SpatialZone zone) {
        return zone.id() + " " + zone.revision().value();
    }

    private static void creation(ServerPlayer player, MinecraftRealmZones zones,
            List<DialogBody> body, List<ActionButton> actions) {
        var type = zones.selectedType(player);
        body.add(message(Component.translatable(KEY + "create_hint")));
        body.add(message(Component.translatable(KEY + "current_type", label(TYPE_LABEL, type))));
        addTypes(zones, actions, type, TYPE);
        if (zones.selectionBounds(player).isSome()) {
            actions.add(button(Component.translatable(KEY + "create"), "create"));
        }
        actions.add(button(Component.translatable(KEY + "clear_selection"), "clear"));
    }

    private static void viewing(ServerPlayer player, MinecraftRealmZones zones,
            List<DialogBody> body, List<ActionButton> actions) {
        body.add(message(Component.translatable(KEY + "view_hint")));
        addTarget(player, zones, body, actions);
        zones.currentEditTarget(player).inspect(zone -> {
            body.add(message(Component.translatable(KEY + "refresh_hint")));
            actions.add(button(Component.translatable(KEY + "refresh"), TARGET_REFRESH + targetArguments(zone)));
            actions.add(button(Component.translatable(KEY + "delete"), TARGET_REQUEST_DELETE + targetArguments(zone)));
        });
    }

    private static void editing(ServerPlayer player, MinecraftRealmZones zones,
            List<DialogBody> body, List<ActionButton> actions) {
        addTarget(player, zones, body, actions);
        if (zones.hasEditDraft(player)) {
            body.add(message(Component.translatable(KEY + "edit_hint")));
            zones.activeDraftType(player).inspect(type -> {
                body.add(message(Component.translatable(KEY + "current_type", label(TYPE_LABEL, type))));
                addTypes(zones, actions, type, DRAFT_TYPE);
            });
            actions.add(button(Component.translatable(KEY + "confirm"), "target confirm"));
            actions.add(button(Component.translatable(KEY + "cancel"), "target cancel"));
        } else if (zones.currentEditTarget(player).isSome()) {
            actions.add(button(Component.translatable(KEY + "begin"), "target begin"));
        } else {
            body.add(message(Component.translatable(KEY + "view_hint")));
        }
    }

    private static void addTarget(ServerPlayer player, MinecraftRealmZones zones,
            List<DialogBody> body, List<ActionButton> actions) {
        zones.currentEditTarget(player).inspect(zone -> {
            body.add(message(Component.translatable(KEY + "target", label(TYPE_LABEL, zone.definition().type()),
                    zone.revision().value(), zone.definition().bounds().min().toString(),
                    zone.definition().bounds().max().toString())));
            actions.add(button(Component.translatable(KEY + "inspect"), "inspect"));
        });
        actions.add(button(Component.translatable(KEY + "clear_target"), "target clear"));
    }

    private static void addTypes(MinecraftRealmZones zones, List<ActionButton> actions,
            NamespacedId current, String command) {
        for (var type : zones.zoneTypes().stream().sorted(Comparator.comparing(NamespacedId::toString)).toList()) {
            if (!type.equals(current)) {
                actions.add(button(label(TYPE_LABEL, type), command + type));
            }
        }
    }

    private static Component label(String category, NamespacedId id) {
        return Component.translatableWithFallback(category + id.namespace() + "." + id.path(), id.path());
    }

    private static PlainMessage message(Component text) {
        return new PlainMessage(text, BODY_WIDTH);
    }

    private static ActionButton button(Component label, String action) {
        return new ActionButton(new CommonButtonData(label, BUTTON_WIDTH),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(COMMAND + action))));
    }
}
