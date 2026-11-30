package io.github.pirut.axismundi.retail;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Fixed camera poses and level pools for the Fabric pack screenshot comparison. */
final class WaterFixture {
    static void forward(ServerPlayer player, BlockPos entry) {
        var level = player.serverLevel();
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setDayTime(6000);
        level.setWeatherParameters(6000, 0, false, false);
        for (int x = -3; x <= 9; x++) for (int z = -10; z <= 10; z++) {
            for (int y = -2; y <= 5; y++) {
                if (z == 0 && x >= -1 && x <= 2 && y >= -1 && y <= 3) continue;
                boolean pool = x >= 3 && x <= 7 && z >= 3 && z <= 9
                        || x >= -2 && x <= 3 && z >= -9 && z <= -4;
                var block = y == -2 ? Blocks.WHITE_CONCRETE : y == -1 ? (pool ? Blocks.WATER : Blocks.STONE) : Blocks.AIR;
                level.setBlock(entry.offset(x, y, z), block.defaultBlockState(), 18);
            }
        }
        // A second translucent material with a neutral backing.
        level.setBlock(entry.offset(6, 1, 1), Blocks.RED_STAINED_GLASS.defaultBlockState(), 18);
        level.setBlock(entry.offset(6, 1, 2), Blocks.WHITE_CONCRETE.defaultBlockState(), 18);
        pose(player, feet(entry, false), false);
    }

    static void reverse(ServerPlayer player, BlockPos entry, boolean immersive) {
        ServerLevel level = player.serverLevel();
        // Without IP, open the frame for the direct reference at the portal's virtual camera.
        if (!immersive) level.removeBlock(entry, false);
        BlockPos camera = immersive ? entry.offset(-1, -400, 0) : entry;
        for (int x = 0; x <= 1; x++) for (int z = 1; z <= 3; z++) {
            for (int y = 0; y <= 2; y++) level.setBlock(camera.offset(x,y,z), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(camera.offset(x,-1,z), Blocks.STONE.defaultBlockState(), 3);
        }
        pose(player, feet(camera, true), true);
    }

    static Vec3 feet(BlockPos anchor, boolean reverse) {
        return Vec3.atLowerCornerOf(anchor).add(reverse ? 0.75 : 2.75, 0, reverse ? 2.5 : -3.0);
    }

    static void pose(ServerPlayer player, Vec3 feet, boolean reverse) {
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo(player.serverLevel(), feet.x, feet.y, feet.z, reverse ? 180 : 0, 0);
    }
}
