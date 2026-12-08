package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateEditor;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateLayout;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiGridLayout;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiGlassControls;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiButtonStyle;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinatePreview;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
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
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiTextCaret;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Custom wand presentation and physical input; server state remains authoritative. */
public final class WandScreen extends Screen {

    private static final int MAX_PANEL_WIDTH = 320;
    private static final int MIN_MENU_WIDTH = 184;
    private static final int MAX_PANEL_HEIGHT = 208;
    private static final int MAX_SUMMARY_ROWS = 3;
    private static final int NORMAL_NUDGE = 1;
    private static final int FAST_NUDGE = 10;
    private static final String[] AXES = {"X", "Y", "Z"};
    private static final String KEY = "gui.livingrealms.realm.";
    private static final int SCROLL_INDICATOR_WIDTH = 4;

    private record Panel(int x, int y, int width, int height, int contentX, int contentY,
            int contentWidth, int lineHeight, int headerHeight, int innerHeight, int summaryRows, int actionY, int actionHeight,
            int actionWidth, int indicatorWidth, Option<WandCoordinateLayout> form) {

        boolean containsAction(double x, double y) {
            return x >= contentX && x < (long) contentX + actionWidth
                    && y >= actionY && y < (long) actionY + actionHeight;
        }

        boolean containsScrollbar(double x, double y) {
            return x >= (long) contentX + contentWidth - indicatorWidth
                    && x < (long) contentX + contentWidth
                    && y >= actionY && y < (long) actionY + actionHeight;
        }

        boolean containsLine(int mouseX, int mouseY, int rowY) {
            return mouseX >= contentX && mouseX < (long) contentX + contentWidth
                    && mouseY >= rowY && mouseY < (long) rowY + lineHeight;
        }

        int relativeX(double x) {
            return (int) Math.floor(x - contentX);
        }

        int relativeY(double y) {
            return (int) Math.floor(y - actionY);
        }
    }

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
    private boolean opened;
    private Option<WandCoordinateEditor> coordinates = none();
    private Option<WandUiState> coordinateSource = none();
    private WandCoordinatePreview coordinatePreview = new WandCoordinatePreview();
    private boolean coordinateEditRejected;

    public WandScreen(WandClientUi ui) {
        super(WandUiText.title());
        this.ui = requireNonNull(ui);
    }

