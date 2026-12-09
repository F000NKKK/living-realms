package io.github.f000nkkk.livingrealms.platform.minecraft.ui.settlement;

import java.util.List;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.MarkerView;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.NoticeDialog;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;

/** Native private, read-only snapshot; caller already authenticated the exact anchor and owner. */
public final class SettlementDialog {

    private static final String KEY = "gui.livingrealms.settlement.";
    private static final int BODY_WIDTH = 260;

    private SettlementDialog() {}

    public static void open(ServerPlayer player, MarkerView view, BlockPoint anchor, int population) {
        var settlement = view.settlement();
        var title = Component.translatable(KEY + (settlement.id().equals(view.polity()) ? "capital_title" : "dependent_title"));
        var common = new CommonDialogData(title, Optional.empty(), true, false, DialogAction.CLOSE,
                List.of(
                        line("population", population),
                        line("dimension", settlement.dimension().toString()),
                        line("anchor", anchor.x(), anchor.y(), anchor.z()),
                        line("bounds_min", settlement.territory().min().x(), settlement.territory().min().y(),
                                settlement.territory().min().z()),
                        line("bounds_max", settlement.territory().max().x(), settlement.territory().max().y(),
                                settlement.territory().max().z()),
                        line("polity", view.polity().toString()),
                        line("identity", settlement.id().toString()),
                        line("revision", settlement.revision().value()),
                        line("snapshot")),
                List.of());
        player.openDialog(Holder.direct(new NoticeDialog(common, NoticeDialog.DEFAULT_ACTION)));
    }

    private static PlainMessage line(String key, Object... args) {
        return new PlainMessage(Component.translatable(KEY + key, args), BODY_WIDTH);
    }
}
