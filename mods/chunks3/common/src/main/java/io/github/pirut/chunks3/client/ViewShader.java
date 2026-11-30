package io.github.pirut.chunks3.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import io.github.pirut.chunks3.Cubic;
import java.io.IOException;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

/**
 * The game's terrain shaders with a {@link io.github.pirut.chunks3.VerticalView} (see
 * {@link io.github.pirut.chunks3.CubicDimension#verticalView}), without a shader pack: one program for every
 * terrain layer, which differ only in where they cut out see-through pixels and whether they alpha-blend. Heights
 * where nothing shows are cut away by clip planes; heights partly shown fade in colour and coverage (screen-space
 * dither for opaque/cutout layers, smooth alpha scaling for translucent layers). Render thread only.
 */
final class ViewShader {
    static final String NAME = "chunks3_view";
    private static ShaderInstance base, shader;
    static java.util.function.Supplier<org.joml.Vector4f> portalClipPlane = () -> null;
    private static boolean failed;

    private ViewShader() {}

    /** The shader, loaded again after a resource reload replaces the game's; null if it failed to load. */
    @Nullable static ShaderInstance get() {
        ShaderInstance current = GameRenderer.getRendertypeSolidShader();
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
                Cubic.LOGGER.warn("The layered view's terrain shader could not load; every height of the terrain shows", failure);
            }
        }
        return shader;
    }

    /** Loads the shader from the mod's namespace; the String constructor works on both loaders. */
    static ShaderInstance load(ResourceProvider resources) throws IOException {
        return new ShaderInstance(location -> resources.getResource(
                location.getPath().startsWith("shaders/core/" + NAME)
                        ? ResourceLocation.fromNamespaceAndPath(Cubic.MOD_ID, location.getPath()) : location),
                NAME, DefaultVertexFormat.BLOCK);
    }

    /** The alpha under which a layer's own shader cuts a pixel out, as the game's terrain shaders do; 0 for none. */
    static float cutout(RenderType type) {
        if (type == RenderType.cutoutMipped()) return 0.5F;
        if (type == RenderType.cutout() || type == RenderType.tripwire()) return 0.1F;
        return 0.0F;
    }

    /** Whether the render layer uses alpha blending (translucent water, stained glass, ice) rather than opaque/cutout. */
    static boolean translucent(RenderType type) {
        return type == RenderType.translucent() || type == RenderType.tripwire();
    }

    /** Sets the view on the shader, as heights from the camera (see {@link ViewHeights#relative}), cutout, and blend mode. */
    static void set(ShaderInstance shader, float[] view, float cutout, boolean translucent) {
        var plane = portalClipPlane.get();
        if (plane == null) shader.safeGetUniform("PortalPlane").set(0f, 0f, 0f, 1f);
        else shader.safeGetUniform("PortalPlane").set(plane.x, plane.y, plane.z, plane.w);
        shader.safeGetUniform("VerticalView").set(view[0], view[1], view[2], view[3]);
        shader.safeGetUniform("AlphaCutout").set(cutout);
        shader.safeGetUniform("Translucent").set(translucent ? 1.0F : 0.0F);
    }
}
