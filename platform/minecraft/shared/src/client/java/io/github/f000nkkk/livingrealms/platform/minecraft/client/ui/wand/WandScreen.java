package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateAutosave;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateEditor;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateStep;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandSelectorChoices;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandSelectorChoices.Kind;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiDropdown;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandNumericKeys;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateLayout;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandPanelLayout;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandPanelPlacement;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandPanelLayout.Panel;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiGlassControls;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiButtonStyle;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinatePreview;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCornerMarkers;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandAxisGuides;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandAxisHover;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.GuideScale;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftTextReader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiScreenSession;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiTextMeasurements;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Custom wand presentation and physical input; server state remains authoritative. */
public final class WandScreen extends Screen {

    private WandCoordinateStep coordinateStep = WandCoordinateStep.ONE;
    private WandCoordinateStep savedCoordinateStep = WandCoordinateStep.ONE;
    private static final String[] AXES = {"X", "Y", "Z"};
    private static final int PREFERRED_MENU_TEXT_WIDTH = 320;
    private static final String KEY = "gui.livingrealms.realm.";
    private final WandPanelLayout panelLayout = new WandPanelLayout();
    private final WandPanelPlacement panelPlacement = new WandPanelPlacement();
    private final UiTextMeasurements[] fieldMeasurements = new UiTextMeasurements[WandCoordinateEditor.FIELDS];

    private final WandClientUi ui;
    private final Set<Integer> heldKeys = new HashSet<>();
    private Option<MinecraftUiRenderer> renderer = none();
    private Option<UUID> summaryTicket = none();
    private List<Component> summary = List.of();
    private List<Component> details = List.of();
    private int advancedActionCount;
    private Option<MinecraftTextReader> reader = none();
    private Option<UiScreenSession.View<WandUiAction>> paintedView = none();
    private boolean confirmationReadable;
    private boolean detailsOpen;
    private Option<WandHudSettings> hudSettings = none();
    private Option<WandSelectorChoices> selectorChoices = none();
    private Option<WandSelectorPopup> selector = none();
    private boolean opened;
    private Option<WandCoordinateEditor> coordinates = none();
    private Option<WandCoordinateAutosave> coordinateAutosave = none();
    private WandCoordinatePreview coordinatePreview = new WandCoordinatePreview();
    private final WandCornerMarkers cornerMarkers = new WandCornerMarkers();
    private final WandAxisGuides axisGuides = new WandAxisGuides();
    private final WandAxisHover axisHover = new WandAxisHover();
    private final MinecraftWandViewport worldViewport = new MinecraftWandViewport();
    private GuideScale guideScale = GuideScale.NEAR;
    private Option<Panel> paintedCoordinatePanel = none();
    private boolean coordinateEditRejected;
    private static final int NO_DRAG_FIELD = -1;
    private int dragField = NO_DRAG_FIELD;

    public WandScreen(WandClientUi ui) {
        super(WandUiText.title());
        this.ui = requireNonNull(ui);
    }

