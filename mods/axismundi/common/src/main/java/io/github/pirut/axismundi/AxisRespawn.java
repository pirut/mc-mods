package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Explicit respawn resolver for Axis Mundi worlds (shared contract for PR 1 and PR 3 End exit).
 *
 * <p>Resolves bed -> respawn anchor -> {@code axismundi:world} Overworld spawn without ever
 * touching the hidden source {@code minecraft:overworld} or depending on {@code Cubic.home()}.
 */
public final class AxisRespawn {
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
            AxisReadiness.ensureLoadedSync(axis, new BlockPos(x, estY, z), 1);
            int top = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
            // Scan upward from estimated ground to find two open blocks with support below.
            for (int y = Math.max(AxisBands.OVERWORLD_MIN_Y + 1, top - 8); y <= AxisBands.OVERWORLD_MAX_Y - 2; y++) {
                BlockState below = cubes.getBlockState(new BlockPos(x, y - 1, z));
                BlockState feet = cubes.getBlockState(new BlockPos(x, y, z));
                BlockState head = cubes.getBlockState(new BlockPos(x, y + 1, z));
                if (!below.isAir() && !below.canBeReplaced() && isOpen(feet) && isOpen(head)) {
                    return new Vec3(x + 0.5, y, z + 0.5);
                }
            }
            return new Vec3(x + 0.5, top + 1.0, z + 0.5);
        }
        return new Vec3(x + 0.5, estY + 1.0, z + 0.5);
    }

    private static boolean isOpen(BlockState state) {
        return state.isAir() || (!state.blocksMotion() && state.getFluidState().isEmpty());
    }
}
