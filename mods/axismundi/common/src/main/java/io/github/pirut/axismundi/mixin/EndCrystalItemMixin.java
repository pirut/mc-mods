package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.EndCrystalItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keeps {@link EndCrystalItem#useOn}'s {@code tryRespawn()} callback scoped to Axis Mundi's End band
 * so placing an End Crystal in the Overworld, Nether, or transition layers never pokes the End fight (S3).
 */
@Mixin(EndCrystalItem.class)
abstract class EndCrystalItemMixin {
    @Redirect(
            method = "useOn",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getDragonFight()Lnet/minecraft/world/level/dimension/end/EndDragonFight;"))
    @Nullable
    private EndDragonFight axismundi$endLayerCrystalRespawnOnly(ServerLevel level, UseOnContext context) {
        if (AxisWorlds.isAxisWorld(level) && !AxisDragon.isInEndBandPos(context.getClickedPos().above())) {
            return null;
        }
        return level.getDragonFight();
    }
}