    @Override
    protected void init() {
        paintedView = none();
        confirmationReadable = false;
        renderer = some(new MinecraftUiRenderer(font, ui.theme()));
        reader = some(new MinecraftTextReader(font));
        if (!opened) {
            ui.openScreen();
            opened = true;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        paintedView = none();
        confirmationReadable = false;
        validateCoordinates();
        renderer.inspect(painter -> panel().inspect(layout -> paint(graphics, painter, layout, mouseX, mouseY)));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private Option<Panel> panel() {
        updateSummary();
        var metrics = ui.theme().metrics();
        int padding = metrics.panelPadding();
        boolean confirmation = confirming();
        boolean formOpen = coordinates.isSome() && !confirmation;
        boolean ordinary = !confirmation && !detailsOpen && !formOpen;
        int desiredWidth = MAX_PANEL_WIDTH;
        if (ordinary) {
            int widest = font.width(coordinatesAvailable() ? label("coordinates_open") : WandUiText.detailsTitle());
            for (var line : summary) {
                widest = Math.max(widest, font.width(line));
            }
            widest = Math.max(widest, font.width(WandUiText.status(ui)));
            int minimum = advancedActionCount > 0 ? 2 * metrics.minimumActionWidth() + metrics.gap() + 2 * padding
                    : MIN_MENU_WIDTH;
            desiredWidth = Math.min(MAX_PANEL_WIDTH, Math.max(minimum, widest + 2 * padding + 2 * metrics.textPadding()));
        }
        int panelWidth = Math.min(desiredWidth, width - 2 * padding);
        int contentWidth = panelWidth - 2 * padding;
        int availableHeight = height - 4 * padding;
        int lineHeight = font.lineHeight + metrics.gap();
        if (contentWidth <= 0 || availableHeight < 2 * lineHeight) {
            ui.screenProjection(1, 0);
            return none();
        }
        int headerHeight = ordinary ? Math.max(lineHeight, metrics.actionHeight()) : lineHeight;
        int headerSpace = headerHeight + (ordinary ? metrics.gap() : 0);
        int indicatorWidth = advancedActionCount > 0
                && (long) contentWidth > SCROLL_INDICATOR_WIDTH + (long) metrics.gap()
                ? SCROLL_INDICATOR_WIDTH : 0;
        int actionWidth = indicatorWidth == 0 ? contentWidth : contentWidth - indicatorWidth - metrics.gap();
        var form = formOpen ? WandCoordinateLayout.fit(contentWidth, availableHeight, font.lineHeight,
                font.width("-2147483648|") + 2 * (metrics.borderWidth() + metrics.textPadding()), metrics)
                : io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.<WandCoordinateLayout>none();
        int summaryCount = Math.min(summary.size(), MAX_SUMMARY_ROWS);
        int actionContent = new UiGridLayout(actionWidth, 0, advancedActionCount,
                metrics.minimumActionWidth(), metrics.actionHeight(), metrics.gap()).contentHeight();
        int actionSpace = actionContent == 0 ? 0 : actionContent + metrics.gap();
        int preferredInner = confirmation || detailsOpen ? MAX_PANEL_HEIGHT - 2 * padding
                : formOpen ? form.map(WandCoordinateLayout::height).unwrapOr(2 * lineHeight)
                : Math.min(MAX_PANEL_HEIGHT - 2 * padding, headerSpace + (summaryCount + 1) * lineHeight + actionSpace);
        int innerHeight = Math.min(preferredInner, availableHeight);
        int panelHeight = innerHeight + 2 * padding;
        int panelX = (width - panelWidth) / 2;
        int panelY = (height - panelHeight) / 2;
        int contentX = panelX + padding;
        int contentY = panelY + padding;
        int reservedAction = advancedActionCount > 0 ? metrics.actionHeight() + metrics.gap() : 0;
        int maxSummaryRows = Math.max(0, (innerHeight - headerSpace - lineHeight - reservedAction) / lineHeight);
        int reservedRows = confirmation ? maxSummaryRows : Math.min(maxSummaryRows, summaryCount);
        int actionY = contentY + headerSpace + reservedRows * lineHeight;
        int actionHeight = advancedActionCount == 0 ? 0
                : Math.max(0, contentY + innerHeight - lineHeight - metrics.gap() - actionY);
        return some(new Panel(panelX, panelY, panelWidth, panelHeight, contentX, contentY,
                contentWidth, lineHeight, headerHeight, innerHeight, reservedRows, actionY, actionHeight,
                actionWidth, indicatorWidth, form));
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
        boolean headerHover = mouseX >= panel.contentX() && mouseX < panel.contentX() + panel.contentWidth()
                && mouseY >= panel.contentY() && mouseY < panel.contentY() + panel.headerHeight();
        painter.styledControl(graphics, coordinatesAvailable() ? label("coordinates_open") : WandUiText.detailsTitle(),
                panel.contentX(), panel.contentY(), panel.contentWidth(), panel.headerHeight(),
                UiGlassControls.secondary(headerHover));
        if (!coordinatesAvailable() && panel.containsLine(mouseX, mouseY, panel.contentY())) {
            painter.tooltip(graphics, summary.isEmpty() ? List.of(title, WandUiText.status(ui)) : summary,
                    mouseX, mouseY);
        }
        for (int row = 0; row < Math.min(summary.size(), panel.summaryRows()); row++) {
            int rowY = panel.contentY() + panel.headerHeight() + theme.metrics().gap() + row * panel.lineHeight();
            var line = summary.get(row);
            painter.textLine(graphics, line, panel.contentX(), rowY, panel.contentWidth(), theme.text());
            if (panel.containsLine(mouseX, mouseY, rowY)) {
                painter.tooltip(graphics, List.of(line), mouseX, mouseY);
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
            coordinateSource = some(state);
            paintedView = none();
            detailsOpen = false;
        });
    }

    private void closeCoordinates() {
        coordinates = none();
        coordinateSource = none();
        coordinatePreview = new WandCoordinatePreview();
        coordinateEditRejected = false;
        paintedView = none();
    }

    /** Do not apply a form opened against another mode, target, draft or selection. */
    private void validateCoordinates() {
        if (coordinates.isSome() && !coordinateSource.isSomeAnd(source ->
                ui.state().isSomeAnd(current -> current.coordinatesAvailable()
                        && source.dimension().equals(current.dimension())
                        && source.mode() == current.mode()
                        && source.selectedType().equals(current.selectedType())
                        && source.target().equals(current.target())
                        && source.draft().equals(current.draft())
                        && source.selectionPreview().equals(current.selectionPreview())
                        && source.selectionComplete() == current.selectionComplete()
                        && source.coordinateOrder() == current.coordinateOrder()))) {
            closeCoordinates();
        }
    }

    private boolean formFits(Panel panel) {
        return panel.form().isSome();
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
        if (!coordinateSource.isSomeAnd(state -> state.dimension().equals(dimension))) {
            return WandCoordinatePreview.EMPTY;
        }
        return coordinates.map(this::preview).unwrapOr(WandCoordinatePreview.EMPTY);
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
            formText(graphics, painter, panel, form.title(), label("coordinates_title"), theme.accent());
            for (int index = 0; index < WandCoordinateEditor.FIELDS; index++) {
                String axis = AXES[index % WandCoordinateEditor.AXES];
                var name = Component.literal((index / WandCoordinateEditor.AXES + 1) + " · " + axis);
                formText(graphics, painter, panel, form.label(index), name, theme.mutedText());
                var display = editor.displayValue(index);
                var value = Component.literal(display.isEmpty() ? "—" : display);
                formControl(graphics, painter, panel, form.field(index), value, UiGlassControls.field(editor.focus() == index));
            }
            boolean valid = !preview(editor).boxes().isEmpty();
            var status = ui.awaitingState() ? WandUiText.status(ui)
                    : coordinateEditRejected ? label("coordinates_edit_rejected")
                    : coordinatePreview.admission().match(result -> switch (result) {
                        case VALID -> label("coordinates_preview");
                        case HORIZONTAL -> label("coordinates_horizontal");
                        case HEIGHT -> label("coordinates_height");
                        case VOLUME -> label("coordinates_volume");
                    }, () -> label("coordinates_incomplete"));
            formText(graphics, painter, panel, form.status(), status,
                    valid && !coordinateEditRejected ? theme.accent() : theme.warning());
            formText(graphics, painter, panel, form.hint(), label("coordinates_nudge"), theme.mutedText());
            int px = mouseX - panel.contentX();
            int py = mouseY - panel.contentY();
            if (form.hint().contains(px, py)) {
                painter.tooltip(graphics, List.of(label("coordinates_relative_help"),
                        label("coordinates_translate_help")), mouseX, mouseY);
            }
            formControl(graphics, painter, panel, form.button(0), label("coordinates_back"),
                    UiGlassControls.secondary(form.button(0).contains(px, py)));
            formControl(graphics, painter, panel, form.button(1), label("coordinates_apply"),
                    UiGlassControls.primary(valid, form.button(1).contains(px, py)));
        });
    }

