package io.github.pirut.chunks3.mixin;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes previous and current particle Y so vertical-view culling uses the interpolated render height. */
@Mixin(Particle.class)
public interface ParticlePositionAccess {
    @Accessor("yo") double chunks3$yo();
    @Accessor("y") double chunks3$y();
}
