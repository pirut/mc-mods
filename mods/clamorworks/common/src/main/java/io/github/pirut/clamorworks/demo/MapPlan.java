package io.github.pirut.clamorworks.demo;

import com.mojang.authlib.GameProfile;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.logic.MapPlans;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * A small plan that is ordered from the Works Map, by somebody who isn't even there: nine planks and a pane of glass on top, for the builder
 * drones of a tower in reach. Goes the whole way of a real order: the land is on the map, the plan in the store, the height worked out.
 */
final class MapPlan {
    private static final int BLOCKS = 10;

    private final ServerLevel level;
    private final BlockPos middle;
    private String said = "nothing";

    /** @param middle where the middle of its bottom is to end up; the order only knows x and z */
    MapPlan(ServerLevel level, BlockPos middle) {
        this.level = level;
        this.middle = middle;
    }

    void order() {
        try {
            PlanShape.Maker b = new PlanShape.Maker();
            for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) b.put(x, 0, z, "minecraft:oak_planks", null);
            b.put(1, 1, 1, "minecraft:glass", null);
            ServerPlayer far = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.nameUUIDFromBytes("clamorworks map demo".getBytes(StandardCharsets.UTF_8)), "Map"),
                    ClientInformation.createDefault());
            MapPlans.demo(far, middle, b.make(), s -> said = s);
        } catch (RuntimeException e) {
            // The rest of the demo is worth seeing all the same
            Clamorworks.LOG.error("The plan from the map", e);
            said = e.toString();
        }
    }

    private boolean is(BlockPos pos, Block block) {
        return level.getBlockState(pos).is(block);
    }

    void facts(Facts f) {
        int built = is(middle.above(), Blocks.GLASS) ? 1 : 0;
        for (BlockPos p : BlockPos.betweenClosed(middle.offset(-1, 0, -1), middle.offset(1, 0, 1))) if (is(p, Blocks.OAK_PLANKS)) built++;
        f.put("map_plan", built + "/" + BLOCKS).put("map_plan_said", said.replace(' ', '_')).need("map_plan_built", built == BLOCKS);
    }
}
