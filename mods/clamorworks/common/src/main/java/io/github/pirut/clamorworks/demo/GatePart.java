package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.logistics.GateBlockEntity;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/**
 * Two Echo Gates that lead to each other, and between them a ring of netherite belt with a tunnel of ten blocks: one bulk arm loads it from a barrel,
 * one takes everything off again, and two more bring it back over a belt behind. To show that the gates work, a pig in a boat goes from the left one
 * to the right one with a cow on a lead, as soon as there is power for it.
 *
 * <p>The other kind, {@code gates_nether}, is a test and not among the parts of {@code demo all}: its second gate is down in the Nether, walled up on one
 * side, and the three set out when the land there has been unloaded again.
 */
final class GatePart extends Part {
    /** Ticks after which they go even if the land down there is still loaded, and ticks they get to sit and be led again: all may have to be made first. */
    private static final int PATIENCE = 1200, SETTLE = 1200;

    /** Ingots in the first barrel. When more than that have left it, some have been round. */
    private static final int STOCK = 360;

    private final boolean nether;
    private BlockPos left, right, full, empty;
    private ServerLevel far;
    private List<BlockPos> behind = List.of();
    private UUID boat, pig, cow;

    private int ticks, over = -1, together = -1;
    /** Items that have left the first barrel, and how many were in it last. */
    private int moved, had;
    private boolean unloaded, waited, asked, seated, led, behindSeen, sideways, nothingForNothing;
    /** Everything the gate has said, once each. */
    private final Set<String> said = new LinkedHashSet<>();
    private String last = "not_yet";

    GatePart(Site site, boolean nether) {
        super(site);
        this.nether = nether;
    }

    @Override
    public String id() {
        return nether ? "gates_nether" : "gates";
    }

    @Override
    protected void build() {
        if (nether) below();
        else beside();
    }

    private void beside() {
        floor(-26, 26, -2, 30, 9);
        far = level;
        left = put(-22, 0, 14, "echo_gate", BACK);
        right = put(22, 0, 14, "echo_gate", BACK);
        gate(level, right).setUp("Right", DyeColor.ORANGE, null);
        gate(level, left).setUp("Left", DyeColor.CYAN, gate(level, right));

        belt("netherite", true, -8, 6, 9, 6, 9, 12, -8, 12, -8, 6);
        dive("netherite", -5, 6, 6, 6, RIGHT);
        int from = belts.size();
        belt("netherite", false, -5, 16, 5, 16);
        behind = List.copyOf(belts.subList(from, belts.size()));
        full = box(5, 14);
        empty = box(-5, 14);
        stock(full, Items.GOLD_INGOT, STOCK);
        arm("bulk_arm", 5, 13, BACK);
        arm("bulk_arm", -5, 13, AHEAD);
        arm("bulk_arm", -5, 15, AHEAD);
        arm("bulk_arm", 5, 15, BACK);

        powerhouse("steam_1", -3, 21);
        powerhouse("steam_2", -17, 21);
        pylon(6, 22);
        pylon(-8, 22);
        pylon(0, 14);
        pylon(-16, 14);
        pylon(16, 14);
        travellers(left);
    }

    private void below() {
        floor(-6, 6, -2, 14, 9);
        left = put(0, 0, 6, "echo_gate", BACK);
        far = level.getServer().getLevel(Level.NETHER);
        if (far == null) throw new IllegalStateException("this game has no Nether");
        // A hall of its own, wherever that is down there
        right = new BlockPos(left.getX() / 8, 70, left.getZ() / 8);
        for (BlockPos p : BlockPos.betweenClosed(right.offset(-5, -1, -5), right.offset(5, 7, 5))) {
            boolean wall = p.getY() == right.getY() - 1 || p.getY() == right.getY() + 7 || Math.abs(p.getX() - right.getX()) == 5 || Math.abs(p.getZ() - right.getZ()) == 5;
            far.setBlock(p, (wall ? Blocks.POLISHED_BLACKSTONE_BRICKS : Blocks.AIR).defaultBlockState(), QUIET);
        }
        BlockState ring = block("echo_gate").defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        far.setBlock(right, ring, Block.UPDATE_ALL);
        // So low before its front that the boat would fit, but not who sits in it
        for (int x = 1; x <= 3; x++) for (int z = -1; z <= 1; z++) far.setBlock(right.offset(x, 1, z), Blocks.BLACKSTONE.defaultBlockState(), Block.UPDATE_ALL);
        // Full, as if it had stood there for a while
        CompoundTag tag = new CompoundTag();
        tag.putDouble("stored", GateBlockEntity.HOLDS);
        load(left, tag);
        gate(far, right).setUp("Below", DyeColor.ORANGE, null);
        gate(level, left).setUp("Above", DyeColor.CYAN, gate(far, right));
        travellers(left);
    }

