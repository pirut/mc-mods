package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Sized;
import io.github.pirut.microcosm.SmallParticles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Water, for something small. The game's own water is what a small player swims in: a block of water is a sea of small
 * water up to the game's own water line. What the game measures in full-size blocks round a swimmer is measured in the
 * swimmer's own.
 */
@Mixin(Entity.class)
abstract class SmallWaterMixin {
    @Shadow @Final protected RandomSource random;

    @Shadow protected abstract SoundEvent getSwimSplashSound();

    @Shadow protected abstract SoundEvent getSwimHighSpeedSplashSound();

    /**
     * Eyes are under water from a ninth of a block over the water line down: fourteen small blocks over it for a small
     * player, who then saw the fog and the film of water over their eyes, and ran out of breath, standing on a beach.
     * A ninth of their own block.
     */
    @ModifyConstant(method = "updateFluidOnEyes", constant = @Constant(doubleValue = (double) 0.11111111F))
    private double microcosm$eyesUnderTheirOwnWaterLine(double over) {
        float size = Sized.of((Entity) (Object) this);
        return size < 0.999F ? over * size : over;
    }

    /**
     * The splash of something small going into the water. The game's own is a bubble and a drop for something this
     * thin, each wider than the swimmer is tall, at the top of the block of water: up to a whole sea's depth over them.
     * A small thing makes the splash of a thing of its kind, in its own size, on the water line where it went in.
     */
    @Inject(method = "doWaterSplashEffect", at = @At("HEAD"), cancellable = true)
    private void microcosm$smallSplash(CallbackInfo info) {
        Entity self = (Entity) (Object) this;
        float size = Sized.of(self);
        if (size > InPlace.WALKS) return;
        info.cancel();
        // A living thing's motion is kept in its own size already; a thing from a small hand moves in full-size blocks.
        Vec3 motion = self instanceof LivingEntity ? self.getDeltaMovement() : self.getDeltaMovement().scale(1.0 / size);
        float loud = Math.min(1.0F, (float) Math.sqrt(motion.x * motion.x * 0.2F + motion.y * motion.y + motion.z * motion.z * 0.2F) * 0.2F);
        float pitch = 1.0F + (random.nextFloat() - random.nextFloat()) * 0.4F;
        self.playSound(loud < 0.25F ? getSwimSplashSound() : getSwimHighSpeedSplashSound(), loud, pitch);
        Level level = self.level();
        if (level.isClientSide) {
            BlockPos in = self.blockPosition();
            FluidState fluid = level.getFluidState(in);
            double line = fluid.isEmpty() ? self.getY() : in.getY() + fluid.getHeight(level, in);
            boolean ticking = SmallParticles.size < 0.999F;
            // Set out round where it went in, in its own blocks: the game puts a splash a ninth of a block over the line.
            SmallParticles.round(size, self.getX(), line, self.getZ());
            try {
                float width = self.getBbWidth() / size;
                for (int i = 0; i < 1.0F + width * 20.0F; i++) {
                    double dx = (random.nextDouble() * 2.0 - 1.0) * width, dz = (random.nextDouble() * 2.0 - 1.0) * width;
                    level.addParticle(ParticleTypes.BUBBLE, self.getX() + dx, line + 0.11, self.getZ() + dz, motion.x, motion.y - random.nextDouble() * 0.2F, motion.z);
                }
                for (int i = 0; i < 1.0F + width * 20.0F; i++) {
                    double dx = (random.nextDouble() * 2.0 - 1.0) * width, dz = (random.nextDouble() * 2.0 - 1.0) * width;
                    level.addParticle(ParticleTypes.SPLASH, self.getX() + dx, line + 0.11, self.getZ() + dz, motion.x, motion.y, motion.z);
                }
            } finally {
                AABB box = self.getBoundingBox();
                if (ticking) SmallParticles.round(size, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
                else SmallParticles.done();
            }
        }
        self.gameEvent(GameEvent.SPLASH);
    }
}
