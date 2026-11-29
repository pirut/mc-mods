package io.github.pirut.compat.mixin;

import io.github.pirut.compat.EarthCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records which ritual brazier is ticking, so a Ritual of Warping fed through a relay can find its own brazier, and
 * marks the brazier changed when an item is fed or a ritual started on Earth.
 */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.block.tile.RitualBrazierTile", remap = false)
public abstract class ArsNouveauRitualBrazierMixin {
    @Inject(method = "tick()V", at = @At("HEAD"), require = 0)
    private void pirutcompat$enter(CallbackInfo ci) {
        EarthCompat.TICKING_BRAZIER.set(this);
    }

    @Inject(method = "tick()V", at = @At("RETURN"), require = 0)
    private void pirutcompat$leave(CallbackInfo ci) {
        EarthCompat.TICKING_BRAZIER.remove();
    }

    /**
     * Feeding an item and starting a ritual change what the brazier saves, but Ars only sends a block update. On
     * Earth that leaves the cube clean, so a stop right after could keep the old brazier save while the player's
     * shrunk stack is saved. Mark the brazier changed in that same tick.
     */
    @Inject(method = "tryBurnStack(Lnet/minecraft/world/item/ItemStack;)Z", at = @At("RETURN"), require = 0)
    private void pirutcompat$dirtyOnFeed(net.minecraft.world.item.ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue())) {
            pirutcompat$dirtyOnEarth();
        }
    }

    @Inject(method = "startRitual(Lnet/minecraft/world/entity/player/Player;)V", at = @At("RETURN"), require = 0)
    private void pirutcompat$dirtyOnStart(net.minecraft.world.entity.player.Player player, CallbackInfo ci) {
        pirutcompat$dirtyOnEarth();
    }

    @Unique
    private void pirutcompat$dirtyOnEarth() {
        if ((Object) this instanceof BlockEntity be && be.getLevel() instanceof ServerLevel level && EarthCompat.isEarth(level)) {
            be.setChanged();
        }
    }
}
