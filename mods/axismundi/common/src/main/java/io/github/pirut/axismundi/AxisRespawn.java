package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Explicit respawn resolver for Axis Mundi worlds (shared contract for PR 1 and PR 3 End exit).
 *
 * <p>Resolves bed -> respawn anchor -> {@code axismundi:world} Overworld spawn without ever
 * touching the hidden source levels ({@code minecraft:overworld}, {@code minecraft:the_nether},
 * {@code minecraft:the_end}) or depending on {@code Cubic.home()}.
 */
public final class AxisRespawn {
    private static final int NEARBY_SEARCH_RADIUS = 16;

    private AxisRespawn() {}

    public static DimensionTransition resolve(
            ServerPlayer player, boolean keepInventory, DimensionTransition.PostDimensionTransition postTransition) {
        MinecraftServer server = player.getServer();
        ServerLevel axis = AxisWorlds.world(server);
        if (axis == null) {
            return new DimensionTransition(server.overworld(), player, postTransition);
        }

        BlockPos respawnPos = player.getRespawnPosition();
        float angle = player.getRespawnAngle();
        boolean forced = player.isRespawnForced();
        ServerLevel respawnLevel = server.getLevel(player.getRespawnDimension());

        if (respawnLevel != null && respawnPos != null) {
            // S6: Never probe blocks in a hidden source dimension (which would promote source chunks to FULL
            // or transition the player into a hidden level). Fall back directly to Axis Overworld spawn.
            if (AxisWorlds.isHiddenSourceLevel(respawnLevel)) {
                return worldSpawnTransition(axis, true, postTransition);
            }
            if (AxisWorlds.isAxisWorld(respawnLevel)) {
                AxisReadiness.ensureLoadedSync(respawnLevel, respawnPos, 1);
            }
            Optional<Vec3> found = findRespawnBlock(respawnLevel, respawnPos, angle, forced, keepInventory);
            if (found.isPresent()) {
                Vec3 pos = found.get();
                float yaw = faceToward(pos, respawnPos, angle);
                return new DimensionTransition(respawnLevel, pos, Vec3.ZERO, yaw, 0.0F, false, postTransition);
            }
            return worldSpawnTransition(axis, true, postTransition);
        }

        return worldSpawnTransition(axis, false, postTransition);
    }

    private static Optional<Vec3> findRespawnBlock(
            ServerLevel level, BlockPos pos, float angle, boolean forced, boolean keepInventory) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        boolean inAxis = AxisWorlds.isAxisWorld(level);

        if (block instanceof RespawnAnchorBlock
                && (forced || state.getValue(RespawnAnchorBlock.CHARGE) > 0)
                && (inAxis ? AxisBands.respawnAnchorsWork(pos.getY()) : RespawnAnchorBlock.canSetSpawn(level))) {
            Optional<Vec3> stand = RespawnAnchorBlock.findStandUpPosition(EntityType.PLAYER, level, pos);
            if (!forced && !keepInventory && stand.isPresent()) {
                level.setBlock(pos, state.setValue(RespawnAnchorBlock.CHARGE, state.getValue(RespawnAnchorBlock.CHARGE) - 1), 3);
            }
            return stand;
        }

        if (block instanceof BedBlock
                && (inAxis ? AxisBands.bedsWork(pos.getY()) : BedBlock.canSetSpawn(level))) {
            return BedBlock.findStandUpPosition(EntityType.PLAYER, level, pos, state.getValue(BedBlock.FACING), angle);
        }

        if (!forced) {
            return Optional.empty();
        }

