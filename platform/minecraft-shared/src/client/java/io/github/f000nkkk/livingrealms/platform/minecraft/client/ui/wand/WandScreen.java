package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiAction;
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

    private record Panel(int x, int y, int width, int height, int contentX, int contentY,
            int contentWidth, int lineHeight, int innerHeight, int summaryRows, int actionY, int actionHeight) {

        boolean containsAction(double x, double y) {
            return x >= contentX && x < (long) contentX + contentWidth
                    && y >= actionY && y < (long) actionY + actionHeight;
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
    private boolean opened;

    public WandScreen(WandClientUi ui) {
        super(WandUiText.title());
        this.ui = requireNonNull(ui);
    }

    @Override
    protected void init() {
        renderer = some(new MinecraftUiRenderer(font, ui.theme()));
        if (!opened) {
            ui.openScreen();
            opened = true;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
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
        int reservedRows = Math.min(maxSummaryRows, MAX_SUMMARY_ROWS);
        int actionY = contentY + (reservedRows + 1) * lineHeight;
        int actionHeight = Math.max(0, contentY + innerHeight - lineHeight - actionY);
        return some(new Panel(panelX, padding, panelWidth, panelHeight, contentX, contentY,
                contentWidth, lineHeight, innerHeight, reservedRows, actionY, actionHeight));
    }

    private Option<UiScreenSession.View<WandUiAction>> projection(Panel panel) {
        return ui.screenProjection(panel.contentWidth(), panel.actionHeight());
    }

    private void paint(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter, Panel panel,
            int mouseX, int mouseY) {
        var theme = ui.theme();
        var projection = projection(panel);
        updateSummary();
        painter.panel(graphics, panel.x(), panel.y(), panel.width(), panel.height());
        painter.textLine(graphics, title, panel.contentX(), panel.contentY(), panel.contentWidth(), theme.accent());
        for (int row = 0; row < Math.min(summary.size(), panel.summaryRows()); row++) {
            painter.textLine(graphics, summary.get(row), panel.contentX(),
                    panel.contentY() + (row + 1) * panel.lineHeight(), panel.contentWidth(), theme.text());
        }
        projection.inspect(view -> {
            view.input().movePointer(panel.relativeX(mouseX), panel.relativeY(mouseY));
            painter.actionGrid(graphics, view.input(), panel.contentX(), panel.actionY(),
                    panel.contentWidth(), panel.actionHeight(), WandUiText::action);
        });
        painter.textLine(graphics, WandUiText.status(ui), panel.contentX(),
                panel.contentY() + panel.innerHeight() - panel.lineHeight(), panel.contentWidth(),
                ui.timedOut() ? theme.warning() : theme.mutedText());
    }

    @Override
    public void mouseMoved(double x, double y) {
        panel().inspect(layout -> projection(layout).inspect(view ->
                view.input().movePointer(layout.relativeX(x), layout.relativeY(y))));
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            return panel().isSomeAnd(layout -> projection(layout).isSomeAnd(view ->
                    view.input().press(layout.relativeX(event.x()), layout.relativeY(event.y()))));
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            return panel().isSomeAnd(layout -> projection(layout).isSomeAnd(view ->
                    view.input().release(layout.relativeX(event.x()), layout.relativeY(event.y()))
                            .isSomeAnd(action -> ui.submit(view.ticket(), action))));
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            mouseMoved(event.x(), event.y());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (scrollY == 0) {
            return super.mouseScrolled(x, y, scrollX, scrollY);
        }
        return panel().filter(layout -> layout.containsAction(x, y)).isSomeAnd(layout ->
                projection(layout).isSomeAnd(view -> {
                    var metrics = ui.theme().metrics();
                    int step = metrics.actionHeight() + metrics.gap();
                    int pixels = (int) Math.copySign(Math.ceil(Math.abs(scrollY) * step), -scrollY);
                    view.input().scrollBy(pixels);
                    return true;
                }));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean traversal = event.isCycleFocus();
        boolean activation = event.isConfirmation() || event.key() == InputConstants.KEY_SPACE;
        if (!traversal && !activation) {
            return super.keyPressed(event);
        }
        // Keep the key latched until physical release, even if a fresh ticket arrives.
        if (!heldKeys.add(event.key())) {
            return true;
        }
        panel().inspect(layout -> projection(layout).inspect(view -> {
            if (traversal) {
                view.input().moveFocus(!event.hasShiftDown());
            } else {
                view.input().activateFocus().inspect(action -> ui.submit(view.ticket(), action));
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
                summaryTicket = some(state.ticket());
            }
            return true;
        }, () -> {
            summaryTicket = none();
            summary = List.of();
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
        opened = false;
        renderer = none();
        summaryTicket = none();
        summary = List.of();
        super.removed();
    }
}
