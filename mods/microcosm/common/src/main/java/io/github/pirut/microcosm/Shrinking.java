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
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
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

    /** Starts a player shrinking, or growing if they are small. False, with a message to the player, when it cannot start. */
    public static boolean start(ServerPlayer player) { return start(player, false); }

    /**
     * @param must for a small player who cannot stay small (no small world where they are): they grow whether there is
     *             room or not, as nothing else can be done for them
     */
    private static boolean start(ServerPlayer player, boolean must) {
        if (TRIPS.containsKey(player.getUUID()) || !player.isAlive()) return false;
        ServerLevel level = player.serverLevel();
        boolean shrinking = !small(player);
        if (shrinking && !hasSmallWorld(level)) return refuse(player, "microcosm.ray.needs_cubic");
        if (shrinking && !MicroSpace.covers(player.getBlockX(), player.getBlockY(), player.getBlockZ())) return refuse(player, "microcosm.ray.out_of_reach");
        if (!must && (player.isPassenger() || player.isSleeping())) return refuse(player, "microcosm.ray.busy");
        Trip trip = new Trip(shrinking);
        if (!shrinking) {
            // Full size again takes a space 0.6 of a block wide and 1.8 high: beside a wall the nearest spot with room, a step away.
            Vec3 room = room(level, player);
            if (room == null && !must) return refuse(player, SmallBlocks.NO_ROOM);
            if (room != null && room.distanceToSqr(player.position()) > 1.0E-6) {
                trip.from = player.position();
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
    private static @Nullable Vec3 room(ServerLevel level, ServerPlayer player) {
        Vec3 at = player.position();
        EntityDimensions full = player.getDimensions(Pose.STANDING).scale(1.0F / Math.max(player.getScale(), 1.0E-4F));
        double half = Math.max(0.3, Math.min(0.5, full.width() / 2)), height = Math.max(1.8, Math.min(2.0, full.height()));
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
        if (generator != null) SmallMobs.tick(server, overworld, generator.terrain());
        Giants.tick(server);
        for (Iterator<Map.Entry<UUID, Trip>> it = TRIPS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Trip> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Trip trip = entry.getValue();
            if (player == null || !player.isAlive()) {
                // Dead on the way: the last loop below makes them their own size again.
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
        double done = Math.min(1.0, trip.tick / (double) LENGTH);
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
        return trip.tick >= LENGTH;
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
        if (floor > player.getY()) player.teleportTo(level, player.getX(), floor, player.getZ(), player.getYRot(), player.getXRot());
        player.resetFallDistance();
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