    @Override
    protected void init() {
        closeSelector();
        hudSettings.inspect(WandHudSettings::invalidateLayout);
        panelPlacement.end(false);
        worldViewport.clear();
        axisHover.clear();
        paintedCoordinatePanel = none();
        coordinates.inspect(editor -> editor.endAxisDrag(false));
        dragField = NO_DRAG_FIELD;
        paintedView = none();
        confirmationReadable = false;
        renderer = some(new MinecraftUiRenderer(font, ui.theme()));
        for (int index = 0; index < fieldMeasurements.length; index++) {
            fieldMeasurements[index] = new UiTextMeasurements(font::width);
        }
        reader = some(new MinecraftTextReader(font));
        if (!opened) {
            coordinateStep = WandCoordinateConfig.load(Minecraft.getInstance().gameDirectory.toPath());
            savedCoordinateStep = coordinateStep;
            ui.openScreen();
            opened = true;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        paintedView = none();
        confirmationReadable = false;
        validateCoordinates();
        paintedCoordinatePanel = none();
        validateSelector();
        if (settingsActive()) {
            renderer.inspect(painter -> hudSettings.inspect(settings ->
                    settings.paint(graphics, painter, font.lineHeight, width, height, mouseX, mouseY)));
            super.extractRenderState(graphics, mouseX, mouseY, partialTick);
            return;
        }
        renderer.inspect(painter -> panel().inspect(layout -> {
            if (selector.isSome()) {
                paint(graphics, painter, layout, Integer.MIN_VALUE, Integer.MIN_VALUE);
                paintedView.inspect(view -> view.input().setEnabled(false));
                paintedView = none();
                selector.inspect(popup -> popup.paint(graphics, painter, ui, mouseX, mouseY));
            } else {
                paint(graphics, painter, layout, mouseX, mouseY);
            }
            if (coordinates.isSome() && layout.form().isSome() && !confirming() && !ui.awaitingState()) {
                paintedCoordinatePanel = some(layout);
                worldViewport.capture(Minecraft.getInstance(), width, height);
                coordinates.inspect(editor -> {
                    if (!editor.draggingAxis()) {
                        int corner = editor.focus() / WandCoordinateEditor.AXES;
                        guideScale = editor.action().map(points -> worldViewport.guideScale(
                                corner == 0 ? points.first() : points.second(), corner))
                                .unwrapOr(GuideScale.NEAR);
                    }
                    if (panelPlacement.dragging() || editor.draggingAxis() || layout.contains(mouseX, mouseY)
                            || preview(editor).boxes().isEmpty()) {
                        axisHover.clear();
                    } else {
                        axisHover.update(editor.action(), editor.focus(), worldViewport.ray(mouseX, mouseY, width, height), guideScale);
                    }
                });
            }
        }));
        if (paintedCoordinatePanel.isNone()) {
            cancelCoordinateCapture();
        }
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private Option<Panel> panel() {
        updateSummary();
        var mode = confirming() ? WandPanelLayout.Mode.CONFIRMATION
                : coordinates.isSome() ? WandPanelLayout.Mode.FORM
                : detailsOpen ? WandPanelLayout.Mode.DETAILS : WandPanelLayout.Mode.MENU;
        var metrics = mode == WandPanelLayout.Mode.MENU || mode == WandPanelLayout.Mode.CONFIRMATION
                ? ui.advancedMetrics() : ui.theme().metrics();
        int widest = 0;
        if (mode == WandPanelLayout.Mode.MENU) {
            widest = font.width(coordinatesAvailable() ? label("coordinates_open") : WandUiText.detailsTitle())
                    + font.width(label("hud_settings")) + 3 * metrics.gap() + 2 * metrics.textPadding();
            for (var line : summary) {
                widest = Math.max(widest, font.width(line));
            }
            widest = Math.max(PREFERRED_MENU_TEXT_WIDTH, Math.max(widest, font.width(WandUiText.status(ui))));
        }
        int minimumFieldWidth = mode == WandPanelLayout.Mode.FORM
                ? font.width("-2147483648") + 2 + 2 * (metrics.borderWidth() + metrics.textPadding()) : 0;
        var panel = panelLayout.resolve(new WandPanelLayout.Input(width, height, font.lineHeight, widest,
                minimumFieldWidth, summary.size(), advancedActionCount, mode, metrics));
        if (panel.isNone()) {
            ui.screenProjection(1, 0);
        }
        return panelPlacement.resolve(panel, width, height);
    }

    private Option<UiScreenSession.View<WandUiAction>> projection(Panel panel) {
        return ui.screenProjection(panel.actionWidth(), panel.actionHeight());
    }

    private boolean confirming() {
        return ui.state().isSomeAnd(WandUiState::deleteConfirmation);
    }

    /** Never accept a newly arrived ticket or resized projection before it is actually drawn. */
    private Option<UiScreenSession.View<WandUiAction>> interactiveProjection(Panel panel) {
        return projection(panel).filter(view -> paintedView.isSomeAnd(painted -> painted == view));
    }

    private boolean submit(UiScreenSession.View<WandUiAction> view, WandUiAction action) {
        if (action instanceof WandUiAction.Target target
                && target.operation() == WandUiAction.Operation.DELETE && !confirmationReadable) {
            return false;
        }
        return ui.submit(view.ticket(), action);
    }

    private void paint(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, Panel panel,
            int mouseX, int mouseY) {
        var theme = ui.theme();
        painter.panel(graphics, panel.x(), panel.y(), panel.width(), panel.height());
        var projection = projection(panel);
        if (confirming()) {
            detailsOpen = false;
            paintConfirmation(graphics, painter, panel, projection, mouseX, mouseY);
            return;
        }
        if (coordinates.isSome()) {
            coordinates.inspect(editor -> paintCoordinates(graphics, painter, panel, editor, mouseX, mouseY));
            return;
        }
        if (detailsOpen) {
            paintDetails(graphics, painter, panel);
            return;
        }
        int split = settingsStart(panel);
        boolean settingsHover = panel.containsHeader(mouseX, mouseY) && mouseX >= split;
        boolean headerHover = panel.containsHeader(mouseX, mouseY) && !settingsHover;
        painter.styledControl(graphics, coordinatesAvailable() ? label("coordinates_open") : WandUiText.detailsTitle(),
                panel.contentX(), panel.contentY(), Math.max(0, split - panel.contentX() - ui.advancedMetrics().gap()),
                panel.headerHeight(), UiGlassControls.secondary(headerHover));
        painter.styledControl(graphics, label("hud_settings"), split, panel.contentY(),
                panel.contentX() + panel.contentWidth() - split, panel.headerHeight(),
                UiGlassControls.secondary(settingsHover));
        if (settingsHover) {
            painter.tooltip(graphics, List.of(label("hud_settings_help")), mouseX, mouseY);
        }
        if (!settingsHover && !coordinatesAvailable() && panel.containsLine(mouseX, mouseY, panel.contentY())) {
            painter.tooltip(graphics, summary.isEmpty() ? List.of(title, WandUiText.status(ui)) : summary,
                    mouseX, mouseY);
        }
        for (int row = 0; row < Math.min(summary.size(), panel.summaryRows()); row++) {
            int rowY = summaryY(panel, row);
            int gap = ui.advancedMetrics().gap();
            var line = summary.get(row);
            boolean selectable = !ui.awaitingState() && selectorKind(row).isSome();
            boolean hovered = selectable ? panel.containsSelector(mouseX, mouseY, rowY, gap)
                    : panel.containsLine(mouseX, mouseY, rowY);
            if (selectable) {
                painter.dropdownControl(graphics, line, panel.contentX(), rowY, panel.contentWidth(),
                        panel.lineHeight() - gap, UiGlassControls.secondary(hovered));
            } else {
                painter.textLine(graphics, line, panel.contentX(), rowY + (panel.lineHeight()-font.lineHeight)/2,
                        panel.contentWidth(), theme.text());
            }
            if (hovered) {
                painter.tooltip(graphics, selectable ? List.of(line, label("selector_help")) : List.of(line), mouseX, mouseY);
            }
        }
        paintedView = projection;
        projection.inspect(view -> {
            view.input().movePointer(panel.relativeX(mouseX), panel.relativeY(mouseY));
            painter.actionGrid(graphics, view.input(), panel.contentX(), panel.actionY(),
                    panel.actionWidth(), panel.actionHeight(), WandUiText::action);
            painter.scrollIndicator(graphics, panel.contentX() + panel.contentWidth() - panel.indicatorWidth(),
                    panel.actionY(), panel.indicatorWidth(), view.input());
            int hit = view.input().layout().hit(panel.relativeX(mouseX), panel.relativeY(mouseY),
                    view.input().scroll());
            if (hit >= 0) {
                painter.tooltip(graphics, List.of(WandUiText.action(view.input().actions().get(hit))), mouseX, mouseY);
            }
        });
        int statusY = panel.contentY() + panel.innerHeight() - panel.lineHeight();
        var status = WandUiText.status(ui);
        painter.textLine(graphics, status, panel.contentX(), statusY, panel.contentWidth(),
                WandUiText.warning(ui) ? theme.warning() : theme.mutedText());
        if (panel.containsLine(mouseX, mouseY, statusY)) {
            painter.tooltip(graphics, List.of(status), mouseX, mouseY);
        }
    }

    private static Component label(String key) {
        return Component.translatable(KEY + key);
    }

    private boolean coordinatesAvailable() {
        return ui.state().isSomeAnd(WandUiState::coordinatesAvailable);
    }

    private void openCoordinates() {
        ui.state().filter(WandUiState::coordinatesAvailable).inspect(state -> {
            coordinates = some(new WandCoordinateEditor(state.firstCoordinate(), state.secondCoordinate()));
            coordinateAutosave = some(new WandCoordinateAutosave(state));
            paintedView = none();
            detailsOpen = false;
        });
    }

    private void closeCoordinates() {
        panelPlacement.end(false);
        coordinates = none();
        coordinateAutosave = none();
        coordinatePreview = new WandCoordinatePreview();
        cornerMarkers.clear();
        axisGuides.clear();
        guideScale = GuideScale.NEAR;
        axisHover.clear();
        worldViewport.clear();
        paintedCoordinatePanel = none();
        coordinateEditRejected = false;
        dragField = NO_DRAG_FIELD;
        paintedView = none();
    }

    /** Do not transfer a form across action scope; let read-only timeout recovery refresh the same form. */
    private void validateCoordinates() {
        if (coordinates.isNone()) return;
        var current = ui.state();
        if (current.isNone()) {
            if (!ui.awaitingState() && !ui.timedOut()) closeCoordinates();
        } else if (!coordinateAutosave.isSomeAnd(autosave -> current.isSomeAnd(autosave::accept))) {
            closeCoordinates();
        }
    }

    private void cancelCoordinateCapture() {
        panelPlacement.end(false);
        worldViewport.clear();
        axisHover.clear();
        dragField = NO_DRAG_FIELD;
        coordinates.inspect(editor -> editor.endAxisDrag(false));
    }

    /** All new edits require the same live geometry that was actually painted. */
    private Option<Panel> interactiveCoordinatePanel() {
        if (ui.awaitingState() || paintedCoordinatePanel.isNone()) {
            return none();
        }
        return panel().filter(layout -> layout.form().isSome()
                && paintedCoordinatePanel.isSomeAnd(painted -> painted == layout));
    }

    private static void formText(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, Panel panel,
            WandCoordinateLayout.Rect rect, Component text, int color) {
        painter.textLine(graphics, text, panel.contentX() + rect.x(), panel.contentY() + rect.y(),
                rect.width(), color);
    }

    private static void formControl(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, Panel panel,
            WandCoordinateLayout.Rect rect, Component text, UiButtonStyle style) {
        painter.styledControl(graphics, text, panel.contentX() + rect.x(), panel.contentY() + rect.y(),
                rect.width(), rect.height(), style);
    }

    private ZoneRenderGeometry preview(WandCoordinateEditor editor) {
        var level = Minecraft.getInstance().level;
        if (level == null || ui.awaitingState()) {
            return coordinatePreview.update(none(), 0, 0);
        }
        return coordinatePreview.update(editor.bounds(), level.getMinY(), level.getMinY() + level.getHeight() - 1);
    }

    /** Read only the current screen's local draft, never the server's committed zone data. */
    public ZoneRenderGeometry coordinatePreview(NamespacedId dimension) {
        validateCoordinates();
        if (!coordinateAutosave.isSomeAnd(state -> state.dimension().equals(dimension))) {
            return WandCoordinatePreview.EMPTY;
        }
        return coordinates.map(editor -> axisGuides.update(
                cornerMarkers.update(preview(editor), editor.action(), editor.focus()), editor.action(), editor.focus(),
                axisHover.current(), editor.draggingAxis(), guideScale))
                .unwrapOr(WandCoordinatePreview.EMPTY);
    }

    private void paintCoordinates(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, Panel panel,
            WandCoordinateEditor editor, int mouseX, int mouseY) {
        var theme = ui.theme();
        if (panel.form().isNone()) {
            painter.textLine(graphics, label("coordinates_title"), panel.contentX(), panel.contentY(),
                    panel.contentWidth(), theme.accent());
            painter.textLine(graphics, label("coordinates_small"), panel.contentX(), panel.contentY() + panel.lineHeight(),
                    panel.contentWidth(), theme.warning());
            return;
        }
        panel.form().inspect(form -> {
            boolean titleHover = WandPanelPlacement.titleAt(panel, mouseX, mouseY);
            formText(graphics, painter, panel, form.title(), label("coordinates_title"),
                    titleHover || panelPlacement.dragging() ? theme.text() : theme.accent());
            for (int index = 0; index < WandCoordinateEditor.FIELDS; index++) {
                String axis = AXES[index % WandCoordinateEditor.AXES];
                var name = Component.literal((index / WandCoordinateEditor.AXES + 1) + " · " + axis);
                int pointColor = index < WandCoordinateEditor.AXES ? WandCornerMarkers.FIRST_COLOR : WandCornerMarkers.SECOND_COLOR;
                formText(graphics, painter, panel, form.label(index), name, pointColor);
                var field = form.field(index);
                boolean focused = editor.focus() == index;
                painter.textField(graphics, measurements(editor, index), panel.contentX() + field.x(),
                        panel.contentY() + field.y(), field.width(), field.height(), focused,
                        editor.caret(), editor.selectionStart(), editor.selectionEnd());
            }
            boolean valid = !preview(editor).boxes().isEmpty();
            var autosave = coordinateAutosave.map(WandCoordinateAutosave::status)
                    .unwrapOr(WandCoordinateAutosave.Status.CLEAN);
            var status = ui.awaitingState() || ui.timedOut() ? WandUiText.status(ui)
                    : coordinateEditRejected ? label("coordinates_edit_rejected")
                    : valid && autosave == WandCoordinateAutosave.Status.EDITING ? label("coordinates_autosave_pending")
                    : valid && autosave == WandCoordinateAutosave.Status.APPLIED ? label("coordinates_autosave_applied")
                    : valid && autosave == WandCoordinateAutosave.Status.FAILED ? label("coordinates_autosave_failed")
                    : coordinatePreview.admission().match(result -> switch (result) {
                        case VALID -> coordinatePreview.dimensions().<Component>map(size -> Component.translatable(
                                KEY + "coordinates_dimensions", size.x(), size.y(), size.z(), size.volume()))
                                .unwrapOrElse(() -> label("coordinates_preview"));
                        case HORIZONTAL -> label("coordinates_horizontal");
                        case HEIGHT -> label("coordinates_height");
                        case VOLUME -> label("coordinates_volume");
                    }, () -> label("coordinates_incomplete"));
            formText(graphics, painter, panel, form.status(), status,
                    valid && !coordinateEditRejected && autosave != WandCoordinateAutosave.Status.FAILED
                            ? theme.accent() : theme.warning());
            formText(graphics, painter, panel, form.hint(), Component.translatable(
                    KEY + "coordinates_step", coordinateStep.blocks()), theme.mutedText());
            int px = mouseX - panel.contentX();
            int py = mouseY - panel.contentY();
            if (titleHover && !panelPlacement.dragging()) {
                painter.tooltip(graphics, List.of(label("coordinates_panel_help")), mouseX, mouseY);
            } else if (form.status().contains(px, py)) {
                painter.tooltip(graphics, valid && !coordinateEditRejected
                        ? List.of(status, label("coordinates_preview"), label("coordinates_markers")) : List.of(status), mouseX, mouseY);
            } else if (form.hint().contains(px, py)) {
                painter.tooltip(graphics, List.of(
                        Component.translatable(KEY + "coordinates_step_help", coordinateStep.blocks(), coordinateStep.amount(true)),
                        label("coordinates_resize_help"), label("coordinates_relative_help"),
                        label("coordinates_translate_help"), label("coordinates_size_help"),
                        label("coordinates_copy_help"), label("coordinates_history_help"),
                        label("coordinates_wheel_help"), label("coordinates_capture_help"),
                        label("coordinates_drag_help")), mouseX, mouseY);
            }
            var back = coordinateBackButton(form);
            formControl(graphics, painter, panel, back, label("coordinates_back"),
                    UiGlassControls.secondary(back.contains(px, py)));
        });
    }

    private static WandCoordinateLayout.Rect coordinateBackButton(WandCoordinateLayout form) {
        var left = form.button(0);
        var right = form.button(1);
        return new WandCoordinateLayout.Rect(left.x(), left.y(), right.x() + right.width() - left.x(), left.height());
    }

    private boolean applyCoordinates() {
        return updateCoordinateAutosave(true);
    }

    private boolean updateCoordinateAutosave(boolean immediate) {
        validateCoordinates();
        return coordinateAutosave.isSomeAnd(autosave -> {
            var proposal = coordinates.filter(editor -> !settingsActive() && selector.isNone()
                    && interactiveCoordinatePanel().isSome() && !panelPlacement.dragging()
                    && !editor.draggingAxis() && dragField == NO_DRAG_FIELD
                    && !preview(editor).boxes().isEmpty()).andThen(WandCoordinateEditor::action);
            return autosave.poll(proposal, immediate).isSomeAnd(action -> {
                boolean sent = ui.state().isSomeAnd(state -> ui.submit(state.ticket(), action));
                if (!sent) autosave.failed();
                return sent;
            });
        });
    }

    private boolean clickCoordinates(Panel panel, WandCoordinateEditor editor, double x, double y, boolean doubleClick) {
        if (!panel.contains(x, y)) {
            dragField = NO_DRAG_FIELD;
            if (!doubleClick && !ui.awaitingState() && !preview(editor).boxes().isEmpty()) {
                var client = Minecraft.getInstance();
                if (worldViewport.ray(x, y, width, height).isSomeAnd(ray ->
                        editor.beginWorldDrag(ray, coordinateStep, client.hasControlDown(), client.hasShiftDown(), guideScale))) {
                    axisHover.clear();
                    coordinateEditRejected = false;
                }
            }
            return true;
        }
        axisHover.clear();
        if (WandPanelPlacement.titleAt(panel, x, y)) {
            dragField = NO_DRAG_FIELD;
            if (doubleClick) {
                panelPlacement.reset();
            } else {
                panelPlacement.begin(panel, x, y);
            }
            return true;
        }
        panel.form().inspect(form -> {
            double px = x - panel.contentX();
            double py = y - panel.contentY();
            for (int index = 0; index < WandCoordinateEditor.FIELDS; index++) {
                var field = form.field(index);
                if (form.label(index).contains(px, py)) {
                    editor.focus(index);
                    coordinateEditRejected = false;
                    dragField = NO_DRAG_FIELD;
                    if (!doubleClick && !ui.awaitingState()) {
                        var client = Minecraft.getInstance();
                        editor.beginAxisDrag(x, coordinateStep, client.hasControlDown(), client.hasShiftDown());
                    }
                    return;
                }
                if (field.contains(px, py)) {
                    coordinateEditRejected = false;
                    editor.focus(index);
                    dragField = index;
                    if (!doubleClick) {
                        placePointerCaret(editor, field, px, false);
                    }
                    return;
                }
            }
            if (form.hint().contains(px, py)) {
                coordinateStep = coordinateStep.cycle(true);
                coordinateEditRejected = false;
            } else if (coordinateBackButton(form).contains(px, py)) {
                closeCoordinates();
            }
        });
        return true;
    }

    private UiTextMeasurements measurements(WandCoordinateEditor editor, int index) {
        var measured = fieldMeasurements[index];
        measured.update(editor.value(index));
        return measured;
    }

    private void placePointerCaret(WandCoordinateEditor editor, WandCoordinateLayout.Rect field,
            double px, boolean extend) {
        var measured = measurements(editor, editor.focus());
        editor.placeCaret(measured.nearest(px - measured.left(field.x(), field.width())), extend);
    }

    /** Read vanilla's current block target or the player's own block position, never mutate world data. */
    private boolean capturePoint(WandCoordinateEditor editor, boolean playerPosition) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || ui.awaitingState()) {
            return false;
        }
        var position = playerPosition ? client.player.blockPosition()
                : client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                        ? hit.getBlockPos() : null;
        if (position == null) {
            return false;
        }
        return editor.capture(some(new BlockPoint(position.getX(), position.getY(), position.getZ())),
                client.level.getMinY(), client.level.getMinY() + client.level.getHeight() - 1);
    }

