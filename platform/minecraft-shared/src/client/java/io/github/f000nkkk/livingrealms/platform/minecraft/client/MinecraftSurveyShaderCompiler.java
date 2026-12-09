package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import net.minecraft.util.Util;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.SurveyPipelineGeneration;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/**
 * Experimental render-owner compiler. RenderPearl prepares shaders on the
 * game's worker executor; the owner polls completed work and finalizes it.
 * Device-buffer retirement must complete before releasing a compiled generation.
 */
final class MinecraftSurveyShaderCompiler {
    private static final boolean ENABLED = ExperimentalFeatures.surveyGpuEnabled();
    private static final int MAX_SHADER_BYTES = 16384;
    private static final String VERTEX = "shaders/core/survey_wire.vsh";
    private static final String FRAGMENT = "shaders/core/survey_wire.fsh";

    private final SurveyPipelineGeneration<CompiledRenderPipeline> owner =
            new SurveyPipelineGeneration<>(CompiledRenderPipeline::close);

    Option<CompiledRenderPipeline> prepare(MinecraftSurveyWirePipeline pipeline,
            MinecraftSurveyDeviceBuffer device) {
        RenderSystem.assertOnRenderThread();
        if (!ENABLED) {
            return none();
        }
        var token = MinecraftSurveyShaderReload.generation();
        return owner.prepareAsync(token, MinecraftSurveyShaderReload::generation,
                () -> compile(pipeline), () -> retireDevice(device));
    }

    void retire() {
        RenderSystem.assertOnRenderThread();
        owner.retire();
    }

    boolean poll(MinecraftSurveyDeviceBuffer device) {
        RenderSystem.assertOnRenderThread();
        return owner.poll(() -> retireDevice(device));
    }

    /** Session retirement already polled the device at this render boundary. */
    boolean pollAfterDevice(boolean retired) {
        RenderSystem.assertOnRenderThread();
        return owner.poll(() -> retired);
    }

    private static boolean retireDevice(MinecraftSurveyDeviceBuffer device) {
        device.retire();
        return device.poll();
    }

    private static CompletableFuture<Supplier<Option<CompiledRenderPipeline>>> compile(MinecraftSurveyWirePipeline pipeline) {
        var vertex = verified(VERTEX);
        var fragment = verified(FRAGMENT);
        if (vertex.isNone() || fragment.isNone()) {
            return CompletableFuture.completedFuture(() -> none());
        }
        var vs = vertex.toOptional().orElseThrow();
        var fs = fragment.toOptional().orElseThrow();
        // Shader pair is self-contained; no pack-provided includes are accepted.
        ShaderSource source = new ShaderSource() {
            @Override public String getShader(Identifier id, ShaderType type) {
                if (!MinecraftSurveyWirePipeline.SHADER.equals(id)) {
                    return null;
                }
                return switch (type) {
                    case VERTEX -> vs;
                    case FRAGMENT -> fs;
                };
            }

            @Override public CachedIncludeSource getInclude(Identifier id) {
                return null;
            }

            @Override public void close() {}
        };
        // Immutable in-memory source; close is a no-op, but its lifetime still
        // follows the asynchronous preparation and never the initiating frame.
        try {
            return RenderSystem.getDevice().compilePipeline(pipeline.description(), source, Util.backgroundExecutor())
                    .whenComplete((pending, failure) -> source.close())
                    .thenApply(pending -> () -> {
                        var compiled = pending.finishCompile();
                        return compiled == null ? none() : some(compiled);
                    });
        } catch (RuntimeException | Error failure) {
            source.close();
            throw failure;
        }
    }

    /** Only the exact packaged shader is admitted; bounded reads. */
    private static Option<String> verified(String path) {
        var id = Identifier.fromNamespaceAndPath(LivingRealmsCore.MOD_ID, path);
        var resource = Minecraft.getInstance().getResourceManager().getResource(id);
        if (resource.isEmpty()) {
            return none();
        }
        try (var packaged = MinecraftSurveyShaderCompiler.class.getResourceAsStream(
                "/assets/" + LivingRealmsCore.MOD_ID + "/" + path);
                var actual = resource.get().open()) {
            if (packaged == null) {
                return none();
            }
            var expected = packaged.readNBytes(MAX_SHADER_BYTES + 1);
            if (expected.length > MAX_SHADER_BYTES || !Arrays.equals(expected, actual.readNBytes(MAX_SHADER_BYTES + 1))) {
                return none();
            }
            return some(new String(expected, StandardCharsets.UTF_8));
        } catch (IOException failure) {
            return none();
        }
    }
}