    private boolean applyCoordinates() {
        validateCoordinates();
        if (ui.awaitingState()) {
            return false;
        }
        boolean sent = coordinates.isSomeAnd(editor -> !preview(editor).boxes().isEmpty()
                && editor.action().isSomeAnd(action ->
                ui.state().isSomeAnd(state -> ui.submit(state.ticket(), action))));
        if (sent) {
            closeCoordinates();
        }
        return sent;
    }

    private boolean clickCoordinates(Panel panel, WandCoordinateEditor editor, double x, double y, boolean doubleClick) {
        panel.form().inspect(form -> {
            double px = x - panel.contentX();
            double py = y - panel.contentY();
            for (int index = 0; index < WandCoordinateEditor.FIELDS; index++) {
                var field = form.field(index);
                if (field.contains(px, py)) {
                    coordinateEditRejected = false;
                    if (doubleClick) {
                        editor.focus(index);
                    } else {
                        String visible = editor.displayValue(index);
                        int marker = index == editor.focus() && !editor.selectedAll() ? editor.caret() : -1;
                        double textLeft = field.x() + (field.width() - font.width(visible)) / 2;
                        int boundary = UiTextCaret.nearest(visible.length(), px - textLeft,
                                end -> font.width(visible.substring(0, end)));
                        editor.focus(index);
                        editor.placeCaret(marker >= 0 && boundary > marker ? boundary - 1 : boundary);
                    }
                    return;
                }
            }
            if (form.button(0).contains(px, py)) {
                closeCoordinates();
            } else if (form.button(1).contains(px, py)) {
                applyCoordinates();
            }
        });
        return true;
    }

