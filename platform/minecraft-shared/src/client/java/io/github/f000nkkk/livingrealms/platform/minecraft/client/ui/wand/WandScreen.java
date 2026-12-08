package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandCoordinateEditor;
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
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Custom wand presentation and physical input; server state remains authoritative. */
public final class WandScreen extends Screen {

    private static final int MAX_PANEL_WIDTH = 320;
    private static final int MAX_PANEL_HEIGHT = 208;
    private static final int COMPACT_PANEL_HEIGHT = 112;
    private static final int FORM_PANEL_HEIGHT = 136;
    private static final int MAX_SUMMARY_ROWS = 3;
    private static final int COORDINATE_ROWS = 8;
    private static final int COORDINATE_BUTTON_ROW = 7;
    private static final int NORMAL_NUDGE = 1;
    private static final int FAST_NUDGE = 10;
    // GLFW keyboard ABI; this keypad key has no exported InputConstants constant in the current mappings.
    private static final int KEYPAD_SUBTRACT_KEY = 333;
    private static final String[] AXES = {"X", "Y", "Z"};
    private static final String KEY = "gui.livingrealms.realm.";
    private static final int SCROLL_INDICATOR_WIDTH = 4;

    private record Panel(int x, int y, int width, int height, int contentX, int contentY,
            int contentWidth, int lineHeight, int innerHeight, int summaryRows, int actionY, int actionHeight,
            int actionWidth, int indicatorWidth) {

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
    private Option<MinecraftTextReader> reader = none();
    private Option<UiScreenSession.View<WandUiAction>> paintedView = none();
    private boolean confirmationReadable;
    private boolean detailsOpen;
    private boolean opened;
    private Option<WandCoordinateEditor> coordinates = none();
    private Option<WandUiState> coordinateSource = none();
    private WandCoordinatePreview coordinatePreview = new WandCoordinatePreview();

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
        renderer.inspect(painter -> panel().inspect(layout -> paint(graphics, painter, layout, mouseX, mouseY)));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private Option<Panel> panel() {
        var metrics = ui.theme().metrics();
        int padding = metrics.panelPadding();
        int panelWidth = Math.min(MAX_PANEL_WIDTH, width - 2 * padding);
        int preferredHeight = confirming() || detailsOpen ? MAX_PANEL_HEIGHT
                : coordinates.isSome() ? FORM_PANEL_HEIGHT : COMPACT_PANEL_HEIGHT;
        int panelHeight = Math.min(preferredHeight, height - 2 * padding);
        int contentWidth = panelWidth - 2 * padding;
        int lineHeight = font.lineHeight + metrics.gap();
        int innerHeight = panelHeight - 2 * padding;
        if (contentWidth <= 0 || innerHeight < 2 * lineHeight) {
            // Invalidate any previous, now invisible action grid.
            ui.screenProjection(1, 0);
            return none();
        }
        int panelX = (width - panelWidth) / 2;
        int contentX = panelX + padding;
        int panelY = (height - panelHeight) / 2;
        int contentY = panelY + padding;
        int maxSummaryRows = Math.max(0, (innerHeight - 2 * lineHeight - metrics.actionHeight()) / lineHeight);
        int reservedRows = confirming() ? maxSummaryRows : Math.min(maxSummaryRows, MAX_SUMMARY_ROWS);
        int actionY = contentY + (reservedRows + 1) * lineHeight;
        int actionHeight = Math.max(0, contentY + innerHeight - lineHeight - actionY);
        int indicatorWidth = (long) contentWidth > SCROLL_INDICATOR_WIDTH + (long) metrics.gap()
                ? SCROLL_INDICATOR_WIDTH : 0;
        int actionWidth = indicatorWidth == 0 ? contentWidth : contentWidth - indicatorWidth - metrics.gap();
        return some(new Panel(panelX, panelY, panelWidth, panelHeight, contentX, contentY,
                contentWidth, lineHeight, innerHeight, reservedRows, actionY, actionHeight,
                actionWidth, indicatorWidth));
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
        updateSummary();
        validateCoordinates();
        painter.panel(graphics, panel.x(), panel.y(), panel.width(), panel.height());
        var projection = projection(panel);
        if (confirming()) {
            detailsOpen = false;
            paintConfirmation(graphics, painter, panel, projection, mouseX, mouseY);
            return;
        }
        if (coordinates.isSome()) {
            coordinates.inspect(editor -> paintCoordinates(graphics, painter, panel, editor));
            return;
        }
        if (detailsOpen) {
            paintDetails(graphics, painter, panel);
            return;
        }
        painter.textLine(graphics, coordinatesAvailable() ? label("coordinates_open") : WandUiText.detailsTitle(), panel.contentX(), panel.contentY(),
                panel.contentWidth(), theme.accent());
        if (!coordinatesAvailable() && panel.containsLine(mouseX, mouseY, panel.contentY())) {
            painter.tooltip(graphics, summary.isEmpty() ? List.of(title, WandUiText.status(ui)) : summary,
                    mouseX, mouseY);
        }
        for (int row = 0; row < Math.min(summary.size(), panel.summaryRows()); row++) {
            int rowY = panel.contentY() + (row + 1) * panel.lineHeight();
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
        return panel.innerHeight() >= COORDINATE_ROWS * panel.lineHeight()
                && fieldWidth(panel) >= font.width("-2147483648|")
                        + 2 * (ui.theme().metrics().borderWidth() + ui.theme().metrics().textPadding());
    }

    private int fieldWidth(Panel panel) {
        return (panel.contentWidth() - 2 * ui.theme().metrics().gap()) / WandCoordinateEditor.AXES;
    }

    private int fieldX(Panel panel, int index) {
        return panel.contentX() + (index % WandCoordinateEditor.AXES)
                * (fieldWidth(panel) + ui.theme().metrics().gap());
    }

    private int fieldY(Panel panel, int index) {
        return panel.contentY() + (2 + 2 * (index / WandCoordinateEditor.AXES)) * panel.lineHeight();
    }

    private ZoneRenderGeometry preview(WandCoordinateEditor editor) {
        var level = Minecraft.getInstance().level;
        if (level == null || ui.awaitingState()) {
            return WandCoordinatePreview.EMPTY;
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
            WandCoordinateEditor editor) {
        var theme = ui.theme();
        painter.textLine(graphics, label("coordinates_title"), panel.contentX(), panel.contentY(),
                panel.contentWidth(), theme.accent());
        if (!formFits(panel)) {
            painter.textLine(graphics, label("coordinates_small"), panel.contentX(), panel.contentY() + panel.lineHeight(),
                    panel.contentWidth(), theme.warning());
            return;
        }
        for (int index = 0; index < WandCoordinateEditor.FIELDS; index++) {
            int x = fieldX(panel, index);
            int y = fieldY(panel, index);
            String axis = AXES[index % WandCoordinateEditor.AXES];
            var name = Component.literal((index / WandCoordinateEditor.AXES + 1) + " · " + axis);
            painter.textLine(graphics, name, x, y - panel.lineHeight(), fieldWidth(panel), theme.mutedText());
            var display = editor.displayValue(index);
            var value = Component.literal(display.isEmpty() ? "—" : display);
            painter.control(graphics, value, x, y, fieldWidth(panel), panel.lineHeight(), editor.focus() == index);
        }
        boolean valid = !preview(editor).boxes().isEmpty();
        var status = ui.awaitingState() ? WandUiText.status(ui)
                : editor.action().isNone() ? label("coordinates_incomplete")
                : valid ? label("coordinates_preview") : label("coordinates_invalid");
        painter.textLine(graphics, status, panel.contentX(), panel.contentY() + 5 * panel.lineHeight(),
                panel.contentWidth(), valid ? theme.accent() : theme.warning());
        painter.textLine(graphics, label("coordinates_nudge"), panel.contentX(),
                panel.contentY() + 6 * panel.lineHeight(), panel.contentWidth(), theme.mutedText());
        int y = panel.contentY() + COORDINATE_BUTTON_ROW * panel.lineHeight();
        int half = (panel.contentWidth() - theme.metrics().gap()) / 2;
        painter.control(graphics, label("coordinates_back"), panel.contentX(), y, half, panel.lineHeight(), false);
        painter.control(graphics, label("coordinates_apply"), panel.contentX() + half + theme.metrics().gap(),
                y, half, panel.lineHeight(), valid);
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
        if (!formFits(panel)) {
            return true;
        }
        for (int index = 0; index < WandCoordinateEditor.FIELDS; index++) {
            int left = fieldX(panel, index);
            int top = fieldY(panel, index);
            if (x >= left && x < left + fieldWidth(panel) && y >= top && y < top + panel.lineHeight()) {
                if (doubleClick) {
                    editor.focus(index);
                } else {
                    // Hit-test the actual centered string, including the current caret marker.
                    String visible = editor.displayValue(index);
                    int marker = index == editor.focus() && !editor.selectedAll() ? editor.caret() : -1;
                    double textLeft = left + (fieldWidth(panel) - font.width(visible)) / 2;
                    int boundary = UiTextCaret.nearest(visible.length(), x - textLeft,
                            end -> font.width(visible.substring(0, end)));
                    editor.focus(index);
                    editor.placeCaret(marker >= 0 && boundary > marker ? boundary - 1 : boundary);
                }
                return true;
            }
        }
        int top = panel.contentY() + COORDINATE_BUTTON_ROW * panel.lineHeight();
        if (y >= top && y < top + panel.lineHeight()) {
            int gap = ui.theme().metrics().gap();
            int half = (panel.contentWidth() - gap) / 2;
            int applyX = panel.contentX() + half + gap;
            if (x >= panel.contentX() && x < panel.contentX() + half) {
                closeCoordinates();
            } else if (x >= applyX && x < applyX + half) {
                applyCoordinates();
            }
        }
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
            editor.nudge(key == InputConstants.KEY_UP ? step : -step, event.hasShiftDown());
        } else if (event.hasControlDown()) {
            if (heldKeys.add(key)) {
                if (key == InputConstants.KEY_V) {
                    editor.paste(Minecraft.getInstance().keyboardHandler.getClipboard());
                } else if (key == InputConstants.KEY_A) {
                    editor.selectAll();
                } else if (key == InputConstants.KEY_C) {
                    Minecraft.getInstance().keyboardHandler.setClipboard(editor.value(editor.focus()));
                }
            }
        } else if (event.isCycleFocus()) {
            if (heldKeys.add(key)) {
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
            editor.erase();
        } else if (key == InputConstants.KEY_DELETE) {
            editor.eraseForward();
        } else if (key >= InputConstants.KEY_0 && key <= InputConstants.KEY_9) {
            editor.type((char) ('0' + key - InputConstants.KEY_0));
        } else if (key >= InputConstants.KEY_NUMPAD0 && key <= InputConstants.KEY_NUMPAD9) {
            editor.type((char) ('0' + key - InputConstants.KEY_NUMPAD0));
        } else if (key == InputConstants.KEY_MINUS || key == KEYPAD_SUBTRACT_KEY) {
            editor.type('-');
        }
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
            if (!confirming() && panel().isSomeAnd(layout -> layout.containsLine(
                    (int) Math.floor(event.x()), (int) Math.floor(event.y()), layout.contentY()))) {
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
                details = WandUiText.details(state, WandUiText.summary(state));
                summaryTicket = some(state.ticket());
            }
            return true;
        }, () -> {
            summaryTicket = none();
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
        summary = List.of();
        details = List.of();
        reader = none();
        detailsOpen = false;
        closeCoordinates();
        super.removed();
    }
}
