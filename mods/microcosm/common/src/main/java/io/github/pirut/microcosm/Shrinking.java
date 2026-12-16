package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.MicroGenerator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shrinking and growing, run on the server one tick at a time. A player shrinks where they stand, from full size to
 * 1/128 of it, and is then small in the same place: the small world of the blocks round them is under their feet (see
 * {@link InPlace}). Growing is the same backwards. Nobody is moved anywhere.
 */
public final class Shrinking {
    /** Ticks a change of size takes. */
    private static final int LENGTH = 160;
    /** Ticks a player stands small where they are before they go into the small world, and after they come out of it. */
    private static final int DWELL = 8, DWELL_OUT = 40;
    /** A tag on players in the middle of a change, so one cut short (a log-out, a crash) is put right when they are back. */
    private static final String TAG = "microcosm.trip";
    /** The modifier that holds a player still while they change size. */
    public static final ResourceLocation HOLD = Microcosm.id("trip_hold");
    private static final ResourceLocation SOFT_FALL = Microcosm.id("micro_fall"), SIZE = Microcosm.id("small");

    private static final class Trip {
        final boolean shrinking;
        int tick;
        /** For one growing with no room where they stand: where they began and where they are eased to, with room; else null. */
        @Nullable Vec3 from, to;
        Trip(boolean shrinking) { this.shrinking = shrinking; }
    }

    private static final Map<UUID, Trip> TRIPS = new HashMap<>();

    private Shrinking() {}

    /** Whether a level has a small world on its blocks. */
    private static boolean hasSmallWorld(ServerLevel level) {
        return Level.OVERWORLD.equals(level.dimension()) && Microcosm.generator(level) != null;
    }

    /** Whether something is small: at or near the size of the small world. */
    public static boolean small(net.minecraft.world.entity.LivingEntity entity) { return entity.getScale() <= InPlace.WALKS; }

    /**
     * Whether a player is in the small world itself: among its real blocks in the hidden zone, at their own size. That
     * is where a shrunken player lives; they are {@link #small} in the normal world only while they change size.
     */
    public static boolean inside(net.minecraft.world.entity.Entity entity) {
        return MicroSpace.inZone(entity.getX(), entity.getZ()) && Level.OVERWORLD.equals(entity.level().dimension());
    }

    /** What keeps the cubes a shrinking player is bound for loaded while they shrink. */
    private record Bound(UUID player) {}

    private static @Nullable io.github.pirut.chunks3.ServerCubeWorld cubes(ServerLevel level) {
        return io.github.pirut.chunks3.CubicLevel.of(level) instanceof io.github.pirut.chunks3.ServerCubeWorld world ? world : null;
    }

    /** Starts a player shrinking, or growing if they are small. False, with a message to the player, when it cannot start. */
    public static boolean start(ServerPlayer player) { return start(player, false); }

