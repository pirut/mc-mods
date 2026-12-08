package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What a player does at arm's length, for a player of another size: picking up and throwing down are
 * counted in the game in full-size blocks.
 */
@Mixin(Player.class)
abstract class PlayerScaleMixin {
    @Unique
    private float microcosm$size() {
        float scale = ((Player) (Object) this).getScale();
        return scale < 0.999F ? scale : 1.0F;
    }

    /**
     * A player takes up what lies within a block of them: for a small player that is everything within 128 of their
     * own blocks. They take up what they touch, as anyone does.
     */
    @ModifyArg(method = "aiStep", index = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/AABB;inflate(DDD)Lnet/minecraft/world/phys/AABB;"))
    private double microcosm$takeUpX(double by) { return by * microcosm$size(); }

    @ModifyArg(method = "aiStep", index = 1, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/AABB;inflate(DDD)Lnet/minecraft/world/phys/AABB;"))
    private double microcosm$takeUpY(double by) { return by * microcosm$size(); }

    @ModifyArg(method = "aiStep", index = 2, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/AABB;inflate(DDD)Lnet/minecraft/world/phys/AABB;"))
    private double microcosm$takeUpZ(double by) { return by * microcosm$size(); }

    /**
     * A thing thrown down leaves the hand a third of a block under the eye, which for a small player is deep in the
     * block they stand on, and flies off as far as a full-size throw. It leaves a small player's own hand, and lands a
     * little way in front of them: far enough not to be taken straight back up.
     */
    @Inject(method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;", at = @At("RETURN"))
    private void microcosm$throwDown(ItemStack stack, boolean around, boolean thrower, CallbackInfoReturnable<ItemEntity> info) {
        ItemEntity item = info.getReturnValue();
        Player self = (Player) (Object) this;
        float scale = microcosm$size();
        if (item == null || scale == 1.0F) return;
        item.setPos(self.getX(), self.getEyeY() - 0.3 * scale, self.getZ());
        item.setDeltaMovement(item.getDeltaMovement().scale(io.github.pirut.microcosm.Extras.SMALL_ITEMS.on() ? scale : Math.max(0.35, scale)));
        if (scale <= io.github.pirut.microcosm.InPlace.WALKS && io.github.pirut.microcosm.Extras.SMALL_ITEMS.on()) ((io.github.pirut.microcosm.Sized) item).microcosm$size(scale);
    }

    /**
     * A small player's footsteps sound of the small block they tread on (sand, planks they laid, a log), not of the
     * full-size block far below it.
     */
    @Inject(method = "playStepSound", at = @At("HEAD"), cancellable = true)
    private void microcosm$smallFootstep(net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        Player self = (Player) (Object) this;
        if (self.getScale() > io.github.pirut.microcosm.InPlace.WALKS || self.isInWater()) return;
        net.minecraft.world.level.block.state.BlockState under = io.github.pirut.microcosm.InPlace.underfoot(self);
        if (under == null) return;
        net.minecraft.world.level.block.SoundType sound = under.getSoundType();
        self.playSound(sound.getStepSound(), sound.getVolume() * 0.15F, sound.getPitch());
        info.cancel();
    }
}
