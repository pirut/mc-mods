package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import io.github.pirut.axismundi.dragon.AxisDragonRespawn;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.pattern.BlockPattern;
import net.minecraft.world.level.dimension.end.DragonRespawnAnimation;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adapts {@link EndDragonFight} to Axis Mundi's End band ({@code Y = 640..895}, S11/N8/S12):
 * <ul>
 *   <li>Pins the real End arena cube box ({@code [-7..7] x [40..50] x [-7..7]}) via {@code AxisReadiness}
 *       while players are present near the End island, covering all 10 spikes and radius-96 gateways.</li>
 *   <li>Gates {@link DragonRespawnAnimation} progression and {@code respawnTime} on cube readiness (N8)
 *       and delegates respawn ticks to {@link AxisDragonRespawn} (S12).</li>
 *   <li>Scans End-band cubes for active fountains and exit podium discovery instead of carrier chunk BEs (S11).</li>
 *   <li>Routes heightmap/sea-level queries, gateway Y placement, and spike crystal AABBs to the End band.</li>
 * </ul>
 */
@Mixin(EndDragonFight.class)
abstract class EndDragonFightMixin {
    @Shadow @Final private ServerBossEvent dragonEvent;
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private BlockPos origin;
    @Shadow @Final private BlockPattern exitPortalPattern;
    @Shadow @Final @Mutable private Predicate<Entity> validPlayer;
    @Shadow private int ticksSinceDragonSeen;
    @Shadow private int ticksSinceCrystalsScanned;
    @Shadow private int ticksSinceLastPlayerScan;
    @Shadow private boolean dragonKilled;
    @Shadow private boolean skipArenaLoadedCheck;
    @Shadow @Nullable private UUID dragonUUID;
    @Shadow private boolean needsStateScanning;
    @Shadow @Nullable private BlockPos portalLocation;
    @Shadow @Nullable private DragonRespawnAnimation respawnStage;
    @Shadow private int respawnTime;
    @Shadow @Nullable private List<EndCrystal> respawnCrystals;

    @Shadow protected abstract void setRespawnStage(DragonRespawnAnimation state);
    @Shadow private void updatePlayers() {}
    @Shadow private boolean isArenaLoaded() { return false; }
    @Shadow private void scanState() {}
    @Shadow private void findOrCreateDragon() {}
    @Shadow private void updateCrystalCount() {}
    @Shadow public abstract void tryRespawn();
    @Shadow private void spawnNewGateway(BlockPos pos) {}

