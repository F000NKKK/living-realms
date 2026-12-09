package io.github.f000nkkk.livingrealms.platform.minecraft.ui.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.MarkerView;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.PolityMember;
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
    private static final int MAX_MEMBER_ROWS = 12;

    private SettlementDialog() {}

    public static void open(ServerPlayer player, MarkerView view, BlockPoint anchor, List<PolityMember> members,
            Map<UUID, Integer> population, String settlementName, String polityName) {
        var settlement = view.settlement();
        var title = Component.translatable(KEY + (settlement.id().equals(view.polity()) ? "capital_title" : "dependent_title"));
        var body = new ArrayList<>(List.of(
                        line("settlement_name", displayName(settlementName)),
                        line("state_name", displayName(polityName)),
                        line("population", population.getOrDefault(settlement.id(), 0)),
                        line("dimension", settlement.dimension().toString()),
                        line("anchor", anchor.x(), anchor.y(), anchor.z()),
                        line("bounds_min", settlement.territory().min().x(), settlement.territory().min().y(),
                                settlement.territory().min().z()),
                        line("bounds_max", settlement.territory().max().x(), settlement.territory().max().y(),
                                settlement.territory().max().z()),
                        line("polity", view.polity().toString()),
                        line("identity", settlement.id().toString()),
                        line("revision", settlement.revision().value())));
        int total = members.stream().mapToInt(member -> population.getOrDefault(member.id(), 0)).sum();
        body.add(line("polity_summary", members.size(), total));
        for (var member : members.stream().limit(MAX_MEMBER_ROWS).toList()) {
            body.add(line(member.id().equals(view.polity()) ? "member_capital" : "member_dependent",
                    displayName(member.name()), member.dimension().toString(), member.anchor().x(), member.anchor().y(), member.anchor().z(),
                    population.getOrDefault(member.id(), 0)));
        }
        if (members.size() > MAX_MEMBER_ROWS) {
            body.add(line("member_more", members.size() - MAX_MEMBER_ROWS));
        }
        body.add(line("snapshot"));
        var common = new CommonDialogData(title, Optional.empty(), true, false, DialogAction.CLOSE,
                List.copyOf(body), List.of());
        player.openDialog(Holder.direct(new NoticeDialog(common, NoticeDialog.DEFAULT_ACTION)));
    }

    private static Component displayName(String name) {
        return name.isEmpty() ? Component.translatable(KEY + "unnamed") : Component.literal(name);
    }

    private static PlainMessage line(String key, Object... args) {
        return new PlainMessage(Component.translatable(KEY + key, args), BODY_WIDTH);
    }
}
