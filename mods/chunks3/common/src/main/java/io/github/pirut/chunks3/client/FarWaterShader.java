package io.github.pirut.chunks3.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import io.github.pirut.chunks3.Cubic;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.lwjgl.opengl.GL20C;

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
     * {@link ZoomMask}); null puts it back to drawing all of it. Only active when compiled with
     * {@link FarShaders#PATCH_MASK} (i.e. {@link ZoomCubes#ENABLED}).
     */
    static void mask(ShaderInstance shader, @Nullable ZoomMask mask) {
        int program = shader.getId();
        int countLocation = GL20C.glGetUniformLocation(program, "EarthPatchCount");
        if (countLocation < 0) return;
        int count = mask == null ? 0 : mask.count();
        GL20C.glUniform1i(countLocation, count);
        if (count == 0) return;
        float[] bounds = mask.bounds();
        GL20C.glUniform4f(GL20C.glGetUniformLocation(program, "EarthPatchBounds"), bounds[0], bounds[1], bounds[2], bounds[3]);
        GL20C.glUniform4fv(GL20C.glGetUniformLocation(program, "EarthPatchTiles"),
                java.util.Arrays.copyOf(mask.tiles(), count * 4));
    }

    /** Inserts a preprocessor {@code define} line immediately after the {@code #version} line. */
    static String injectDefine(String source, String define) {
        int nl = source.indexOf('\n');
        return nl < 0 ? source + "\n" + define : source.substring(0, nl + 1) + define + source.substring(nl + 1);
    }

    /**
     * Resolves {@code chunks3_water} from the mod's namespace, injecting {@link FarShaders#PATCH_MASK} into its vertex
     * and fragment sources only when {@code patchMask} is true; with zoom cubes off the compiled source is identical to
     * main.
     */
    static ResourceProvider provider(ResourceProvider resources, boolean patchMask) {
        return location -> {
            ResourceLocation target = location.getPath().startsWith("shaders/core/chunks3_water")
                    ? ResourceLocation.fromNamespaceAndPath(Cubic.MOD_ID, location.getPath()) : location;
            Optional<Resource> found = resources.getResource(target);
            if (!patchMask || found.isEmpty() || !(location.getPath().endsWith(".vsh") || location.getPath().endsWith(".fsh"))) {
                return found;
            }
            Resource raw = found.get();
            return Optional.of(new Resource(raw.source(), () -> {
                String source;
                try (var in = raw.open()) {
                    source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
                return new ByteArrayInputStream(injectDefine(source, FarShaders.PATCH_MASK).getBytes(StandardCharsets.UTF_8));
            }));
        };
    }

    /** Loads the shader from the mod's namespace; the String constructor works on both loaders. */
    static ShaderInstance load(ResourceProvider resources) throws IOException {
        return new ShaderInstance(provider(resources, ZoomCubes.ENABLED), "chunks3_water", DefaultVertexFormat.BLOCK);
    }
}
