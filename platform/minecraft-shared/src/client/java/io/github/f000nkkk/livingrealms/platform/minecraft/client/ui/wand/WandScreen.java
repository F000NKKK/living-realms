package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Custom wand presentation. Explicit network opening and physical input are separate integration steps. */
public final class WandScreen extends Screen {

    private static final int MAX_PANEL_WIDTH = 440;
    private static final int MAX_SUMMARY_ROWS = 6;

    private final WandClientUi ui;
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
        renderer.inspect(painter -> paint(graphics, painter));
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private void paint(GuiGraphicsExtractor graphics, MinecraftUiRenderer painter) {
        var theme = ui.theme();
        var metrics = theme.metrics();
        int padding = metrics.panelPadding();
        int panelWidth = Math.min(MAX_PANEL_WIDTH, width - 2 * padding);
        int panelHeight = height - 2 * padding;
        int contentWidth = panelWidth - 2 * padding;
        int lineHeight = font.lineHeight + metrics.gap();
        int innerHeight = panelHeight - 2 * padding;
        if (contentWidth <= 0 || innerHeight < 2 * lineHeight) {
            return;
        }
        int panelX = (width - panelWidth) / 2;
        int contentX = panelX + padding;
        int contentY = padding + padding;

        // Reserve room for title, status and at least one action row when space permits.
        int maxSummaryRows = Math.max(0, (innerHeight - 2 * lineHeight - metrics.actionHeight()) / lineHeight);
        int reservedRows = Math.min(maxSummaryRows, MAX_SUMMARY_ROWS);
        int actionY = contentY + (reservedRows + 1) * lineHeight;
        int actionHeight = Math.max(0, contentY + innerHeight - lineHeight - actionY);
        var projection = ui.screenProjection(contentWidth, actionHeight);
        updateSummary();

        painter.panel(graphics, panelX, padding, panelWidth, panelHeight);
        painter.textLine(graphics, title, contentX, contentY, contentWidth, theme.accent());
        for (int row = 0; row < Math.min(summary.size(), reservedRows); row++) {
            painter.textLine(graphics, summary.get(row), contentX, contentY + (row + 1) * lineHeight,
                    contentWidth, theme.text());
        }
        projection.inspect(view -> painter.actionGrid(graphics, view.input(),
                contentX, actionY, contentWidth, actionHeight, WandUiText::action));
        painter.textLine(graphics, WandUiText.status(ui), contentX,
                contentY + innerHeight - lineHeight, contentWidth,
                ui.timedOut() ? theme.warning() : theme.mutedText());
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
        opened = false;
        renderer = none();
        summaryTicket = none();
        summary = List.of();
        super.removed();
    }
}
