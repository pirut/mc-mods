package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game lets nothing be smaller than a sixteenth of its size; a small player is 1/128. */
@Mixin(RangedAttribute.class)
public interface RangedAttributeAccess {
    @Mutable @Accessor("minValue") void microcosm$setMinValue(double value);
}