    private boolean coordinateKey(KeyEvent event, WandCoordinateEditor editor) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            if (heldKeys.add(key)) {
                closeCoordinates();
            }
        } else if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
            int step = event.hasControlDown() ? FAST_NUDGE : NORMAL_NUDGE;
            coordinateEditRejected = !editor.nudge(key == InputConstants.KEY_UP ? step : -step, event.hasShiftDown());
        } else if (event.hasControlDown()) {
            if (heldKeys.add(key)) {
                if (key == InputConstants.KEY_V) {
                    String clipboard = Minecraft.getInstance().keyboardHandler.getClipboard();
                    coordinateEditRejected = !(event.hasShiftDown() ? editor.pasteTranslation(clipboard) : editor.paste(clipboard));
                } else if (key == InputConstants.KEY_A) {
                    editor.selectAll();
                } else if (key == InputConstants.KEY_C) {
                    Minecraft.getInstance().keyboardHandler.setClipboard(editor.value(editor.focus()));
                }
            }
        } else if (event.isCycleFocus()) {
            if (heldKeys.add(key)) {
                coordinateEditRejected = false;
                editor.step(!event.hasShiftDown());
            }
        } else if (event.isConfirmation()) {
            if (heldKeys.add(key) && panel().isSomeAnd(this::formFits)) {
                applyCoordinates();
            }
        } else if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
            editor.moveCaret(key == InputConstants.KEY_RIGHT);
        } else if (key == InputConstants.KEY_HOME || key == InputConstants.KEY_END) {
            editor.moveToBoundary(key == InputConstants.KEY_END);
        } else if (key == InputConstants.KEY_BACKSPACE) {
            coordinateEditRejected = false;
            editor.erase();
        } else if (key == InputConstants.KEY_DELETE) {
            coordinateEditRejected = false;
            editor.eraseForward();
        }
        // Printable characters arrive only via charTyped; physical keys handle navigation/shortcuts.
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
        if ((detailsOpen || coordinates.isSome()) && !confirming()) {
            return;
        }
        panel().inspect(layout -> interactiveProjection(layout).inspect(view ->
                view.input().movePointer(layout.relativeX(x), layout.relativeY(y))));
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        validateCoordinates();
        if (coordinates.isSome()) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                panel().inspect(layout -> coordinates.inspect(editor -> clickCoordinates(layout, editor, event.x(), event.y(), doubleClick)));
            }
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (confirming() && doubleClick) {
                panel().inspect(layout -> interactiveProjection(layout).inspect(view -> view.input().setEnabled(false)));
                return true;
            }
            if (!confirming() && panel().isSomeAnd(layout ->
                    event.x() >= layout.contentX() && event.x() < layout.contentX() + layout.contentWidth()
                    && event.y() >= layout.contentY() && event.y() < layout.contentY() + layout.headerHeight())) {
                if (!doubleClick) {
                    if (!detailsOpen && coordinatesAvailable()) {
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
        if (coordinates.isSome()) {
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
                    var metrics = ui.theme().metrics();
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
        validateCoordinates();
        if (coordinates.isNone()) {
            return super.charTyped(event);
        }
        coordinates.inspect(editor -> {
            coordinateEditRejected = false;
            editor.type(event.codepoint());
        });
        return true;
    }

    /** Keep the world readable behind the glass, including the live coordinate preview. */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // The shared glass panel is the only background; do not blur or dim the whole world.
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        validateCoordinates();
        if (coordinates.isSome()) {
            return coordinates.isSomeAnd(editor -> coordinateKey(event, editor));
        }
        if (event.key() == InputConstants.KEY_ESCAPE && heldKeys.contains(event.key())) {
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
                advancedActionCount = state.advancedActions().size();
                details = WandUiText.details(state, WandUiText.summary(state));
                summaryTicket = some(state.ticket());
            }
            return true;
        }, () -> {
            summaryTicket = none();
            advancedActionCount = 0;
            summary = List.of();
            details = List.of();
            return false;
        });
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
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
        closeCoordinates();
        super.removed();
    }
}
