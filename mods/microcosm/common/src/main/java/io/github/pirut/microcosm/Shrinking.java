package io.github.pirut.microcosm;

import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.block.state.BlockState;

/**
 * The trip between the two worlds, run on the server one tick at a time. Shrinking takes two stages with no break
 * between them: the player shrinks from full size to 1/16 in the normal world, is moved to the same spot of the
 * micro-world at 8 times full size (the same size there, since a normal block is 128 micro blocks), and shrinks on to
 * full size. Growing is the same trip backwards. The cubes at the far end are leased when the trip starts, so they are
 * there when the player arrives.
 */
public final class Shrinking {
    /** Ticks each stage takes, and the most to wait at the hand-off for the far end's cubes. */
    private static final int STAGE = 80, PATIENCE = 200;
    /** The player's size in the normal world at the hand-off, and in the micro-world at the same moment. */
    private static final double SMALL = 1.0 / 16, LARGE = MicroSpace.SCALE / 16.0;
    /** A tag on players in the middle of a trip, so one cut short (a log-out, a crash) is put right when they are back. */
    private static final String TAG = "microcosm.trip";
    private static final ResourceLocation HOLD = Microcosm.id("trip_hold"), SOFT_FALL = Microcosm.id("micro_fall");

    private static final class Trip {
        final boolean shrinking;
        int tick;
        boolean handedOff;
        @Nullable CubeLease lease;
        Trip(boolean shrinking) { this.shrinking = shrinking; }
    }

    private static final Map<UUID, Trip> TRIPS = new HashMap<>();

    private Shrinking() {}

    /** The cubes of a level that holds a micro-world, or null for any other level. */
    private static @Nullable ServerCubeWorld world(ServerLevel level) {
        if (!Level.OVERWORLD.equals(level.dimension()) || Microcosm.generator(level) == null) return null;
        CubeWorld cubes = CubicLevel.of(level);
        return cubes instanceof ServerCubeWorld server ? server : null;
    }

