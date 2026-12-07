package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * The game does not move a body at all for a step shorter than about a third of a thousandth of a block: nothing at
 * full size, but the whole of a small player's slow steps (sneaking with a bow drawn, wading through a cobweb, the last
 * of a slide to a stop). The least step is as much shorter as the body is smaller.
 */
@Mixin(Entity.class)
abstract class EntityScaleMixin {
    @ModifyConstant(method = "move", constant = @Constant(doubleValue = 1.0E-7))
    private double microcosm$leastStep(double least) {
        if ((Object) this instanceof LivingEntity living) {
            float scale = living.getScale();
            if (scale < 0.999F) return least * scale * scale;
        }
        return least;
    }
}
