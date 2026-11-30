package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import javax.annotation.Nullable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gives {@code axismundi:world} sole ownership of the world's {@link EndDragonFight} anchored at
 * {@link AxisBands#END_ORIGIN} ({@code (0, 640, 0)}), while keeping the hidden source {@code Level.END}'s
 * dragon fight dormant ({@code null}) so it never activates, ticks, or overwrites {@code endDragonFightData} (S12).
 */
@Mixin(ServerLevel.class)
abstract class AxisServerLevelDragonMixin {
    @Shadow @Final private MinecraftServer server;
    @Shadow @Nullable private EndDragonFight dragonFight;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void axismundi$ownDragonFight(CallbackInfo ci) {
        if (!AxisWorlds.isAxis(this.server)) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (Level.END.equals(self.dimension())) {
            this.dragonFight = null;
        } else if (AxisWorlds.isAxisWorld(self)) {
            this.dragonFight = new EndDragonFight(
                    self,
                    self.getSeed(),
                    this.server.getWorldData().endDragonFightData(),
                    AxisBands.END_ORIGIN);
        }
    }
}
