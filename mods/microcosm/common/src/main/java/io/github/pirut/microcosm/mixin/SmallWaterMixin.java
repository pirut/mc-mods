package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Whose eyes are under water, for a player of another size. The game counts eyes as under water from a ninth of a
 * block over the water line down: for a player shrinking in the shallows that is fourteen of their own blocks over
 * it by the end, so the fog and the film of water over the eyes came on, and breath ran out, with the head well clear
 * of the water. A ninth of their own block, as it is once they are in the small world.
 */
@Mixin(Entity.class)
abstract class SmallWaterMixin {
    @ModifyConstant(method = "updateFluidOnEyes", constant = @Constant(doubleValue = (double) 0.11111111F))
    private double microcosm$eyesUnderTheirOwnWaterLine(double over) {
        if (!((Object) this instanceof LivingEntity living)) return over;
        float size = living.getScale();
        return size < 0.999F ? over * size : over;
    }
}
