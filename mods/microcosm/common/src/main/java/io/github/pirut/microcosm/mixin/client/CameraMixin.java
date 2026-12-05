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

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Inject(method = "setup", at = @At("TAIL"))
    private void microcosm$shake(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo info) {
        Vec3 sway = Ambience.sway(partialTick);
        // Shrinking, the small world's ground comes up out of the block underfoot: the eye rides up on it.
        double lift = io.github.pirut.microcosm.client.MiniWorlds.cameraLift();
        if (sway != Vec3.ZERO || lift != 0) setPosition(position.add(sway.x, sway.y + lift, sway.z));
    }
}
