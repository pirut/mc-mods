package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.Map;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Putting tags on chests and using them: click a chest with a tag to stick it on, click the plate to change what it asks for, and click
 * the plate with an empty hand while sneaking to take it off. Runs on both sides; only the server changes anything.
 */
public final class TagUse {
    private static final Role[] ROLES = Role.values();

    /** Set by the client: the code ({@link #code}) of the tag on a block, or 0. */
    public static ToIntFunction<BlockPos> client = pos -> 0;

    /** Role and side as one number above 0. */
    public static int code(Role role, Direction face) {
        return 1 + role.ordinal() + face.get3DDataValue() * 8;
    }

    public static Role role(int code) {
        return ROLES[Math.min(ROLES.length - 1, code - 1 & 7)];
    }

    public static Direction face(int code) {
        return Direction.from3DDataValue(code - 1 >> 3);
    }

    /** The code of the tag on a block or on the other half of its double chest, on either side; 0 for none. */
    public static int at(Level level, BlockPos pos) {
        if (level instanceof ServerLevel s) {
            DroneLevel.Tagged t = DroneLevel.of(s).tagged(pos);
            return t == null ? 0 : code(t.role, t.face);
        }
        int code = client.applyAsInt(pos);
        if (code != 0) return code;
        BlockPos other = Boxes.otherHalf(level, pos);
        return other == null ? 0 : client.applyAsInt(other);
    }

    static boolean use(Player player, InteractionHand hand, BlockHitResult hit) {
        Level level = player.level();
        BlockPos pos = BigBlock.resolve(level, hit.getBlockPos());
        ItemStack stack = player.getItemInHand(hand);
        int had = at(level, pos);
        if (stack.getItem() instanceof TagItem tag) {
            if (Boxes.at(level, pos) == null) return false;
            if (player instanceof ServerPlayer p) {
                if (had != 0 && role(had) == tag.role) open(p, pos);
                else stick(p, pos, hit.getDirection(), tag.role, stack, had);
            }
            return true;
        }
        if (had == 0 || hand != InteractionHand.MAIN_HAND) return false;
        if (stack.is(DroneContent.RADIO.get())) {
            if (player instanceof ServerPlayer p) open(p, pos);
            return true;
        }
        if (!onPlate(hit, face(had))) return false;
        if (player.isSecondaryUseActive()) {
            if (!stack.isEmpty()) return false;
            if (player instanceof ServerPlayer p) takeOff(p, pos);
            return true;
        }
        if (player instanceof ServerPlayer p) open(p, pos);
        return true;
    }

    /** The middle half of the side the tag is on, a bit generously. */
    private static boolean onPlate(BlockHitResult hit, Direction face) {
        if (hit.getDirection() != face) return false;
        Vec3 at = hit.getLocation().subtract(Vec3.atLowerCornerOf(hit.getBlockPos()));
        double lo = 3.5 / 16, hi = 12.5 / 16;
        return (face.getAxis() == Direction.Axis.X || at.x > lo && at.x < hi) && (face.getAxis() == Direction.Axis.Y || at.y > lo && at.y < hi)
                && (face.getAxis() == Direction.Axis.Z || at.z > lo && at.z < hi);
    }

    private static boolean may(ServerPlayer p, BlockPos pos) {
        return p.mayBuild() && p.serverLevel().mayInteract(p, pos);
    }

    private static void stick(ServerPlayer p, BlockPos pos, Direction face, Role role, ItemStack stack, int had) {
        if (!may(p, pos)) return;
        ServerLevel level = p.serverLevel();
        if (had != 0) takeOff(p, pos);
        DroneLevel drones = DroneLevel.of(level);
        drones.tag(pos, face, role);
        stack.consume(1, p);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8f, 1);
        if (role.wants()) open(p, pos);
        else p.displayClientMessage(drones.covers(pos) ? what(role) : Txt.of("drone.no_tower", "No Drone Tower reaches this chest yet").withStyle(ChatFormatting.YELLOW), true);
    }

    private static void takeOff(ServerPlayer p, BlockPos pos) {
        if (!may(p, pos)) return;
        ServerLevel level = p.serverLevel();
        DroneLevel drones = DroneLevel.of(level);
        DroneLevel.Tagged t = drones.tagged(pos);
        if (t == null || !drones.untag(t.pos)) return;
        if (!p.hasInfiniteMaterials()) p.getInventory().placeItemBackInInventory(new ItemStack(DroneContent.tag(t.role)));
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.8f, 1);
    }

    private static void open(ServerPlayer p, BlockPos at) {
        if (!may(p, at)) return;
        DroneLevel drones = DroneLevel.of(p.serverLevel());
        DroneLevel.Tagged t = drones.tagged(at);
        if (t == null) return;
        WishKind kind = WishKind.of(t.role);
        p.openMenu(new SimpleMenuProvider((id, inventory, player) -> new WishMenu(kind, id, inventory, t.wishes, null,
                q -> drones.tagged(t.pos) == t && q.distanceToSqr(t.pos.getX() + 0.5, t.pos.getY() + 0.5, t.pos.getZ() + 0.5) < 64), kind.title()));
    }

    // ------------------------------------------------------------------ in words

    /** What a tag is for, in one line. */
    public static MutableComponent what(Role role) {
        return switch (role) {
            case SUPPLY -> Txt.of("tag.supply", "Supply: drones take things from here");
            case REQUEST -> Txt.of("tag.request", "Request: drones keep what you choose in here");
            case STORE -> Txt.of("tag.store", "Store: drones bring leftovers here and take them out again");
            case BUFFER -> Txt.of("tag.buffer", "Buffer: kept stocked for players and builder drones");
            case PLAYER -> Txt.of("tag.player", "Drones come to you");
        };
    }

    /** The line under a tagged block's name, on either side; null if it has no tag. */
    @Nullable
    public static MutableComponent what(Level level, BlockPos pos) {
        int code = at(level, pos);
        return code == 0 ? null : what(role(code));
    }

    /** How the tag on a block is doing; null if it has none. */
    @Nullable
    public static Component now(ServerLevel level, BlockPos pos) {
        DroneLevel drones = DroneLevel.of(level);
        DroneLevel.Tagged t = drones.tagged(pos);
        if (t == null) return null;
        Net<ItemKey> net = drones.net(t.pos);
        if (net == null) return Txt.of("drone.no_tower", "No Drone Tower reaches this chest yet").withStyle(ChatFormatting.YELLOW);
        if (!t.role.wants()) {
            return t.wishes.on() && t.role == Role.SUPPLY ? Txt.of("tag.now.emptied", "Being emptied into Store chests")
                    : Txt.of("tag.now.net", "%s towers, %s tagged chests", net.towers().size(), net.spots());
        }
        Map<ItemKey, Integer> wants = t.wishes.map();
        if (wants.isEmpty()) return Txt.of("tag.now.choose", "Click the plate to choose what to ask for").withStyle(ChatFormatting.YELLOW);
        for (Map.Entry<ItemKey, Integer> e : wants.entrySet()) {
            int have = t.spot.have(e.getKey()), coming = t.spot.coming(e.getKey());
            if (have >= e.getValue()) continue;
            Component name = e.getKey().stack(1).getHoverName();
            return coming > 0 ? Txt.of("tag.now.coming", "%s: %s of %s, %s on the way", name, have, e.getValue(), coming)
                    : Txt.of("tag.now.missing", "%s: %s of %s", name, have, e.getValue()).withStyle(ChatFormatting.YELLOW);
        }
        return Txt.of("tag.now.full", "Has all it asks for");
    }

    private TagUse() {}
}
