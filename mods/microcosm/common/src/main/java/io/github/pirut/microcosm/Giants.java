package io.github.pirut.microcosm;

import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.net.GiantsPayload;
import io.github.pirut.microcosm.net.GiantsPayload.Giant;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The normal world seen from the micro-world: the players, mobs and things round the spot a small player stands on
 * are sent to that player, whose game draws them 128 times their size (see {@code client.GiantsClient}). The normal
 * world there is kept loaded and running while someone small is on it. Server thread.
 */
public final class Giants {
    private Giants() {}

    /** How far from the player's spot, in normal blocks, things are sent: about what can be seen from down there. */
    private static final double REACH = 10, REACH_UP = 12;
    /** Ticks between lists, and between repeats of what one thing looks like. */
    private static final int EVERY = 2, LOOKS_EVERY = 100;
    /** New looks in one list: they are the bulk of it. */
    private static final int LOOKS_AT_ONCE = 12;
    /** Keeps the normal world's chunks about a small player loaded and running. Renewed every second. */
    private static final TicketType<UUID> TICKET = TicketType.create("microcosm_giants", Comparator.<UUID>naturalOrder(), 60);

    /** How a list reaches a player's game: set by the loader. */
    public static BiConsumer<ServerPlayer, GiantsPayload> sender = (player, payload) -> {};

    /** What holds the cubes about a small player's spot: one per player. */
    private record Hold(UUID player) {}

    /** Per small player: the things whose looks they have been sent. */
    private static final Map<UUID, IntOpenHashSet> KNOWN = new HashMap<>();

    /** How far, in normal blocks, a full-size player is told of small ones: they are specks well before that. */
    private static final double SPECK_REACH = 24;
    /** Full-size players who were last sent a list with someone on it, so they are sent the empty one that ends it. */
    private static final java.util.Set<UUID> WATCHING = new java.util.HashSet<>();

    /** The other way: tells each full-size player of the small players near them, to be drawn 128 times smaller. */
    private static void specks(MinecraftServer server, ServerLevel level) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        List<ServerPlayer> small = new ArrayList<>();
        for (ServerPlayer player : players) if (player.level() == level && MicroSpace.inZone(player.getX(), player.getZ()) && !player.isSpectator()) small.add(player);
        if (small.isEmpty() && WATCHING.isEmpty()) return;
        for (ServerPlayer player : players) {
            if (player.tickCount % EVERY != 0 || player.level() != level || MicroSpace.inZone(player.getX(), player.getZ())) continue;
            List<Giant> specks = new ArrayList<>();
            for (ServerPlayer other : small) {
                io.github.pirut.microcosm.gen.MicroGenerator generator = Microcosm.generator(level);
                Slots.Slot slot = generator == null ? null : generator.slots().atReal(other.getBlockX(), other.getBlockZ());
                if (slot == null) continue;
                // Where they are in the normal world: a speck is told of in the normal world's own places.
                double x = slot.toNormalX(other.getX()), y = slot.toNormalY(other.getY()), z = slot.toNormalZ(other.getZ());
                if (player.distanceToSqr(x, y, z) > SPECK_REACH * SPECK_REACH) continue;
                specks.add(new Giant(other.getId(), other.getType(), x, y, z, other.getYRot(), other.getXRot(),
                        other.getYHeadRot(), 0, other.getPose().ordinal(), null, other.getUUID(), other.getScoreboardName()));
            }
            // An empty list is sent once, to take the last speck away.
            if (specks.isEmpty()) {
                if (!WATCHING.remove(player.getUUID())) continue;
            } else WATCHING.add(player.getUUID());
            sender.accept(player, new GiantsPayload(true, specks));
        }
        if (WATCHING.size() > players.size()) WATCHING.removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    /** Per small player: the tick they were last brushed aside, so one footfall is one shove. */
    private static final Map<UUID, Integer> BRUSHED = new HashMap<>();

    /**
     * A giant's foot sweeps a grounded player sideways. A drop over an edge still counts as a fall.
     * {@code x}, {@code y}, {@code z} are where the player is in the normal world.
     */
    private static void brush(ServerPlayer player, Entity giant, double x, double y, double z) {
        double dx = giant.getX() - giant.xo, dz = giant.getZ() - giant.zo;
        if (dx * dx + dz * dz < 0.0004) return;
        AABB box = giant.getBoundingBox();
        if (x < box.minX - 0.04 || x > box.maxX + 0.04 || z < box.minZ - 0.04 || z > box.maxZ + 0.04 || y < box.minY - 0.3 || y > box.minY + 0.3) return;
        if (player.getAbilities().flying || player.isSpectator() || Shrinking.onTrip(player)) return;
        boolean gliding = player.isFallFlying() || player.getUseItem().getItem() instanceof SailItem;
        if (!canBrush(player.onGround(), player.fallDistance, gliding, player.tickCount, BRUSHED.get(player.getUUID()))) return;
        BRUSHED.put(player.getUUID(), player.tickCount);
        player.setDeltaMovement(brushMotion(x - giant.getX(), z - giant.getZ(), dx, dz));
        player.hurtMarked = true;
    }

