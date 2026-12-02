package io.github.pirut.axismundi.retail;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import io.github.pirut.axismundi.AxisReadiness;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

final class PackFixture {
    static CompletableFuture<Void> buildPortal(ServerPlayer player, boolean approach, Consumer<BlockPos> setEntry) {
        var level = player.serverLevel();
        var server = level.getServer();
        BlockPos pos = player.blockPosition().offset(2, 1, 0);
        setEntry.accept(pos);
        return AxisReadiness.pinBox(level, player, (pos.getX()-20)>>4, (pos.getX()+20)>>4, -26, -17,
                (pos.getZ()-20)>>4, (pos.getZ()+20)>>4).thenRunAsync(() -> {
            var cubes = (io.github.pirut.chunks3.ServerCubeWorld) io.github.pirut.chunks3.CubicLevel.of(level);
            for (int dx = -20; dx <= 20; dx++) for (int dz = -20; dz <= 20; dz++)
                for (int y = -400; y <= -273; y++) {
                    int x = pos.getX()+dx, z = pos.getZ()+dz;
                    var cube = cubes.cubeAtBlock(x,y,z);
                    cube.set(x&15, y&15, z&15, Blocks.NETHERRACK.defaultBlockState(), false);
                    cube.markModified();
                }
            // A distinctive lit wall visible through the aperture only from its far side.
            for (int dx = -1; dx <= 0; dx++) for (int dy = 0; dy <= 2; dy++) {
                level.setBlock(pos.offset(dx, dy - 400, 2), (dy == 1 ? Blocks.DIAMOND_BLOCK : Blocks.SEA_LANTERN).defaultBlockState(), 3);
            }
            // The player walks at X + 0.75, so its box (0.6 wide) reaches 0.05 into column X + 1. Clear both
            // columns: a border tree's leaves in X + 1 used to stop the walk short of the aperture.
            for (int dx = 0; dx <= 1; dx++) for (int dz = -4; dz <= 2; dz++) {
                level.setBlock(pos.offset(dx,-1,dz), Blocks.STONE.defaultBlockState(), 3);
                for (int dy = 0; dy <= 2; dy++) level.setBlock(pos.offset(dx,dy,dz), Blocks.AIR.defaultBlockState(), 3);
            }
            for (int dx = 0; dx <= 1; dx++) for (int dy = 0; dy <= 2; dy++) {
                level.setBlock(pos.offset(dx, dy, -4), (dy == 1 ? Blocks.EMERALD_BLOCK : Blocks.SEA_LANTERN).defaultBlockState(), 3);
            }
            for (int dx = -1; dx <= 2; dx++) for (int dy = -1; dy <= 3; dy++) {
                boolean edge = dx == -1 || dx == 2 || dy == -1 || dy == 3;
                level.setBlock(pos.offset(dx, dy, 0), (edge ? Blocks.OBSIDIAN : Blocks.AIR).defaultBlockState(), 3);
            }
            level.setBlockAndUpdate(pos, Blocks.FIRE.defaultBlockState());
            AxisReadiness.unpin(level, player);
            player.teleportTo(level, pos.getX()+0.75, pos.getY(), pos.getZ()+(approach ? -2.0 : 0.5), 0, 0);
        }, server);
    }

    static void checkControls(Minecraft mc, PauseScreen menu) {
        int compact = 0;
        for (var child : menu.children()) {
            if (!(child instanceof AbstractWidget widget) || widget.getHeight() != 16) continue;
            check(widget.getX() >= 0 && widget.getRight() <= menu.width && widget.getY() >= 0
                    && widget.getBottom() <= menu.height, "control outside screen");
            String label = widget.getMessage().getString();
            check(mc.font.width(label) + 8 <= widget.getWidth(), "clipped " + label);
            System.out.println("AXIS TEST " + menu.width + "x" + menu.height + " " + label + " " + widget.getWidth() + "x16");
            compact++;
        }
        check(compact == 2, "compact controls");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
