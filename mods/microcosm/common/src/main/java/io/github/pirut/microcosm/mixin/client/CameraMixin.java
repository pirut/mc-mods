package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.Ambience;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The ground shakes under a giant's step, and rises under a shrinking player: the camera with it. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow private Vec3 position;
    @Shadow private float eyeHeight;
    @Shadow private float eyeHeightOld;
    @Shadow private Entity entity;

    /** At a hand-off the eye is at its new height at once: the game would ease it there from the height it had at the other size. */
    @Inject(method = "tick", at = @At("TAIL"))
    private void microcosm$eyeAtOnce(CallbackInfo info) {
        if (!io.github.pirut.microcosm.client.Handoff.snapEye || entity == null) return;
        io.github.pirut.microcosm.client.Handoff.snapEye = false;
        eyeHeight = eyeHeightOld = entity.getEyeHeight();
    }

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Inject(method = "setup", at = @At("TAIL"))
    private void microcosm$shake(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo info) {
        Vec3 sway = Ambience.sway(partialTick);
        // Shrinking, the small world's ground comes up out of the block underfoot: the eye rides up on it.
        double lift = io.github.pirut.microcosm.client.MiniWorlds.cameraLift(partialTick);
        if (sway != Vec3.ZERO || lift != 0) setPosition(position.add(sway.x, sway.y + lift, sway.z));
        // A small or shrinking player's camera, behind or in front of them, stops at the small world's blocks where
        // they are seen (still rising, while shrinking), as the game's own camera stops at its blocks.
        if (detached && entity instanceof net.minecraft.world.entity.LivingEntity living && living.getScale() < 0.999F) {
            boolean small = living.getScale() <= io.github.pirut.microcosm.InPlace.SMALL * 1.02;
            double sink = small ? 0 : io.github.pirut.microcosm.client.MiniWorlds.sink();
            if (small || sink > 0) {
                Vec3 clipped = io.github.pirut.microcosm.client.SmallCamera.clip(level instanceof net.minecraft.world.level.Level world ? world : entity.level(),
                        entity.getEyePosition(partialTick).add(0, lift, 0), position, sink);
                if (clipped != null) setPosition(clipped);
            }
        }
    }
}