    /**
     * @param must for a small player who cannot stay small (no small world where they are): they grow whether there is
     *             room or not, as nothing else can be done for them
     */
    private static boolean start(ServerPlayer player, boolean must) {
        if (TRIPS.containsKey(player.getUUID()) || !player.isAlive()) return false;
        ServerLevel level = player.serverLevel();
        boolean inside = inside(player), shrinking = !inside && !small(player);
        if (shrinking && !hasSmallWorld(level)) return refuse(player, "microcosm.ray.needs_cubic");
        if (shrinking && !MicroSpace.covers(player.getBlockX(), player.getBlockY(), player.getBlockZ())) return refuse(player, "microcosm.ray.out_of_reach");
        if (!must && (player.isPassenger() || player.isSleeping())) return refuse(player, "microcosm.ray.busy");
        MicroGenerator generator = Microcosm.generator(level);
        Trip trip = new Trip(shrinking);
        if (shrinking) {
            // The small world of this piece of the normal world has a place of its own, given out now if it had none.
            Slots.Slot slot = generator == null ? null : generator.slots().give(player.getBlockX(), player.getBlockY(), player.getBlockZ());
            if (slot == null) return refuse(player, "microcosm.ray.no_space");
            // Made ready while they shrink, so it is there when they are small.
            io.github.pirut.chunks3.ServerCubeWorld world = cubes(level);
            if (world != null) world.keepAround(new Bound(player.getUUID()), net.minecraft.core.BlockPos.containing(slot.toRealX(player.getX()), slot.toRealY(player.getY()), slot.toRealZ(player.getZ())));
        } else {
            // Where they are in the normal world: there they grow.
            Vec3 at = player.position();
            if (inside) {
                Slots.Slot slot = generator == null ? null : generator.slots().atReal(player.getBlockX(), player.getBlockZ());
                if (slot == null) return refuse(player, "microcosm.ray.out_of_reach");
                at = new Vec3(slot.toNormalX(player.getX()), slot.toNormalY(player.getY()), slot.toNormalZ(player.getZ()));
            }
            // Full size again takes a space 0.6 of a block wide and 1.8 high: beside a wall the nearest spot with room, a step away.
            Vec3 room = room(level, at);
            if (room == null && !must) return refuse(player, SmallBlocks.NO_ROOM);
            if (inside) {
                // Out of the small world, small where they stood in it: the same place, seen from the normal world.
                player.stopRiding();
                size(player, InPlace.SMALL);
                tellSize(player);
                player.teleportTo(level, at.x, at.y, at.z, player.getYRot(), player.getXRot());
                player.setDeltaMovement(Vec3.ZERO);
                trip.tick = -DWELL_OUT;
            }
            if (room != null && room.distanceToSqr(at) > 1.0E-6) {
                trip.from = at;
                trip.to = room;
            }
        }
        TRIPS.put(player.getUUID(), trip);
        player.addTag(TAG);
        hold(player, true);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, shrinking ? 1.6F : 0.7F);
        return true;
    }

    /** How far to each side, in blocks, room to grow is looked for, and in what steps. */
    private static final double ROOM_REACH = 1.0, ROOM_STEP = 0.125;

    /**
     * Where a small player has room to be full size: where they stand if nothing is in the way, else the nearest spot
     * within a block that is free, at their own height or on the next block up. Null where there is none (under a low
     * roof, in a gap one block high): growing there would leave them stuck in the blocks round them.
     */
    private static @Nullable Vec3 room(ServerLevel level, Vec3 at) {
        double half = 0.3, height = 1.8;
        Vec3 best = null;
        double nearest = Double.MAX_VALUE;
        int steps = (int) Math.round(ROOM_REACH / ROOM_STEP);
        double[] heights = {at.y, Math.floor(at.y) + 1};
        try {
            for (double y : heights) {
                for (int i = -steps; i <= steps; i++) for (int j = -steps; j <= steps; j++) {
                    double x = at.x + i * ROOM_STEP, z = at.z + j * ROOM_STEP, far = (i * i + j * j) * ROOM_STEP * ROOM_STEP + (y - at.y) * (y - at.y) * 4;
                    if (far >= nearest) continue;
                    // A hair off the floor and the walls, as the game itself stands a player.
                    AABB box = new AABB(x - half, y, z - half, x + half, y + height, z + half).deflate(1.0E-5);
                    if (!level.noCollision(box)) continue;
                    nearest = far;
                    best = new Vec3(x, y, z);
                }
                if (best != null) return best;
            }
        } catch (RuntimeException failure) {
            // The world could not be asked: they grow where they are.
            return at;
        }
        return null;
    }

    private static boolean refuse(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
        Microcosm.LOGGER.debug("The Shrink Ray did nothing for {}: {}", player.getScoreboardName(), key);
        return false;
    }

    /** Run once a server tick: moves every change of size on, and keeps small players small in all they do. */
    public static void tick(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        MicroGenerator generator = Microcosm.generator(overworld);
        if (generator != null) TinyWorld.tick(server, overworld, generator);
        // Blocks of the normal world that changed: the small world of real blocks made from them is made again.
        if (generator != null && cubes(overworld) instanceof io.github.pirut.chunks3.ServerCubeWorld world) generator.tick(world);
        if (generator != null) SmallMobs.tick(server, overworld, generator.terrain());
        Giants.tick(server);
        for (Iterator<Map.Entry<UUID, Trip>> it = TRIPS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Trip> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Trip trip = entry.getValue();
            if (player == null || !player.isAlive()) {
                // Dead on the way: the last loop below makes them their own size again.
                io.github.pirut.chunks3.ServerCubeWorld world = cubes(overworld);
                if (world != null) world.release(new Bound(entry.getKey()));
                it.remove();
                continue;
            }
            if (advance(player, trip)) {
                finish(player, trip.shrinking);
                it.remove();
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (TRIPS.containsKey(player.getUUID())) continue;
            // Dead while small or changing size: they come back at their own size, not as a speck at their bed.
            // (The game hands a dead player's size on to the one that takes their place.)
            if (!player.isAlive()) {
                if (player.getScale() < 0.999F || player.getTags().contains(TAG)) {
                    size(player, 1);
                    hold(player, false);
                    player.removeTag(TAG);
                }
            }
            // A change cut short: back to full size, wherever it stopped.
            else if (player.getTags().contains(TAG)) finish(player, false);
            else if (generator != null && player.tickCount % 10 == 0 && inside(player) && player.level() == overworld) cross(player, overworld, generator);
            // Small somewhere with no small world (through a portal, say): they grow back.
            else if (player.tickCount % 20 == 0 && small(player) && !hasSmallWorld(player.serverLevel()) && !player.isSpectator()) start(player, true);
            // What makes a small player move as a small thing is not kept over a log-out: put back here.
            else if (player.tickCount % 20 == 0 && player.getScale() < 0.999F) size(player, player.getScale());
        }
    }

    /** One tick of a change of size; true once it is over. */
    private static boolean advance(ServerPlayer player, Trip trip) {
        trip.tick++;
        double from = trip.shrinking ? 1 : InPlace.SMALL, to = trip.shrinking ? InPlace.SMALL : 1;
        double done = Math.clamp(trip.tick / (double) LENGTH, 0.0, 1.0);
        size(player, from * Math.pow(to / from, done));
        if (trip.from != null && trip.to != null) {
            // Eased over to where there is room, in step with the growing: a small step at first, the rest as they fill out.
            double share = done * done * (3 - 2 * done);
            Vec3 now = trip.from.lerp(trip.to, share);
            // Their view is left where they turned it: only the feet are moved.
            player.connection.teleport(now.x, now.y, now.z, player.getYRot(), player.getXRot(),
                    java.util.Set.of(net.minecraft.world.entity.RelativeMovement.X_ROT, net.minecraft.world.entity.RelativeMovement.Y_ROT));
        }
        player.resetFallDistance();
        sparkle(player.serverLevel(), player);
        // Small, a player stands a moment before they are put in the small world: their game shows them the size they are.
        return trip.tick >= LENGTH + (trip.shrinking ? DWELL : 0);
    }

    /** Whether a player is on a trip: walls and the ground do not hurt them while they change size. */
    public static boolean onTrip(net.minecraft.world.entity.Entity entity) {
        return entity.getTags().contains(TAG);
    }

    private static void finish(ServerPlayer player, boolean small) {
        size(player, small ? InPlace.SMALL : 1);
        hold(player, false);
        player.removeTag(TAG);
        if (!small) return;
        // The small ground has come up round their feet: they stand on it.
        ServerLevel level = player.serverLevel();
        MicroGenerator generator = Microcosm.generator(level);
        if (generator == null) return;
        double floor = InPlace.floor(level, generator.terrain(), player.getX(), player.getY(), player.getZ());
        double x = player.getX(), y = Math.max(floor, player.getY()), z = player.getZ();
        // And now into the small world itself: the same place among its real blocks, at their own size.
        Slots.Slot slot = generator.slots().give(net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(y), net.minecraft.util.Mth.floor(z));
        if (slot == null) {
            if (floor > player.getY()) player.teleportTo(level, x, y, z, player.getYRot(), player.getXRot());
            player.resetFallDistance();
            return;
        }
        enter(player, level, slot, x, y, z);
    }

    /** Puts a player in a slot of the small world, at the place that is {@code x, y, z} of the normal world. */
    private static void enter(ServerPlayer player, ServerLevel level, Slots.Slot slot, double x, double y, double z) {
        size(player, 1);
        tellSize(player);
        player.teleportTo(level, slot.toRealX(x), slot.toRealY(y) + 0.01, slot.toRealZ(z), player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        io.github.pirut.chunks3.ServerCubeWorld world = cubes(level);
        if (world != null) world.release(new Bound(player.getUUID()));
        Microcosm.LOGGER.debug("{} is in the small world of {} {} {}, slot {}", player.getScoreboardName(), x, y, z, slot.index());
    }

    /** Tells a player's game their size now, ahead of a move that goes with it: the game would hear of it a tick after the move. */
    private static void tellSize(ServerPlayer player) {
        AttributeInstance scale = player.getAttribute(Attributes.SCALE);
        if (scale != null) player.connection.send(new net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket(player.getId(), List.of(scale)));
    }

    /** How near the side of their sector, in normal blocks, a small player is when the sector beside it is given its slot. */
    private static final int AHEAD = 512;

    /**
     * Keeps the small world unbroken round a player in it: the sectors beside theirs are given slots before they come
     * near (beside their own slot wherever there is room, so they walk on without a break). A player who has all the
     * same come to where their slot ends, or is past the top or bottom of it, is handed over to the slot of where they are.
     */
    private static void cross(ServerPlayer player, ServerLevel level, MicroGenerator generator) {
        Slots slots = generator.slots();
        Slots.Slot slot = slots.atReal(player.getBlockX(), player.getBlockZ());
        if (slot == null) return;
        double x = slot.toNormalX(player.getX()), y = slot.toNormalY(player.getY()), z = slot.toNormalZ(player.getZ());
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            if (dx == 0 && dz == 0) continue;
            int bx = net.minecraft.util.Mth.floor(x + dx * AHEAD), bz = net.minecraft.util.Mth.floor(z + dz * AHEAD);
            if (MicroSpace.covers(bx, bz)) slots.giveSector(Slots.sectorX(bx), slot.sy(), Slots.sectorZ(bz));
        }
        // Within two small blocks of a side that is walled, or of the top or bottom of the world: over to where the small world goes on.
        double edge = 2.0 / MicroSpace.SCALE;
        double px = x - slot.baseX(), pz = z - slot.baseZ(), py = y - slot.baseY();
        int sx = slot.sx() + (px < edge && !slots.joined(slot, -1, 0) ? -1 : px > Slots.SPAN - edge && !slots.joined(slot, 1, 0) ? 1 : 0);
        int sz = slot.sz() + (pz < edge && !slots.joined(slot, 0, -1) ? -1 : pz > Slots.SPAN - edge && !slots.joined(slot, 0, 1) ? 1 : 0);
        int sy = slot.sy() + (py < edge * 2 ? -1 : py > Slots.SPAN_Y - 2.5 / MicroSpace.SCALE * 2 ? 1 : 0);
        if (sx == slot.sx() && sy == slot.sy() && sz == slot.sz()) return;
        Slots.Slot next = slots.giveSector(sx, sy, sz);
        if (next == null || next == slot) return;
        // A little way in, so they are not handed straight back.
        double nx = Math.clamp(x, next.baseX() + edge * 2, next.baseX() + Slots.SPAN - edge * 2), nz = Math.clamp(z, next.baseZ() + edge * 2, next.baseZ() + Slots.SPAN - edge * 2);
        double ny = Math.clamp(y, next.baseY() + edge * 4, next.baseY() + Slots.SPAN_Y - edge * 6);
        Vec3 motion = player.getDeltaMovement();
        player.teleportTo(level, next.toRealX(nx), next.toRealY(ny), next.toRealZ(nz), player.getYRot(), player.getXRot());
        player.setDeltaMovement(motion);
        player.hurtMarked = true;
    }

    /**
     * Makes a player a size, and makes them move as a thing of that size does: as fast, jumping as high, falling as
     * slowly, stepping up as little and reaching as far, all in proportion.
     */
    private static void size(ServerPlayer player, double scale) {
        AttributeInstance instance = player.getAttribute(Attributes.SCALE);
        if (instance != null) instance.setBaseValue(scale);
        boolean changed = scale < 0.999;
        for (Holder<Attribute> attribute : SIZED) modifier(player, attribute, SIZE, scale - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, changed);
        // Gravity and jumps were once made smaller here; motion is now kept in the player's own size (LivingEntityMixin).
        for (Holder<Attribute> attribute : RETIRED) modifier(player, attribute, SIZE, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, false);
        // With falls counted in small blocks (Extras.SMALL_FALLS, LivingScaleMixin) a fall hurts a small player as it does
        // anyone. Without, a small player's falls do not hurt at all: off a block's edge is a long, slow way down.
        modifier(player, Attributes.FALL_DAMAGE_MULTIPLIER, SOFT_FALL, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, scale <= InPlace.WALKS && !Extras.SMALL_FALLS.on());
    }

    private static final List<Holder<Attribute>> SIZED = List.of(Attributes.STEP_HEIGHT, Attributes.BLOCK_INTERACTION_RANGE,
            Attributes.ENTITY_INTERACTION_RANGE);
    private static final List<Holder<Attribute>> RETIRED = List.of(Attributes.JUMP_STRENGTH, Attributes.GRAVITY);

    private static void modifier(ServerPlayer player, Holder<Attribute> attribute, ResourceLocation id, double amount,
                                 AttributeModifier.Operation operation, boolean on) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) return;
        if (on) instance.addOrUpdateTransientModifier(new AttributeModifier(id, amount, operation));
        else instance.removeModifier(id);
    }

    /** Keeps a player still for the trip, so the far end's cubes are the right ones. */
    private static void hold(ServerPlayer player, boolean on) {
        modifier(player, Attributes.MOVEMENT_SPEED, HOLD, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, on);
        modifier(player, Attributes.JUMP_STRENGTH, HOLD, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, on);
    }

    /** A few sparks round a player on a trip. Sparks stay one size, so there are none while the player is far from full size. */
    private static void sparkle(ServerLevel level, ServerPlayer player) {
        double scale = player.getScale();
        if (player.tickCount % 4 != 0 || scale < 0.35) return;
        double height = player.getBbHeight(), width = player.getBbWidth();
        // For those watching: in the traveller's own eyes they would be white blots across the view.
        for (ServerPlayer watcher : level.players()) {
            if (watcher != player) level.sendParticles(watcher, ParticleTypes.END_ROD, false, player.getX(), player.getY() + height / 2, player.getZ(), 2, width / 2, height / 3, width / 2, 0.01 * height);
        }
    }
}
