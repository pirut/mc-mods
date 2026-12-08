package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Sized;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import io.github.pirut.microcosm.SmallShots;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What a small player throws or shoots is as small as they are, and leaves the hand as fast, in its own lengths, as a
 * full-size throw: a snowball that crosses a dozen small blocks, not a boulder that crosses the meadow. Every player's
 * game knows the size from whose hand it left.
 */
@Mixin(Projectile.class)
abstract class ProjectileScaleMixin implements Sized {
    /** Nought for a thing of the usual size. */
    @Unique private float microcosm$small;

    @Override
    public float microcosm$size() {
        return microcosm$small > 0 ? microcosm$small : 1.0F;
    }

    @Override
    public void microcosm$size(float size) {
        float small = size < 0.999F ? size : 0;
        if (small == microcosm$small) return;
        microcosm$small = small;
        ((Projectile) (Object) this).refreshDimensions();
    }

    @Shadow protected abstract void onHit(HitResult result);

    @Inject(method = "shootFromRotation", at = @At("HEAD"))
    private void microcosm$fromASmallHand(Entity shooter, float xRot, float yRot, float roll, float velocity, float inaccuracy, CallbackInfo info) {
        if (shooter instanceof LivingEntity living && living.getScale() <= InPlace.WALKS && io.github.pirut.microcosm.Extras.SMALL_ITEMS.on()) microcosm$size(living.getScale());
    }

    @Inject(method = "shoot", at = @At("TAIL"))
    private void microcosm$asFastAsItIsSmall(double x, double y, double z, float velocity, float inaccuracy, CallbackInfo info) {
        Projectile self = (Projectile) (Object) this;
        if (microcosm$small > 0) self.setDeltaMovement(self.getDeltaMovement().scale(microcosm$small));
    }

    /**
     * A small thrown thing lands on the small ground. The game looks along its path for its own blocks only, so it would
     * pass through and stop on the full-size block underneath. (Arrows stick: see {@link ArrowScaleMixin}.)
     */
    @Inject(method = "tick", at = @At("HEAD"))
    private void microcosm$landOnTheSmallGround(CallbackInfo info) {
        Projectile self = (Projectile) (Object) this;
        if (microcosm$small <= 0 || self.isRemoved() || self instanceof AbstractArrow) return;
        Vec3 hit = SmallShots.hit(self);
        if (hit == null) return;
        self.setPos(hit.x, hit.y, hit.z);
        this.onHit(new BlockHitResult(hit, Direction.UP, BlockPos.containing(hit), false));
    }

    @Inject(method = "recreateFromPacket", at = @At("TAIL"))
    private void microcosm$sizeOfItsOwner(ClientboundAddEntityPacket packet, CallbackInfo info) {
        if (((Projectile) (Object) this).getOwner() instanceof LivingEntity living && living.getScale() <= InPlace.WALKS && io.github.pirut.microcosm.Extras.SMALL_ITEMS.on()) microcosm$size(living.getScale());
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void microcosm$saveSize(CompoundTag tag, CallbackInfo info) {
        if (microcosm$small > 0) tag.putFloat("microcosm_size", microcosm$small);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void microcosm$readSize(CompoundTag tag, CallbackInfo info) {
        if (tag.contains("microcosm_size")) microcosm$size(tag.getFloat("microcosm_size"));
    }
}
