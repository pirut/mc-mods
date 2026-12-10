package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;

/**
 * Water as a small eye sees it: how far it sees through it. A player shrinking in or under water sees less and less far
 * through it, so that at the end of the shrink they see what they will see in the small world, where the water is the
 * game's own.
 */
public final class Waters {
    private Waters() {}

    /**
     * After the game has set how far is seen: in water, lava or snow, or blinded, a smaller eye sees as much less far as
     * it is smaller, so that it sees as many of its own blocks as a full-size eye sees full-size ones.
     */
    public static void fog(Camera camera) {
        if (!(camera.getEntity() instanceof LivingEntity eye)) return;
        float size = eye.getScale();
        if (size >= 0.999F) return;
        if (camera.getFluidInCamera() == FogType.NONE && !eye.hasEffect(MobEffects.BLINDNESS) && !eye.hasEffect(MobEffects.DARKNESS)) return;
        RenderSystem.setShaderFogStart(RenderSystem.getShaderFogStart() * size);
        RenderSystem.setShaderFogEnd(RenderSystem.getShaderFogEnd() * size);
    }

    /** How far is seen, as the game set it, while the small world's own meshes are drawn. */
    private static float start, end;
    private static boolean placing;

    /** Before the small world's meshes are drawn with the game's shaders for blocks. */
    static void begin() {
        start = RenderSystem.getShaderFogStart();
        end = RenderSystem.getShaderFogEnd();
        placing = true;
    }

    /**
     * Where a mesh of small blocks is drawn: {@code x, y, z} from the eye, each of its blocks {@code size} of a block.
     * The game's shaders for blocks take how far off a thing is, for the fog, from where it is in its own mesh plus an
     * offset they are given, before anything is moved or made smaller: a mesh put in place by moving it was fogged by
     * how far each of its blocks is from its own corner, a patchwork of squares in any fog near enough to see. It is
     * put in place by that offset instead, and how far is seen is counted in the mesh's own blocks.
     */
    static Matrix4f place(ShaderInstance shader, PoseStack pose, double x, double y, double z, float size) {
        boolean offset = placing && shader.CHUNK_OFFSET != null;
        pose.pushPose();
        if (!offset) pose.translate(x, y, z);
        pose.scale(size, size, size);
        Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        pose.popPose();
        if (offset) {
            shader.CHUNK_OFFSET.set((float) (x / size), (float) (y / size), (float) (z / size));
            RenderSystem.setShaderFogStart(start / size);
            RenderSystem.setShaderFogEnd(end / size);
        }
        return view;
    }

    /** After a layer of meshes: the game's own blocks are drawn with no offset left over. */
    static void placed(ShaderInstance shader) {
        if (shader != null && shader.CHUNK_OFFSET != null) shader.CHUNK_OFFSET.set(0.0F, 0.0F, 0.0F);
    }

    /** After the small world's meshes. */
    static void done() {
        if (!placing) return;
        placing = false;
        RenderSystem.setShaderFogStart(start);
        RenderSystem.setShaderFogEnd(end);
    }
}
