package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.gate.Foresight;
import io.github.pirut.clamorworks.core.gate.GateRules;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Going through an Echo Gate. The land at the other end is loaded when somebody steps up to an open gate, for a while; nobody is sent before it is there, and
 * nobody into a wall. What one rides and leads comes along. Riders are put down for a moment on the way: then it makes no difference to anything that
 * moves by its driver's word, such as a boat, whether it has been moved by somebody else.
 */
final class GateTrip {
    private static final TicketType<ChunkPos> TICKET = TicketType.create("clamorworks_gate", Comparator.comparingLong(ChunkPos::toLong), Foresight.KEEP);
    /** Chunks around the far gate that are loaded. */
    private static final int LAND = 3;
    /** Blocks around the far gate that have to be there before anybody goes: a little more than its platform. */
    private static final int THERE = 6;
    /** From the middle of a gate to just beyond its platform. */
    private static final int ROUND = 3;
    private static final int MOST_LED = 4;
    private static final double LEASH = 10;
    private static final double NOISE = 40;
    /** What {@link #pass} says while the land over there is still being loaded. */
    static final Component WAIT = Txt.of("gate.wait", "The other side is on its way. Stay in the ring");
    /** Ticks until riders mount again, and how long that is tried: a player may take a while to see the other world. */
    private static final int REST = 3, TRIES = 1200;
    /** Ticks for which a mount that came out is remembered although nobody sits on it. */
    private static final int REMEMBER = 40;

    /** Who gets back onto what, or takes what by the leash again. */
    private static final class Again {
        final ServerLevel level;
        /** The gate they stand at: its land stays until they are together again. */
        final BlockPos at;
        final UUID who, mount;
        final boolean led;
        /** Everybody who was on the way with them. */
        final Set<UUID> party;
        int in = REST, tries = TRIES;

        Again(ServerLevel level, BlockPos at, Entity who, Entity mount, boolean led, Set<UUID> party) {
            this.level = level;
            this.at = at;
            this.who = who.getUUID();
            this.mount = mount.getUUID();
            this.led = led;
            this.party = party;
        }
    }

    private static final List<Again> AGAIN = new ArrayList<>();

    static void clear() {
        AGAIN.clear();
    }

    /** Once a tick, after everything has moved. */
    static void tickAll(MinecraftServer server) {
        if (AGAIN.isEmpty()) return;
        // One after the other, so that the driver is the driver again
        Set<UUID> busy = new HashSet<>();
        for (Iterator<Again> i = AGAIN.iterator(); i.hasNext(); ) {
            Again a = i.next();
            if (--a.in > 0 || !a.led && busy.contains(a.mount)) continue;
            Entity who = a.level.getEntity(a.who), mount = a.level.getEntity(a.mount);
            // A player who has just come into another world is busy looking at it
            boolean ready = who != null && mount != null && who.isAlive() && mount.isAlive() && !(who instanceof ServerPlayer p && p.isChangingDimension())
                    && !(mount instanceof ServerPlayer q && q.isChangingDimension());
            if (ready) {
                if (a.led) {
                    if (who instanceof Mob m && !m.isLeashed() && m.distanceToSqr(mount) < LEASH * LEASH) m.setLeashedTo(mount, true);
                    else who.spawnAtLocation(Items.LEAD);
                } else if (who.distanceToSqr(mount) < LEASH * LEASH) {
                    // An empty boat takes in whatever touches it
                    for (Entity e : List.copyOf(mount.getPassengers())) if (!a.party.contains(e.getUUID())) e.stopRiding();
                    if (!who.isPassenger()) who.startRiding(mount, true);
                }
                i.remove();
            } else if (--a.tries <= 0) {
                // Nobody loses a lead over it
                if (a.led && (who != null || mount != null)) (who != null ? who : mount).spawnAtLocation(Items.LEAD);
                i.remove();
            } else {
                busy.add(a.mount);
                if (a.tries % 20 == 0) load(a.level, a.at);
            }
        }
    }

