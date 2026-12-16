package io.github.pirut.microcosm.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * The camera's own measures, for a small eye. Behind a player it keeps a tenth of a block clear of walls on every
 * side, and it takes itself to be in lava or snow by what is a twentieth of a block in front of it: thirteen and six
 * of a small player's blocks. Both are as much smaller as the eye is.
 */
@Mixin(Camera.class)
abstract class CameraScaleMixin {
    @Shadow private Entity entity;

    @Unique
    private float microcosm$size() {
        return entity instanceof LivingEntity living ? Math.min(1.0F, living.getScale()) : 1.0F;
    }

    @ModifyConstant(method = "getMaxZoom", constant = @Constant(floatValue = 0.1F))
    private float microcosm$clearOfWalls(float clear) { return clear * microcosm$size(); }

    @ModifyConstant(method = "getNearPlane", constant = @Constant(doubleValue = (double) 0.05F), require = 0)
    private double microcosm$inFrontOfTheEye(double near) { return near * microcosm$size(); }
}
