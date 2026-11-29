package io.github.pirut.compat.mixin;

import io.github.pirut.compat.EarthCompat;
import io.github.pirut.compat.EarthWarps;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ritual of Warping into Earth never waits. At its warp step, if the cubes round the destination are not loaded,
 * the ritual fizzles in that same tick: the inscribed scroll is dropped at the ritual's own brazier (not a relay),
 * removed from the ritual, the ritual is finished and the brazier marked changed so the save matches. The
 * destination is then kept requested from Earth Platform's workers for 30 seconds ({@link EarthWarps#keepWarm}),
 * so a retry a few seconds later lands. With no
 * long-lived wait there is no state for a break, unload or shutdown to lose or repeat. The destination is the
 * ritual's own level (RitualWarp teleports within it) and the scroll must name Earth, as Portal and Blink check
 * the destination. While the ritual runs, the brazier is also marked changed once a second so a save never holds
 * the ritual from before the scroll was fed.
 */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.ritual.RitualWarp", remap = false)
public abstract class ArsNouveauRitualWarpMixin {
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void pirutcompat$fizzleIfNotReady(CallbackInfo ci) {
        Object self = this;
        try {
            if (!(pirutcompat$call(self, "getWorld") instanceof ServerLevel level) || !EarthCompat.isEarth(level)
                || level.getGameTime() % 20L != 0L) {
                return;
            }
            List<?> items = (List<?>) pirutcompat$call(self, "getConsumedItems");
            ItemStack scroll = items == null || items.isEmpty() || !(items.get(0) instanceof ItemStack s) ? null : s;
            BlockPos dest = scroll == null ? null : EarthCompat.warpScrollPos(scroll);
            if (dest == null || !EarthCompat.EARTH_DIMENSION.toString().equals(EarthCompat.warpScrollDimension(scroll))) {
                return;
            }
            BlockEntity brazier = EarthCompat.TICKING_BRAZIER.get() instanceof BlockEntity be ? be : null;
            if (brazier != null) {
                brazier.setChanged();
            }
            // Upstream increments progress first and warps once it reaches 3.
            if ((Integer) pirutcompat$call(self, "getProgress") + 1 < 3 || EarthCompat.landingReady(level, dest)) {
                return;
            }
            BlockPos at = brazier != null ? brazier.getBlockPos() : (BlockPos) pirutcompat$call(self, "getPos");
            if (at == null) {
                return;
            }
            ci.cancel();
            EarthWarps.keepWarm(level, dest, 30);
            ItemEntity drop = new ItemEntity(level, at.getX() + 0.5, at.getY() + 1.1, at.getZ() + 0.5, scroll.copy());
            drop.setDefaultPickUpDelay();
            if (!level.addFreshEntity(drop)) {
                // The drop was refused: stop the ritual the way an unstarted one sits, scroll still consumed by it.
                // It no longer runs, so breaking the brazier drops its tablet and scroll, and lighting it retries.
                Object ctx = self.getClass().getMethod("getContext").invoke(self);
                ctx.getClass().getField("isStarted").setBoolean(ctx, false);
                ctx.getClass().getField("progress").setInt(ctx, 0);
                if (brazier != null) {
                    brazier.setChanged();
                }
                io.github.pirut.compat.PirutCompatMod.LOGGER.info("Ritual of Warping at {} stopped with its scroll kept: Earth destination {} not loaded and the drop was refused",
                    at.toShortString(), dest.toShortString());
                pirutcompat$tell(level, at, Component.literal(
                        "Ritual of Warping: the Earth terrain at the destination is still loading. The ritual stopped with the scroll kept; start it again in a few seconds.")
                    .withStyle(net.minecraft.ChatFormatting.YELLOW));
                return;
            }
            items.remove(0);
            pirutcompat$call(self, "setFinished");
            if (brazier != null) {
                brazier.setChanged();
            }
            io.github.pirut.compat.PirutCompatMod.LOGGER.info("Ritual of Warping at {} fizzled: Earth destination {} not loaded yet; scroll dropped",
                at.toShortString(), dest.toShortString());
            pirutcompat$tell(level, at, Component.literal(
                    "Ritual of Warping: the Earth terrain at the destination is still loading. The scroll was returned; try again in a few seconds.")
                .withStyle(net.minecraft.ChatFormatting.YELLOW));
        } catch (Throwable t) {
            // leave upstream behaviour alone if the ritual API is not what we expect, but say so once
            if (!pirutcompat$warned) {
                pirutcompat$warned = true;
                io.github.pirut.compat.PirutCompatMod.LOGGER.warn("Ritual of Warping Earth check failed; upstream behaviour used", t);
            }
        }
    }

    @Unique
    private static boolean pirutcompat$warned;

    @Unique
    private static Object pirutcompat$call(Object self, String name) throws Exception {
        Method m = self.getClass().getMethod(name);
        return m.invoke(self);
    }

    @Unique
    private static void pirutcompat$tell(ServerLevel level, BlockPos at, Component message) {
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, new AABB(at).inflate(8.0))) {
            player.displayClientMessage(message, false);
        }
    }
}
