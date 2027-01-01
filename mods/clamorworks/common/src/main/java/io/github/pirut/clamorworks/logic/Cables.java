package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.logistics.PostBlock;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.BlockUse;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Step;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Stringing cables by hand: click one block, then the other. The same again takes the cable off. Sneaking on a tied block opens its
 * screen.
 */
public final class Cables {
    /** Blocks between the two ends. Two power poles hold one over as long a way as their wires. */
    public static final int LONGEST = 12;
    /** A held button clicks every 4 ticks. */
    private static final int HELD = 6;

    /** One end in a player's hand. */
    private record Start(ServerLevel level, BlockPos pos, int side, int color) {}

    private static final Map<UUID, Start> STARTS = new HashMap<>();
    private static final Map<UUID, Long> CLICKS = new HashMap<>();

    static void init() {
        BlockUse.listen(Cables::use);
    }

    static void clear() {
        STARTS.clear();
        CLICKS.clear();
    }

    private static boolean use(Player player, InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof CableItem cable)) return false;
        Level level = player.level();
        BlockPos pos = Ties.target(level, hit.getBlockPos());
        if (pos == null) return false;
        if (player instanceof ServerPlayer p && level instanceof ServerLevel server) click(server, p, stack, cable.color, pos, hit);
        return true;
    }

    private static void click(ServerLevel level, ServerPlayer player, ItemStack stack, int color, BlockPos pos, BlockHitResult hit) {
        long now = level.getGameTime();
        Long last = CLICKS.put(player.getUUID(), now);
        if (last != null && now - last >= 0 && now - last < HELD) return;
        if (!player.mayBuild() || !level.mayInteract(player, pos)) return;
        SignalWorld world = SignalWorld.of(level);
        Start from = STARTS.get(player.getUUID());
        if (from != null && (from.level != level || from.color != color)) from = null;
        BlockState state = level.getBlockState(pos);
        int side = state.getBlock() instanceof Knotted k ? k.side(state, pos, hit.getLocation()) : SignalGraph.IN;
        if (from == null) {
            if (player.isSecondaryUseActive() && world.knot(pos) != null) {
                LogicNet.open(player, pos);
                return;
            }
            SignalWorld.Knot knot = world.make(pos);
            if (knot == null) return;
            grip(knot, state, color, hit);
            HANDS.put(player.getUUID(), knot.knobs[color]);
            // Nothing is tied yet: it only stays if the other end gets somewhere
            STARTS.put(player.getUUID(), new Start(level, pos, side, color));
            LogicNet.hold(player, pos, color, end(state, knot, side, color));
            player.displayClientMessage(Txt.of("cable.start", "Now click the other end, up to %s blocks away", LONGEST), true);
            world.tidy(knot);
            return;
        }
        if (from.pos.equals(pos) && from.side == side) {
            drop(player);
            return;
        }
        if (!from.pos.closerThan(pos, LONGEST + 0.5) && !posts(level, from.pos, pos)) {
            player.displayClientMessage(Txt.of("cable.too_far", "Too far: a cable reaches %s blocks", LONGEST), true);
            return;
        }
        SignalWorld.Knot a = Chunks.there(level, from.pos) ? world.make(from.pos) : null, b = world.make(pos);
        if (a == null || b == null) {
            if (a != null) world.tidy(a);
            if (b != null) world.tidy(b);
            drop(player);
            return;
        }
        boolean there = world.graph().linked(color, a.node.id, from.side, b.node.id, side);
        if (a.knobs[color] == 0) a.knobs[color] = HANDS.getOrDefault(player.getUUID(), 0);
        grip(b, state, color, hit);
        SignalWorld.Done done = world.toggle(color, a, from.side, b, side);
        if (there) {
            ItemStack back = new ItemStack(LogicContent.cable(color));
            if (done == SignalWorld.Done.TAKEN && !player.hasInfiniteMaterials() && !player.getInventory().add(back)) player.drop(back, false);
            player.displayClientMessage(Txt.of("cable.off", "Cable taken off"), true);
        } else {
            stack.consume(1, player);
            Step.CABLE.to(player);
            player.displayClientMessage(b.kind == KnotKind.TIE || a.kind == KnotKind.TIE
                    ? Txt.of("cable.tied_set", "Tied. Sneak and click with the cable to set what it does") : Txt.of("cable.tied", "Tied"), true);
        }
        level.playSound(null, pos, there ? SoundEvents.LEASH_KNOT_BREAK : SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.7f, 1.1f);
        letGo(player);
    }

    /** The spot each player took hold of with the end that is in their hand. */
    private static final Map<UUID, Integer> HANDS = new HashMap<>();

    /** Cables of one colour all end at the spot that was clicked first. */
    private static void grip(SignalWorld.Knot k, BlockState state, int color, BlockHitResult hit) {
        if (state.getBlock() instanceof Knotted || k.knobs[color] != 0) return;
        Vec3 at = hit.getLocation();
        // The other colour beside it, not in the same place
        int shift = k.knobs[1 - color] != 0 && Math.abs(near(k.knobs[1 - color], k.pos, at)) < 3 ? 3 : 0;
        boolean alongX = hit.getDirection().getStepX() == 0;
        k.knobs[color] = knob((int) Math.round((at.x - k.pos.getX()) * 16) + (alongX ? shift : 0), (int) Math.round((at.y - k.pos.getY()) * 16),
                (int) Math.round((at.z - k.pos.getZ()) * 16) + (alongX ? 0 : shift));
    }

    private static double near(int knob, BlockPos pos, Vec3 at) {
        int[] p = place(knob);
        return Math.sqrt(at.distanceToSqr(pos.getX() + p[0] / 16.0, pos.getY() + p[1] / 16.0, pos.getZ() + p[2] / 16.0)) * 16;
    }

    /** Where a cable of a colour ends at a block: a stud, or the spot that was clicked. */
    static int end(BlockState state, SignalWorld.Knot k, int side, int color) {
        if (!(state.getBlock() instanceof Knotted b)) return k.knobs[color] != 0 ? k.knobs[color] : knob(8, 8, 8);
        int[] p = b.stud(state, side, color);
        return knob(p[0], p[1], p[2]);
    }

    /** A spot in pixels from a block's corner as one number, which is never 0. */
    static int knob(int x, int y, int z) {
        return 1 << 24 | Mth.clamp(x + 128, 0, 255) << 16 | Mth.clamp(y + 128, 0, 255) << 8 | Mth.clamp(z + 128, 0, 255);
    }

    /** {x, y, z} in pixels. */
    public static int[] place(int knob) {
        return new int[] {(knob >> 16 & 255) - 128, (knob >> 8 & 255) - 128, (knob & 255) - 128};
    }

    /** The same spot on a block that was turned with the plan it is in. */
    static int turned(int knob, UnaryOperator<BlockPos> turn) {
        int[] p = place(knob);
        BlockPos t = turn.apply(new BlockPos(p[0] - 8, p[1], p[2] - 8));
        return knob(t.getX() + 8, t.getY(), t.getZ() + 8);
    }

    /** Whether both are power poles that are near enough for a wire. */
    static boolean posts(Level level, BlockPos a, BlockPos b) {
        BlockState sa = Chunks.state(level, a), sb = Chunks.state(level, b);
        return sa != null && sb != null && sa.getBlock() instanceof PostBlock x && sb.getBlock() instanceof PostBlock y
                && a.closerThan(b, Math.min(x.kind.reach, y.kind.reach) + 0.5);
    }

    /** Lets go of the end in hand, if there is one. */
    static void drop(ServerPlayer player) {
        if (!STARTS.containsKey(player.getUUID())) return;
        player.displayClientMessage(Txt.of("cable.dropped", "Let go of the cable"), true);
        letGo(player);
    }

    private static void letGo(ServerPlayer player) {
        STARTS.remove(player.getUUID());
        HANDS.remove(player.getUUID());
        LogicNet.hold(player, null, 0, 0);
    }

    /** Now and then: lets go for players who walked off, changed hands or left. */
    static void tick(MinecraftServer server) {
        if (STARTS.isEmpty() || server.getTickCount() % 10 != 0) return;
        for (UUID id : List.copyOf(STARTS.keySet())) {
            Start s = STARTS.get(id);
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                STARTS.remove(id);
                HANDS.remove(id);
                continue;
            }
            boolean holds = p.getMainHandItem().getItem() instanceof CableItem a && a.color == s.color || p.getOffhandItem().getItem() instanceof CableItem b && b.color == s.color;
            if (!holds || p.level() != s.level || !p.blockPosition().closerThan(s.pos, 2 * LONGEST + 8)) letGo(p);
        }
    }

    /** The block is gone: its cables drop, one item each. */
    static void fall(ServerLevel level, BlockPos pos) {
        SignalWorld world = SignalWorld.of(level);
        SignalWorld.Knot k = world.knot(pos);
        if (k == null) return;
        pop(level, pos, world.remove(k));
    }

    static void pop(ServerLevel level, BlockPos pos, int[] n) {
        for (int c = 0; c < n.length; c++) if (n[c] > 0) Block.popResource(level, pos, new ItemStack(LogicContent.cable(c), Math.min(64, n[c])));
    }

    private Cables() {}
}
