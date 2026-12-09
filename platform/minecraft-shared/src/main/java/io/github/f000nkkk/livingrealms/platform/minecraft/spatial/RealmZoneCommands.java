package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneMutationError;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.spatial.PlayerZoneAccess;
import io.github.f000nkkk.livingrealms.platform.spatial.SampleCaptureService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** Explicit command operations until the client tool modes and selection UI are available. */
final class RealmZoneCommands {

    private static final String ZONE = "zone";
    private static final String REVISION = "revision";
    private static final String TYPE = "type";
    private static final String LENGTH = "length";
    private static final String START = "start";
    private static final String SURVEY_ID = "survey_id";
    private static final int MATERIAL_PAGE_SIZE = 20;
    private static final int VIEW_LIMIT = 20;
    private static final String MESSAGE = "message.livingrealms.realm.";

    private RealmZoneCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> attach(
            LiteralArgumentBuilder<CommandSourceStack> root, MinecraftRealmZones zones) {
        return root.then(Commands.literal("preview_sample")
                        .then(Commands.literal("x").then(Commands.argument(LENGTH,
                                IntegerArgumentType.integer(1, SampleArchiveCodec.MAX_BLOCKS))
                                .executes(context -> preview(context, zones, SampleRepeat.Axis.X))))
                        .then(Commands.literal("z").then(Commands.argument(LENGTH,
                                IntegerArgumentType.integer(1, SampleArchiveCodec.MAX_BLOCKS))
                                .executes(context -> preview(context, zones, SampleRepeat.Axis.Z)))))
                .then(Commands.literal("survey_sample")
                        .then(surveyAxis("x", zones, SampleRepeat.Axis.X))
                        .then(surveyAxis("z", zones, SampleRepeat.Axis.Z)))
                .then(Commands.literal("survey_begin")
                        .then(beginAxis("x", zones, SampleRepeat.Axis.X))
                        .then(beginAxis("z", zones, SampleRepeat.Axis.Z)))
                .then(Commands.literal("survey_cancel").executes(context -> cancelSurvey(context, zones)))
                .then(Commands.literal("survey_result").executes(context -> completedSurvey(context, zones)))
                .then(Commands.literal("view").executes(context -> view(context, zones)))
                .then(Commands.literal("inspect").executes(context -> inspectTarget(context.getSource(), zones))
                        .then(Commands.argument(ZONE, StringArgumentType.word())
                        .executes(context -> inspect(context, zones))))
                .then(Commands.literal("edit").then(Commands.argument(ZONE, StringArgumentType.word())
                        .then(Commands.argument(REVISION, LongArgumentType.longArg(0))
                                .then(Commands.argument(TYPE, StringArgumentType.greedyString())
                                        .executes(context -> edit(context, zones))))))
                .then(Commands.literal("update").then(Commands.argument(ZONE, StringArgumentType.word())
                        .then(Commands.argument(REVISION, LongArgumentType.longArg(0))
                                .executes(context -> mutate(context, zones, false)))))
                .then(Commands.literal("erase").then(Commands.argument(ZONE, StringArgumentType.word())
                        .then(Commands.argument(REVISION, LongArgumentType.longArg(0))
                                .executes(context -> mutate(context, zones, true)))));
    }

    /** Registered only in the existing experimental server launch. */
    static void attachMaterialDemand(LiteralArgumentBuilder<CommandSourceStack> root, MinecraftRealmZones zones) {
        root.then(Commands.literal("survey_materials")
                .then(Commands.argument(SURVEY_ID, StringArgumentType.word())
                        .executes(context -> materialDemand(context, zones, 0))
                        .then(Commands.argument(START,
                                IntegerArgumentType.integer(0, SampleArchiveCodec.MAX_PALETTE - 1))
                                .executes(context -> materialDemand(context, zones,
                                        IntegerArgumentType.getInteger(context, START))))));
    }

    static void attachStorageDiscovery(LiteralArgumentBuilder<CommandSourceStack> root, MinecraftRealmZones zones) {
        root.then(Commands.literal("storage_begin")
                        .executes(context -> zones.beginStorageDiscovery(context.getSource().getPlayerOrException())))
                .then(Commands.literal("storage_cancel")
                        .executes(context -> zones.cancelStorageDiscovery(context.getSource().getPlayerOrException())))
                .then(Commands.literal("storage_result")
                        .executes(context -> storageResult(context, zones, 0))
                        .then(Commands.argument(START, IntegerArgumentType.integer(0,
                                io.github.f000nkkk.livingrealms.core.knowledge.StorageDiscoverySession.MAX_SOURCES - 1))
                                .executes(context -> storageResult(context, zones,
                                        IntegerArgumentType.getInteger(context, START)))));
    }