        boolean footClear = block.isPossibleToRespawnInThis(state);
        BlockState above = level.getBlockState(pos.above());
        boolean headClear = above.getBlock().isPossibleToRespawnInThis(above);
        if (footClear && headClear) {
            return Optional.of(new Vec3(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5));
        }
        return Optional.empty();
    }

    private static float faceToward(Vec3 pos, BlockPos target, float fallback) {
        Vec3 delta = Vec3.atBottomCenterOf(target).subtract(pos).normalize();
        if (delta.horizontalDistanceSqr() < 1.0E-6) return fallback;
        return (float) net.minecraft.util.Mth.wrapDegrees(net.minecraft.util.Mth.atan2(delta.z, delta.x) * (180.0 / Math.PI) - 90.0);
    }

    public static DimensionTransition worldSpawnTransition(
            ServerLevel axis, boolean missingRespawnBlock, DimensionTransition.PostDimensionTransition postTransition) {
        BlockPos spawn = axis.getSharedSpawnPos();
        Vec3 landing = resolveSafeOverworldSpawn(axis, spawn.getX(), spawn.getZ());
        return new DimensionTransition(axis, landing, Vec3.ZERO, axis.getSharedSpawnAngle(), 0.0F, missingRespawnBlock, postTransition);
    }

    public static Vec3 resolveSafeOverworldSpawn(ServerLevel axis, int x, int z) {
        int estY = 64;
        if (CubicLevel.of(axis) instanceof ServerCubeWorld cubes) {
            if (cubes.generator() instanceof AxisGenerator gen) {
                estY = Math.max(gen.surfaceY(x, z), gen.waterY(x, z));
            } else {
                estY = Math.max(cubes.generator().surfaceY(x, z), cubes.generator().waterY(x, z));
            }
            int clampedEstY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
            AxisReadiness.ensureLoadedSync(axis, new BlockPos(x, clampedEstY, z), 1);

            int estCy = clampedEstY >> 4;
            int loadedMinY = Math.max(AxisBands.OVERWORLD_MIN_Y + 1, ((estCy - 1) << 4) + 1);
            int loadedMaxY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, (((estCy + 2) << 4) - 2));
            int scanStart = Math.max(loadedMinY, clampedEstY - 8);

            // S7: Strictly require loaded support, feet, and head (never accept unloaded VOID_AIR).
            Vec3 center = findSafeLoadedInColumn(cubes, x, z, scanStart, loadedMaxY);
            if (center != null) {
                return center;
            }
            if (scanStart > loadedMinY) {
                center = findSafeLoadedInColumn(cubes, x, z, loadedMinY, scanStart - 1);
                if (center != null) {
                    return center;
                }
            }

            // Center column is obstructed (e.g. a tall build at spawn): search nearby columns inside the loaded box.
            for (int r = 1; r <= NEARBY_SEARCH_RADIUS; r++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        Vec3 nearby = findSafeLoadedInColumn(cubes, x + dx, z + dz, scanStart, loadedMaxY);
                        if (nearby == null && scanStart > loadedMinY) {
                            nearby = findSafeLoadedInColumn(cubes, x + dx, z + dz, loadedMinY, scanStart - 1);
                        }
                        if (nearby != null) {
                            return nearby;
                        }
                    }
                }
            }

            // Entire nearby box obstructed: load upward at (x, z) cube-by-cube until open loaded headroom is found.
            for (int cy = estCy + 2; cy <= AxisBands.OVERWORLD_MAX_CUBE_Y; cy++) {
                AxisReadiness.ensureLoadedSync(axis, new BlockPos(x, cy << 4, z), 0);
                int minY = Math.max(AxisBands.OVERWORLD_MIN_Y + 1, (cy << 4) - 1);
                int maxY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, ((cy + 1) << 4) - 2);
                Vec3 above = findSafeLoadedInColumn(cubes, x, z, minY, maxY);
                if (above != null) {
                    return above;
                }
            }

            return new Vec3(x + 0.5, clampedEstY + 1.0, z + 0.5);
        }
        return new Vec3(x + 0.5, estY + 1.0, z + 0.5);
    }

    @Nullable
    private static Vec3 findSafeLoadedInColumn(ServerCubeWorld cubes, int x, int z, int minY, int maxY) {
        for (int y = minY; y <= maxY; y++) {
            BlockPos belowPos = new BlockPos(x, y - 1, z);
            BlockPos feetPos = new BlockPos(x, y, z);
            BlockPos headPos = new BlockPos(x, y + 1, z);
            if (!cubes.isLoaded(belowPos) || !cubes.isLoaded(feetPos) || !cubes.isLoaded(headPos)) {
                continue;
            }
            BlockState below = cubes.getBlockState(belowPos);
            BlockState feet = cubes.getBlockState(feetPos);
            BlockState head = cubes.getBlockState(headPos);
            if (below.is(Blocks.VOID_AIR) || feet.is(Blocks.VOID_AIR) || head.is(Blocks.VOID_AIR)) {
                continue;
            }
            if (!below.isAir() && !below.canBeReplaced() && isOpen(feet) && isOpen(head)) {
                return new Vec3(x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }

    private static boolean isOpen(BlockState state) {
        return !state.is(Blocks.VOID_AIR) && (state.isAir() || (!state.blocksMotion() && state.getFluidState().isEmpty()));
    }
}
