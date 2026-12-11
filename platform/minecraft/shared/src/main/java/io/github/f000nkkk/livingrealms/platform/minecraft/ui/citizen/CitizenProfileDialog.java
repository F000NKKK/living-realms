package io.github.f000nkkk.livingrealms.platform.minecraft.ui.citizen;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;

import static java.util.Objects.requireNonNull;

/** One read-only server snapshot; no action can send a command or change the citizen. */
public final class CitizenProfileDialog {
    static final String KEY = "gui.livingrealms.citizen.";
    private static final int BODY_WIDTH = 260;
    private static final int BUTTON_WIDTH = 100;

    public record Appearance(CitizenLifeProfile.Stage stage, CitizenLifeProfile.Sex sex) {
        public Appearance {
            requireNonNull(stage);
            requireNonNull(sex);
        }
    }

    private CitizenProfileDialog() {}

    public static void open(ServerPlayer player, Option<Appearance> appearance) {
        requireNonNull(player).openDialog(Holder.direct(create(appearance)));
    }

    static MultiActionDialog create(Option<Appearance> appearance) {
        var body = requireNonNull(appearance).match(value -> List.of(
                line("age", Component.translatable(KEY + "stage." + label(value.stage()))),
                line("sex", Component.translatable(KEY + "sex." + label(value.sex())))),
                () -> List.of(line("profile_unavailable")));
        var common = new CommonDialogData(Component.translatable(KEY + "title"), Optional.empty(),
                true, false, DialogAction.CLOSE, List.copyOf(body), List.of());
        var close = new ActionButton(new CommonButtonData(Component.translatable("gui.done"), BUTTON_WIDTH),
                Optional.empty());
        return new MultiActionDialog(common, List.of(close), Optional.empty(), 1);
    }

    private static String label(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static PlainMessage line(String key, Object... args) {
        return new PlainMessage(Component.translatable(KEY + key, args), BODY_WIDTH);
    }
}
