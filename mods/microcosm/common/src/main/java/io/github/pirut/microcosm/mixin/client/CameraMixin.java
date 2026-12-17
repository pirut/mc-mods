package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.client.Ambience;
import io.github.pirut.microcosm.client.MiniWorlds;
import io.github.pirut.microcosm.client.SmallCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The ground shakes under a giant's step, and rises under a shrinking player: the camera with it. */
@Mixin(Camera.class)
public abstract class CameraMixin implements SmallCamera.View {
    @Shadow private Vec3 position;
    @Shadow private float eyeHeight;
    @Shadow private float eyeHeightOld;
    @Shadow private Entity entity;

    /** At a hand-off the eye is at its new height at once: the game would ease it there from the height it had at the other size. */
    @Inject(method = "tick", at = @At("TAIL"))
    private void microcosm$eyeAtOnce(CallbackInfo info) {
        if (entity == null || net.minecraft.Util.getMillis() > io.github.pirut.microcosm.client.Handoff.snapEyeUntil) return;
        eyeHeight = eyeHeightOld = entity.getEyeHeight();
    }

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Unique private Vec3 microcosm$pivot;
    @Unique private AABB microcosm$model;

    @Override
    public AABB microcosm$model() { return microcosm$model; }

    // Camera mods can skip vanilla's zoom call. Never clip against a previous frame.
    @Inject(method = "setup", at = @At("HEAD"))
    private void microcosm$reset(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo info) {
        microcosm$pivot = null;
        microcosm$model = null;
    }

    // Move the pivot before vanilla traces its eight rays, after it has reversed a front view.
    @Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), require = 0)
    private void microcosm$pivot(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo info) {
        if (!(entity instanceof LivingEntity living) || living.getScale() >= 0.999F) return;
        double lift = MiniWorlds.cameraLift(partialTick);
        if (living == Minecraft.getInstance().player) {
            Vec3 feet = living.getPosition(partialTick);
            var speed = living.getAttribute(Attributes.MOVEMENT_SPEED);
            if (living.getScale() <= InPlace.WALKS && speed != null && speed.hasModifier(Shrinking.HOLD)) {
                lift = SmallCamera.lift(entity.level(), feet, lift, MiniWorlds.sink());
            }
            microcosm$model = SmallCamera.project(living.getBoundingBox(), living.position(), feet, lift);
        }
        Vec3 sway = Ambience.sway(partialTick);
        microcosm$pivot = position.add(sway.x, sway.y + lift, sway.z);
        setPosition(microcosm$pivot);
    }

    @Inject(method = "setup", at = @At("TAIL"))
    private void microcosm$shake(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick, CallbackInfo info) {
        if (detached && microcosm$pivot != null) {
            Vec3 clipped = SmallCamera.clip(entity.level(), microcosm$pivot, position, MiniWorlds.sink());
            if (clipped != null) setPosition(clipped);
            return;
        }
        Vec3 sway = Ambience.sway(partialTick);
        double lift = MiniWorlds.cameraLift(partialTick);
        if (sway != Vec3.ZERO || lift != 0) setPosition(position.add(sway.x, sway.y + lift, sway.z));
    }
}
