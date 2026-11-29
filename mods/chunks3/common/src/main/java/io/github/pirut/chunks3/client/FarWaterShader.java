package io.github.pirut.chunks3.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import io.github.pirut.chunks3.Cubic;
import java.io.IOException;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

/**
 * Far water under the Earth's curve, without a shader pack: the game's translucent shader, with
 * each vertex dropped by the same curve as far terrain's (see {@link EarthView}) and drawn a little
 * nearer in depth rather than shrunk toward the camera, which moved each column's edges apart.
 * Render thread only.
 */
final class FarWaterShader {
    private static ShaderInstance base, shader;
    private static boolean failed;

    private FarWaterShader() {}

    /** The shader, loaded again after a resource reload replaces the game's; null if it failed to load. */
    @Nullable static ShaderInstance get() {
        ShaderInstance current = GameRenderer.getRendertypeTranslucentShader();
        if (current != base) {
            if (shader != null) shader.close();
            shader = null;
            base = current;
            failed = false;
        }
        if (shader == null && !failed) {
            try { shader = load(Minecraft.getInstance().getResourceManager()); }
            catch (IOException | RuntimeException failure) {
                failed = true;
                Cubic.LOGGER.warn("The curved far water shader could not load; the horizon stays flat", failure);
            }
        }
        return shader;
    }

    /**
     * Has the shader, in use now, leave out far water inside a zoom patch's tiles whose water the patch drew (see
     * {@link ZoomMask}); null puts it back to drawing all of it. The tiles are the program's own uniform, set after
     * {@code apply} (the game's shader JSON has no arrays); their count and box are the JSON's, so the next
     * {@code apply} sets them again as they were last left.
     */
    static void mask(ShaderInstance shader, @Nullable ZoomMask mask) {
        int count = mask == null ? 0 : mask.count();
        com.mojang.blaze3d.shaders.AbstractUniform countUniform = shader.safeGetUniform("EarthPatchCount");
        countUniform.set(count);
        if (countUniform instanceof com.mojang.blaze3d.shaders.Uniform uniform) uniform.upload();
        if (count == 0) return;
        float[] bounds = mask.bounds();
        com.mojang.blaze3d.shaders.AbstractUniform box = shader.safeGetUniform("EarthPatchBounds");
        box.set(bounds[0], bounds[1], bounds[2], bounds[3]);
        if (box instanceof com.mojang.blaze3d.shaders.Uniform uniform) uniform.upload();
        org.lwjgl.opengl.GL20C.glUniform4fv(org.lwjgl.opengl.GL20C.glGetUniformLocation(shader.getId(), "EarthPatchTiles"),
                java.util.Arrays.copyOf(mask.tiles(), count * 4));
    }

    /** Loads the shader from the mod's namespace; the String constructor works on both loaders. */
    static ShaderInstance load(ResourceProvider resources) throws IOException {
        return new ShaderInstance(location -> resources.getResource(
                location.getPath().startsWith("shaders/core/chunks3_water")
                        ? ResourceLocation.fromNamespaceAndPath(Cubic.MOD_ID, location.getPath()) : location),
                "chunks3_water", DefaultVertexFormat.BLOCK);
    }
}