    /** Starts a player's trip to the other world. False, with a message to the player, when it cannot start. */
    public static boolean start(ServerPlayer player) {
        if (TRIPS.containsKey(player.getUUID())) return false;
        ServerLevel level = player.serverLevel();
        ServerCubeWorld cubes = world(level);
        if (cubes == null) return refuse(player, "microcosm.ray.needs_cubic");
        boolean shrinking = !MicroSpace.inZone(player.getX());
        if (shrinking && !MicroSpace.covers(player.getBlockX(), player.getBlockY(), player.getBlockZ())) return refuse(player, "microcosm.ray.out_of_reach");
        if (player.isPassenger() || player.isSleeping()) return refuse(player, "microcosm.ray.busy");
        Trip trip = new Trip(shrinking);
        double[] target = target(player, shrinking);
        int cx = (int) Math.floor(target[0]) >> 4, cy = (int) Math.floor(target[1]) >> 4, cz = (int) Math.floor(target[2]) >> 4;
        try {
            trip.lease = cubes.lease(cx - 1, Math.max(cy - 2, CubeWorld.MIN_Y >> 4), cz - 1, cx + 1, Math.min(cy + 2, CubeWorld.MAX_Y >> 4), cz + 1);
        } catch (RuntimeException failure) {
            Microcosm.LOGGER.warn("Could not lease the far end of a trip", failure);
        }
        TRIPS.put(player.getUUID(), trip);
        player.addTag(TAG);
        hold(player, true);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, shrinking ? 1.6F : 0.7F);
        return true;
    }

    private static boolean refuse(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
        Microcosm.LOGGER.debug("The Shrink Ray did nothing for {}: {}", player.getScoreboardName(), key);
        return false;
    }

    /** Where a player would stand in the other world: the same spot, at that world's scale. */
    private static double[] target(ServerPlayer player, boolean shrinking) {
        return shrinking
                ? new double[]{MicroSpace.toMicroX(player.getX()), MicroSpace.toMicroY(player.getY()), MicroSpace.toMicroZ(player.getZ())}
                : new double[]{MicroSpace.toNormalX(player.getX()), MicroSpace.toNormalY(player.getY()), MicroSpace.toNormalZ(player.getZ())};
    }

    /** Run once a server tick: moves every trip on, and keeps the micro-world's gentler falls and the glider working. */
    public static void tick(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        MicroGenerator generator = Microcosm.generator(overworld);
        ServerCubeWorld small = generator == null ? null : world(overworld);
        if (small != null) generator.tick(small);
        if (small != null) TinyWorld.tick(server, overworld, generator);
        Giants.tick(server);
        for (Iterator<Map.Entry<UUID, Trip>> it = TRIPS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Trip> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Trip trip = entry.getValue();
            if (player == null || !player.isAlive() || world(player.serverLevel()) == null) {
                release(trip);
                it.remove();
                continue;
            }
            if (advance(player, trip)) {
                release(trip);
                finish(player);
                it.remove();
            }
        }
        if (PEAKS.size() > server.getPlayerCount()) PEAKS.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // A trip cut short: back to full size, wherever it stopped.
            if (player.getTags().contains(TAG) && !TRIPS.containsKey(player.getUUID())) finish(player);
            if (player.tickCount % 20 == 0) softFalls(player, MicroSpace.inZone(player.getX()) && world(player.serverLevel()) != null);
            glide(player);
        }
    }

    /** One tick of a trip; true once it is over. */
    private static boolean advance(ServerPlayer player, Trip trip) {
        ServerLevel level = player.serverLevel();
        if (!trip.handedOff) {
            if (trip.tick < STAGE) {
                trip.tick++;
                double from = 1, to = trip.shrinking ? SMALL : LARGE;
                scale(player, from * Math.pow(to / from, trip.tick / (double) STAGE));
                sparkle(level, player);
                return false;
            }
            // Full stage done: wait for the far end, but not for ever.
            if (trip.lease != null && !trip.lease.isReady() && ++trip.tick < STAGE + PATIENCE) return false;
            handOff(player, trip);
            trip.handedOff = true;
            trip.tick = 0;
            return false;
        }
        trip.tick++;
        double from = trip.shrinking ? LARGE : SMALL;
        scale(player, from * Math.pow(1 / from, Math.min(1.0, trip.tick / (double) STAGE)));
        player.resetFallDistance();
        sparkle(level, player);
        return trip.tick >= STAGE;
    }

    /** Moves the player to the same spot of the other world, at the size that looks the same there. */
    private static void handOff(ServerPlayer player, Trip trip) {
        ServerLevel level = player.serverLevel();
        double[] target = target(player, trip.shrinking);
        double y = trip.shrinking ? settle(level, target[0], target[1], target[2]) : rise(level, target[0], target[1], target[2]);
        scale(player, trip.shrinking ? LARGE : SMALL);
        player.teleportTo(level, target[0], y, target[2], player.getYRot(), player.getXRot());
        player.resetFallDistance();
        level.playSound(null, target[0], y, target[2], SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, trip.shrinking ? 0.6F : 1.4F);
    }

    private static boolean solid(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !state.getCollisionShape(level, pos).isEmpty();
    }

    /** Arriving in the micro-world: down onto the ground cut into the block's top, when it is close under the spot. */
    private static double settle(ServerLevel level, double x, double y, double z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int top = (int) Math.floor(y) + 2;
        for (int feet = top; feet > top - 40; feet--) {
            pos.set(Math.floor(x), feet - 1, Math.floor(z));
            if (!level.isLoaded(pos)) break;
            if (solid(level, pos)) return feet;
        }
        return y;
    }

    /** Arriving in the normal world: up out of the block, when the spot is inside one (the micro ground is cut into its top). */
    private static double rise(ServerLevel level, double x, double y, double z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        double start = y;
        for (int tries = 0; tries < RISE; tries++) {
            pos.set(Math.floor(x), Math.floor(y), Math.floor(z));
            if (!level.isLoaded(pos)) return y;
            // Room to stand at full size: the block at the feet and the one over it.
            if (!solid(level, pos) && !solid(level, pos.move(0, 1, 0))) return y;
            y = Math.floor(y) + 1;
        }
        return start;
    }

    /** How far up the way out of a block is looked for on the way back to the normal world. */
    private static final int RISE = 24;

    /** Whether a player is on a trip: walls and the ground do not hurt them while they change size. */
    public static boolean onTrip(net.minecraft.world.entity.Entity entity) {
        return entity.getTags().contains(TAG);
    }

    private static void finish(ServerPlayer player) {
        scale(player, 1);
        hold(player, false);
        player.removeTag(TAG);
    }

    private static void release(Trip trip) {
        if (trip.lease != null) trip.lease.close();
        trip.lease = null;
    }

    private static void scale(ServerPlayer player, double scale) {
        AttributeInstance instance = player.getAttribute(Attributes.SCALE);
        if (instance != null) instance.setBaseValue(scale);
    }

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

    /** In the micro-world a block's edge is a 128-block drop: falls there hurt less, from further. */
    private static void softFalls(ServerPlayer player, boolean on) {
        modifier(player, Attributes.SAFE_FALL_DISTANCE, SOFT_FALL, 9, AttributeModifier.Operation.ADD_VALUE, on);
        modifier(player, Attributes.FALL_DAMAGE_MULTIPLIER, SOFT_FALL, -0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, on);
    }

    /** The highest each player has been since they last stood on something: the server is not told a player's speed. */
    private static final Map<UUID, Double> PEAKS = new HashMap<>();
    /** How far a player drops before the glider opens: more than a jump comes down. */
    private static final double GLIDE_AFTER = 1.6;

    /** A player falling in the micro-world with the Dandelion Glider in hand starts to glide, the way elytra do. */
    private static void glide(ServerPlayer player) {
        double y = player.getY();
        Double peak = PEAKS.get(player.getUUID());
        if (peak == null || y > peak || player.onGround() || player.isFallFlying() || !GliderItem.canGlide(player)) {
            PEAKS.put(player.getUUID(), y);
            return;
        }
        if (peak - y < GLIDE_AFTER) return;
        PEAKS.put(player.getUUID(), y);
        player.startFallFlying();
    }

    /** A few sparks round a player on a trip. Sparks stay one size, so there are none while the player is far from full size. */
    private static void sparkle(ServerLevel level, ServerPlayer player) {
        double scale = player.getScale();
        if (player.tickCount % 4 != 0 || scale < 0.35 || scale > 2.5) return;
        double height = player.getBbHeight(), width = player.getBbWidth();
        // For those watching: in the traveller's own eyes they would be white blots across the view.
        for (ServerPlayer watcher : level.players()) {
            if (watcher != player) level.sendParticles(watcher, ParticleTypes.END_ROD, false, player.getX(), player.getY() + height / 2, player.getZ(), 2, width / 2, height / 3, width / 2, 0.01 * height);
        }
    }
}
