package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Routes {@link EnderDragon} path-node generation, head offset/look height queries, and post-reload
 * {@code fightOrigin} restoration to Axis Mundi's End band ({@code Y = 640..895}, S11/S12).
 */
@Mixin(EnderDragon.class)
abstract class EnderDragonMixin extends Mob {
    protected EnderDragonMixin(EntityType<? extends Mob> entityType, Level level) {
        super(entityType, level);
    }

    @Shadow @Nullable public EndCrystal nearestCrystal;

    @Shadow public abstract void setFightOrigin(BlockPos origin);

    @Inject(method = "<init>", at = @At("TAIL"))
    private void axismundi$defaultFightOrigin(EntityType<? extends EnderDragon> type, Level level, CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(level)) {
            this.setFightOrigin(AxisBands.END_ORIGIN);
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void axismundi$restoreFightOriginOnLoad(CompoundTag compound, CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.level())) {
            this.setFightOrigin(AxisBands.END_ORIGIN);
        }
    }

    @Inject(
            method = "aiStep",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;dragonFight:Lnet/minecraft/world/level/dimension/end/EndDragonFight;",
                    opcode = Opcodes.PUTFIELD,
                    shift = At.Shift.AFTER))
    private void axismundi$restoreFightOriginOnReconnect(CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.level())) {
            this.setFightOrigin(AxisBands.END_ORIGIN);
        }
    }

    @Redirect(
            method = "findClosestNode()I",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getSeaLevel()I"))
    private int axismundi$nodeSeaLevel(Level level) {
        return AxisWorlds.isAxisWorld(level) ? AxisBands.END_MIN_Y : level.getSeaLevel();
    }

    @Redirect(
            method = "findClosestNode()I",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$nodeHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @Redirect(
            method = "getHeadPartYOffset",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$headOffsetHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @Redirect(
            method = "getHeadLookVector",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$headLookHeightmapPos(Level level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @Inject(method = "checkCrystals", at = @At("HEAD"))
    private void axismundi$clearOffBandNearestCrystal(CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.level())
                && this.nearestCrystal != null
                && !AxisDragon.isInEndBand(this.nearestCrystal)) {
            this.nearestCrystal = null;
        }
    }

    @Redirect(
            method = "checkCrystals",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private <T extends Entity> List<T> axismundi$filterHealingCrystalsToEndBand(
            Level level, Class<T> entityClass, AABB box) {
        if (AxisWorlds.isAxisWorld(level)) {
            return level.getEntitiesOfClass(entityClass, box, AxisDragon::isInEndBand);
        }
        return level.getEntitiesOfClass(entityClass, box);
    }
}
