package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import io.github.f000nkkk.livingrealms.platform.ui.theme.UiHudPreferences;
import io.github.f000nkkk.livingrealms.platform.ui.layout.UiCornerCoverage;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.Minecraft;

/** Common HUD and screen glass surface. Same colors, edge and corner rasterization. */
public final class MinecraftGlassSurface {
    public static final int FULL_BACKDROP_ALPHA = 255;
    private static final int RADIUS = UiCornerCoverage.MAX_RADIUS;
    private static final int EDGE = 1;
    private static final int SHADOW = 0x000000;
    private static final int TINT = 0xFFFFFF;
    private static final int SURFACE = 0x202024;
    private static final int SHADOW_OFFSET = 2;

    private MinecraftGlassSurface() {}

    /**
     * Panel-level opt-in, outside nested scissors. Ordinary control surfaces use paint()
     * without another scene sample. HUD preview lives outside the settings background.
     */
    public static void paintPanel(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            UiHudPreferences preferences, int backdropAlpha) {
        if (width <= 2 * EDGE || height <= 2 * EDGE) {
            return;
        }
        if (MinecraftBackdropFrame.ENABLED && backdropAlpha > 0) {
            // Keep the textured backdrop below the tint and text despite GUI batching.
            graphics.nextStratum();
            MinecraftBackdropComposite.request(graphics,
                    Minecraft.getInstance().gameRenderer.gameRenderState().guiRenderState,
                    x, y, width, height, backdropAlpha);
            graphics.nextStratum();
        }
        paint(graphics, x, y, width, height, preferences);
    }

    public static void paint(GuiGraphicsExtractor graphics, int x, int y, int width, int height,
            UiHudPreferences preferences) {
        if (width <= 2 * EDGE || height <= 2 * EDGE) {
            return;
        }
        MinecraftRoundedSurface.fill(graphics, x, y + SHADOW_OFFSET, width, height, RADIUS,
                color(preferences.shadowAlpha(), SHADOW));
        MinecraftRoundedSurface.fill(graphics, x, y, width, height, RADIUS,
                color(preferences.tintAlpha(), TINT));
        MinecraftRoundedSurface.fill(graphics, x + EDGE, y + EDGE, width - 2 * EDGE, height - 2 * EDGE,
                RADIUS - EDGE, color(preferences.surfaceAlpha(), SURFACE));
    }

    private static int color(int alpha, int rgb) {
        return (alpha << 24) | rgb;
    }
}
