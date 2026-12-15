package io.github.pirut.microcosm;

import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.TravelSite.Search;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Shrinking and growing, run on the server one tick at a time. A player shrinks where they stand, from full size to
 * 1/128 of it, and is then small in the same place: the small world of the blocks round them is under their feet (see
 * {@link InPlace}). A handoff between the two views waits for safe, loaded ground.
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

    /** Held only on the server tick thread. A new save or player object cannot inherit a trip. */
    private static final ThreadLocal<Session> LOCAL = new ThreadLocal<>();

    private static final class Session {
        final ServerLevel level;
        final Map<ServerPlayer, Trip> trips = new IdentityHashMap<>();
        final Map<ServerPlayer, LostRay> escapes = new IdentityHashMap<>();
        final Set<ServerPlayer> spawn = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<ServerPlayer, Integer> retry = new IdentityHashMap<>();

        Session(ServerLevel level) { this.level = level; }
    }

    private static Session session(ServerLevel level) {
        Session current = LOCAL.get();
        if (current == null || current.level != level) {
            if (current != null) current.trips.values().forEach(Trip::release);
            current = new Session(level);
            LOCAL.set(current);
        }
        return current;
    }

    private static final int WAIT = 200;
    private static final int HOLD_TICKS = WAIT + DWELL_OUT + LENGTH + 5;
    private static final Set<RelativeMovement> KEEP_VIEW = Set.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT);

    private static final class Trip {
        final ServerCubeWorld world;
        final TravelSite site;
        final @Nullable Slots.Slot slot;
        final @Nullable TravelSite back;
        final boolean flying;
        final Vec3 motion;
        Vec3 anchor;
        @Nullable Vec3 landing;
        int age, tick;
        boolean growing;

        Trip(ServerPlayer player, ServerCubeWorld world, TravelSite site, @Nullable Slots.Slot slot) {
            this.world = world;
            this.site = site;
            this.slot = slot;
            flying = player.getAbilities().flying;
            anchor = player.position();
            motion = player.getDeltaMovement();
            back = site.search == Search.ENTRY || site.search == Search.GROW ? new TravelSite(anchor, Search.RETURN) : null;
        }

        void release() {
            world.release(site);
            if (back != null) world.release(back);
        }

        boolean mapped(Slots slots) {
            if (slot == null) return site.search == Search.SPAWN || site.search == Search.RETURN;
            Vec3 real = site.search == Search.GROW ? back.at : site.at;
            return slot.equals(slots.atReal(Mth.floor(real.x), Mth.floor(real.z)));
        }

        boolean flying(ServerPlayer player) {
            return flying && player.getAbilities().mayfly;
        }
    }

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

    private static @Nullable ServerCubeWorld cubes(ServerLevel level) {
        return io.github.pirut.chunks3.CubicLevel.of(level) instanceof ServerCubeWorld world ? world : null;
    }

    /** A manual use of the ray, in either direction. */
    public static boolean start(ServerPlayer player) {
        return start(player, true);
    }

    private static boolean inDanger(ServerPlayer player) {
        // Vanilla forgets an attacker after 100 ticks or when it dies. A fall alone doesn't count.
        var attacker = player.getLastHurtByMob();
        return player.isEyeInFluid(FluidTags.WATER) || player.isInLava() || player.isOnFire()
                || (attacker != null && attacker != player);
    }

    private static boolean start(ServerPlayer player, boolean usingRay) {
        ServerLevel level = player.serverLevel();
        MicroGenerator generator = Microcosm.generator(level);
        ServerCubeWorld world = cubes(level);
        if (!hasSmallWorld(level) || world == null) return refuse(player, "microcosm.ray.needs_cubic");
        Session session = session(level);
        if (!player.isAlive() || session.trips.containsKey(player) || player.getTags().contains(TAG)) return false;
        if (player.isPassenger() || player.isSleeping()) return refuse(player, "microcosm.ray.busy");
        Slots.Slot slot = null;
        if (inside(player)) {
            slot = generator.slots().atReal(player.getBlockX(), player.getBlockZ());
            if (slot == null) return rescue(session, player, world);
        }
        if (usingRay && player.gameMode.isSurvival() && inDanger(player)) return refuse(player, "microcosm.ray.danger");
        if (slot != null) {
            Vec3 at = new Vec3(slot.toNormalX(player.getX()), slot.toNormalY(player.getY()), slot.toNormalZ(player.getZ()));
            return begin(session, player, new Trip(player, world, new TravelSite(at, Search.GROW), slot));
        }
        if (!MicroSpace.covers(player.getBlockX(), player.getBlockY(), player.getBlockZ())) return refuse(player, "microcosm.ray.out_of_reach");
        slot = generator.slots().give(player.getBlockX(), player.getBlockY(), player.getBlockZ());
        if (slot == null) return refuse(player, "microcosm.ray.no_space");
        Vec3 at = new Vec3(slot.toRealX(player.getX()), slot.toRealY(player.getY()), slot.toRealZ(player.getZ()));
        return begin(session, player, new Trip(player, world, new TravelSite(at, Search.ENTRY), slot));
    }

    private static boolean begin(Session session, ServerPlayer player, Trip trip) {
        try {
            trip.site.request(trip.world, HOLD_TICKS);
            if (trip.back != null) trip.back.request(trip.world, HOLD_TICKS);
            // Refuse a known bad destination before the item gets a cooldown. On a cold return
            // the player stays in the real zone until the normal floor can be checked.
            if (trip.site.search == Search.GROW && trip.site.ready(trip.world)) {
                trip.landing = trip.site.find(player, trip.flying(player));
                if (trip.landing == null) return refuse(player, SmallBlocks.NO_ROOM);
            }
            if (!player.getTags().contains(TAG) && !player.addTag(TAG)) return refuse(player, "microcosm.travel.failed");
            hold(player, true);
            // Keep the spent gesture through a pending landing check. A crossing cancels a partial hold.
            LostRay gesture = session.escapes.get(player);
            if (gesture != null && !gesture.complete()) session.escapes.remove(player);
            session.trips.put(player, trip);
            if (trip.back != null && Extras.SMALL_SOUNDS.on()) {
                session.level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BEACON_ACTIVATE,
                        SoundSource.PLAYERS, 1.0F, trip.site.search == Search.ENTRY ? 1.6F : 0.7F);
            }
            return true;
        } catch (RuntimeException failure) {
            Microcosm.LOGGER.warn("Could not prepare travel for {}", player.getScoreboardName(), failure);
            session.trips.remove(player);
            hold(player, false);
            if (player.getScale() >= 0.999F) player.removeTag(TAG);
            return refuse(player, "microcosm.travel.failed");
        } finally {
            if (session.trips.get(player) != trip) trip.release();
        }
    }

    private static boolean refuse(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
        return false;
    }

    /** Only live trips protect players. A saved tag alone never grants immunity. */
    public static boolean onTrip(net.minecraft.world.entity.Entity entity) {
        if (!(entity instanceof ServerPlayer player)) return false;
        Session session = LOCAL.get();
        if (session == null || player.level() != session.level) return false;
        Trip trip = session.trips.get(player);
        return trip != null && trip.age < HOLD_TICKS && player.isAlive();
    }

    public static void tick(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        MicroGenerator generator = Microcosm.generator(overworld);
        ServerCubeWorld world = cubes(overworld);
        if (generator != null) TinyWorld.tick(server, overworld, generator);
        if (generator != null && world != null) generator.tick(world);
        if (generator != null) SmallMobs.tick(server, overworld, generator.terrain());
        Giants.tick(server);

        Session session = session(overworld);
        session.escapes.keySet().removeIf(ServerPlayer::isRemoved);
        session.spawn.removeIf(ServerPlayer::isRemoved);
        session.retry.entrySet().removeIf(entry -> entry.getKey().isRemoved() || entry.getKey().tickCount >= entry.getValue());
        for (Iterator<Map.Entry<ServerPlayer, Trip>> it = session.trips.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            ServerPlayer player = entry.getKey();
            Trip trip = entry.getValue();
            boolean done = true;
            try {
                if (player.isRemoved() || server.getPlayerList().getPlayer(player.getUUID()) != player) continue;
                if (!player.isAlive()) continue;
                if (player.level() != overworld || player.position().distanceToSqr(trip.anchor) > 1
                        || player.isPassenger() || player.isSleeping()) {
                    // Respect an outside teleport. Recovery checks the new location, never snaps them back.
                    refuse(player, "microcosm.travel.failed");
                    continue;
                }
                if (generator == null || world != trip.world || !trip.mapped(generator.slots())) {
                    abort(session, player, trip, "microcosm.travel.failed");
                    continue;
                }
                done = advance(session, player, trip);
            } catch (RuntimeException failure) {
                if (trip.back == null) session.retry.put(player, player.tickCount + WAIT);
                Microcosm.LOGGER.warn("Interrupted travel for {}", player.getScoreboardName(), failure);
                refuse(player, "microcosm.travel.failed");
            } finally {
                if (done) {
                    it.remove();
                    trip.release();
                    hold(player, false);
                    if (player.getScale() >= 0.999F) player.removeTag(TAG);
                }
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (session.trips.containsKey(player)) {
                // A release while waiting for terrain also arms the next gesture.
                if (session.escapes.containsKey(player) && (!escapePose(player) || LostRay.hasRay(player))) {
                    session.escapes.remove(player);
                }
                continue;
            }
            if (!player.isAlive()) {
                session.escapes.remove(player);
                session.retry.remove(player);
                session.spawn.remove(player);
                if (player.getScale() < 0.999F || player.getTags().contains(TAG)) {
                    size(player, 1);
                    hold(player, false);
                    player.removeTag(TAG);
                }
                continue;
            }
            boolean here = generator != null && world != null && player.level() == overworld;
            if (player.getTags().contains(TAG) || (!here && small(player) && !player.isSpectator())) {
                if (!session.retry.containsKey(player)) recover(session, player, here ? world : null);
                continue;
            }
            boolean inZone = here && inside(player);
            if ((inZone || !session.escapes.isEmpty()) && escape(session, player, inZone)) continue;
            if (inZone && player.tickCount % 10 == 0 && !session.retry.containsKey(player)) cross(session, player, world, generator);
            else if (player.tickCount % 20 == 0 && player.getScale() < 0.999F) size(player, player.getScale());
        }
    }

    static boolean escaping(ServerPlayer player) {
        Session session = LOCAL.get();
        return session != null && session.escapes.containsKey(player);
    }

    private static boolean escapePose(ServerPlayer player) {
        return LostRay.pose(LostRay.survival(player),
                !player.isPassenger() && !player.isSleeping(), player.isShiftKeyDown(), player.getXRot(),
                player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty());
    }

    private static boolean escape(Session session, ServerPlayer player, boolean inZone) {
        boolean pose = inZone && escapePose(player);
        boolean hasRay = pose && LostRay.hasRay(player);
        LostRay gesture = session.escapes.get(player);
        if (gesture == null) {
            if (!pose || hasRay) return false;
            gesture = new LostRay();
            session.escapes.put(player, gesture);
        }
        boolean complete = gesture.complete();
        int ticks = gesture.tick(pose, hasRay);
        if (ticks == LostRay.HELD) return false;
        if (ticks == 0) {
            session.escapes.remove(player);
            if (!complete) refuse(player, "microcosm.travel.cancel");
            return false;
        }
        if (ticks == LostRay.LENGTH) return start(player, false);
        if (ticks % 20 == 1) player.displayClientMessage(Component.translatable("microcosm.travel.escape",
                (LostRay.LENGTH - ticks + 19) / 20), true);
        return false;
    }

    private static boolean advance(Session session, ServerPlayer player, Trip trip) {
        TravelSite site = trip.site;
        boolean entry = site.search == Search.ENTRY;
        trip.age++;
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        pin(player, trip.anchor);
        if (entry && trip.tick < LENGTH + DWELL) {
            double done = Math.min(1, ++trip.tick / (double) LENGTH);
            changeSize(player, Math.pow(InPlace.SMALL, done));
            sparkle(session.level, player);
        }
        if (!site.ready(trip.world)) {
            if (trip.growing || trip.age >= WAIT + (entry ? LENGTH + DWELL : 0)) {
                return abort(session, player, trip, "microcosm.travel.failed");
            }
            if (trip.age % 10 == 0) site.request(trip.world, HOLD_TICKS - trip.age);
            if ((!entry || trip.tick == LENGTH + DWELL) && trip.age % 40 == 20) refuse(player, "microcosm.travel.wait");
            return false;
        }
        if (entry && trip.tick < LENGTH + DWELL) return false;
        boolean flying = trip.flying(player) && site.search != Search.SPAWN;
        if (trip.landing == null) trip.landing = site.find(player, flying);
        if (trip.landing == null || !site.stillSafe(player, trip.landing, flying)) {
            return abort(session, player, trip, site.search == Search.GROW ? SmallBlocks.NO_ROOM : "microcosm.travel.unsafe");
        }
        if (site.search == Search.GROW && MicroSpace.inZone(trip.landing.x, trip.landing.z))
            return abort(session, player, trip, "microcosm.travel.unsafe");
        if (site.search == Search.GROW) {
            if (!trip.growing) {
                trip.growing = true;
                trip.tick = 1 - DWELL_OUT;
                trip.anchor = site.clearAt(player, site.at, InPlace.SMALL) ? site.at : trip.landing;
                move(player, trip.anchor, InPlace.SMALL, flying);
                return false;
            }
            double done = Math.clamp(++trip.tick / (double) LENGTH, 0.0, 1.0);
            double scale = Math.pow(InPlace.SMALL, 1 - done);
            double share = done * done * (3 - 2 * done);
            Vec3 next = site.at.lerp(trip.landing, share);
            if (trip.anchor.equals(trip.landing) || !site.clearAt(player, next, scale)) next = trip.landing;
            pin(player, next);
            trip.anchor = next;
            changeSize(player, scale);
            sparkle(session.level, player);
            if (trip.tick < LENGTH) return false;
            Discovery.arrived(player, true);
            return true;
        }
        if (site.search == Search.SPAWN) {
            if (MicroSpace.inZone(trip.landing.x, trip.landing.z)) return abort(session, player, trip, "microcosm.travel.unsafe");
            refuse(player, "microcosm.travel.rescued");
        }
        if (site.search == Search.CROSS || entry) {
            Slots.Slot slot = trip.slot;
            if (slot == null || Slots.indexAt(Mth.floor(trip.landing.x), Mth.floor(trip.landing.z)) != slot.index())
                return abort(session, player, trip, "microcosm.travel.unsafe");
        }
        move(player, trip.landing, 1, trip.flying(player));
        if (entry) Discovery.arrived(player, false);
        if (site.search == Search.CROSS) {
            player.setDeltaMovement(trip.motion);
            player.hurtMarked = true;
        }
        return true;
    }

    private static void changeSize(ServerPlayer player, double scale) {
        float previous = player.getScale();
        size(player, scale);
        Discovery.travel(player, previous, player.getScale());
    }

    private static void pin(ServerPlayer player, Vec3 at) {
        if (player.position().distanceToSqr(at) > 1.0E-14)
            player.connection.teleport(at.x, at.y, at.z, player.getYRot(), player.getXRot(), KEEP_VIEW);
    }

    private static void move(ServerPlayer player, Vec3 at, double scale, boolean flying) {
        size(player, scale);
        tellSize(player);
        player.teleportTo(player.serverLevel(), at.x, at.y, at.z, player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        if (flying && !player.getAbilities().flying) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
    }

    private static boolean abort(Session session, ServerPlayer player, Trip trip, String reason) {
        refuse(player, reason);
        if (trip.site.search == Search.RETURN) session.spawn.add(player);
        else if (trip.back == null) session.retry.put(player, player.tickCount + WAIT);
        if (player.getScale() < 0.999F && trip.back != null && trip.back.ready(trip.world)) {
            MicroGenerator generator = Microcosm.generator(session.level);
            if (generator != null && trip.mapped(generator.slots())) {
                Vec3 home = trip.back.find(player, trip.flying(player));
                if (home != null) move(player, home, 1, trip.flying(player));
            }
        }
        // A remaining partial size keeps the saved tag. The same recovery as a rejoin runs below.
        return true;
    }

    /** Recover a saved partial size only after checking the actual full-size footprint. */
    private static void recover(Session session, ServerPlayer player, @Nullable ServerCubeWorld world) {
        hold(player, false);
        if (player.getScale() >= 0.999F) {
            player.removeTag(TAG);
            return;
        }
        TravelSite local = new TravelSite(player.position(), Search.RETURN);
        ServerLevel level = player.serverLevel();
        try {
            if (world != null) {
                if (session.spawn.remove(player)) {
                    if (rescue(session, player, world)) return;
                } else if (begin(session, player, new Trip(player, world, local, null))) return;
            }
            ServerCubeWorld current = cubes(level);
            boolean ready = current != null ? local.ready(current)
                    : level.hasChunksAt(player.blockPosition().offset(-5, -5, -5), player.blockPosition().offset(5, 6, 5));
            if (ready) {
                Vec3 safe = local.find(player, player.getAbilities().flying);
                if (safe != null) {
                    move(player, safe, 1, player.getAbilities().flying);
                    player.removeTag(TAG);
                    return;
                }
            }

        } catch (RuntimeException failure) {
            Microcosm.LOGGER.warn("Could not restore {} at full size", player.getScoreboardName(), failure);
        }
        session.retry.put(player, player.tickCount + WAIT);
        refuse(player, "microcosm.travel.failed");
    }

    private static boolean rescue(Session session, ServerPlayer player, ServerCubeWorld world) {
        if (session.retry.containsKey(player)) return false;
        Vec3 spawn = Vec3.atBottomCenterOf(session.level.getSharedSpawnPos());
        refuse(player, "microcosm.travel.spawn");
        return begin(session, player, new Trip(player, world, new TravelSite(spawn, Search.SPAWN), null));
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
    private static void cross(Session session, ServerPlayer player, ServerCubeWorld world, MicroGenerator generator) {
        Slots slots = generator.slots();
        Slots.Slot slot = slots.atReal(player.getBlockX(), player.getBlockZ());
        if (slot == null) {
            rescue(session, player, world);
            return;
        }
        if (player.isPassenger() || player.isSleeping()) return;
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
        if (sy < Slots.sectorY(MicroSpace.PLACE_MIN_Y) || sy > Slots.sectorY(MicroSpace.PLACE_MAX_Y)) return;
        Slots.Slot next = slots.giveSector(sx, sy, sz);
        if (next == null || next == slot) return;
        // A little way in, so they are not handed straight back.
        double nx = Math.clamp(x, next.baseX() + edge * 2, next.baseX() + Slots.SPAN - edge * 2), nz = Math.clamp(z, next.baseZ() + edge * 2, next.baseZ() + Slots.SPAN - edge * 2);
        double ny = Math.clamp(y, next.baseY() + edge * 4, next.baseY() + Slots.SPAN_Y - edge * 6);
        Vec3 at = new Vec3(next.toRealX(nx), next.toRealY(ny), next.toRealZ(nz));
        begin(session, player, new Trip(player, world, new TravelSite(at, Search.CROSS), next));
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
