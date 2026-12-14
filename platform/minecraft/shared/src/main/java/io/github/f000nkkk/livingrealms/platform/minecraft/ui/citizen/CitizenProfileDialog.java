package io.github.f000nkkk.livingrealms.platform.minecraft.ui.citizen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenFamilySnapshot;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenNutritionPolicy;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenResourcePolicy;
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

    public static void open(ServerPlayer player, Option<Appearance> appearance, Option<CitizenFamilySnapshot> family) {
        requireNonNull(player).openDialog(Holder.direct(create(appearance, family)));
    }

    public static void open(ServerPlayer player, Option<Appearance> appearance, Option<CitizenFamilySnapshot> family,
            int rationUnits, int debt) {
        requireNonNull(player).openDialog(Holder.direct(create(appearance, family, rationUnits, debt)));
    }

    static MultiActionDialog create(Option<Appearance> appearance, Option<CitizenFamilySnapshot> family) {
        return create(appearance, family, -1, -1);
    }

    static MultiActionDialog create(Option<Appearance> appearance, Option<CitizenFamilySnapshot> family, int rationUnits, int debt) {
        var profile = requireNonNull(appearance).match(value -> List.of(
                line("age", Component.translatable(KEY + "stage." + label(value.stage()))),
                line("sex", Component.translatable(KEY + "sex." + label(value.sex())))),
                () -> List.of(line("profile_unavailable")));
        var body = new ArrayList<>(profile);
        body.addAll(requireNonNull(family).match(CitizenProfileDialog::familyLines,
                () -> List.of(line("family.unavailable"))));
        int full = CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN;
        if (family.isSome()) {
            boolean knownRation = rationUnits >= 0 && rationUnits <= full;
            if (knownRation) {
                body.add(line("nutrition.ration", rationUnits, full));
                body.add(line(rationUnits == full ? "nutrition.fed" : rationUnits == 0 ? "nutrition.hungry" : "nutrition.partial"));
            }
            if (CitizenNutritionPolicy.validDebt(debt)) {
                body.add(line("nutrition.debt", debt, CitizenNutritionPolicy.MAX_DEBT));
                if (!knownRation) body.add(line("nutrition.ration_unknown"));
                else if (CitizenNutritionPolicy.workUnits(debt, rationUnits) < rationUnits)
                    body.add(line("nutrition.recovering"));
            }
        }
        var common = new CommonDialogData(Component.translatable(KEY + "title"), Optional.empty(),
                true, false, DialogAction.CLOSE, List.copyOf(body), List.of());
        var close = new ActionButton(new CommonButtonData(Component.translatable("gui.done"), BUTTON_WIDTH),
                Optional.empty());
        return new MultiActionDialog(common, List.of(close), Optional.empty(), 1);
    }

    /** Translation keys are the tab discriminator; provide plain-text fallback to vanilla clients. */
    private static List<PlainMessage> familyLines(CitizenFamilySnapshot family) {
        var lines = new ArrayList<PlainMessage>();
        switch (family.parentage()) {
            case UNKNOWN -> lines.add(line("family.parentage_unknown"));
            case UNRECORDED -> lines.add(line("family.parents_unrecorded"));
            case RECORDED -> {
                lines.add(line("family.mother", relation(family.mother())));
                lines.add(line("family.father", relation(family.father())));
            }
        }
        lines.add(line("family.children_known", family.knownChildren()));
        for (var child : family.children()) lines.add(line("family.child", reference(child)));
        return List.copyOf(lines);
    }

    private static Component relation(Option<UUID> relative) {
        return relative.match(CitizenProfileDialog::reference,
                () -> Component.translatable(KEY + "family.relative_unavailable"));
    }

    private static Component reference(UUID relative) {
        return Component.literal(relative.toString().substring(0, 8));
    }

    private static String label(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static PlainMessage line(String key, Object... args) {
        return new PlainMessage(Component.translatable(KEY + key, args), BODY_WIDTH);
    }
}
