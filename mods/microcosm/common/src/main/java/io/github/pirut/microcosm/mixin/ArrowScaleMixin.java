package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An arrow or trident starts just under a small archer's eye, not a tenth of a block under it, in the ground; it is as
 * small as the archer, and sticks in the small ground.
 */
@Mixin(AbstractArrow.class)
abstract class ArrowScaleMixin {
    @Shadow protected boolean inGround;

    @Shadow protected abstract void onHitBlock(net.minecraft.world.phys.BlockHitResult result);

    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("RETURN"))
    private void microcosm$fromTheSmallBow(EntityType<?> type, LivingEntity owner, Level level, ItemStack pickup, ItemStack weapon, CallbackInfo info) {
        float scale = owner.getScale();
        if (scale < 0.999F) ((AbstractArrow) (Object) this).setPos(owner.getX(), owner.getEyeY() - 0.1 * scale, owner.getZ());
        if (scale <= io.github.pirut.microcosm.InPlace.WALKS && io.github.pirut.microcosm.Extras.SMALL_ITEMS.on()) ((io.github.pirut.microcosm.Sized) this).microcosm$size(scale);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void microcosm$stickInTheSmallGround(CallbackInfo info) {
        AbstractArrow self = (AbstractArrow) (Object) this;
        if (this.inGround || self.isRemoved()) return;
        net.minecraft.world.phys.Vec3 hit = io.github.pirut.microcosm.SmallShots.hit(self);
        if (hit == null) return;
        // At the place it struck first, so the game's own half-pace back from there is no move at all.
        self.setPos(hit.x, hit.y, hit.z);
        this.onHitBlock(new net.minecraft.world.phys.BlockHitResult(hit, net.minecraft.core.Direction.UP, net.minecraft.core.BlockPos.containing(hit), false));
    }

    /** The game lets a stuck arrow drop when none of its own blocks is by it. */
    @Inject(method = "shouldFall", at = @At("RETURN"), cancellable = true)
    private void microcosm$heldByTheSmallGround(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> info) {
        if (info.getReturnValue() && io.github.pirut.microcosm.SmallShots.held((AbstractArrow) (Object) this)) info.setReturnValue(false);
    }
}
