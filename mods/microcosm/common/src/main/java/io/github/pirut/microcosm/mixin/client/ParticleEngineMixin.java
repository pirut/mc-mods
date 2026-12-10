package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.SmallParticles;
import io.github.pirut.microcosm.client.SmallParticle;
import io.github.pirut.microcosm.client.Waters;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What a small thing throws up is made at its size (see {@link SmallParticles}). */
@Mixin(ParticleEngine.class)
abstract class ParticleEngineMixin {
    /**
     * The specks that drift in water are the game's own for each block of water near the player: each one several small
     * blocks across, hanging in a small sea like a sheet of paper. A small eye gets specks of its own size instead (see
     * {@link Waters}).
     */
    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void microcosm$noGiantSpecks(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd, CallbackInfoReturnable<Particle> info) {
        if (options.getType() == ParticleTypes.UNDERWATER && SmallParticles.size >= 0.999F && Waters.smallEye()) info.setReturnValue(null);
    }

    @Inject(method = "createParticle", at = @At("RETURN"))
    private void microcosm$small(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd, CallbackInfoReturnable<Particle> info) {
        Particle made = info.getReturnValue();
        float size = SmallParticles.size;
        if (made == null || size >= 0.999F) return;
        // Where the particle put itself, which may be a little off where it was asked for: that too is in full-size blocks.
        ParticleAccess at = (ParticleAccess) made;
        double px = SmallParticles.place(at.microcosm$x(), SmallParticles.x0, SmallParticles.x1);
        double py = SmallParticles.place(at.microcosm$y(), SmallParticles.y0, SmallParticles.y1);
        double pz = SmallParticles.place(at.microcosm$z(), SmallParticles.z0, SmallParticles.z1);
        made.scale(size);
        made.setPos(px, py, pz);
        at.microcosm$xo(px);
        at.microcosm$yo(py);
        at.microcosm$zo(pz);
        ((SmallParticle) made).microcosm$size(size);
        Waters.made++;
    }
}
