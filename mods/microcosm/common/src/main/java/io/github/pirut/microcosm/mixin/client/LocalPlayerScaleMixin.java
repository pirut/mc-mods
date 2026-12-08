package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Auto-jump for a small player. The game's own looks only at its own blocks: walking into the side of one, a cliff 128
 * small blocks high, it hops on the spot, and it never hops up a small block. A small player hops up one small block
 * in their way, as a full-size player does up one block.
 */
@Mixin(LocalPlayer.class)
abstract class LocalPlayerScaleMixin {
    @Shadow private int autoJumpTime;
    @Shadow public Input input;

    @Inject(method = "updateAutoJump", at = @At("HEAD"), cancellable = true)
    private void microcosm$smallHop(float movedX, float movedZ, CallbackInfo info) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        float size = self.getScale();
        if (size >= 0.999F) return;
        info.cancel();
        if (size > InPlace.WALKS || autoJumpTime > 0 || !Minecraft.getInstance().options.autoJump().get()) return;
        if (!self.onGround() || !self.horizontalCollision || self.isShiftKeyDown() || self.isPassenger()) return;
        float left = input.leftImpulse, forward = input.forwardImpulse;
        if (left == 0 && forward == 0) return;
        MicroTerrain terrain = InPlace.terrain(self.level());
        if (terrain == null) return;
        float sin = Mth.sin(self.getYRot() * Mth.DEG_TO_RAD), cos = Mth.cos(self.getYRot() * Mth.DEG_TO_RAD);
        double wx = left * cos - forward * sin, wz = forward * cos + left * sin, length = Math.sqrt(wx * wx + wz * wz);
        wx /= length;
        wz /= length;
        try {
            int scale = MicroSpace.SCALE;
            int feet = Mth.floor(self.getY() * scale + 1.0E-4), x = Mth.floor(self.getX() * scale), z = Mth.floor(self.getZ() * scale);
            // Room over the head to jump in.
            if (InPlace.solid(self.level(), terrain, x, feet + 2, z)) return;
            double reach = self.getBbWidth() / 2 + 0.6 / scale;
            double[][] ways = {{wx, wz}, {Math.abs(wx) > 0.3 ? Math.signum(wx) : 0, 0}, {0, Math.abs(wz) > 0.3 ? Math.signum(wz) : 0}};
            for (double[] way : ways) {
                if (way[0] == 0 && way[1] == 0) continue;
                int tx = Mth.floor((self.getX() + way[0] * reach) * scale), tz = Mth.floor((self.getZ() + way[1] * reach) * scale);
                if (tx == x && tz == z) continue;
                // One small block to step up on to, with room to stand on it.
                if (InPlace.solid(self.level(), terrain, tx, feet, tz) && !InPlace.solid(self.level(), terrain, tx, feet + 1, tz)
                        && !InPlace.solid(self.level(), terrain, tx, feet + 2, tz)) {
                    autoJumpTime = 1;
                    return;
                }
            }
        } catch (RuntimeException failure) {
            // No hop where the small world cannot be read.
        }
    }
}