    static boolean canBrush(boolean onGround, float fallDistance, boolean gliding, int tick, Integer last) {
        if (!onGround || fallDistance > 0 || gliding) return false;
        return last == null || tick - last < 0 || tick - last >= 15;
    }

    static Vec3 brushMotion(double ax, double az, double dx, double dz) {
        // Away from the middle of the giant, or along its way if they are right under it.
        double far = Math.sqrt(ax * ax + az * az);
        if (far < 0.02) {
            far = Math.sqrt(dx * dx + dz * dz);
            ax = dx;
            az = dz;
        }
        // 0.52 survives packet rounding and rises 1.84 blocks, leaving room for a one-block step down.
        return new Vec3(ax / far * 2.4, 0.52, az / far * 2.4);
    }

    static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        CubeWorld cubes = Microcosm.generator(level) == null ? null : CubicLevel.of(level);
        ServerCubeWorld world = cubes instanceof ServerCubeWorld held ? held : null;
        if (!KNOWN.isEmpty()) {
            KNOWN.keySet().removeIf(id -> {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                boolean small = world != null && player != null && player.level() == level && MicroSpace.inZone(player.getX(), player.getZ());
                if (!small) {
                    if (world != null) world.release(new Hold(id));
                    BRUSHED.remove(id);
                    if (player != null) sender.accept(player, new GiantsPayload(false, List.of()));
                }
                return !small;
            });
        }
        if (world == null) return;
        specks(server, level);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() != level || !MicroSpace.inZone(player.getX(), player.getZ()) || !Level.OVERWORLD.equals(level.dimension())) continue;
            io.github.pirut.microcosm.gen.MicroGenerator generator = Microcosm.generator(level);
            Slots.Slot slot = generator == null ? null : generator.slots().atReal(player.getBlockX(), player.getBlockZ());
            if (slot == null) continue;
            double x = slot.toNormalX(player.getX()), y = slot.toNormalY(player.getY()), z = slot.toNormalZ(player.getZ());
            boolean arrived = !KNOWN.containsKey(player.getUUID());
            IntOpenHashSet known = KNOWN.computeIfAbsent(player.getUUID(), id -> new IntOpenHashSet());
            if (player.tickCount % 20 == 0 || arrived) {
                BlockPos spot = BlockPos.containing(x, y, z);
                level.getChunkSource().addRegionTicket(TICKET, new ChunkPos(spot), 3, player.getUUID());
                world.keepAround(new Hold(player.getUUID()), spot);
                // The hold alone cannot reload cubes that unloaded while the player shrank.
                world.readyAround(spot);
            }
            if (player.tickCount % EVERY != 0) continue;
            AABB box = new AABB(x - REACH, y - REACH_UP, z - REACH, x + REACH, y + REACH_UP, z + REACH);
            List<Entity> seen = level.getEntities((Entity) null, box, entity -> entity.isAlive() && !entity.isSpectator() && !entity.isInvisible());
            if (seen.size() > GiantsPayload.MOST) {
                seen.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(x, y, z)));
                seen = seen.subList(0, GiantsPayload.MOST);
            }
            List<Giant> giants = new ArrayList<>(seen.size());
            IntOpenHashSet still = new IntOpenHashSet();
            int looks = 0;
            for (Entity entity : seen) {
                int id = entity.getId();
                boolean isPlayer = entity instanceof Player;
                CompoundTag data = null;
                boolean due = !known.contains(id) || (player.tickCount + id * 7) % LOOKS_EVERY == 0;
                if (!isPlayer && due && looks < LOOKS_AT_ONCE) {
                    try {
                        data = entity.saveWithoutId(new CompoundTag());
                        looks++;
                    } catch (RuntimeException failure) {
                        Microcosm.LOGGER.debug("Could not read what {} looks like", entity.getType(), failure);
                    }
                }
                // Looks still owed are sent with a later list.
                if (isPlayer || data != null || known.contains(id)) still.add(id);
                float moving = 0, head = entity.getYRot();
                if (entity instanceof LivingEntity living) {
                    moving = Math.min(1, living.walkAnimation.speed());
                    head = living.getYHeadRot();
                }
                if (entity instanceof LivingEntity) brush(player, entity, x, y, z);
                giants.add(new Giant(id, entity.getType(), entity.getX(), entity.getY(), entity.getZ(), entity.getYRot(), entity.getXRot(), head,
                        moving, entity.getPose().ordinal(), data, isPlayer ? entity.getUUID() : null, isPlayer ? entity.getScoreboardName() : ""));
            }
            boolean nothing = giants.isEmpty() && known.isEmpty() && player.tickCount % 40 != 0;
            known.clear();
            known.addAll(still);
            if (!nothing) sender.accept(player, new GiantsPayload(false, giants));
        }
    }
}
