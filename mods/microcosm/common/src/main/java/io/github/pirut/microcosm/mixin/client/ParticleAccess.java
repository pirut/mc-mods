package io.github.pirut.microcosm.mixin.client;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where a particle is, and where it was a tick ago. */
@Mixin(Particle.class)
public interface ParticleAccess {
    @Accessor("x") double microcosm$x();

    @Accessor("y") double microcosm$y();

    @Accessor("z") double microcosm$z();

    @Accessor("xo") void microcosm$xo(double x);

    @Accessor("yo") void microcosm$yo(double y);

    @Accessor("zo") void microcosm$zo(double z);
}