    /** Looks after everybody on a gate's platform. {@code prepare}: its veil is up and somebody is near. */
    static void tick(ServerLevel level, GateBlockEntity gate, boolean prepare) {
        BlockPos pos = gate.getBlockPos();
        GateBook book = GateBook.of(level.getServer());
        GateBook.Gate me = gate.entry(level), to = book.get(me.goal);
        if (prepare && to != null && level.getGameTime() % 20 == 0 && gate.foresight.use(level.getGameTime())) load(level.getServer(), to);
        Direction front = gate.front();
        Set<UUID> here = new HashSet<>();
        for (ServerPlayer p : new ArrayList<>(level.players())) {
            if (p.isSpectator() || !p.isAlive()) continue;
            Entity root = p.getRootVehicle();
            if (root instanceof CarEntity) continue;
            double x = root.getX() - pos.getX() - 0.5, z = root.getZ() - pos.getZ() - 0.5, up = root.getY() - pos.getY();
            if (Math.abs(x) > GateRules.EDGE + 1 || Math.abs(z) > GateRules.EDGE + 1 || up < -1.5 || up > GateBlock.HEIGHT || !here.add(root.getUUID())) continue;
            double ahead = x * front.getStepX() + z * front.getStepZ(), aside = x * front.getStepZ() - z * front.getStepX();
            Double before = gate.seen.put(root.getUUID(), ahead);
            if (gate.arrived.containsKey(root.getUUID())) continue;
            if (before == null) greet(level, p, gate, me, to);
            int way = before == null ? 0 : GateRules.through(before, ahead, aside, up);
            if (Math.abs(ahead) > 1.5) gate.waiting.remove(root.getUUID());
            else if (way == 0) way = gate.waiting.getOrDefault(root.getUUID(), 0);
            if (way == 0) continue;
            boolean asked = gate.waiting.remove(root.getUUID()) != null;
            Component why = !GateBook.mine(p, me) || to != null && !GateBook.mine(p, to) ? foreign() : pass(level, gate, root, way);
            if (why == WAIT) {
                gate.waiting.put(root.getUUID(), way);
                if (!asked) p.displayClientMessage(WAIT, true);
            } else if (why != null) {
                p.displayClientMessage(why.copy().withStyle(ChatFormatting.YELLOW), true);
                Sounds.TOOL_REFUSE.at(level, pos);
            }
        }
        gate.seen.keySet().retainAll(here);
        long now = level.getGameTime();
        gate.arrived.entrySet().removeIf(e -> !here.contains(e.getKey()) && now > e.getValue() + REMEMBER);
        gate.waiting.keySet().retainAll(here);
    }

    /** What the step onto the platform tells: where to, and what it costs. */
    private static void greet(ServerLevel level, ServerPlayer p, GateBlockEntity gate, GateBook.Gate me, @Nullable GateBook.Gate to) {
        p.displayClientMessage(GateBook.mine(p, me) ? gate.describe(level) : foreign(), true);
        if (to != null && gate.open() && gate.foresight.use(level.getGameTime())) load(level.getServer(), to);
    }

    private static MutableComponent foreign() {
        return Txt.of("gate.foreign", "This gate belongs to another team").withStyle(ChatFormatting.YELLOW);
    }

    private static void load(MinecraftServer server, GateBook.Gate to) {
        ServerLevel far = server.getLevel(to.world);
        if (far != null) load(far, to.pos);
    }

    private static void load(ServerLevel level, BlockPos gate) {
        ChunkPos c = new ChunkPos(gate);
        level.getChunkSource().addRegionTicket(TICKET, c, LAND, c);
        Chunks.keep(level, List.of("clamorworks_gate", gate), Foresight.KEEP, gate, LAND);
    }

