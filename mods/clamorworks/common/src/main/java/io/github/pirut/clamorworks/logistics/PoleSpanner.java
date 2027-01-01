package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** The spanner on power poles: on one and then another it takes the wire between them down, or puts one up. Twice on the same turns it. */
final class PoleSpanner {
    /** Ticks a player has for the second pole. */
    private static final int PATIENCE = 600;

    private record Mark(ServerLevel level, BlockPos pos, long until) {}

    private static final Map<UUID, Mark> MARKS = new HashMap<>();

    /** See {@link io.github.pirut.clamorworks.world.BlockUse.Listener}. */
    static boolean use(Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.getItemInHand(hand).is(ModItems.SPANNER.get()) || player.isSecondaryUseActive() || !player.mayBuild()) return false;
        Level level = player.level();
        BlockPos pos = BigBlock.resolve(level, hit.getBlockPos());
        if (!(level.getBlockState(pos).getBlock() instanceof PostBlock)) return false;
        if (level instanceof ServerLevel server && server.mayInteract(player, pos)) click(server, player, pos.immutable());
        return true;
    }

    private static void click(ServerLevel level, Player player, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof PostBlockEntity post)) return;
        Mark mark = MARKS.remove(player.getUUID());
        PostBlockEntity first = mark != null && mark.level == level && mark.until >= level.getGameTime()
                && Chunks.entity(level, mark.pos) instanceof PostBlockEntity p ? p : null;
        if (first == post) {
            BlockState state = level.getBlockState(pos);
            level.setBlock(pos, state.rotate(Rotation.CLOCKWISE_90), Block.UPDATE_ALL);
            say(level, player, post, Txt.of("post.turned", "Turned"), Sounds.TOOL_SPANNER);
            return;
        }
        if (first == null) {
            MARKS.put(player.getUUID(), new Mark(level, pos, level.getGameTime() + PATIENCE));
            say(level, player, post, Txt.of("post.first", "Now another pole, to cut or join the wire between them"), Sounds.WIRE_JOIN);
            return;
        }
        switch (PowerGrid.of(level).toggle(first, post)) {
            case CUT -> say(level, player, post, Txt.of("post.cut", "Wire cut"), Sounds.WIRE_CUT);
            case JOINED -> say(level, player, post, Txt.of("post.joined", "Wire joined"), Sounds.WIRE_JOIN);
            case TOO_FAR -> say(level, player, post, Txt.of("post.too_far", "Too far apart. A wire between these reaches %s blocks",
                    Math.min(first.reach(), post.reach())).withStyle(ChatFormatting.YELLOW), Sounds.TOOL_REFUSE);
            case FULL -> say(level, player, post, Txt.of("post.full", "No room for another wire on one of these").withStyle(ChatFormatting.YELLOW), Sounds.TOOL_REFUSE);
        }
    }

    private static void say(ServerLevel level, Player player, PostBlockEntity post, Component line, Sounds.Sound sound) {
        player.displayClientMessage(line, true);
        BlockPos p = post.getBlockPos();
        sound.at(level, p);
        level.sendParticles(ParticleTypes.WAX_OFF, p.getX() + 0.5, p.getY() + post.kind().height - 0.4, p.getZ() + 0.5, 8, 0.3, 0.3, 0.3, 0);
    }

    static void clear() {
        MARKS.clear();
    }

    private PoleSpanner() {}
}
