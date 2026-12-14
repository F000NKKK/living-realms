package io.github.f000nkkk.livingrealms.platform.minecraft.ui.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementNames;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementDevelopment;
import io.github.f000nkkk.livingrealms.core.settlement.StarterFarm;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.MarkerView;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.PolityMember;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenWorldContracts.PopulationStatus;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.server.dialog.action.StaticAction;
import io.github.f000nkkk.livingrealms.platform.ui.settlement.SettlementRosterPage;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.NoticeDialog;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.dialog.action.ParsedTemplate;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;

/** Native private snapshot and revision-qualified rename actions; the server reauthorizes every submission. */
public final class SettlementDialog {

    private static final String KEY = "gui.livingrealms.settlement.";
    private static final int BODY_WIDTH = 260;
    private static final String SETTLEMENT_INPUT = "settlement_name";
    private static final String STATE_INPUT = "state_name";
    public static final String RENAME_SETTLEMENT = "settlement_name_at";
    public static final String RENAME_POLITY = "state_name_at";
    public static final String AUTOSAVE_HINT = KEY + "autosave_hint";
    public static final String AUTOSAVE_RECEIPT = KEY + "autosave_receipt";
    public static final String AUTOSAVE_SETTLEMENT = "settlement_name_auto";
    public static final String AUTOSAVE_POLITY = "state_name_auto";
    public static final String PREVIEW_SHELTER = "settlement_preview_shelter";
    public static final String ROSTER_PAGE = "settlement_page";
    public static final String PICKUP = "settlement_pickup";
    public static final String PICKUP_CONFIRM = "settlement_pickup_confirm";
    public static final String PICKUP_CANCEL = "settlement_pickup_cancel";

    public record SupplyStatus(Component item, int ordered, int reserve) {}

    public record BuilderStatus(UUID token, BlockPoint destination, String statusLabel, boolean waiting,
            boolean approvalPending, boolean approved, Optional<SupplyStatus> supply) {}

    private SettlementDialog() {}

