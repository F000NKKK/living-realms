package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftTextReader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import io.github.f000nkkk.livingrealms.platform.ui.widget.UiScreenSession;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Custom wand presentation and physical input; server state remains authoritative. */
public final class WandScreen extends Screen {

    private static final int MAX_PANEL_WIDTH = 440;
    private static final int MAX_SUMMARY_ROWS = 6;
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
        int panelHeight = height - 2 * padding;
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
        int contentY = padding + padding;
        int maxSummaryRows = Math.max(0, (innerHeight - 2 * lineHeight - metrics.actionHeight()) / lineHeight);
        int reservedRows = confirming() ? maxSummaryRows : Math.min(maxSummaryRows, MAX_SUMMARY_ROWS);
        int actionY = contentY + (reservedRows + 1) * lineHeight;
        int actionHeight = Math.max(0, contentY + innerHeight - lineHeight - actionY);
        int indicatorWidth = (long) contentWidth > SCROLL_INDICATOR_WIDTH + (long) metrics.gap()
                ? SCROLL_INDICATOR_WIDTH : 0;
        int actionWidth = indicatorWidth == 0 ? contentWidth : contentWidth - indicatorWidth - metrics.gap();
        return some(new Panel(panelX, padding, panelWidth, panelHeight, contentX, contentY,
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
        painter.panel(graphics, panel.x(), panel.y(), panel.width(), panel.height());
        var projection = projection(panel);
        if (confirming()) {
            detailsOpen = false;
            paintConfirmation(graphics, painter, panel, projection, mouseX, mouseY);
            return;
        }
        if (detailsOpen) {
            paintDetails(graphics, painter, panel);
            return;
        }
        painter.textLine(graphics, WandUiText.detailsTitle(), panel.contentX(), panel.contentY(),
                panel.contentWidth(), theme.accent());
        if (panel.containsLine(mouseX, mouseY, panel.contentY())) {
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
        if (detailsOpen && !confirming()) {
            return;
        }
        panel().inspect(layout -> interactiveProjection(layout).inspect(view ->
                view.input().movePointer(layout.relativeX(x), layout.relativeY(y))));
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (confirming() && doubleClick) {
                panel().inspect(layout -> interactiveProjection(layout).inspect(view -> view.input().setEnabled(false)));
                return true;
            }
            if (!confirming() && panel().isSomeAnd(layout -> layout.containsLine(
                    (int) Math.floor(event.x()), (int) Math.floor(event.y()), layout.contentY()))) {
                if (!doubleClick) {
                    toggleDetails();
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
        if (detailsOpen && !confirming()) {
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
        if (detailsOpen && !confirming()) {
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
                summary = WandUiText.summary(state);
                details = WandUiText.details(state, summary);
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
        super.removed();
    }
}
