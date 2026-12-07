package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.List;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftRoundedSurface;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudControls;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Non-interactive HUD with separate peripheral cards and a short hotbar notification. */
public final class WandHudRenderer {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, "wand_hud");
    private static final int MARGIN = 10;
    private static final int MAX_CARD_WIDTH = 154;
    private static final int MIN_CARD_WIDTH = 64;
    private static final int EFFECTS_CLEARANCE = 48;
    private static final int HOTBAR_CLEARANCE = 86;
    private static final int PADDING = 8;
    private static final int RADIUS = 9;
    private static final int SHADOW_OFFSET = 2;
    private static final int LINE_GAP = 3;
    private static final int SHADOW = 0x48000000;
    private static final int SURFACE = 0xE5202024;
    private static final int TEXT = 0xFFF5F5F7;
    private static final int SECONDARY = 0xFFB7B7C0;
    private static final int ACCENT = 0xFF93C5FD;
    private static final int WARNING = 0xFFFFC078;
    private static final long NOTICE_NANOS = TimeUnit.SECONDS.toNanos(2);

    private final WandClientUi ui;
    private final WandKeyBindings keys;
    private Option<MinecraftUiRenderer> painter = none();
    private Option<WandUiState> previous = none();
    private Option<WandUiState.Layer> previousLayer = none();
    private List<Component> settings = List.of();
    private List<Component> context = List.of();
    private List<Component> hints = List.of();
    private Option<Component> notice = none();
    private long noticeStart;

    public WandHudRenderer(WandClientUi ui, WandKeyBindings keys) {
        this.ui = requireNonNull(ui);
        this.keys = requireNonNull(keys);
    }

    public void extract(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        var client = Minecraft.getInstance();
        ui.hudState().match(state -> {
            update(state);
            if (!client.gameRenderer.gameRenderState().guiRenderState.isHudHidden) {
                paint(graphics, client);
            }
            return true;
        }, () -> {
            previous = none();
            previousLayer = none();
            notice = none();
            return false;
        });
    }

    private void update(WandUiState state) {
        var layer = ui.selectedHudLayer(state);
        if (previous.isSomeAnd(old -> old.ticket().equals(state.ticket())) && previousLayer.equals(layer)) {
            return;
        }
        previous.inspect(old -> {
            if (old.mode() != state.mode() || !WandHudControls.currentType(old).equals(WandHudControls.currentType(state))) {
                notice = some(WandUiText.hudNotice(state));
                noticeStart = System.nanoTime();
            } else if (!previousLayer.equals(layer)) {
                layer.inspect(value -> {
                    notice = some(WandUiText.hudLayer(value));
                    noticeStart = System.nanoTime();
                });
            }
        });
        settings = WandUiText.hudSettings(state);
        context = WandUiText.hudContext(state, layer);
        hints = keys.hudHints(state);
        previous = some(state);
        previousLayer = layer;
    }

    private void paint(GuiGraphicsExtractor graphics, Minecraft client) {
        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        int width = Math.min(MAX_CARD_WIDTH, screenWidth / 3 - MARGIN);
        int lineHeight = client.font.lineHeight + LINE_GAP;
        var renderer = painter.unwrapOrElse(() -> {
            var next = new MinecraftUiRenderer(client.font, ui.theme());
            painter = some(next);
            return next;
        });
        if (width >= MIN_CARD_WIDTH) {
            int bottomLimit = screenHeight - HOTBAR_CLEARANCE;
            card(graphics, renderer, settings, MARGIN, MARGIN, width, lineHeight, bottomLimit, true);
            card(graphics, renderer, context, screenWidth - MARGIN - width, EFFECTS_CLEARANCE,
                    width, lineHeight, bottomLimit, false);
            if (!ui.awaitingState() && !hints.isEmpty()) {
                int hintsY = MARGIN + cardHeight(settings.size() + 1, lineHeight) + SHADOW_OFFSET + MARGIN;
                int availableRows = Math.max(0, (bottomLimit - hintsY - SHADOW_OFFSET - 2 * PADDING) / lineHeight);
                int rows = Math.min(hints.size(), availableRows);
                if (rows > 0) {
                    card(graphics, renderer, hints.subList(0, rows), MARGIN, hintsY,
                            width, lineHeight, bottomLimit, false);
                }
            }
        }
        if (System.nanoTime() - noticeStart >= NOTICE_NANOS) {
            notice = none();
        }
        notice.inspect(text -> {
            int available = screenWidth - 2 * MARGIN;
            int textWidth = Math.min(available, client.font.width(text));
            int y = screenHeight - HOTBAR_CLEARANCE;
            if (textWidth > 0 && y > lineHeight) {
                renderer.textLine(graphics, text, (screenWidth - textWidth) / 2, y, textWidth, TEXT);
            }
        });
    }

    private static int cardHeight(int rows, int lineHeight) {
        return 2 * PADDING + rows * lineHeight;
    }

    private void card(GuiGraphicsExtractor graphics, MinecraftUiRenderer renderer, List<Component> lines,
            int x, int y, int width, int lineHeight, int bottomLimit, boolean status) {
        int height = cardHeight(lines.size() + (status ? 1 : 0), lineHeight);
        if (y + height + SHADOW_OFFSET > bottomLimit) {
            return;
        }
        MinecraftRoundedSurface.fill(graphics, x, y + SHADOW_OFFSET, width, height, RADIUS, SHADOW);
        MinecraftRoundedSurface.fill(graphics, x, y, width, height, RADIUS, SURFACE);
        int textWidth = width - 2 * PADDING;
        for (int i = 0; i < lines.size(); i++) {
            renderer.textLine(graphics, lines.get(i), x + PADDING, y + PADDING + i * lineHeight,
                    textWidth, i == 0 ? ACCENT : TEXT);
        }
        if (status) {
            renderer.textLine(graphics, WandUiText.status(ui), x + PADDING,
                    y + PADDING + lines.size() * lineHeight, textWidth,
                    WandUiText.warning(ui) ? WARNING : SECONDARY);
        }
    }
}
