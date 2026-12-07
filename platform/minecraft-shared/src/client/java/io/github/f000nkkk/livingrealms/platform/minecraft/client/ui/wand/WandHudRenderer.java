package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftRoundedSurface;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudControls;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayout;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiNoticeFade;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandUiState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayout.MARGIN;
import static io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayout.PADDING;
import static io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayout.SHADOW_OFFSET;

/** Non-interactive HUD with separate peripheral cards and a short hotbar notification. */
public final class WandHudRenderer {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, "wand_hud");
    private static final float HUD_SCALE = 0.5f;
    // Vanilla status icons occupy up to two rows at the upper-right in GUI pixels.
    private static final int EFFECT_ICON_CLEARANCE_GUI = 54;
    private static final int NO_RIGHT_INSET = 0;
    private static final int RADIUS = 9;
    private static final int LINE_GAP = 3;
    private static final int SHADOW = 0x0C000000;
    private static final int GLASS_TINT = 0x18FFFFFF;
    private static final int SURFACE = 0x24202024;
    private static final int GLASS_EDGE = 1;
    private static final int TEXT = 0xFFF5F5F7;
    private static final int SECONDARY = 0xFFB7B7C0;
    private static final int ACCENT = 0xFF93C5FD;
    private static final int WARNING = 0xFFFFC078;
    // Vanilla text rendering may interpret near-zero alpha as an opaque legacy RGB color.
    private static final int MIN_TEXT_ALPHA = 4;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final int ALPHA_SHIFT = 24;

    private final WandClientUi ui;
    private final WandKeyBindings keys;
    private Option<MinecraftUiRenderer> painter = none();
    private Option<UUID> previousScope = none();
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
        var snapshot = ui.hudState();
        var scope = ui.hudScope();
        if (!previousScope.equals(scope)) {
            previous = none();
            previousLayer = none();
            notice = none();
            previousScope = scope;
        }
        snapshot.match(state -> {
            update(state, System.nanoTime());
            if (!client.gameRenderer.gameRenderState().guiRenderState.isHudHidden) {
                var pose = graphics.pose();
                pose.pushMatrix();
                try {
                    pose.scale(HUD_SCALE, HUD_SCALE);
                    paint(graphics, client);
                } finally {
                    pose.popMatrix();
                }
            }
            return true;
        }, () -> {
            // Recovery may temporarily hide a snapshot without ending its subscription.
            // Never paint stale content; retain only the comparison baseline for that scope.
            if (scope.isNone()) {
                previous = none();
                previousLayer = none();
                notice = none();
            }
            return false;
        });
    }

    private void update(WandUiState state, long now) {
        var layer = ui.selectedHudLayer(state);
        if (previous.isSomeAnd(old -> old.ticket().equals(state.ticket())) && previousLayer.equals(layer)) {
            return;
        }
        previous.inspect(old -> {
            if (old.mode() != state.mode() || !WandHudControls.currentType(old).equals(WandHudControls.currentType(state))) {
                notice = some(WandUiText.hudNotice(state));
                noticeStart = now;
            } else if (!previousLayer.equals(layer)) {
                layer.inspect(value -> {
                    notice = some(WandUiText.hudLayer(value));
                    noticeStart = now;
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
        // Layout uses the HUD's logical coordinate system; the rest of Minecraft keeps its GUI scale.
        int screenWidth = (int) (graphics.guiWidth() / HUD_SCALE);
        int screenHeight = (int) (graphics.guiHeight() / HUD_SCALE);
        int lineHeight = client.font.lineHeight + LINE_GAP;
        var renderer = painter.unwrapOrElse(() -> {
            var next = new MinecraftUiRenderer(client.font, ui.theme());
            painter = some(next);
            return next;
        });
        var layout = UiPeripheralHudLayout.calculate(screenWidth, screenHeight, lineHeight,
                settings.size() + 1, context.size(), ui.awaitingState() ? 0 : hints.size(), rightTopInset(client));
        card(graphics, renderer, settings, layout.settings(), lineHeight, true);
        card(graphics, renderer, context, layout.context(), lineHeight, false);
        card(graphics, renderer, hints, layout.hints(), lineHeight, false);
        long elapsed = System.nanoTime() - noticeStart;
        if (elapsed >= UiNoticeFade.DURATION_NANOS) {
            notice = none();
        }
        int alpha = UiNoticeFade.alpha(elapsed);
        notice.inspect(text -> {
            int available = screenWidth - 2 * MARGIN;
            int textWidth = Math.min(available, client.font.width(text));
            int y = layout.noticeY();
            if (alpha >= MIN_TEXT_ALPHA && textWidth > 0 && y > lineHeight) {
                renderer.textLine(graphics, text, (screenWidth - textWidth) / 2, y, textWidth,
                        (alpha << ALPHA_SHIFT) | (TEXT & RGB_MASK));
            }
        });
    }

    private static int rightTopInset(Minecraft client) {
        if (client.player == null || client.player.getActiveEffects().stream().noneMatch(effect -> effect.showIcon())) {
            return NO_RIGHT_INSET;
        }
        return (int) Math.ceil(EFFECT_ICON_CLEARANCE_GUI / HUD_SCALE);
    }

    private void card(GuiGraphicsExtractor graphics, MinecraftUiRenderer renderer, List<Component> lines,
            UiPeripheralHudLayout.Card card, int lineHeight, boolean status) {
        if (!card.visible()) {
            return;
        }
        int x = card.x();
        int y = card.y();
        int width = card.width();
        int height = UiPeripheralHudLayout.cardHeight(card.rows(), lineHeight);
        int rows = Math.min(lines.size(), card.rows() - (status ? 1 : 0));
        MinecraftRoundedSurface.fill(graphics, x, y + SHADOW_OFFSET, width, height, RADIUS, SHADOW);
        // A light translucent outer tint and darker inner layer leave a fine glass edge.
        MinecraftRoundedSurface.fill(graphics, x, y, width, height, RADIUS, GLASS_TINT);
        MinecraftRoundedSurface.fill(graphics, x + GLASS_EDGE, y + GLASS_EDGE,
                width - 2 * GLASS_EDGE, height - 2 * GLASS_EDGE, RADIUS - GLASS_EDGE, SURFACE);
        int textWidth = width - 2 * PADDING;
        for (int i = 0; i < rows; i++) {
            renderer.textLine(graphics, lines.get(i), x + PADDING, y + PADDING + i * lineHeight,
                    textWidth, i == 0 ? ACCENT : TEXT);
        }
        if (status) {
            renderer.textLine(graphics, WandUiText.status(ui), x + PADDING,
                    y + PADDING + rows * lineHeight, textWidth,
                    WandUiText.warning(ui) ? WARNING : SECONDARY);
        }
    }
}
