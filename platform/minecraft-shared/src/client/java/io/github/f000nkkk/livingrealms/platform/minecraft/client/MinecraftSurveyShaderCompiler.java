package io.github.f000nkkk.livingrealms.platform.minecraft.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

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
 * Experimental, inactive render-owner compiler. Compilation is deliberately
 * explicit and synchronous here; never call from per-frame draw or extraction.
 * Device-buffer retirement must complete before releasing a compiled generation.
 */
final class MinecraftSurveyShaderCompiler {
    private static final int MAX_SHADER_BYTES = 16384;
    private static final String VERTEX = "shaders/core/survey_wire.vsh";
    private static final String FRAGMENT = "shaders/core/survey_wire.fsh";

    private final SurveyPipelineGeneration<CompiledRenderPipeline> owner =
            new SurveyPipelineGeneration<>(CompiledRenderPipeline::close);

    Option<CompiledRenderPipeline> prepare(MinecraftSurveyWirePipeline pipeline,
            MinecraftSurveyDeviceBuffer device) {
        RenderSystem.assertOnRenderThread();
        var token = MinecraftSurveyShaderReload.generation();
        return owner.prepare(token, MinecraftSurveyShaderReload::generation,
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

    private static boolean retireDevice(MinecraftSurveyDeviceBuffer device) {
        device.retire();
        return device.poll();
    }

    private static Option<CompiledRenderPipeline> compile(MinecraftSurveyWirePipeline pipeline) {
        var vertex = verified(VERTEX);
        var fragment = verified(FRAGMENT);
        if (vertex.isNone() || fragment.isNone()) {
            return none();
        }
        var vs = vertex.toOptional().orElseThrow();
        var fs = fragment.toOptional().orElseThrow();
        // Shader pair is self-contained; no pack-provided includes are accepted.
        try (ShaderSource source = new ShaderSource() {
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
        }) {
            var pending = RenderSystem.getDevice().compilePipeline(pipeline.description(), source, Runnable::run).join();
            var compiled = pending.finishCompile();
            return compiled == null ? none() : some(compiled);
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