    /** Whether everything on a gate's platform lives: only then does the game find an animal there that has just come. Takes longer than the land itself. */
    private static boolean alive(ServerLevel level, BlockPos gate) {
        for (int i = 0; i < 4; i++) {
            BlockPos p = gate.offset((i & 1) == 0 ? -ROUND : ROUND, 0, (i & 2) == 0 ? -ROUND : ROUND);
            if (!Chunks.there(level, p) || !level.isPositionEntityTicking(p)) return false;
        }
        return true;
    }

    /**
     * Sends somebody through with all they ride, carry and lead. {@code way}: as {@link GateRules#through} says.
     *
     * @return null once they are over; {@link #WAIT} if they only have to wait for the land over there; else what is in the way
     */
    @Nullable
    static Component pass(ServerLevel level, GateBlockEntity gate, Entity root, int way) {
        GateBook book = GateBook.of(level.getServer());
        GateBook.Gate me = gate.entry(level), to = book.get(me.goal);
        if (to == null) return Txt.of("gate.no_goal", "Leads nowhere yet. Use it to choose where to");
        if (!gate.allowed()) return Txt.of("gate.held", "Closed by its signal cable");
        List<Entity> all = new ArrayList<>();
        all.add(root);
        for (Entity e : root.getIndirectPassengers()) all.add(e);
        if (!GateRules.fits(root.getBbWidth(), root.getBbHeight())) return Txt.of("gate.too_big", "%s is too big for the ring", root.getName());
        List<Mob> led = new ArrayList<>();
        for (Mob m : level.getEntitiesOfClass(Mob.class, root.getBoundingBox().inflate(LEASH), m -> !m.isPassenger() && m.getLeashHolder() != null && all.contains(m.getLeashHolder()))) {
            if (led.size() < MOST_LED && GateRules.fits(m.getBbWidth(), m.getBbHeight())) led.add(m);
        }
        double price = GateBook.price(level.getServer(), me, to, all.size() - 1 + led.size());
        if (gate.charge() < price) return Txt.of("gate.too_little", "That takes %s power. There is %s in the battery", Math.round(price), (long) gate.charge());
        ServerLevel far = level.getServer().getLevel(to.world);
        if (far == null) return Txt.of("gate.no_world", "The world on the other side is gone");
        load(level.getServer(), to);
        if (!Chunks.there(far, to.pos, THERE)) return WAIT;
        BlockState stands = Chunks.state(far, to.pos);
        if (stands == null) return WAIT;
        if (!(stands.getBlock() instanceof GateBlock)) {
            // Something took it away without a word
            book.remove(to, "there is " + stands + " in its place");
            gate.changed(level);
            return Txt.of("gate.gone", "The gate on the other side is gone");
        }
        if (!(Chunks.entity(far, to.pos) instanceof GateBlockEntity other)) return WAIT;
        // Who comes with others finds them again over there, and that at once
        if ((all.size() > 1 || !led.isEmpty()) && !alive(far, to.pos)) return WAIT;
        if (!other.allowed()) return Txt.of("gate.other_held", "The gate on the other side is closed");
        boolean back = false;
        Vec3 spot = spot(far, to, all, way);
        if (spot == null) {
            back = true;
            spot = spot(far, to, all, -way);
        }
        if (spot == null) return Txt.of("gate.blocked", "Something stands in front of the gate on the other side");

        float turn = GateRules.turn(me.front.toYRot(), to.front.toYRot(), back);
        // Everybody down, over, and up again where they sat
        Map<Entity, Entity> seats = new LinkedHashMap<>();
        for (Entity e : all) if (e.getVehicle() != null) seats.put(e, e.getVehicle());
        Map<Mob, Entity> leashes = new LinkedHashMap<>();
        for (Mob m : led) leashes.put(m, m.getLeashHolder());
        Set<UUID> party = new HashSet<>();
        for (Entity e : all) party.add(e.getUUID());
        for (Entity e : seats.keySet()) e.stopRiding();
        if (!send(root, far, spot, turn, other)) {
            // Something else in the game doesn't want them to leave
            for (Map.Entry<Entity, Entity> s : seats.entrySet()) AGAIN.add(new Again(level, gate.getBlockPos(), s.getKey(), s.getValue(), false, party));
            return Txt.of("gate.kept", "Something keeps you here");
        }
        gate.pay(price);
        Sounds.GATE_PASS.at(level, gate.getBlockPos());
        Din.emit(level, gate.getBlockPos(), NOISE);
        for (Entity e : seats.keySet()) send(e, far, spot, turn, other);
        for (Map.Entry<Entity, Entity> s : seats.entrySet()) AGAIN.add(new Again(far, to.pos, s.getKey(), s.getValue(), false, party));
        for (Map.Entry<Mob, Entity> l : leashes.entrySet()) {
            Mob m = l.getKey();
            m.dropLeash(true, false);
            send(m, far, beside(far, to, m, root, spot), turn, other);
            AGAIN.add(new Again(far, to.pos, m, l.getValue(), true, party));
        }
        Sounds.GATE_PASS.at(far, to.pos);
        Din.emit(far, to.pos, NOISE);
        gate.changed(level);
        return null;
    }