    private boolean coordinateKey(KeyEvent event, WandCoordinateEditor editor) {
        int key = event.key();
        if (panelPlacement.dragging()) {
            if (key == InputConstants.KEY_ESCAPE) {
                panelPlacement.end(false);
                heldKeys.add(key);
            }
            return true;
        }
        if (interactiveCoordinatePanel().isNone()) {
            cancelCoordinateCapture();
            if (key == InputConstants.KEY_ESCAPE && heldKeys.add(key)) {
                closeCoordinates();
            } else {
                heldKeys.add(key);
            }
            return true;
        }
        if (editor.draggingAxis()) {
            if (key == InputConstants.KEY_ESCAPE) {
                editor.endAxisDrag(false);
                coordinateEditRejected = false;
                heldKeys.add(key);
                return true;
            }
            editor.endAxisDrag(true);
        }
        if (key == InputConstants.KEY_ESCAPE) {
            if (heldKeys.add(key)) {
                closeCoordinates();
            }
        } else if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
            int step = coordinateStep.amount(event.hasControlDown());
            coordinateEditRejected = !editor.nudge(key == InputConstants.KEY_UP ? step : -step, event.hasShiftDown());
        } else if (event.hasControlDown()) {
            if (key == InputConstants.KEY_HOME || key == InputConstants.KEY_END) {
                coordinateEditRejected = !editor.resize(key == InputConstants.KEY_END
                        ? coordinateStep.blocks() : -coordinateStep.blocks());
            } else if (heldKeys.add(key)) {
                if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
                    coordinateStep = coordinateStep.cycle(key == InputConstants.KEY_RIGHT);
                    coordinateEditRejected = false;
                    return true;
                }
                if (key == InputConstants.KEY_V) {
                    String clipboard = Minecraft.getInstance().keyboardHandler.getClipboard();
                    coordinateEditRejected = !(event.hasShiftDown() ? editor.pasteTranslation(clipboard) : editor.paste(clipboard));
                } else if (key == InputConstants.KEY_P) {
                    coordinateEditRejected = !capturePoint(editor, event.hasShiftDown());
                } else if (key == InputConstants.KEY_A) {
                    editor.selectAll();
                } else if (key == InputConstants.KEY_C) {
                    if (event.hasShiftDown()) {
                        var exported = editor.copyCoordinates();
                        exported.inspect(text -> Minecraft.getInstance().keyboardHandler.setClipboard(text));
                        coordinateEditRejected = exported.isNone();
                    } else {
                        Minecraft.getInstance().keyboardHandler.setClipboard(editor.copyText());
                    }
                } else if (key == InputConstants.KEY_Z) {
                    if (event.hasShiftDown()) {
                        editor.redo();
                    } else {
                        editor.undo();
                    }
                    coordinateEditRejected = false;
                } else if (key == InputConstants.KEY_Y) {
                    editor.redo();
                    coordinateEditRejected = false;
                }
            }
        } else if (WandNumericKeys.type(editor, key)) {
            coordinateEditRejected = false;
        } else if (event.isCycleFocus()) {
            if (heldKeys.add(key)) {
                coordinateEditRejected = false;
                editor.step(!event.hasShiftDown());
            }
        } else if (event.isConfirmation()) {
            if (heldKeys.add(key)) {
                applyCoordinates();
            }
        } else if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
            editor.moveCaret(key == InputConstants.KEY_RIGHT, event.hasShiftDown());
        } else if (key == InputConstants.KEY_HOME || key == InputConstants.KEY_END) {
            editor.moveToBoundary(key == InputConstants.KEY_END, event.hasShiftDown());
        } else if (key == InputConstants.KEY_BACKSPACE) {
            coordinateEditRejected = false;
            editor.erase();
        } else if (key == InputConstants.KEY_DELETE) {
            coordinateEditRejected = false;
            editor.eraseForward();
        }
        // Numeric physical keys above own insertion; a later CharacterEvent must not duplicate it.
        return true;
    }

    private void paintConfirmation(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, Panel panel,
            Option<UiScreenSession.View<WandUiAction>> projection, int mouseX, int mouseY) {
        var theme = ui.theme();
        painter.textLine(graphics, WandUiText.confirmationTitle(), panel.contentX(), panel.contentY(),
                panel.contentWidth(), theme.warning());
        ui.state().inspect(state -> reader.inspect(text -> {
            var warning = WandUiText.confirmationSummary(state);
            text.update(warning, panel.contentWidth(), panel.summaryRows());
            text.scrollBy(Integer.MIN_VALUE);
            text.paint(graphics, panel.contentX(), panel.contentY() + panel.lineHeight(),
                    panel.lineHeight(), theme.text());
            confirmationReadable = text.lineCount() > 0 && text.lineCount() <= panel.summaryRows();
            if (panel.containsLine(mouseX, mouseY, panel.contentY())) {
                painter.tooltip(graphics, warning, mouseX, mouseY);
            }
        }));
        paintedView = projection;
        projection.inspect(view -> {
            view.input().movePointer(panel.relativeX(mouseX), panel.relativeY(mouseY));
            painter.actionGrid(graphics, view.input(), panel.contentX(), panel.actionY(),
                    panel.actionWidth(), panel.actionHeight(), WandUiText::confirmationAction);
            painter.scrollIndicator(graphics, panel.contentX() + panel.contentWidth() - panel.indicatorWidth(),
                    panel.actionY(), panel.indicatorWidth(), view.input());
        });
        int statusY = panel.contentY() + panel.innerHeight() - panel.lineHeight();
        var status = confirmationReadable ? WandUiText.status(ui) : WandUiText.confirmationTooSmall();
        painter.textLine(graphics, status, panel.contentX(), statusY, panel.contentWidth(), theme.warning());
        if (panel.containsLine(mouseX, mouseY, statusY)) {
            painter.tooltip(graphics, List.of(status), mouseX, mouseY);
        }
    }

    private void updateReader(MinecraftTextReader text, Panel panel) {
        updateSummary();
        int rows = Math.max(0, panel.innerHeight() / panel.lineHeight() - 2);
        var lines = new java.util.ArrayList<Component>(details.size() + 1);
        lines.add(WandUiText.status(ui));
        lines.addAll(details);
        text.update(lines, panel.contentWidth(), rows);
    }

    private void paintDetails(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, Panel panel) {
        var theme = ui.theme();
        painter.textLine(graphics, WandUiText.readerTitle(), panel.contentX(), panel.contentY(),
                panel.contentWidth(), theme.accent());
        reader.inspect(text -> {
            updateReader(text, panel);
            text.paint(graphics, panel.contentX(), panel.contentY() + panel.lineHeight(),
                    panel.lineHeight(), theme.text());
            painter.textLine(graphics, WandUiText.readerStatus(text.firstVisibleLine(),
                    text.lastVisibleLine(), text.lineCount()), panel.contentX(),
                    panel.contentY() + panel.innerHeight() - panel.lineHeight(), panel.contentWidth(),
                    theme.mutedText());
        });
    }

    private Option<Kind> selectorKind(int row) {
        return selectorChoices.andThen(choices -> choices.atRow(row));
    }

    private int summaryY(Panel panel, int row) {
        return panel.contentY() + panel.headerHeight() + ui.advancedMetrics().gap() + row * panel.lineHeight();
    }

    private boolean openSelector(Panel panel, Kind kind) {
        if (ui.awaitingState() || confirming() || detailsOpen || coordinates.isSome() || hudSettings.isSome()) {
            return false;
        }
        return interactiveProjection(panel).isSomeAnd(view -> selectorChoices.isSomeAnd(choices -> {
            int row = choices.row(kind);
            int top = summaryY(panel, Math.max(0, Math.min(row, panel.summaryRows()-1)));
            int bottom = top + panel.lineHeight();
            return UiDropdown.fitAnchored(choices.options(kind), width, height, panel.contentX(), top, bottom,
                    Math.max(panel.contentWidth(), UiDropdown.minimumWidth(ui.advancedMetrics())),
                    ui.advancedMetrics()).isSomeAnd(dropdown -> {
                        view.input().setEnabled(false);
                        paintedView = none();
                        selector = some(new WandSelectorPopup(view.ticket(), kind, dropdown));
                        return true;
                    });
        }));
    }

    private boolean clickSelector(Panel panel, MouseButtonEvent event) {
        for (int row = 0; row < Math.min(summary.size(), panel.summaryRows()); row++) {
            if (panel.containsSelector((int) Math.floor(event.x()), (int) Math.floor(event.y()), summaryY(panel, row),
                    ui.advancedMetrics().gap())
                    && selectorKind(row).isSomeAnd(kind -> openSelector(panel, kind))) {
                return true;
            }
        }
        return false;
    }

    private void closeSelector() {
        selector = none();
        paintedView = none();
    }

    private void validateSelector() {
        if (selector.isSomeAnd(popup -> ui.awaitingState() || confirming()
                || !ui.state().isSomeAnd(state -> state.ticket().equals(popup.ticket())))) {
            closeSelector();
        }
    }

    private void submitSelector(WandSelectorPopup popup, WandUiAction action) {
        closeSelector();
        ui.submit(popup.ticket(), action);
    }

    private int settingsStart(Panel panel) {
        return panel.contentX() + panel.contentWidth() * 2 / 3;
    }

    private boolean settingsActive() {
        if (confirming()) {
            hudSettings = none();
        }
        return hudSettings.isSome();
    }

    private void openHudSettings() {
        if (confirming() || coordinates.isSome() || detailsOpen) {
            return;
        }
        panel().inspect(layout -> projection(layout).inspect(view -> view.input().setEnabled(false)));
        paintedView = none();
        hudSettings = some(new WandHudSettings(ui));
    }

    private void closeHudSettings() {
        hudSettings = none();
        paintedView = none();
    }

    private void toggleDetails() {
        if (confirming()) {
            return;
        }
        paintedView = none();
        panel().inspect(layout -> projection(layout).inspect(view -> view.input().setEnabled(false)));
        detailsOpen = !detailsOpen;
        reader.inspect(text -> text.scrollBy(Integer.MIN_VALUE));
    }

    private void scrollDetails(int rows) {
        panel().inspect(layout -> reader.inspect(text -> {
            updateReader(text, layout);
            text.scrollBy(rows);
        }));
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (selector.isSome() || settingsActive()) {
            return;
        }
        if ((detailsOpen || coordinates.isSome()) && !confirming()) {
            return;
        }
        panel().inspect(layout -> interactiveProjection(layout).inspect(view ->
                view.input().movePointer(layout.relativeX(x), layout.relativeY(y))));
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (selector.isSome()) {
            validateSelector();
            selector.inspect(popup -> {
                if (!popup.contains(event.x(), event.y())) {
                    closeSelector();
                } else if (!doubleClick) {
                    popup.press(event);
                }
            });
            return true;
        }
        if (settingsActive()) {
            hudSettings.inspect(settings -> settings.press(event));
            return true;
        }
        validateCoordinates();
        if (coordinates.isSome()) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                var interactive = interactiveCoordinatePanel();
                if (interactive.isNone()) {
                    cancelCoordinateCapture();
                } else {
                    panelPlacement.end(true);
                    coordinates.inspect(editor -> editor.endAxisDrag(true));
                    interactive.inspect(layout -> coordinates.inspect(editor ->
                            clickCoordinates(layout, editor, event.x(), event.y(), doubleClick)));
                }
            }
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (confirming() && doubleClick) {
                panel().inspect(layout -> interactiveProjection(layout).inspect(view -> view.input().setEnabled(false)));
                return true;
            }
            if (!confirming() && panel().isSomeAnd(layout -> layout.containsHeader(event.x(), event.y()))) {
                if (!doubleClick) {
                    if (!detailsOpen && panel().isSomeAnd(layout -> event.x() >= settingsStart(layout))) {
                        openHudSettings();
                    } else if (!detailsOpen && coordinatesAvailable()) {
                        openCoordinates();
                    } else {
                        toggleDetails();
                    }
                }
                return true;
            }
            if (detailsOpen && !confirming()) {
                return true;
            }
            if (!doubleClick && !confirming() && panel().isSomeAnd(layout -> clickSelector(layout, event))) {
                return true;
            }
            return panel().isSomeAnd(layout -> interactiveProjection(layout).isSomeAnd(view -> {
                if (layout.containsScrollbar(event.x(), event.y())) {
                    return view.input().pressScrollbar(layout.relativeY(event.y()));
                }
                return view.input().press(layout.relativeX(event.x()), layout.relativeY(event.y()));
            }));
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (selector.isSome()) {
            validateSelector();
            selector.inspect(popup -> popup.release(event).inspect(action -> submitSelector(popup, action)));
            return true;
        }
        if (settingsActive()) {
            if (hudSettings.isSomeAnd(settings -> settings.release(event))) {
                closeHudSettings();
            }
            return true;
        }
        validateCoordinates();
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragField = NO_DRAG_FIELD;
            boolean commit = !ui.awaitingState() && paintedCoordinatePanel.isSome();
            panelPlacement.end(commit);
            coordinates.inspect(editor -> editor.endAxisDrag(commit));
        }
        if ((detailsOpen || coordinates.isSome()) && !confirming()) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            return panel().isSomeAnd(layout -> interactiveProjection(layout).isSomeAnd(view ->
                    view.input().releaseScrollbar()
                            || view.input().release(layout.relativeX(event.x()), layout.relativeY(event.y()))
                                    .isSomeAnd(action -> submit(view, action))));
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (selector.isSome()) {
            validateSelector();
            selector.inspect(popup -> popup.drag(event));
            return true;
        }
        if (settingsActive()) {
            hudSettings.inspect(settings -> settings.drag(event));
            return true;
        }
        validateCoordinates();
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && panelPlacement.dragging()) {
            if (ui.awaitingState()) {
                panelPlacement.end(false);
            } else {
                panelPlacement.move(event.x(), event.y(), width, height);
            }
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT
                && coordinates.isSomeAnd(WandCoordinateEditor::draggingAxis)) {
            coordinates.inspect(editor -> {
                if (ui.awaitingState()) {
                    editor.endAxisDrag(false);
                    return;
                }
                coordinateEditRejected = editor.draggingWorld()
                        ? !worldViewport.ray(event.x(), event.y(), width, height).isSomeAnd(editor::dragWorld)
                        : !editor.dragAxis(event.x());
            });
            return true;
        }
        if (coordinates.isSome() && event.button() == InputConstants.MOUSE_BUTTON_LEFT
                && dragField != NO_DRAG_FIELD) {
            coordinates.inspect(editor -> {
                if (editor.focus() == dragField) {
                    interactiveCoordinatePanel().inspect(layout -> layout.form().inspect(form ->
                            placePointerCaret(editor, form.field(dragField), event.x() - layout.contentX(), true)));
                }
            });
            return true;
        }
        if ((detailsOpen || coordinates.isSome()) && !confirming()) {
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (!panel().isSomeAnd(layout -> interactiveProjection(layout).isSomeAnd(view ->
                    view.input().dragScrollbar(layout.relativeY(event.y()))))) {
                mouseMoved(event.x(), event.y());
            }
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (selector.isSome()) {
            validateSelector();
            selector.inspect(popup -> popup.scroll(scrollY));
            return true;
        }
        if (settingsActive()) {
            hudSettings.inspect(settings -> settings.scroll(x, y, scrollY));
            return true;
        }
        validateCoordinates();
        if (coordinates.isSome()) {
            if (!panelPlacement.dragging() && Double.isFinite(scrollY) && scrollY != 0) {
                var client = Minecraft.getInstance();
                interactiveCoordinatePanel().inspect(layout -> layout.form().inspect(form -> {
                    coordinates.inspect(editor -> editor.endAxisDrag(true));
                    double px = x - layout.contentX();
                    double py = y - layout.contentY();
                    if (form.hint().contains(px, py)) {
                        coordinateStep = coordinateStep.cycle(scrollY > 0);
                        coordinateEditRejected = false;
                    } else {
                        form.fieldAt(px, py).inspect(field -> coordinates.inspect(editor -> {
                            dragField = NO_DRAG_FIELD;
                            coordinateEditRejected = !editor.scrollAxis(field, scrollY, coordinateStep,
                                    client.hasControlDown(), client.hasShiftDown());
                        }));
                    }
                }));
            }
            return true;
        }
        if (detailsOpen && !confirming()) {
            scrollDetails((int) Math.copySign(Math.ceil(Math.abs(scrollY)), -scrollY));
            return true;
        }
        if (scrollY == 0) {
            return super.mouseScrolled(x, y, scrollX, scrollY);
        }
        return panel().filter(layout -> layout.containsAction(x, y) || layout.containsScrollbar(x, y)).isSomeAnd(layout ->
                interactiveProjection(layout).isSomeAnd(view -> {
                    var metrics = ui.advancedMetrics();
                    int step = metrics.actionHeight() + metrics.gap();
                    int pixels = (int) Math.copySign(Math.ceil(Math.abs(scrollY) * step), -scrollY);
                    view.input().scrollBy(pixels);
                    return true;
                }));
    }

    /** Minecraft 26.3 needs an explicit text capture for this custom, non-vanilla input form. */
    @Override
    public boolean isInputCaptured() {
        return coordinates.isSome() || super.isInputCaptured();
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (selector.isSome() || settingsActive()) {
            return true;
        }
        validateCoordinates();
        if (coordinates.isNone()) {
            return super.charTyped(event);
        }
        // SDL text input is not guaranteed for a custom screen. Consume any delivered text
        // without inserting it a second time; signed numeric input is handled in keyPressed.
        return true;
    }

    /** Keep the world readable behind the glass, including the live coordinate preview. */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // The shared glass panel is the only background; do not blur or dim the whole world.
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (selector.isSome()) {
            boolean repeat = !heldKeys.add(event.key());
            validateSelector();
            if (event.key() == InputConstants.KEY_ESCAPE) {
                closeSelector();
            } else {
                selector.inspect(popup -> popup.key(event, repeat).inspect(action -> submitSelector(popup, action)));
            }
            return true;
        }
        if (settingsActive()) {
            boolean repeat = !heldKeys.add(event.key());
            if (hudSettings.isSomeAnd(settings -> settings.key(event, repeat))) {
                closeHudSettings();
            }
            return true;
        }
        validateCoordinates();
        if (coordinates.isSome()) {
            return coordinates.isSomeAnd(editor -> coordinateKey(event, editor));
        }
        if (event.key() == InputConstants.KEY_ESCAPE && heldKeys.contains(event.key())) {
            return true;
        }
        if ((event.key() == InputConstants.KEY_R || event.key() == InputConstants.KEY_T
                || event.key() == InputConstants.KEY_L) && !confirming() && !detailsOpen) {
            if (heldKeys.add(event.key())) {
                panel().inspect(layout -> openSelector(layout,
                        switch (event.key()) {
                            case InputConstants.KEY_R -> Kind.MODE;
                            case InputConstants.KEY_T -> Kind.TYPE;
                            default -> Kind.LAYER;
                        }));
            }
            return true;
        }
        if (event.key() == InputConstants.KEY_P && !confirming() && !detailsOpen) {
            if (heldKeys.add(event.key())) {
                openHudSettings();
            }
            return true;
        }
        if (event.key() == InputConstants.KEY_C && coordinatesAvailable()) {
            if (heldKeys.add(event.key())) {
                openCoordinates();
            }
            return true;
        }
        if (confirming() && event.key() == InputConstants.KEY_I) {
            heldKeys.add(event.key());
            return true;
        }
        if (confirming() && event.key() == InputConstants.KEY_ESCAPE) {
            if (heldKeys.add(event.key()) && !ui.awaitingState()) {
                ui.state().inspect(state -> ui.submit(state.ticket(), WandUiAction.Simple.OPEN));
            }
            return true;
        }
        if (event.key() == InputConstants.KEY_I
                || (event.key() == InputConstants.KEY_ESCAPE && (detailsOpen || heldKeys.contains(event.key())))) {
            if (heldKeys.add(event.key())) {
                toggleDetails();
            }
            return true;
        }
        if (detailsOpen && !confirming()) {
            if (event.key() == InputConstants.KEY_UP) {
                scrollDetails(-1);
            } else if (event.key() == InputConstants.KEY_DOWN) {
                scrollDetails(1);
            } else if (event.isConfirmation() || event.key() == InputConstants.KEY_SPACE || event.isCycleFocus()) {
                // A key held while leaving the reader must not activate a newly visible action.
                heldKeys.add(event.key());
            }
            return true;
        }
        boolean traversal = event.isCycleFocus();
        boolean activation = event.isConfirmation() || event.key() == InputConstants.KEY_SPACE;
        if (!traversal && !activation) {
            return super.keyPressed(event);
        }
        // Keep the key latched until physical release, even if a fresh ticket arrives.
        if (!heldKeys.add(event.key())) {
            return true;
        }
        panel().inspect(layout -> interactiveProjection(layout).inspect(view -> {
            if (traversal) {
                view.input().moveFocus(!event.hasShiftDown());
            } else {
                view.input().activateFocus().inspect(action -> submit(view, action));
            }
        }));
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        return heldKeys.remove(event.key()) || super.keyReleased(event);
    }

    private void updateSummary() {
        ui.state().match(state -> {
            if (!summaryTicket.isSomeAnd(state.ticket()::equals)) {
                summary = WandUiText.advancedSummary(state);
                selectorChoices = some(WandSelectorChoices.from(state));
                advancedActionCount = state.advancedActions().size();
                details = WandUiText.details(state, WandUiText.summary(state));
                summaryTicket = some(state.ticket());
            }
            return true;
        }, () -> {
            summaryTicket = none();
            selectorChoices = none();
            advancedActionCount = 0;
            summary = List.of();
            details = List.of();
            return false;
        });
    }

    @Override
    public void tick() {
        super.tick();
        hudSettings.inspect(WandHudSettings::tick);
        updateCoordinateAutosave(false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        hudSettings.inspect(WandHudSettings::flush);
        if (opened && coordinateStep != savedCoordinateStep) {
            WandCoordinateConfig.save(Minecraft.getInstance().gameDirectory.toPath(), coordinateStep);
        }
        ui.closeScreen();
        heldKeys.clear();
        paintedView = none();
        confirmationReadable = false;
        opened = false;
        renderer = none();
        summaryTicket = none();
        advancedActionCount = 0;
        summary = List.of();
        details = List.of();
        reader = none();
        detailsOpen = false;
        closeHudSettings();
        closeSelector();
        selectorChoices = none();
        closeCoordinates();
        panelPlacement.reset();
        super.removed();
    }
}