    public static void open(ServerPlayer player, String commandRoot, MarkerView view, BlockPoint anchor, List<PolityMember> members,
            Map<UUID, PopulationStatus> population, String settlementName, String polityName, int requestedPage,
            Optional<BlockPoint> constructionStock, Optional<BlockPoint> selectedBarrel, Optional<BuilderStatus> builder,
            Optional<Cuboid> trail, Optional<Cuboid> grove, Optional<Cuboid> workshop, boolean markedBench, boolean markedStone, Optional<Cuboid> quarrySelection) {
        var settlement = view.settlement();
        var local = population.getOrDefault(settlement.id(), PopulationStatus.EMPTY);
        var title = Component.translatable(KEY + (settlement.id().equals(view.polity()) ? "capital_title" : "dependent_title"));
        var body = new ArrayList<>(List.of(
                        line("settlement_name", displayName(settlementName)),
                        line("state_name", displayName(polityName)),
                        line("population", local.total()),
                        line("placement_status", local.placed(), local.waiting()),
                        line("anchor", anchor.x(), anchor.y(), anchor.z())));
        if (local.waiting() > 0) body.add(line("waiting_hint"));
        var statePopulation = members.stream().map(member -> population.getOrDefault(member.id(), PopulationStatus.EMPTY))
                .reduce(PopulationStatus.EMPTY, PopulationStatus::plus);
        body.add(line("polity_summary", members.size(), statePopulation.total()));
        var page = SettlementRosterPage.of(members, requestedPage);
        body.add(line("roster_page", page.index() + 1, page.pageCount()));
        for (var member : page.rows()) {
            body.add(line(member.id().equals(view.polity()) ? "member_capital" : "member_dependent",
                    displayName(member.name()), member.dimension().toString(), member.anchor().x(), member.anchor().y(), member.anchor().z(),
                    population.getOrDefault(member.id(), PopulationStatus.EMPTY).total()));
        }
        body.add(line("development_hint"));
        body.add(line("shelter_hint"));
        body.add(line("shelter_barrel_hint"));
        constructionStock.ifPresent(point -> body.add(line("shelter_stock_location", point.x(), point.y(), point.z())));
        builder.ifPresent(value -> {
            body.add(line(value.statusLabel(), value.destination().x(), value.destination().y(), value.destination().z()));
            value.supply().ifPresent(supply ->
                    body.add(line("shelter_supply_order", supply.item(), supply.ordered(), supply.reserve())));
            if (value.approved() || value.approvalPending()) {
                body.add(line(value.approved() ? "shelter_approval_saved" : "shelter_approval_pending"));
            }
        });
        body.add(line("snapshot"));
        var inputs = new ArrayList<Input>();
        var actions = new ArrayList<ActionButton>();
        actions.add(action("development", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " development"));
        inputs.add(nameInput(SETTLEMENT_INPUT, settlementName));
        actions.add(renameButton(commandRoot, RENAME_SETTLEMENT, SETTLEMENT_INPUT, view, "save_settlement_name"));
        if (settlement.id().equals(view.polity())) {
            inputs.add(nameInput(STATE_INPUT, polityName));
            actions.add(renameButton(commandRoot, RENAME_POLITY, STATE_INPUT, view, "save_state_name"));
        }
        if (page.hasPrevious()) {
            actions.add(pageButton(commandRoot, view, page.index() - 1, "roster_previous"));
        }
        if (page.hasNext()) {
            actions.add(pageButton(commandRoot, view, page.index() + 1, "roster_next"));
        }
        constructionStock.ifPresent(stock -> actions.add(action("starter_craft", "/" + commandRoot + " "
                + PREVIEW_SHELTER + " " + settlement.id() + " " + settlement.revision().value() + " starter_craft "
                + stockArgument(stock))));
        workshop.filter(ignored -> constructionStock.isPresent()).ifPresent(support ->
                {
                    String task = markedBench ? "starter_pickaxe" : markedStone ? "starter_stone" : "starter_workshop";
                    actions.add(action(task, "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                            + settlement.id() + " " + settlement.revision().value() + " " + task + " " + trailArgument(support)));
                });
        if (markedBench && constructionStock.isPresent()) {
            workshop.ifPresent(site -> actions.add(action("starter_stone_pickaxe", "/" + commandRoot + " "
                    + PREVIEW_SHELTER + " " + settlement.id() + " " + settlement.revision().value()
                    + " starter_stone_pickaxe " + trailArgument(site))));
        }
        grove.ifPresent(plot -> actions.add(action("wood_survey", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " wood_survey " + trailArgument(plot))));
        grove.ifPresent(plot -> actions.add(action("wood_harvest", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " wood_harvest " + trailArgument(plot))));
        trail.ifPresent(strip -> actions.add(action("trail_build", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " trail " + trailArgument(strip))));
        actions.add(action("shelter_preview", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value()));
        actions.add(action("shelter_vanilla_materials", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " vanilla_materials"));
        actions.add(action("shelter_route", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " route"));
        actions.add(action("shelter_suggest", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " suggest"));
        String buildCommand = "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value();
        quarrySelection.ifPresent(area ->
                actions.add(action("shelter_supply_quarry", buildCommand + " supply_quarry " + trailArgument(area))));
        if (builder.isPresent()) {
            var status = builder.orElseThrow();
            if (!status.approvalPending()) {
                if (status.waiting() && !status.approved()) {
                    actions.add(action("shelter_stage_approve", buildCommand + " stage_approve " + status.token()));
                }
                actions.add(action("shelter_stage_cancel", buildCommand + " stage_cancel " + status.token()));
            }
        } else if (constructionStock.isPresent()) {
            actions.add(action("shelter_build", buildCommand + " build"));
        }
        actions.add(action("shelter_barrel", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                + settlement.id() + " " + settlement.revision().value() + " barrel"));
        selectedBarrel.filter(point -> !constructionStock.equals(Optional.of(point))).ifPresent(point ->
                actions.add(action("shelter_stock_assign", "/" + commandRoot + " " + PREVIEW_SHELTER + " "
                        + settlement.id() + " " + settlement.revision().value() + " assign " + stockArgument(point))));
        actions.add(action("pickup", "/" + commandRoot + " " + PICKUP + " "
                + settlement.id() + " " + settlement.revision().value()));
        var common = new CommonDialogData(title, Optional.empty(), true, false, DialogAction.CLOSE,
                List.copyOf(body), List.copyOf(inputs));
        player.openDialog(Holder.direct(new MultiActionDialog(common, List.copyOf(actions),
                Optional.of(NoticeDialog.DEFAULT_ACTION), 1)));
    }

    public static void farmMaintenance(ServerPlayer player, String root, UUID settlement, long revision,
            Cuboid field, Optional<BlockPoint> stock, Optional<StarterFarm.Crop> activeCrop) {
        var body = new ArrayList<PlainMessage>();
        body.add(line("farm_auto_hint"));
        body.add(line("farm_auto_bound", field.min().toString(), field.max().toString()));
        if (activeCrop.isPresent()) body.add(line("farm_auto_active",
                Component.translatable(KEY + "farm_plant_" + activeCrop.orElseThrow().id())));
        else body.add(line("farm_auto_inactive"));
        if (stock.isEmpty()) body.add(line("farm_auto_stock_hint"));
        var command = "/" + root + " " + PREVIEW_SHELTER + " " + settlement + " " + revision;
        var actions = new ArrayList<ActionButton>();
        stock.ifPresent(point -> {
            for (var crop : StarterFarm.Crop.values()) {
                actions.add(action("farm_auto_" + crop.id(), command + " farm_auto_set "
                        + crop.id() + " " + trailArgument(field) + " " + stockArgument(point)));
            }
        });
        if (activeCrop.isPresent()) actions.add(action("farm_auto_stop", command + " farm_auto_stop"));
        actions.add(action("development", command + " development"));
        var common = new CommonDialogData(Component.translatable(KEY + "farm_auto"), Optional.empty(),
                true, false, DialogAction.CLOSE, List.copyOf(body), List.of());
        player.openDialog(Holder.direct(new MultiActionDialog(common, List.copyOf(actions),
                Optional.of(NoticeDialog.DEFAULT_ACTION), 1)));
    }

    public static void development(ServerPlayer player, String root, UUID settlement, long revision,
            SettlementDevelopment.Housing housing, SettlementDevelopment.Food food, boolean constructionAvailable,
            boolean supplyAllowed, Optional<Cuboid> supplySelection, Optional<StarterFarm.Survey> farm,
            Optional<Cuboid> farmSelection, Optional<Cuboid> breadBench, Optional<BlockPoint> bakeryStock,
            Optional<BlockPoint> assignedRationStock, Optional<BlockPoint> rationSelection,
            boolean rationEnabled, long dailyDemand, long rationDay, long lastDemand, int lastConsumed, int bakeryTarget) {
        var body = new ArrayList<PlainMessage>();
        body.add(line("development_objective"));
        body.add(line("development_population", housing.residents(), housing.expectedBirths(), housing.waiting()));
        body.add(line("development_beds", housing.verifiedBeds(), housing.targetBeds(), housing.missingBeds()));
        body.add(line("development_homes", housing.homes(), housing.unknownHomes()));
        body.add(line("development_" + housing.next().name().toLowerCase(java.util.Locale.ROOT)));
        if (!constructionAvailable && housing.missingBeds() > 0) body.add(line("development_construction_unavailable"));
        body.add(line("development_food_objective", food.targetUnits()));
        if (food.verified()) body.add(line("development_food_progress", food.units(), food.targetUnits(), food.missingUnits()));
        else body.add(line("development_food_unknown"));
        body.add(line("development_food_" + food.next().name().toLowerCase(java.util.Locale.ROOT)));
        if (!supplyAllowed) body.add(line("development_food_permission"));
        else if (supplySelection.isEmpty() && food.next() != SettlementDevelopment.FoodNext.READY) {
            body.add(line("development_food_select"));
        }
        if (housing.next() == SettlementDevelopment.Next.HOUSING_READY && food.next() == SettlementDevelopment.FoodNext.READY) {
            body.add(line("development_growth_ready"));
        }
        body.add(line("ration_demand", dailyDemand));
        body.add(line(rationEnabled ? "ration_active" : "ration_inactive"));
        assignedRationStock.ifPresent(stock -> body.add(line("ration_stock_location", stock.x(), stock.y(), stock.z())));
        rationSelection.ifPresent(stock -> body.add(line("ration_selected_location", stock.x(), stock.y(), stock.z())));
        if (rationDay >= 0) body.add(line("ration_result", rationDay, lastConsumed, lastDemand, lastDemand - lastConsumed));
        body.add(line("bread_hint"));
        body.add(bakeryTarget > 0 ? line("bakery_active", bakeryTarget) : line("bakery_inactive"));
        body.add(line("farm_objective", StarterFarm.MIN_CELLS, StarterFarm.MAX_CELLS));
        if (farm.isEmpty()) body.add(line("farm_unregistered"));
        else {
            var survey = farm.orElseThrow();
            body.add(line("farm_" + survey.status().name().toLowerCase(java.util.Locale.ROOT)));
            if (survey.status() == StarterFarm.Status.READY || survey.status() == StarterFarm.Status.NEED_SEEDING) {
                body.add(line("farm_progress", survey.planted(), survey.cells(), survey.mature()));
            }
        }
        var common = new CommonDialogData(Component.translatable(KEY + "development"), Optional.empty(),
                true, false, DialogAction.CLOSE, List.copyOf(body), List.of());
        var command = "/" + root + " " + PREVIEW_SHELTER + " " + settlement + " " + revision;
        var actions = new ArrayList<ActionButton>();
        if (housing.next() == SettlementDevelopment.Next.ASSIGN_STOCK) {
            actions.add(action("shelter_barrel", command + " barrel"));
        }
        if (housing.next() == SettlementDevelopment.Next.BUILD_HOME
                || housing.next() == SettlementDevelopment.Next.FURNISH_OR_EXPAND) {
            actions.add(action("shelter_suggest", command + " suggest"));
        }
        if (supplyAllowed) supplySelection.ifPresent(bounds ->
                actions.add(action("development_food_register_action", command + " food_register " + trailArgument(bounds))));
        if (supplyAllowed) farmSelection.ifPresent(bounds ->
                actions.add(action("farm_register", command + " farm_register " + trailArgument(bounds))));
        if (constructionAvailable && farm.isPresent()) actions.add(action("farm_auto", command + " farm_auto"));
        if (constructionAvailable && farm.filter(survey -> (survey.status() == StarterFarm.Status.READY || survey.status() == StarterFarm.Status.NEED_SEEDING)
                && survey.mature() > 0).isPresent()) {
            actions.add(action("farm_harvest", command + " farm_harvest"));
        }
        if (constructionAvailable && farm.filter(survey ->
                (survey.status() == StarterFarm.Status.READY || survey.status() == StarterFarm.Status.NEED_SEEDING)
                && survey.planted() < survey.cells()).isPresent()) {
            for (var crop : StarterFarm.Crop.values()) {
                actions.add(action("farm_plant_" + crop.id(), command + " farm_plant " + crop.id()));
            }
        }
        if (constructionAvailable && farm.filter(survey ->
                (survey.status() == StarterFarm.Status.READY || survey.status() == StarterFarm.Status.NEED_SEEDING)
                ).isPresent()) {
            actions.add(action("farm_collect", command + " farm_collect"));
        }
        if (constructionAvailable) breadBench.ifPresent(bounds -> {
            actions.add(action("bread_craft", command + " bread_craft " + trailArgument(bounds)));
            bakeryStock.ifPresent(stock -> {
                for (int target : new int[]{16, 32, 64}) {
                    actions.add(action("bakery_target_" + target, command + " bakery_set "
                            + trailArgument(bounds) + " " + stockArgument(stock) + " " + target));
                }
            });
        });
        if (constructionAvailable && bakeryTarget > 0) actions.add(action("bakery_stop", command + " bakery_stop"));
        if (constructionAvailable) rationSelection.ifPresent(stock ->
                actions.add(action(assignedRationStock.isPresent() ? "ration_reassign" : "ration_enable",
                        command + " ration_enable " + stockArgument(stock))));
        actions.add(action("development", command + " development"));
        player.openDialog(Holder.direct(new MultiActionDialog(common, List.copyOf(actions),
                Optional.of(NoticeDialog.DEFAULT_ACTION), 1)));
    }

    public static void nameReceipt(ServerPlayer player, UUID request, String result, long revision) {
        var title = Component.translatableWithFallback(AUTOSAVE_RECEIPT, "Settlement name update",
                request.toString(), result, Long.toString(revision));
        var common = new CommonDialogData(title, Optional.empty(), true, false, DialogAction.CLOSE, List.of(), List.of());
        player.openDialog(Holder.direct(new NoticeDialog(common, NoticeDialog.DEFAULT_ACTION)));
    }

    public static void confirmPickup(ServerPlayer player, String root, UUID token) {
        var common = new CommonDialogData(Component.translatable(KEY + "pickup_title"), Optional.empty(),
                true, false, DialogAction.CLOSE, List.of(line("pickup_warning")), List.of());
        player.openDialog(Holder.direct(new MultiActionDialog(common, List.of(
                action("pickup_cancel", "/" + root + " " + PICKUP_CANCEL + " " + token),
                action("pickup_confirm", "/" + root + " " + PICKUP_CONFIRM + " " + token)),
                Optional.of(NoticeDialog.DEFAULT_ACTION), 1)));
    }

    public static String trailArgument(Cuboid strip) {
        return stockArgument(strip.min()) + "_" + stockArgument(strip.max());
    }

    public static String stockArgument(BlockPoint point) {
        return point.x() + "_" + point.y() + "_" + point.z();
    }

    private static ActionButton action(String label, String command) {
        return new ActionButton(new CommonButtonData(Component.translatable(KEY + label), BODY_WIDTH),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(command))));
    }

