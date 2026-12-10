package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;

/** Water as a small eye sees it: how far it sees through it, and what drifts in it. */
public final class Waters {
    private Waters() {}

    /** How many small particles have been made: for tests. */
    public static int made;

    /** Whether the game is seen through the eyes of something small. */
    public static boolean smallEye() {
        return Minecraft.getInstance().getCameraEntity() instanceof LivingEntity eye && eye.getScale() <= io.github.pirut.microcosm.InPlace.WALKS;
    }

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
}