    private static int storageResult(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones, int start)
            throws CommandSyntaxException {
        var source = context.getSource();
        return zones.completedStorageDiscovery(source.getPlayerOrException()).match(result -> {
            var points = result.candidates();
            if (start != 0 && start >= points.size()) {
                return reject(source, "storage_offset");
            }
            int end = Math.min(start + VIEW_LIMIT, points.size());
            source.sendSuccess(() -> Component.translatable(MESSAGE + "storage_result", result.zone().id().toString(),
                    result.zone().revision().value(), start, end, points.size()), false);
            for (int index = start; index < end; index++) {
                var point = points.get(index);
                source.sendSuccess(() -> Component.translatable(MESSAGE + "storage_position",
                        point.x(), point.y(), point.z()), false);
            }
            if (end < points.size()) {
                source.sendSuccess(() -> Component.translatable(MESSAGE + "storage_next", end), false);
            }
            return 1;
        }, () -> reject(source, "storage_unavailable"));
    }

    private static int materialDemand(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones,
            int start) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        UUID surveyId;
        try {
            surveyId = UUID.fromString(StringArgumentType.getString(context, SURVEY_ID));
        } catch (IllegalArgumentException invalid) {
            return reject(source, "invalid_id");
        }
        return zones.completedMaterialDemand(player, surveyId).match(items -> {
            if (start != 0 && start >= items.size()) {
                return reject(source, "survey_materials_offset");
            }
            int end = Math.min(start + MATERIAL_PAGE_SIZE, items.size());
            source.sendSuccess(() -> Component.translatable(MESSAGE + "survey_materials_header",
                    surveyId.toString(), start, end, items.size()), false);
            for (int index = start; index < end; index++) {
                var item = items.get(index);
                source.sendSuccess(() -> Component.translatable(MESSAGE + "survey_materials_item",
                        item.item().toString(), item.count()), false);
            }
            if (end < items.size()) {
                source.sendSuccess(() -> Component.translatable(MESSAGE + "survey_materials_next",
                        surveyId.toString(), end), false);
            }
            return 1;
        }, error -> {
            source.sendFailure(Component.translatable(MESSAGE + "survey_materials_rejected", error.toString()));
            return 0;
        });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> surveyAxis(String name,
            MinecraftRealmZones zones, SampleRepeat.Axis axis) {
        return Commands.literal(name)
                .then(Commands.argument(ZONE, StringArgumentType.word())
                        .then(Commands.argument(REVISION, LongArgumentType.longArg(0))
                                .then(Commands.argument(LENGTH, IntegerArgumentType.integer(1, SampleArchiveCodec.MAX_BLOCKS))
                                        .then(Commands.argument(START, IntegerArgumentType.integer(0, SampleArchiveCodec.MAX_BLOCKS - 1))
                                                .executes(context -> survey(context, zones, axis))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> beginAxis(String name,
            MinecraftRealmZones zones, SampleRepeat.Axis axis) {
        return Commands.literal(name)
                .then(Commands.argument(ZONE, StringArgumentType.word())
                        .then(Commands.argument(REVISION, LongArgumentType.longArg(0))
                                .then(Commands.argument(LENGTH, IntegerArgumentType.integer(1, SampleArchiveCodec.MAX_BLOCKS))
                                        .executes(context -> runSurvey(context, zones, axis, true)))));
    }

    private static int completedSurvey(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var source = context.getSource();
        return zones.completedPublication(source.getPlayerOrException()).match(publication -> {
            var value = publication.survey();
            source.sendSuccess(() -> Component.translatable(MESSAGE + "survey_result_id",
                    publication.surveyId().toString()), false);
            source.sendSuccess(() -> Component.translatable(MESSAGE + "survey_result",
                    value.source().id().toString(), value.source().revision().value(),
                    value.destination().id().toString(), value.destination().revision().value(),
                    value.axis().name(), value.length(), value.bounds().min().toString(),
                    value.bounds().max().toString()), false);
            source.sendSuccess(() -> surveySummary(value.survey()), false);
            return 1;
        }, error -> {
            source.sendFailure(Component.translatable(MESSAGE + "preview_sample_rejected", error.toString()));
            return 0;
        });
    }

    private static int cancelSurvey(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var source = context.getSource();
        if (!zones.cancelSurvey(source.getPlayerOrException())) {
            return reject(source, "survey_unavailable");
        }
        source.sendSuccess(() -> Component.translatable(MESSAGE + "survey_cancelled"), false);
        return 1;
    }

    private static int survey(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones,
            SampleRepeat.Axis axis) throws CommandSyntaxException {
        return runSurvey(context, zones, axis, false);
    }

    private static int runSurvey(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones,
            SampleRepeat.Axis axis, boolean automatic) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        UUID destination;
        try {
            destination = UUID.fromString(StringArgumentType.getString(context, ZONE));
        } catch (IllegalArgumentException invalid) {
            return reject(source, "invalid_id");
        }
        var revision = new Revision(LongArgumentType.getLong(context, REVISION));
        int length = IntegerArgumentType.getInteger(context, LENGTH);
        var result = automatic ? zones.beginSurvey(player, destination, revision, axis, length)
                : zones.surveySample(player, destination, revision, axis, length, IntegerArgumentType.getInteger(context, START));
        return result.match(survey -> {
                    source.sendSuccess(() -> automatic
                            ? Component.translatable(MESSAGE + "survey_started", survey.total())
                            : surveySummary(survey), false);
                    return 1;
                }, error -> {
                    source.sendFailure(Component.translatable(MESSAGE + "preview_sample_rejected", error.toString()));
                    return 0;
                });
    }

    static Component surveySummary(SampleCaptureService.Survey survey) {
        var value = survey.observation();
        return Component.translatable(MESSAGE + "survey_sample",
                value.start(), value.next(), survey.total(), value.matching(), value.placementCandidates(),
                value.clearanceConflicts(), value.otherMismatches(), value.unavailable());
    }

    private static int preview(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones,
            SampleRepeat.Axis axis) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        return zones.previewSample(player, axis, IntegerArgumentType.getInteger(context, LENGTH)).match(preview -> {
            source.sendSuccess(() -> Component.translatable(MESSAGE + "preview_sample",
                    preview.period(), preview.width(), preview.height(), preview.cellCount(), preview.states().size(),
                    preview.bounds().min().toString(), preview.bounds().max().toString()), false);
            return 1;
        }, error -> {
            source.sendFailure(Component.translatable(MESSAGE + "preview_sample_rejected", error.toString()));
            return 0;
        });
    }

    private static int view(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        var pos = player.blockPosition();
        var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
        var bounds = zones.selectionBounds(player).unwrapOr(new Cuboid(point, point));
        var found = zones.access(player).intersecting(bounds);
        source.sendSuccess(() -> Component.translatable(MESSAGE + "view_count", found.size(), VIEW_LIMIT), false);
        found.stream().limit(VIEW_LIMIT).forEach(zone -> describe(source, zone));
        return 1;
    }

    private static int inspectTarget(CommandSourceStack source, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        return zones.currentEditTarget(player).match(zone -> {
            describe(source, zone);
            return 1;
        }, () -> reject(source, "target_invalid"));
    }

    private static int inspect(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        return withId(context, zones.access(player), (access, id) ->
                access.inspect(id).match(zone -> {
                    describe(source, zone);
                    return 1;
                }, () -> reject(source, "zone_missing")));
    }

    private static int edit(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        var revision = new Revision(LongArgumentType.getLong(context, REVISION));
        return withId(context, zones.access(player), (access, id) ->
                NamespacedId.parse(StringArgumentType.getString(context, TYPE)).match(type ->
                        zones.selectionBounds(player).match(bounds ->
                                access.edit(id, revision, type, bounds).match(zone -> {
                                    zones.clearSelection(player);
                                    describe(source, zone);
                                    return 1;
                                }, error -> rejected(source, error)),
                                () -> reject(source, "selection_rejected")),
                        error -> reject(source, "invalid_type")));
    }

    private static int mutate(CommandContext<CommandSourceStack> context, MinecraftRealmZones zones, boolean erase)
            throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        if (!zones.isAvailable()) {
            return reject(source, "unavailable");
        }
        var revision = new Revision(LongArgumentType.getLong(context, REVISION));
        return withId(context, zones.access(player), (access, id) -> {
            Result<SpatialZone, ZoneMutationError> result = erase
                    ? access.remove(id, revision) : access.refresh(id, revision);
            return result.match(zone -> {
                if (erase) {
                    source.sendSuccess(() -> Component.translatable(MESSAGE + "erased", zone.id().toString()), false);
                } else {
                    describe(source, zone);
                }
                return 1;
            }, error -> rejected(source, error));
        });
    }

    private static int withId(CommandContext<CommandSourceStack> context, PlayerZoneAccess access,
            java.util.function.ToIntBiFunction<PlayerZoneAccess, UUID> operation) {
        UUID id;
        try {
            id = UUID.fromString(StringArgumentType.getString(context, ZONE));
        } catch (IllegalArgumentException invalid) {
            return reject(context.getSource(), "invalid_id");
        }
        return operation.applyAsInt(access, id);
    }

    private static void describe(CommandSourceStack source, SpatialZone zone) {
        var definition = zone.definition();
        source.sendSuccess(() -> Component.translatable(MESSAGE + "zone_info", zone.id().toString(),
                definition.type().toString(), zone.revision().value(), zone.geometryRevision().value(),
                zone.contentRevision().value(), definition.bounds().min().toString(),
                definition.bounds().max().toString()), false);
    }

    private static int reject(CommandSourceStack source, String suffix) {
        source.sendFailure(Component.translatable(MESSAGE + suffix));
        return 0;
    }

    private static int rejected(CommandSourceStack source, ZoneMutationError error) {
        source.sendFailure(Component.translatable(MESSAGE + "mutation_rejected", error.name()));
        return 0;
    }
}