    @Inject(
            method = "<init>(Lnet/minecraft/server/level/ServerLevel;JLnet/minecraft/world/level/dimension/end/EndDragonFight$Data;Lnet/minecraft/core/BlockPos;)V",
            at = @At("TAIL"))
    private void axismundi$restrictValidPlayerToEndBand(CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.level)) {
            // Vanilla scans a radius of 192 about origin + (0,128,0), now (0,768,0).
            // At X=122,Z=112 the sphere starts at feet Y=670.86. Clip it to [640,896)
            // so even directly below the island, lower layers never join the fight.
            this.validPlayer = this.validPlayer.and(AxisDragon::isInEndBand);
        }
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void axismundi$tickInEndLayer(CallbackInfo ci) {
        if (!AxisWorlds.isAxisWorld(this.level)) {
            return;
        }
        ci.cancel();

        this.dragonEvent.setVisible(!this.dragonKilled);
        if (++this.ticksSinceLastPlayerScan >= EndDragonFight.TIME_BETWEEN_PLAYER_SCANS) {
            this.updatePlayers();
            this.ticksSinceLastPlayerScan = 0;
        }

        if (!this.dragonEvent.getPlayers().isEmpty()) {
            this.level.getChunkSource().addRegionTicket(TicketType.DRAGON, new ChunkPos(0, 0), 9, Unit.INSTANCE);
            AxisDragon.ensureArenaPinned(this.level, this);

            boolean arenaReady = this.isArenaLoaded();
            if (this.needsStateScanning && arenaReady) {
                this.scanState();
                this.needsStateScanning = false;
            }

            // N8: gate both respawn crystal recovery and animation ticks (plus respawnTime) on cube readiness.
            if (this.respawnStage != null && arenaReady) {
                if (this.respawnCrystals == null) {
                    this.respawnStage = null;
                    this.tryRespawn();
                }
                if (this.respawnStage != null && this.respawnCrystals != null) {
                    AxisDragonRespawn.tick(
                            this.respawnStage,
                            this.level,
                            (EndDragonFight) (Object) this,
                            this::setRespawnStage,
                            this.respawnCrystals,
                            this.respawnTime++,
                            this.portalLocation);
                }
            }

            if (!this.dragonKilled) {
                if ((this.dragonUUID == null || ++this.ticksSinceDragonSeen >= 1200) && arenaReady) {
                    this.findOrCreateDragon();
                    this.ticksSinceDragonSeen = 0;
                }

                if (++this.ticksSinceCrystalsScanned >= 100 && arenaReady) {
                    this.updateCrystalCount();
                    this.ticksSinceCrystalsScanned = 0;
                }
            }
        } else {
            this.level.getChunkSource().removeRegionTicket(TicketType.DRAGON, new ChunkPos(0, 0), 9, Unit.INSTANCE);
            AxisDragon.unpinArena(this.level, this);
        }
    }

    @Inject(method = "isArenaLoaded", at = @At("HEAD"), cancellable = true)
    private void axismundi$isArenaLoaded(CallbackInfoReturnable<Boolean> cir) {
        if (!AxisWorlds.isAxisWorld(this.level)) {
            return;
        }
        if (this.skipArenaLoadedCheck) {
            cir.setReturnValue(true);
            return;
        }
        cir.setReturnValue(AxisDragon.isArenaReady(this.level, this, this.origin));
    }

    @Inject(method = "hasActiveExitPortal", at = @At("HEAD"), cancellable = true)
    private void axismundi$hasActiveExitPortal(CallbackInfoReturnable<Boolean> cir) {
        if (!AxisWorlds.isAxisWorld(this.level)) {
            return;
        }
        cir.setReturnValue(AxisDragon.hasActiveExitPortalInEndCubes(this.level, this.origin));
    }

    @Inject(method = "findExitPortal", at = @At("HEAD"), cancellable = true)
    private void axismundi$findExitPortal(CallbackInfoReturnable<BlockPattern.BlockPatternMatch> cir) {
        if (!AxisWorlds.isAxisWorld(this.level)) {
            return;
        }
        BlockPattern.BlockPatternMatch match =
                AxisDragon.findExitPortalInEndCubes(this.level, this.origin, this.exitPortalPattern);
        if (match != null && this.portalLocation == null) {
            this.portalLocation = match.getBlock(3, 3, 3).getPos();
        }
        cir.setReturnValue(match);
    }

    @Inject(method = "tryRespawn", at = @At("HEAD"))
    private void axismundi$ensurePodiumLoadedBeforeRespawn(CallbackInfo ci) {
        if (!AxisWorlds.isAxisWorld(this.level) || !this.dragonKilled || this.respawnStage != null) {
            return;
        }
        BlockPos anchor = this.portalLocation != null
                ? this.portalLocation
                : new BlockPos(this.origin.getX(), AxisBands.END_MIN_Y + 64, this.origin.getZ());
        AxisDragon.ensureCubesLoadedAround(this.level, anchor, 1);
    }

    @Inject(method = "respawnDragon", at = @At("HEAD"))
    private void axismundi$pinArenaOnRespawn(List<EndCrystal> crystals, CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.level)) {
            AxisDragon.ensureArenaPinned(this.level, this);
        }
    }

    @Redirect(
            method = "setDragonKilled",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$eggHeightmapPos(ServerLevel level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @Redirect(
            method = "spawnExitPortal",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos axismundi$podiumHeightmapPos(ServerLevel level, Heightmap.Types type, BlockPos pos) {
        return AxisDragon.endHeightmapPos(level, type, pos);
    }

    @Redirect(
            method = "spawnExitPortal",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getSeaLevel()I"))
    private int axismundi$podiumSeaLevel(ServerLevel level) {
        return AxisWorlds.isAxisWorld(level) ? AxisBands.END_MIN_Y : level.getSeaLevel();
    }

    @Redirect(
            method = "spawnNewGateway()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/dimension/end/EndDragonFight;spawnNewGateway(Lnet/minecraft/core/BlockPos;)V"))
    private void axismundi$shiftGatewayPos(EndDragonFight self, BlockPos vanillaPos) {
        BlockPos target = AxisWorlds.isAxisWorld(this.level)
                ? new BlockPos(vanillaPos.getX(), vanillaPos.getY() + this.origin.getY(), vanillaPos.getZ())
                : vanillaPos;
        this.spawnNewGateway(target);
    }

    @Inject(method = "spawnNewGateway(Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"))
    private void axismundi$preflightGatewayCubes(BlockPos pos, CallbackInfo ci) {
        if (AxisWorlds.isAxisWorld(this.level)) {
            AxisDragon.ensureCubesLoadedAround(this.level, pos, 1);
        }
    }

    @Redirect(
            method = "updateCrystalCount",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/levelgen/feature/SpikeFeature$EndSpike;getTopBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB axismundi$boundedCrystalCountBox(SpikeFeature.EndSpike spike) {
        return AxisDragon.endSpikeCrystalBox(this.level, spike);
    }

    @Redirect(
            method = "resetSpikeCrystals",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/levelgen/feature/SpikeFeature$EndSpike;getTopBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private AABB axismundi$boundedResetCrystalBox(SpikeFeature.EndSpike spike) {
        return AxisDragon.endSpikeCrystalBox(this.level, spike);
    }

    @Redirect(
            method = "updateCrystalCount",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private <T extends Entity> List<T> axismundi$filterCountedCrystalsToEndBand(
            ServerLevel level, Class<T> entityClass, AABB box) {
        if (AxisWorlds.isAxisWorld(level)) {
            return level.getEntitiesOfClass(entityClass, box, AxisDragon::isInEndBand);
        }
        return level.getEntitiesOfClass(entityClass, box);
    }

    @Redirect(
            method = "resetSpikeCrystals",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private <T extends Entity> List<T> axismundi$filterResetCrystalsToEndBand(
            ServerLevel level, Class<T> entityClass, AABB box) {
        if (AxisWorlds.isAxisWorld(level)) {
            return level.getEntitiesOfClass(entityClass, box, AxisDragon::isInEndBand);
        }
        return level.getEntitiesOfClass(entityClass, box);
    }
}