    private static GateBlockEntity gate(ServerLevel level, BlockPos p) {
        if (Chunks.entity(level, p) instanceof GateBlockEntity g) return g;
        throw new IllegalStateException("no gate at " + p);
    }

    /** On the platform behind the ring, all set. */
    private void travellers(BlockPos gate) {
        Direction back = gate(level, gate).front().getOpposite();
        Vec3 at = Vec3.atBottomCenterOf(gate).add(back.getStepX() * 1.6, 0.3, back.getStepZ() * 1.6);
        Entity b = EntityType.BOAT.create(level);
        Mob p = EntityType.PIG.create(level), c = EntityType.COW.create(level);
        if (b == null || p == null || c == null) throw new IllegalStateException("nobody to send");
        // The cow beside the boat: whatever touches one with a free seat is taken in, and then drops its lead
        Direction aside = back.getClockWise();
        for (Entity e : new Entity[] {b, p, c}) {
            double off = e == c ? 1.6 : 0;
            e.moveTo(at.x + aside.getStepX() * off, at.y, at.z + aside.getStepZ() * off, back.getOpposite().toYRot(), 0);
            if (e instanceof Mob m) {
                m.setNoAi(true);
                m.setPersistenceRequired();
            }
            level.addFreshEntity(e);
        }
        p.startRiding(b, true);
        c.setLeashedTo(p, true);
        boat = b.getUUID();
        pig = p.getUUID();
        cow = c.getUUID();
    }

    @Override
    protected void watch() {
        ticks++;
        if (!nether && !there()) return;
        if (!nether) {
            int now = count(full, null);
            moved += Math.max(0, had - now);
            had = now;
            behindSeen = behindSeen || beltItems(level, behind)[1] > 0;
        }
        if (over < 0) go();
        else if (++over <= SETTLE && !(seated && led && (!nether || nothingForNothing))) arrived();
    }

    private void go() {
        if (nether && !unloaded) {
            unloaded = !Chunks.there(far, right);
            if (!unloaded && ticks < PATIENCE) return;
        }
        Entity b = level.getEntity(boat);
        if (b == null || ticks < 20 || ticks % 5 != 0) return;
        Component why = gate(level, left).send(b, 1);
        if (why == null) {
            over = 0;
            last = "over";
            return;
        }
        if (why == GateBlockEntity.WAIT) waited = true;
        else asked = true;
        last = why.getString().replace(' ', '_');
        said.add(last);
    }

    private void arrived() {
        Entity b = far.getEntity(boat), p = far.getEntity(pig);
        if (b == null || p == null || b.distanceToSqr(Vec3.atBottomCenterOf(right)) > 36) return;
        seated |= p.getVehicle() == b;
        led |= far.getEntity(cow) instanceof Mob c && c.getLeashHolder() == p;
        if (seated && led && together < 0) together = over;
        if (!nether) return;
        GateBlockEntity g = gate(far, right);
        // Put down behind it, where there is room
        sideways |= (b.getX() - right.getX() - 0.5) * g.front().getStepX() < 0;
        // This one's battery is empty, and it must not take anybody back for nothing
        if (seated && led && !nothingForNothing) nothingForNothing = g.send(b, 1) != null && far.getEntity(boat) == b;
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        f.put("travellers", last).put("said", said.isEmpty() ? "nothing" : String.join("|", said)).put("together_after", together).put("seated", seated).put("led", led).need("over", over >= 0).need("seated", seated).need("led", led);
        if (nether) {
            f.put("stands_there", String.valueOf(Chunks.state(far, right)).replace(' ', '_')).put("land_was_unloaded", unloaded).put("waited", waited).need("unloaded", unloaded).need("waited_for_land", waited).need("where_there_is_room", sideways)
                    .need("nothing_for_nothing", nothingForNothing);
        } else {
            f.put("battery", there() ? (int) gate(level, left).charge() : -1).put("barrel", count(full, null)).put("barrel_2", count(empty, null)).put("moved", moved)
                    .need("asked_for_power_first", asked).need("goods_go_round", behindSeen && moved > STOCK);
        }
    }
}