    private static ActionButton pageButton(String root, MarkerView view, int index, String label) {
        var command = "/" + root + " " + ROSTER_PAGE + " " + view.settlement().id() + " " + index;
        return new ActionButton(new CommonButtonData(Component.translatable(KEY + label), BODY_WIDTH),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(command))));
    }

    private static Input nameInput(String key, String initial) {
        return new Input(key, new TextInput(BODY_WIDTH, Component.translatable(KEY + key + "_input"),
                true, initial, SettlementNames.MAX_LENGTH, Optional.empty()));
    }

    private static ActionButton renameButton(String root, String command, String input, MarkerView view, String label) {
        var settlement = view.settlement();
        // Only the final greedy-string argument is user input; identifiers and revision are fixed at opening.
        var text = "/" + root + " " + command + " " + settlement.id() + " "
                + settlement.revision().value() + " $(" + input + ")";
        var template = ParsedTemplate.CODEC.parse(JsonOps.INSTANCE, new JsonPrimitive(text)).getOrThrow();
        return new ActionButton(new CommonButtonData(Component.translatable(KEY + label), Optional.of(Component.translatable(AUTOSAVE_HINT)), BODY_WIDTH),
                Optional.of(new CommandTemplate(template)));
    }

    private static Component displayName(String name) {
        return name.isEmpty() ? Component.translatable(KEY + "unnamed") : Component.literal(name);
    }

    private static PlainMessage line(String key, Object... args) {
        return new PlainMessage(Component.translatable(KEY + key, args), BODY_WIDTH);
    }
}
