package io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.render;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.textures.FilterMode;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.LogEvent;
import io.github.f000nkkk.livingrealms.foundation.logging.LogLevel;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.ProcessMemoryBudget;
import io.github.f000nkkk.livingrealms.platform.logging.Slf4jLoggerFactory;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropOptions;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropPlan;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropResourceGate;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropRetirement;
import io.github.f000nkkk.livingrealms.platform.ui.render.UiBackdropTargets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.resources.Identifier;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Render-stage integration. One generation; retirement never overlaps a replacement. */
public final class MinecraftBackdropFrame implements AutoCloseable {
    private static final UiBackdropOptions OPTIONS = UiBackdropOptions.fromProperties(
            System.getProperty(UiBackdropOptions.DISABLE_PROPERTY),
            System.getProperty(UiBackdropOptions.FLIP_PROPERTY));
    public static final boolean ENABLED = OPTIONS.enabled();
    private static final String CHAIN_PATH = "post_effect/backdrop_blur.json";
    private static final Identifier CHAIN_RESOURCE = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, CHAIN_PATH);
    private static final String PACKAGED_CHAIN = "/assets/" + LivingRealmsCore.MOD_ID + "/" + CHAIN_PATH;
    private static final int MAX_CONFIG_BYTES = 4096;
    private static final long NON_BLOCKING = 0L;
    private static final long SHUTDOWN_TIMEOUT_NANOS = 1_000_000_000L;
    private static final NamespacedId CATEGORY = new NamespacedId(LivingRealmsCore.MOD_ID, "ui/backdrop");
    private static final Logger LOGGER = new Slf4jLoggerFactory().get(CATEGORY);

    // A replacement renderer does not get a fresh allowance while old GPU work is uncertain.
    private static final MemoryBudget CLIENT_BUDGET = ProcessMemoryBudget.child(UiBackdropPlan.MAX_BYTES);
    private final MemoryBudget budget = CLIENT_BUDGET.child(UiBackdropPlan.MAX_BYTES);
    private final UiBackdropResourceGate resourceGate = new UiBackdropResourceGate();
    private MinecraftBackdropCapture capture;
    private UiBackdropPlan plan;
    private GpuFence retirement;
    private WeakReference<PostChain> validated = new WeakReference<>(null);
    private boolean requested;
    private boolean disabled;
    private boolean cleanupFailed;

    /** Called at GuiRenderer.render HEAD, after world drawing and before GUI mesh preparation. */
    public void prepare(GuiRenderState state) {
        if (!ENABLED) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        requested = false;
        state.forEachElement(element -> {
            if (element instanceof MinecraftBackdropComposite.Quad quad) {
                quad.reset();
                requested = true;
            }
        }, GuiRenderState.TraverseRange.ALL);
        try {
            if (cleanupFailed || !finishRetirement(NON_BLOCKING)) {
                return;
            }
            if (!requested || disabled) {
                retire();
                return;
            }
            var client = Minecraft.getInstance();
            var source = client.gameRenderer.mainRenderTarget();
            var color = source.getColorTexture();
            var next = UiBackdropPlan.fit(source.width, source.height);
            if (client.level == null || color == null || color.getFormat() != GpuFormat.RGBA8_UNORM || next.isNone()) {
                retire();
                return;
            }
            var selected = next.toOptional().orElseThrow();
            if (plan != null && !plan.equals(selected)) {
                retire();
                return;
            }
            var generation = MinecraftBackdropReload.generation();
            if (!resourceGate.matches(generation)) {
                validated.clear();
                // Do not mix the previous generation with a newly applied shader cache.
                if (capture != null) {
                    retire();
                    return;
                }
            }
            // Validate before resolving the chain: a rejected pack must never cause us
            // to instantiate its post graph or persistent targets.
            if (!resourceGate.admitCurrent(generation, () -> {
                boolean accepted = packagedChainMatches(client);
                if (!accepted) {
                    warn("Backdrop chain unavailable or differs from packaged configuration", null);
                }
                return accepted;
            }, MinecraftBackdropReload::generation)) {
                if (generation != MinecraftBackdropReload.generation()) {
                    retire();
                }
                return;
            }
            var chain = MinecraftBackdropFilter.resolve(client.getShaderManager());
            if (chain == null || generation != MinecraftBackdropReload.generation()) {
                retire();
                return;
            }
            if (validated.get() != chain) {
                if (capture != null) {
                    retire();
                    return;
                }
                validated = new WeakReference<>(chain);
            }
            boolean firstCapture = budget.reservedBytes() == 0;
            if (firstCapture && !UiBackdropTargets.generationAvailable(CLIENT_BUDGET)) {
                return;
            }
            if (capture == null) {
                capture = new MinecraftBackdropCapture(budget);
                plan = selected;
            }
            capture.filter(source, selected, chain).ok().andThen(value -> value).inspect(surface -> {
                if (firstCapture) {
                    reportBudget("Backdrop targets allocated");
                }
                var view = surface.getColorTextureView();
                if (view == null) {
                    return;
                }
                var texture = TextureSetup.singleTexture(view,
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                // Resource validation, graph resolution and filtering cross foreign API boundaries.
                // Do not publish a texture produced by a generation that is no longer current.
                if (generation != MinecraftBackdropReload.generation()) {
                    retire();
                    return;
                }
                state.forEachElement(element -> {
                    if (element instanceof MinecraftBackdropComposite.Quad quad) {
                        quad.bind(texture, OPTIONS);
                    }
                }, GuiRenderState.TraverseRange.ALL);
            });
        } catch (RuntimeException failure) {
            // Graphics/loader boundary. Stop retrying an unexpected GPU failure this session.
            disabled = true;
            state.forEachElement(element -> {
                if (element instanceof MinecraftBackdropComposite.Quad quad) {
                    quad.reset();
                }
            }, GuiRenderState.TraverseRange.ALL);
            warn("Backdrop disabled after render failure", failure);
            // Do not release potentially referenced targets here; retire on the next safe render boundary.
        }
    }

    private static boolean packagedChainMatches(Minecraft client) {
        var resource = client.getResourceManager().getResource(CHAIN_RESOURCE);
        if (resource.isEmpty()) {
            return false;
        }
        try (var packaged = MinecraftBackdropFrame.class.getResourceAsStream(PACKAGED_CHAIN);
                var actual = resource.get().open()) {
            if (packaged == null) {
                return false;
            }
            var expected = packaged.readNBytes(MAX_CONFIG_BYTES + 1);
            return expected.length <= MAX_CONFIG_BYTES
                    && Arrays.equals(expected, actual.readNBytes(MAX_CONFIG_BYTES + 1));
        } catch (IOException failure) {
            warn("Cannot verify packaged backdrop chain", failure);
            return false;
        }
    }

    private void retire() {
        if (capture != null && retirement == null) {
            try {
                retirement = RenderSystem.getDevice().createCommandEncoder().createFence();
            } catch (RuntimeException failure) {
                // Fence creation can fail after submitting foreign GPU work.
                // Keep the generation charged instead of repeating an uncertain operation.
                cleanupFailed = true;
                throw failure;
            }
        }
    }

    private boolean finishRetirement(long timeout) {
        if (retirement == null) {
            return true;
        }
        boolean hadReservation = budget.reservedBytes() != 0;
        try {
            if (!UiBackdropRetirement.finish(() -> retirement.awaitCompletion(timeout),
                    retirement::close, capture::close)) {
                return false;
            }
        } catch (RuntimeException failure) {
            // An uncertain GPU operation is not a normal timeout. Do not retry or replace
            // this generation; the existing LRMS target scope retains any uncertain charge.
            cleanupFailed = true;
            throw failure;
        }
        retirement = null;
        capture = null;
        plan = null;
        if (hadReservation) {
            reportBudget("Backdrop targets retired");
        }
        return true;
    }

    @Override
    public void close() {
        if (!ENABLED) {
            return;
        }
        RenderSystem.assertOnRenderThread();
        try {
            if (cleanupFailed) {
                return;
            }
            retire();
            if (!finishRetirement(SHUTDOWN_TIMEOUT_NANOS)) {
                warn("Backdrop shutdown fence timed out; retaining uncertain LRMS charge", null);
            }
        } catch (RuntimeException failure) {
            warn("Backdrop shutdown could not confirm resource release", failure);
        }
    }

    private void reportBudget(String message) {
        LOGGER.log(LogLevel.INFO, () -> {
            var snapshot = CLIENT_BUDGET.snapshot();
            long rendererBytes = budget.reservedBytes();
            // The backend may omit structured SLF4J fields from its text log.
            String evidence = message + " [LRMS reservedBytes=" + snapshot.reservedBytes()
                    + ", peakBytes=" + snapshot.peakBytes()
                    + ", activeReservations=" + snapshot.activeReservations()
                    + ", rendererReservedBytes=" + rendererBytes + "]";
            return new LogEvent(CATEGORY, evidence, Map.of(
                    "reservedBytes", Long.toString(snapshot.reservedBytes()),
                    "peakBytes", Long.toString(snapshot.peakBytes()),
                    "activeReservations", Long.toString(snapshot.activeReservations()),
                    "rendererReservedBytes", Long.toString(rendererBytes)),
                    none(), none());
        });
    }

    private static void warn(String message, Exception failure) {
        LOGGER.log(LogLevel.WARN, () -> new LogEvent(CATEGORY, message, Map.of(), none(),
                failure == null ? none() : some(failure)));
    }
}
