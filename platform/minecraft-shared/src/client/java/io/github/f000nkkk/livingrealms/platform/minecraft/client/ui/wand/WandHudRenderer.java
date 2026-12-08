package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.wand;

import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.ClientSurveyDownload;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftGlassSurface;
import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render.MinecraftUiRenderer;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudControls;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayout;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiPeripheralHudLayoutCache;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiNoticeFade;
import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferences;
import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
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

/** Non-interactive HUD with separate peripheral cards and a short hotbar notification. */
public final class WandHudRenderer {
    public static final Identifier ID = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, "wand_hud");
    // Vanilla status icons occupy up to two rows at the upper-right in GUI pixels.
    private static final int EFFECT_ICON_CLEARANCE_GUI = 54;
    private static final int NO_RIGHT_INSET = 0;
    private static final int LINE_GAP = 3;
    private static final int TEXT = RealmUiThemes.TEXT;
    private static final int SECONDARY = RealmUiThemes.MUTED;
    private static final int ACCENT = RealmUiThemes.ACCENT;
    private static final int WARNING = RealmUiThemes.WARNING;
    // Vanilla text rendering may interpret near-zero alpha as an opaque legacy RGB color.
    private static final int MIN_TEXT_ALPHA = 4;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final int ALPHA_SHIFT = 24;

    private final WandClientUi ui;
    private final WandKeyBindings keys;
    private final UiPeripheralHudLayoutCache layoutCache = new UiPeripheralHudLayoutCache();
    private Option<MinecraftUiRenderer> painter = none();
    private Option<UUID> previousScope = none();
    private Option<WandUiState> previous = none();
    private Option<WandUiState.Layer> previousLayer = none();
    private Option<ClientSurveyDownload.Status> previousSurvey = none();
    private boolean previousSurveyDisabled;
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
            previousSurvey = none();
            notice = none();
            previousScope = scope;
        }
        snapshot.match(state -> {
            update(state, System.nanoTime());
            if (!client.gameRenderer.gameRenderState().guiRenderState.isHudHidden) {
                var display = ui.hudPreferences();
                var pose = graphics.pose();
                pose.pushMatrix();
                try {
                    pose.scale(display.scale(), display.scale());
                    paint(graphics, client, display);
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
                previousSurvey = none();
                notice = none();
            }
            return false;
        });
    }

    private void update(WandUiState state, long now) {
        var layer = ui.selectedHudLayer(state);
        var survey = ui.surveyStatus();
        boolean surveyDisabled = !ui.surveyEnabled() && ui.surveyContext(Minecraft.getInstance()).isSome();
        if (previous.isSomeAnd(old -> old.ticket().equals(state.ticket())) && previousLayer.equals(layer)
                && previousSurvey.equals(survey) && previousSurveyDisabled == surveyDisabled) {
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
        var contextLines = new java.util.ArrayList<>(WandUiText.hudContext(state, layer));
        if (surveyDisabled) {
            contextLines.add(WandUiText.hintLabel("survey_disabled"));
        } else {
            survey.inspect(status -> contextLines.add(WandUiText.surveyStatus(status)));
        }
        context = List.copyOf(contextLines);
        hints = keys.hudHints(state);
        previous = some(state);
        previousLayer = layer;
        previousSurvey = survey;
        previousSurveyDisabled = surveyDisabled;
    }

    private void paint(GuiGraphicsExtractor graphics, Minecraft client, UiHudPreferences display) {
        // Layout uses the HUD's logical coordinate system; the rest of Minecraft keeps its GUI scale.
        int screenWidth = (int) (graphics.guiWidth() / display.scale());
        int screenHeight = (int) (graphics.guiHeight() / display.scale());
        int lineHeight = client.font.lineHeight + LINE_GAP;
        var renderer = painter.unwrapOrElse(() -> {
            var next = new MinecraftUiRenderer(client.font, ui.theme());
            painter = some(next);
            return next;
        });
        var layout = layoutCache.resolve(screenWidth, screenHeight, lineHeight,
                settings.size() + 1, context.size(), ui.awaitingState() ? 0 : hints.size(), rightTopInset(client, display));
        card(graphics, renderer, settings, layout.settings(), lineHeight, true, display);
        card(graphics, renderer, context, layout.context(), lineHeight, false, display);
        card(graphics, renderer, hints, layout.hints(), lineHeight, false, display);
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

    private static int rightTopInset(Minecraft client, UiHudPreferences display) {
        if (client.player != null) {
            for (var effect : client.player.getActiveEffects()) {
                if (effect.showIcon()) {
                    return (int) Math.ceil(EFFECT_ICON_CLEARANCE_GUI / display.scale());
                }
            }
        }
        return NO_RIGHT_INSET;
    }

    private void card(GuiGraphicsExtractor graphics, MinecraftUiRenderer renderer, List<Component> lines,
            UiPeripheralHudLayout.Card card, int lineHeight, boolean status, UiHudPreferences display) {
        if (!card.visible()) {
            return;
        }
        int x = card.x();
        int y = card.y();
        int width = card.width();
        int height = UiPeripheralHudLayout.cardHeight(card.rows(), lineHeight);
        int rows = Math.min(lines.size(), card.rows() - (status ? 1 : 0));
        MinecraftGlassSurface.paintPanel(graphics, x, y, width, height, display, display.backdropAlpha());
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
