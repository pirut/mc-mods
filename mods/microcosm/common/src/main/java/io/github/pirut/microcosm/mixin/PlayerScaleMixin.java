package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * What a player does at arm's length, for a player of another size: picking up, throwing down and tiring are all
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
        item.setDeltaMovement(item.getDeltaMovement().scale(Math.max(0.35, scale)));
    }

    /**
     * How far a player has gone, for hunger and the statistics, is counted in their own size: a small player sprinting
     * tires as a full-size one does, not 128 times more slowly.
     */
    @ModifyVariable(method = "checkMovementStatistics", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double microcosm$goneX(double by) { return by / microcosm$size(); }

    @ModifyVariable(method = "checkMovementStatistics", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double microcosm$goneY(double by) { return by / microcosm$size(); }

    @ModifyVariable(method = "checkMovementStatistics", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private double microcosm$goneZ(double by) { return by / microcosm$size(); }
}
