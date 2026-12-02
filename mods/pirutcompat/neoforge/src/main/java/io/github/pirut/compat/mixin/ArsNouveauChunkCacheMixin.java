package io.github.pirut.compat.mixin;

import io.github.pirut.compat.EarthCompat;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Routes Ars Nouveau's pathfinding ChunkCache reads to Earth Platform's cubic world on
 * earthplatform:cubic. On the constructing owner thread, delegates live to Level; for
 * background pathfinding worker threads (where CubeWorld.cubeAtBlock returns null),
 * reads from a lock-free snapshot of loaded Cube LevelChunkSections captured at init.
 * Leaves all non-Earth dimensions completely untouched.
 */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.entity.pathfinding.ChunkCache", remap = false)
public abstract class ArsNouveauChunkCacheMixin {
    @Shadow
    protected Level world;

    @Shadow
    public abstract DimensionType dimensionType();

    @Unique
    private boolean pirutcompat$earth;

    @Unique
    private Thread pirutcompat$ownerThread;

    @Unique
    private Long2ObjectOpenHashMap<LevelChunkSection> pirutcompat$sections;

    @Inject(
        method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/level/dimension/DimensionType;)V",
        at = @At("RETURN"),
        require = 0
    )
    private void pirutcompat$snapshotEarthSections(
        Level worldIn,
        BlockPos posFromIn,
        BlockPos posToIn,
        int subIn,
        DimensionType dimType,
        CallbackInfo ci
    ) {
        if (!EarthCompat.isEarth(worldIn)) {
            return;
        }
        this.pirutcompat$earth = true;
        this.pirutcompat$ownerThread = Thread.currentThread();
        int cx1 = (posFromIn.getX() - subIn) >> 4;
        int cz1 = (posFromIn.getZ() - subIn) >> 4;
        int cx2 = (posToIn.getX() + subIn) >> 4;
        int cz2 = (posToIn.getZ() + subIn) >> 4;
        int minCx = Math.min(cx1, cx2);
        int maxCx = Math.max(cx1, cx2);
        int minCz = Math.min(cz1, cz2);
        int maxCz = Math.max(cz1, cz2);
        this.pirutcompat$sections = EarthCompat.snapshotSectionsInColumns(worldIn, minCx, maxCx, minCz, maxCz);
    }

    public int getMinBuildHeight() {
        return this.pirutcompat$earth ? EarthCompat.minY(this.world) : this.dimensionType().minY();
    }

    public int getHeight() {
        return this.pirutcompat$earth ? EarthCompat.height(this.world) : this.dimensionType().height();
    }

    @Inject(
        method = "getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$earthGetBlockState(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        if (!this.pirutcompat$earth) {
            return;
        }
        if (EarthCompat.isOutsideBuildHeight(this.world, pos)) {
            cir.setReturnValue(Blocks.AIR.defaultBlockState());
            return;
        }
        if (Thread.currentThread() == this.pirutcompat$ownerThread && EarthCompat.isLoaded(this.world, pos)) {
            cir.setReturnValue(this.world.getBlockState(pos));
            return;
        }
        LevelChunkSection sec = this.pirutcompat$sections != null
            ? this.pirutcompat$sections.get(SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4))
            : null;
        if (sec != null) {
            cir.setReturnValue(sec.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15));
        } else {
            cir.setReturnValue(Blocks.AIR.defaultBlockState());
        }
    }

    @Inject(
        method = "getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$earthGetFluidState(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        if (!this.pirutcompat$earth) {
            return;
        }
        if (EarthCompat.isOutsideBuildHeight(this.world, pos)) {
            cir.setReturnValue(Fluids.EMPTY.defaultFluidState());
            return;
        }
        if (Thread.currentThread() == this.pirutcompat$ownerThread && EarthCompat.isLoaded(this.world, pos)) {
            cir.setReturnValue(this.world.getFluidState(pos));
            return;
        }
        LevelChunkSection sec = this.pirutcompat$sections != null
            ? this.pirutcompat$sections.get(SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4))
            : null;
        if (sec != null) {
            cir.setReturnValue(sec.getFluidState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15));
        } else {
            cir.setReturnValue(Fluids.EMPTY.defaultFluidState());
        }
    }

    @Inject(
        method = "getTileEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void pirutcompat$earthGetTileEntity(
        BlockPos pos,
        LevelChunk.EntityCreationType type,
        CallbackInfoReturnable<BlockEntity> cir
    ) {
        if (!this.pirutcompat$earth) {
            return;
        }
        if (Thread.currentThread() == this.pirutcompat$ownerThread && EarthCompat.isLoaded(this.world, pos)) {
            cir.setReturnValue(this.world.getBlockEntity(pos));
        } else {
            cir.setReturnValue(null);
        }
    }
}
