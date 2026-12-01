package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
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
 * Keeps End Crystal dragon-fight interactions (auto-ignition and destruction callbacks) scoped to
 * Axis Mundi's End layer ({@code Y ∈ [640, 896)}) so Overworld/Nether/transition crystals never
 * ignite or notify the End fight or trigger dragon strafing (S3).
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
        if (AxisWorlds.isAxisWorld(level) && !AxisDragon.isInEndBand(this)) {
            return null;
        }
        return level.getDragonFight();
    }

    @Redirect(
            method = "onDestroyedBy",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getDragonFight()Lnet/minecraft/world/level/dimension/end/EndDragonFight;"))
    @Nullable
    private EndDragonFight axismundi$endLayerCrystalDestroyOnly(ServerLevel level) {
        if (AxisWorlds.isAxisWorld(level) && !AxisDragon.isInEndBand(this)) {
            return null;
        }
        return level.getDragonFight();
    }
}
