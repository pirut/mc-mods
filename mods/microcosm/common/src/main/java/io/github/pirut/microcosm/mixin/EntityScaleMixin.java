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
 *
 * <p>Also what a small body counts as standing on.
 */
@Mixin(Entity.class)
abstract class EntityScaleMixin {
    @ModifyConstant(method = "move", constant = @Constant(doubleValue = 1.0E-7))
    private double microcosm$leastStep(double least) {
        float scale = io.github.pirut.microcosm.Sized.of((Entity) (Object) this);
        return scale < 0.999F ? least * scale * scale : least;
    }

    /** A thing from a small hand falls as a thing its size does: as far in its own lengths as any other in theirs. */
    @org.spongepowered.asm.mixin.injection.Inject(method = "getGravity", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true)
    private void microcosm$smallFall(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Double> info) {
        if ((Object) this instanceof io.github.pirut.microcosm.Sized sized && sized.microcosm$size() < 0.999F) info.setReturnValue(info.getReturnValue() * sized.microcosm$size());
    }

    /** What a small creature drops (a small sheep's wool, a small zombie's flesh) is as small as it was. */
    @org.spongepowered.asm.mixin.injection.Inject(method = "spawnAtLocation(Lnet/minecraft/world/item/ItemStack;F)Lnet/minecraft/world/entity/item/ItemEntity;",
            at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private void microcosm$smallDrops(net.minecraft.world.item.ItemStack stack, float up, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.entity.item.ItemEntity> info) {
        net.minecraft.world.entity.item.ItemEntity item = info.getReturnValue();
        float size = io.github.pirut.microcosm.Sized.of((Entity) (Object) this);
        if (item == null || size > io.github.pirut.microcosm.InPlace.WALKS || !io.github.pirut.microcosm.Extras.SMALL_ITEMS.on()) return;
        ((io.github.pirut.microcosm.Sized) item).microcosm$size(size);
        item.setDeltaMovement(item.getDeltaMovement().scale(size));
    }

    /** ...and is as small to bump into as it looks. */
    @org.spongepowered.asm.mixin.injection.Inject(method = "getDimensions", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true)
    private void microcosm$smallBox(net.minecraft.world.entity.Pose pose, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.entity.EntityDimensions> info) {
        if ((Object) this instanceof io.github.pirut.microcosm.Sized sized && sized.microcosm$size() < 0.999F) info.setReturnValue(info.getReturnValue().scale(sized.microcosm$size()));
    }

    /**
     * The block a body is on is the one right under its feet. A small player on the small ground has the air over a
     * full-size block there, and to the game is then on nothing: no footsteps, nothing trodden on. They are on the
     * full-size block their small ground stands on.
     */
    @org.spongepowered.asm.mixin.injection.Inject(method = "getOnPos(F)Lnet/minecraft/core/BlockPos;", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true)
    private void microcosm$onTheBlockBelow(float yOffset, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.core.BlockPos> info) {
        if (!((Object) this instanceof LivingEntity living) || living.getScale() > io.github.pirut.microcosm.InPlace.WALKS) return;
        net.minecraft.core.BlockPos on = info.getReturnValue();
        if (!living.level().getBlockState(on).isAir() || io.github.pirut.microcosm.InPlace.underfoot(living) == null) return;
        for (int down = 1; down <= 2; down++) {
            net.minecraft.core.BlockPos below = on.below(down);
            if (!living.level().getBlockState(below).isAir()) {
                info.setReturnValue(below);
                return;
            }
        }
    }
}
