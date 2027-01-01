package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Plans without drones. With a plan, the book or a marker in either hand, a player who walks by does what is planned within arm's reach,
 * block by block, out of their own pockets. And a click at a ghost with its block in hand puts it where it belongs, turned the right way.
 */
final class HandWork {
    private static final double REACH = 4.8;
    private static final int R = 5;
    /** Steps to all cells within reach, near ones first. */
    private static final int[][] AROUND = around(R);

    static int[][] around(int r) {
        int[][] out = new int[(2 * r + 1) * (2 * r + 1) * (2 * r + 1)][];
        int i = 0;
        for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) out[i++] = new int[] {x, y, z};
        Arrays.sort(out, (a, b) -> Integer.compare(a[0] * a[0] + a[1] * a[1] + a[2] * a[2], b[0] * b[0] + b[1] * b[1] + b[2] * b[2]));
        return out;
    }

    /** Ticks until somebody's hands are free again. */
    private static final Map<ServerPlayer, Integer> BUSY = new WeakHashMap<>();

    /** Set by the client: the state of the ghost at a place, or null. */
    static Function<BlockPos, BlockState> clientGhost = pos -> null;

    static void clear() {
        BUSY.clear();
    }

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) tick(p);
    }

    private static void tick(ServerPlayer p) {
        Ghosts all = Ghosts.of(p.serverLevel());
        if (all.ghosts.isEmpty() && all.marks.isEmpty() || p.isSpectator() || !p.isAlive()) return;
        if ((p.tickCount & 3) == 0 && !all.ghosts.isEmpty()) notice(p, all);
        int busy = BUSY.getOrDefault(p, 0);
        if (busy > 0) {
            BUSY.put(p, busy - 1);
            return;
        }
        if (!p.mayBuild() || p.isSecondaryUseActive() || !PlanTool.is(p.getMainHandItem()) && !PlanTool.is(p.getOffhandItem())) return;
        ServerLevel level = p.serverLevel();
        BlockPos eye = BlockPos.containing(p.getEyePosition());
        for (int[] s : AROUND) {
            BlockPos at = eye.offset(s[0], s[1], s[2]);
            Ghosts.Ghost g = all.ghosts.get(at);
            Ghosts.Mark m = g == null || all.marks.containsKey(at) ? all.marks.get(at) : null;
            if (g == null && m == null || p.getEyePosition().distanceToSqr(Vec3.atCenterOf(at)) > REACH * REACH || !level.mayInteract(p, at)) continue;
            int took = m != null ? mark(p, all, m) : build(p, all, g) ? 2 : 0;
            if (took <= 0) continue;
            BUSY.put(p, took);
            return;
        }
    }

    /** Somebody put the right block where a ghost is, in the usual way: it gets the planned facing and settings. */
    private static void notice(ServerPlayer p, Ghosts all) {
        ServerLevel level = p.serverLevel();
        BlockPos eye = BlockPos.containing(p.getEyePosition());
        for (int[] s : AROUND) {
            BlockPos at = eye.offset(s[0], s[1], s[2]);
            Ghosts.Ghost g = all.ghosts.get(at);
            // What is to be taken down first was there before the plan, and nobody paid for it
            if (g == null || g.tagOnly || all.marks.containsKey(at)) continue;
            BlockState now = level.getBlockState(at);
            if (!now.is(g.state.getBlock())) continue;
            Parts.Cost has = Parts.plain(now) == null ? null : Parts.cost(Parts.plain(now)), wants = Parts.cost(g.state);
            if (has == null || has.count() != wants.count()) continue;
            // A door or a bed can't be turned where it stands: what was built counts
            BlockState turned = Parts.second(now, at) == null ? Parts.turned(now, g.state) : now;
            if (turned != now) level.setBlock(at, turned, Block.UPDATE_ALL);
            if (g.settings != null) Settings.paste(level, at, g.settings, g.turn);
            all.built(g);
        }
    }

    // ------------------------------------------------------------------ one block

    static boolean build(ServerPlayer p, Ghosts all, Ghosts.Ghost g) {
        if (g.site == null || !all.canBuild(g)) return false;
        ItemKey item = g.site.item;
        int n = g.site.count;
        boolean free = p.hasInfiniteMaterials();
        if (!free && count(p, item) < n) return false;
        ServerLevel level = p.serverLevel();
        if (level.getGameTime() < g.refused) return false;
        if (!(g.tagOnly ? Land.mayBreak(level, g.pos, p.getUUID()) : Land.mayPlace(level, g.pos, p.getUUID()))) {
            g.refused = level.getGameTime() + Ghosts.ASK_AGAIN;
            refused(p);
            return false;
        }
        if (all.build(g, p.getUUID()) && !free) take(p, item, n);
        // One that can't be placed must not keep the others from their turn
        return all.ghosts.get(g.pos) != g;
    }

    private static int mark(ServerPlayer p, Ghosts all, Ghosts.Mark m) {
        ServerLevel level = p.serverLevel();
        DroneGrid.Out<ItemKey> out = (item, n) -> give(p, item, n);
        if (!all.holds(m)) {
            all.unmark(m.pos);
            return 0;
        }
        if (level.getGameTime() < m.refused) return 0;
        if (m.to != null) {
            if (m.site == null || !p.hasInfiniteMaterials() && count(p, m.site.item) < m.site.count || !may(p, all, m)) return 0;
            ItemKey item = m.site.item;
            int n = m.site.count;
            if (all.change(m, out, p.getUUID()) && !p.hasInfiniteMaterials()) take(p, item, n);
            return 4;
        }
        if (!BlockWork.canTakeDown(level, m.pos)) {
            all.unmark(m.pos);
            return 0;
        }
        if (!may(p, all, m)) return 0;
        // As long as mining it with a good tool would take, more or less
        float hard = level.getBlockState(m.pos).getDestroySpeed(level, m.pos);
        if (BlockWork.takeDown(level, m.pos, 4096, out, new ItemStack(Items.IRON_PICKAXE))) all.done(m);
        return p.hasInfiniteMaterials() ? 2 : Mth.clamp((int) (hard * 5), 3, 160);
    }

    private static boolean may(ServerPlayer p, Ghosts all, Ghosts.Mark m) {
        if (all.may(m, p.getUUID())) return true;
        m.refused = p.serverLevel().getGameTime() + Ghosts.ASK_AGAIN;
        refused(p);
        return false;
    }

    private static void refused(ServerPlayer p) {
        p.displayClientMessage(Txt.of("plan.not_yours", "You may not build here").withStyle(ChatFormatting.YELLOW), true);
    }

    static int count(ServerPlayer p, ItemKey item) {
        Inventory in = p.getInventory();
        int n = 0;
        for (int i = 0; i < in.getContainerSize(); i++) if (item.matches(in.getItem(i))) n += in.getItem(i).getCount();
        return n;
    }

    private static void take(ServerPlayer p, ItemKey item, int n) {
        Inventory in = p.getInventory();
        for (int i = 0; i < in.getContainerSize() && n > 0; i++) if (item.matches(in.getItem(i))) n -= in.removeItem(i, n).getCount();
    }

    private static void give(ServerPlayer p, ItemKey item, int n) {
        while (n > 0) {
            int k = Math.min(n, item.maxStack());
            n -= k;
            p.getInventory().placeItemBackInInventory(item.stack(k));
        }
    }

    // ------------------------------------------------------------------ clicks

    /** The ghost in a player's line of sight, in front of any solid block; null if there is none. On either side. */
    @Nullable
    private static BlockPos aimed(Player p, Function<BlockPos, BlockState> ghosts) {
        Level level = p.level();
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        BlockPos last = null;
        for (double t = 0; t <= REACH; t += 0.1) {
            BlockPos at = BlockPos.containing(eye.add(look.scale(t)));
            if (at.equals(last)) continue;
            last = at;
            if (ghosts.apply(at) != null) return at;
            if (!level.getBlockState(at).canBeReplaced()) return null;
        }
        return null;
    }

    @Nullable
    private static BlockState serverGhost(ServerLevel level, BlockPos pos) {
        Ghosts.Ghost g = Ghosts.of(level).ghosts.get(pos);
        return g == null || g.tagOnly ? null : g.state;
    }

    /** With a block in hand, at a ghost that has another block behind it. */
    static boolean use(Player p, InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = p.getItemInHand(hand);
        if (!(stack.getItem() instanceof BlockItem) || !p.mayBuild()) return false;
        ServerLevel server = p.level() instanceof ServerLevel s ? s : null;
        Function<BlockPos, BlockState> ghosts = server == null ? clientGhost : pos -> serverGhost(server, pos);
        BlockPos at = aimed(p, ghosts);
        Parts.Cost cost = at == null ? null : Parts.cost(ghosts.apply(at));
        if (cost == null || !cost.item().matches(stack)) return false;
        if (p instanceof ServerPlayer player) click(player, at);
        return true;
    }

    /** The same with nothing behind it. */
    static boolean use(ServerPlayer p, InteractionHand hand, ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem) || !p.mayBuild() || Ghosts.of(p.serverLevel()).ghosts.isEmpty()) return false;
        BlockPos at = aimed(p, pos -> serverGhost(p.serverLevel(), pos));
        Parts.Cost cost = at == null ? null : Parts.cost(serverGhost(p.serverLevel(), at));
        if (cost == null || !cost.item().matches(stack)) return false;
        click(p, at);
        return true;
    }

    private static void click(ServerPlayer p, BlockPos at) {
        Ghosts all = Ghosts.of(p.serverLevel());
        Ghosts.Ghost g = all.ghosts.get(at);
        if (g != null && p.serverLevel().mayInteract(p, at) && build(p, all, g)) p.swing(InteractionHand.MAIN_HAND, true);
    }

    private HandWork() {}
}
