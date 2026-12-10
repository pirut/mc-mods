package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.SmallParticle;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * What a small thing throws up keeps its speed, its fall and its drift in its own size, as the game works them out
 * for any other, and only where it actually moves through the world is each step made as small as it is: so a small
 * drop flies as high and falls as fast for its size as a full-size one, and a small bubble rises as slowly.
 */
@Mixin(Particle.class)
abstract class ParticleMixin implements SmallParticle {
    @Unique private float microcosm$size = 1.0F;

    @Override public float microcosm$size() { return microcosm$size; }

    @Override public void microcosm$size(float size) { microcosm$size = size; }

    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double microcosm$smallStepX(double by) { return by * microcosm$size; }

    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double microcosm$smallStepY(double by) { return by * microcosm$size; }

    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private double microcosm$smallStepZ(double by) { return by * microcosm$size; }
}