    /** Free room on one side of the far ring, on its platform or just before it; null if there is none. */
    @Nullable
    private static Vec3 spot(ServerLevel far, GateBook.Gate to, List<Entity> who, int side) {
        Entity root = who.getFirst();
        double near = GateRules.clear(root.getBbWidth());
        for (double k = near; k <= near + 1; k += 0.25) {
            Vec3 at = new Vec3(to.pos.getX() + 0.5 + to.front.getStepX() * side * k, to.pos.getY() + GateRules.FLOOR, to.pos.getZ() + 0.5 + to.front.getStepZ() * side * k);
            if (!far.getWorldBorder().isWithinBounds(at.x, at.z)) continue;
            // Riders as high above it as they sit
            if (who.stream().allMatch(e -> free(far, e.getDimensions(e.getPose()).makeBoundingBox(at.add(0, Math.max(0, e.getY() - root.getY()), 0)).deflate(1e-3)))) return at;
        }
        return null;
    }

    /** For who is led: to the left or right of their leader, and clear of what that one rides, or a boat would take them in. The same spot if there is no room. */
    private static Vec3 beside(ServerLevel far, GateBook.Gate to, Entity who, Entity root, Vec3 spot) {
        double aside = root.getBbWidth() / 2 + who.getBbWidth() / 2 + 0.35;
        if (aside > GateRules.EDGE) return spot;
        Direction right = to.front.getClockWise();
        for (int side = 1; side >= -1; side -= 2) {
            Vec3 at = spot.add(right.getStepX() * side * aside, 0, right.getStepZ() * side * aside);
            if (free(far, who.getDimensions(who.getPose()).makeBoundingBox(at).deflate(1e-3))) return at;
        }
        return spot;
    }

    private static boolean free(ServerLevel level, AABB box) {
        return level.noCollision(null, box) && level.getBlockStates(box).noneMatch(s -> s.getFluidState().is(FluidTags.LAVA));
    }

    /** False if they are still where they were. */
    private static boolean send(Entity e, ServerLevel far, Vec3 spot, float turn, GateBlockEntity other) {
        Vec3 v = e.getDeltaMovement();
        double[] w = GateRules.turned(v.x, v.z, turn);
        Vec3 speed = new Vec3(w[0], Math.max(0, v.y), w[1]);
        // First, so that the gate there doesn't take the arrival for somebody who wants to go
        other.arrived.put(e.getUUID(), far.getGameTime());
        e.resetFallDistance();
        Entity now = e.changeDimension(new DimensionTransition(far, spot, speed, e.getYRot() + turn, e.getXRot(), false, DimensionTransition.DO_NOTHING));
        if (now == null) {
            other.arrived.remove(e.getUUID());
            return false;
        }
        now.setDeltaMovement(speed);
        now.hurtMarked = true;
        return true;
    }

    private GateTrip() {}
}
