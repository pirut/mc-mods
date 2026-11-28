package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keeps End Crystal auto-ignition scoped to the End layer ({@code Y >= 640}) in {@code axismundi:world},
 * matching vanilla where crystals placed in Overworld or Nether do not spontaneously light fire beneath them.
 */
@Mixin(EndCrystal.class)
abstract class EndCrystalMixin extends Entity {
    protected EndCrystalMixin(EntityType<?> entityType, Level level) {
        super(entityType, level);
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getDragonFight()Lnet/minecraft/world/level/dimension/end/EndDragonFight;"))
    @Nullable
    private EndDragonFight axismundi$endLayerCrystalFireOnly(ServerLevel level) {
        if (AxisWorlds.isAxisWorld(level) && this.blockPosition().getY() < AxisBands.END_MIN_Y) {
            return null;
        }
        return level.getDragonFight();
    }
}
