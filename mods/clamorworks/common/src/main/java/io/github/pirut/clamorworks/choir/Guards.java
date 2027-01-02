package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.choir.Watch;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.gear.RepairKitItem;
import io.github.pirut.clamorworks.machine.SpannerItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.Stores;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The Stone Guard: Skarn that were woken with a fork and are on somebody's side. All of them are kept here as a few numbers each, for the whole
 * server; a guard has a body only where creatures move. So none is ever lost with a chunk or doubled by one, those that follow come through portals
 * and gates as soon as their owner has, and a patrol goes on over land that is asleep. The swarm walks and strikes for them: see {@link SkarnEntity.Mind}.
 */
public final class Guards extends SavedData {
    private static final String NAME = "clamorworks_guards";
    /** All of them are of the hardest stone. */
    private static final int GRADE = 3;
    private static final int LOOK = 10;
    private static final SkarnEntity[] NEAR = new SkarnEntity[600];

    private final List<Guard> all = new ArrayList<>();
    private MinecraftServer server;

    /** A patrol a player is drawing on the map: for which guards, the points so far, and since when. */
    private record Sketch(List<UUID> who, List<BlockPos> points, long at) {}

    private static final Map<UUID, Sketch> SKETCHES = new HashMap<>();

    static Guards of(MinecraftServer server) {
        Guards g = Stores.get(server, NAME, Guards::new, Guards::load);
        g.server = server;
        return g;
    }

    // ------------------------------------------------------------------ one of them

    final class Guard implements SkarnEntity.Mind {
        UUID id = UUID.randomUUID();
        @Nullable
        UUID owner;
        boolean monolith;
        @Nullable
        Component name;
        /** 0..1. */
        double health = 1;
        ResourceKey<Level> land = Level.OVERWORLD;
        double x, y, z;
        float yaw;
        Watch.Order order = Watch.Order.STAY;
        BlockPos post = BlockPos.ZERO;
        List<BlockPos> route = new ArrayList<>();
        int leg, way = 1, waits;

        @Nullable
        SkarnEntity body;
        /** Its place among those who follow the same person or stand at the same post. */
        private int rank;
        private double nearest = Double.MAX_VALUE;
        private int noNearer;
        private double bonus;
        private boolean warned;
        /** Its team has more than it may: it is only kept until there is room for it again. */
        private boolean rests;

        SkarnKind kind() {
            return monolith ? SkarnKind.MONOLITH : SkarnKind.RAM;
        }

        @Nullable
        ServerLevel level() {
            return server.getLevel(land);
        }

        @Nullable
        private ServerPlayer owner() {
            return owner == null ? null : server.getPlayerList().getPlayer(owner);
        }

        int team() {
            return owner == null ? Teams.EVERYONE : Teams.team(server, owner);
        }

        // -------------------------------------------------------------- twice a second

        void look(long now) {
            ServerLevel level = level();
            if (level == null) return;
            if (body != null && body.isRemoved()) body = null;
            if (body != null) {
                if (body.isDeadOrDying()) return;
                known();
                // The game doesn't take away those it doesn't save: where its land has gone to sleep it would stand unmoved. It goes on as numbers
                if (rests || !Terrain.lives(level, x, y, z)) {
                    body.discard();
                    body = null;
                }
            }
            if (rests) return;
            if (body != null) {
                if (health < 0.35 && !warned) Works.alert(level, body.blockPosition(), Works.Alert.BADLY_HURT, title());
                warned = health < 0.35;
            }
            if (now % 100 < LOOK) bonus = Math.max(0, Teams.research(server, team()).bonus(NetherBook.GUARD));
            if (order == Watch.Order.FOLLOW) {
                ServerPlayer p = owner();
                // Away for now: it waits where it is
                if (p != null && p.isAlive() && !p.isSpectator() && (p.level().dimension() != land || Math.hypot(p.getX() - x, p.getZ() - z) > Watch.LOST || Math.abs(p.getY() - y) > 24) && p.onGround()) {
                    bring(p.serverLevel(), p.getX(), p.getY(), p.getZ());
                    return;
                }
            }
            if (body == null) {
                if (order == Watch.Order.PATROL && !Terrain.lives(level, x, y, z)) unseen(level);
                if (Terrain.lives(level, x, y, z)) appear(level);
            }
        }

        /** Writes down how its body is doing. */
        private void known() {
            x = body.getX();
            y = body.getY();
            z = body.getZ();
            yaw = body.getYRot();
            health = Mth.clamp(body.getHealth() / body.getMaxHealth(), 0.001, 1);
            name = body.getCustomName();
        }

        /** Puts it down somewhere else, body or not. */
        private void bring(ServerLevel to, double tx, double ty, double tz) {
            double[] off = Watch.place(rank + 1, monolith ? 4 : 2.5);
            if (body != null) {
                known();
                body.discard();
            }
            body = null;
            land = to.dimension();
            double floor = Terrain.floor(to, Mth.floor(tx + off[0]), Mth.floor(tz + off[1]), ty, 2, 6);
            boolean stands = !Double.isNaN(floor) && !Double.isInfinite(floor);
            x = stands ? tx + off[0] : tx;
            z = stands ? tz + off[1] : tz;
            y = stands ? floor : ty;
            nearest = Double.MAX_VALUE;
            noNearer = 0;
            setDirty();
            if (Terrain.lives(to, x, y, z)) appear(to);
        }

        private void appear(ServerLevel level) {
            if (rests) return;
            // As wild ones have none on Peaceful, so these rest as numbers until they are needed
            if (level.getDifficulty() == Difficulty.PEACEFUL) return;
            SkarnEntity e = SkarnEntity.create(level, kind(), GRADE, x, y, z, yaw);
            if (e == null) return;
            e.tune(true);
            e.mind = this;
            e.setHealth((float) Math.max(1, e.getMaxHealth() * health));
            e.setCustomName(name);
            if (level.addFreshEntity(e)) body = e;
        }

        /** On over land that sleeps, straight from point to point. */
        private void unseen(ServerLevel level) {
            if (route.size() < 2) return;
            BlockPos to = route.get(Math.floorMod(leg, route.size()));
            double dx = to.getX() + 0.5 - x, dz = to.getZ() + 0.5 - z, d = Math.hypot(dx, dz), step = Watch.UNSEEN * LOOK;
            if (d <= step + Watch.THERE) {
                on();
                return;
            }
            x += dx / d * step;
            z += dz / d * step;
            y = Lands.expected(level, Mth.floor(x), Mth.floor(z), y, (int) Mth.lerp(Math.min(1, step / d), y, to.getY()));
            yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90;
        }

        private void on() {
            int[] next = Watch.next(leg, way, flat(route));
            leg = next[0];
            way = next[1];
            waits = Watch.LOOKS_ROUND;
            nearest = Double.MAX_VALUE;
            noNearer = 0;
        }

        // -------------------------------------------------------------- the swarm asks

        @Override
        public void think(SkarnEntity self, ServerLevel level) {
            LivingEntity foe = foe(self, level);
            self.fight(foe);
            if (foe != null) {
                nearest = Double.MAX_VALUE;
                noNearer = 0;
                return;
            }
            double tx = post.getX() + 0.5, tz = post.getZ() + 0.5, close = 1.5;
            float pace = 0.7f;
            double[] off = Watch.place(rank, monolith ? 4 : 2.5);
            switch (order) {
                case STAY -> {
                    tx += off[0];
                    tz += off[1];
                }
                case FOLLOW -> {
                    ServerPlayer p = owner();
                    if (p == null || p.level() != level) return;
                    tx = p.getX();
                    tz = p.getZ();
                    close = Watch.HEEL + rank * 0.8;
                    if (self.distanceToSqr(p) > Watch.RUNS * Watch.RUNS) pace = 1;
                }
                case PATROL -> {
                    if (route.size() < 2) return;
                    if (waits > 0) {
                        waits -= 5;
                        return;
                    }
                    BlockPos p = route.get(Math.floorMod(leg, route.size()));
                    tx = p.getX() + 0.5;
                    tz = p.getZ() + 0.5;
                    close = Watch.THERE + rank;
                }
            }
            double d = Math.hypot(tx - self.getX(), tz - self.getZ());
            if (d <= close) {
                noNearer = 0;
                nearest = Double.MAX_VALUE;
                if (order == Watch.Order.PATROL) on();
                return;
            }
            self.walk(tx, tz, pace);
            if (d < nearest - 0.5) {
                nearest = d;
                noNearer = 0;
            } else if ((noNearer += 5) > 200) {
                // Something is in its way, and it breaks nothing
                noNearer = 0;
                nearest = Double.MAX_VALUE;
                if (order == Watch.Order.PATROL) on();
                else if (order == Watch.Order.FOLLOW) bring(level, tx, owner() == null ? self.getY() : owner().getY(), tz);
                else if (Chunks.there(level, post)) bring(level, tx, post.getY(), tz);
            }
        }

        /** How far off somebody is from what it guards. */
        private double off(LivingEntity e) {
            return switch (order) {
                case STAY -> Math.hypot(e.getX() - post.getX() - 0.5, e.getZ() - post.getZ() - 0.5);
                case FOLLOW -> owner() == null || owner().level() != e.level() ? 0 : Math.sqrt(owner().distanceToSqr(e));
                case PATROL -> {
                    if (route.size() < 2) yield 0;
                    BlockPos a = route.get(Math.floorMod(leg - way, route.size())), b = route.get(Math.floorMod(leg, route.size()));
                    yield Watch.off(e.getX(), e.getZ(), new double[] {a.getX(), a.getZ()}, new double[] {b.getX(), b.getZ()});
                }
            };
        }

        @Nullable
        private LivingEntity foe(SkarnEntity self, ServerLevel level) {
            LivingEntity having = self.foe(), best = null;
            double bestScore = Double.MAX_VALUE;
            int n = SkarnWorld.near(level, self.getX(), self.getZ(), Watch.LETS_GO, NEAR);
            for (int i = 0; i < n; i++) {
                SkarnEntity e = NEAR[i];
                NEAR[i] = null;
                if (!e.isAlive() || Math.abs(e.getY() - self.getY()) > 9) continue;
                double away = Math.sqrt(e.distanceToSqr(self)), off = off(e), score = Watch.score(away, off, e == having);
                if (score >= bestScore || !Watch.goes(away, off, e == having)) continue;
                best = e;
                bestScore = score;
            }
            if (best != null) return best;
            // The game's own monsters only once they are after somebody
            if (having != null && !(having instanceof SkarnEntity) && having.isAlive() && having.distanceToSqr(self) < 400) return having;
            if ((level.getGameTime() + self.getId()) % 4 != 0) return null;
            for (Mob m : level.getEntitiesOfClass(Mob.class, self.getBoundingBox().inflate(12, 4, 12), m -> m instanceof Enemy && !(m instanceof SkarnEntity) && m.isAlive() && m.getTarget() instanceof Player)) return m;
            return null;
        }

        /** What research makes of a blow: the longer they stand with somebody, the less it does. */
        @Override
        public float taken(SkarnEntity self, DamageSource source, float amount) {
            return source.getEntity() instanceof Player ? 0 : (float) (amount / (1 + bonus));
        }

        @Override
        public void died(SkarnEntity self, DamageSource source) {
            all.remove(this);
            setDirty();
            ServerPlayer p = owner();
            if (p != null) p.displayClientMessage(Txt.of("guard.fell", "%s has fallen", title()).withStyle(ChatFormatting.YELLOW), false);
        }

        // -------------------------------------------------------------- hands

        @Override
        public InteractionResult touched(SkarnEntity self, Player player, InteractionHand hand) {
            if (!(player instanceof ServerPlayer p) || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            ItemStack held = player.getItemInHand(hand);
            if (held.getItem() instanceof RepairKitItem) {
                return RepairKitItem.mend(player, hand, self, share -> {
                    if (self.getHealth() >= self.getMaxHealth()) return false;
                    self.setHealth((float) Math.min(self.getMaxHealth(), self.getHealth() + self.getMaxHealth() * Watch.KIT));
                    return true;
                });
            }
            boolean spanner = held.getItem() instanceof SpannerItem;
            if (!held.isEmpty() && !spanner) return InteractionResult.PASS;
            if (team() != Teams.team(p)) {
                p.displayClientMessage(Txt.of("guard.not_yours", "It looks past you. It belongs to others"), true);
                return InteractionResult.CONSUME;
            }
            if (spanner) {
                if (!p.isSecondaryUseActive()) return InteractionResult.PASS;
                health = Mth.clamp(self.getHealth() / self.getMaxHealth(), 0.001, 1);
                name = self.getCustomName();
                ItemStack out = TunedItem.of(monolith, health, name);
                self.discard();
                body = null;
                all.remove(this);
                setDirty();
                if (!p.getInventory().add(out)) p.drop(out, false);
                return InteractionResult.CONSUME;
            }
            owner = p.getUUID();
            tell(order.next(route.size() > 1), self.blockPosition());
            p.displayClientMessage(Txt.of("guard.does", "%s: %s. %s%% whole", title(), words(order), Math.round(100 * self.getHealth() / self.getMaxHealth())), true);
            Sounds.GUARD_ORDER.from(self, 1, order == Watch.Order.STAY ? 1 : order == Watch.Order.FOLLOW ? 1.19f : 1.5f);
            return InteractionResult.CONSUME;
        }

        void tell(Watch.Order now, BlockPos here) {
            order = now;
            if (now == Watch.Order.STAY) post = here.immutable();
            waits = 0;
            nearest = Double.MAX_VALUE;
            noNearer = 0;
            setDirty();
        }

        Component title() {
            return name != null ? name : Txt.of(monolith ? "guard.monolith" : "guard.ram", monolith ? "Stone Guard Monolith" : "Stone Guard Ram");
        }
    }

    static MutableComponent words(Watch.Order o) {
        return switch (o) {
            case STAY -> Txt.of("guard.stays", "guards this place");
            case FOLLOW -> Txt.of("guard.follows", "follows you");
            case PATROL -> Txt.of("guard.patrols", "walks its patrol");
        };
    }

    private static List<double[]> flat(List<BlockPos> route) {
        List<double[]> out = new ArrayList<>(route.size());
        for (BlockPos p : route) out.add(new double[] {p.getX(), p.getZ()});
        return out;
    }

    // ------------------------------------------------------------------ all of them

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally() || server.getTickCount() % LOOK != 0) return;
        Guards g = of(server);
        if (g.all.isEmpty()) return;
        // Who stands or walks with whom, in order, so that they keep out of each other's way
        Map<Object, Integer> ranks = new HashMap<>();
        for (Guard o : g.all) {
            Object with = o.order == Watch.Order.STAY ? o.post : o.order == Watch.Order.FOLLOW ? o.owner == null ? o.id : o.owner : o.route;
            o.rank = ranks.merge(with, 1, Integer::sum) - 1;
        }
        g.limit();
        long now = server.overworld().getGameTime();
        for (Guard o : List.copyOf(g.all)) o.look(now);
        g.setDirty();
    }

    /** Two teams may have become one, or the setting has been lowered: those that were woken last rest for as long as there are too many. */
    private void limit() {
        int[] teams = new int[all.size()];
        boolean[] monoliths = new boolean[all.size()];
        for (int i = 0; i < teams.length; i++) {
            teams[i] = all.get(i).team();
            monoliths[i] = all.get(i).monolith;
        }
        boolean[] up = Watch.up(teams, monoliths, AllSettings.STONE_GUARDS.whole());
        for (int i = 0; i < up.length; i++) {
            Guard g = all.get(i);
            if (g.rests == !up[i]) continue;
            g.rests = !up[i];
            ServerPlayer p = g.owner();
            if (p != null && g.rests) p.displayClientMessage(Txt.of("guard.rests", "%s rests: your team has more Stone Guards than it may have awake", g.title()).withStyle(ChatFormatting.YELLOW), false);
        }
    }

    /** What the guards of a team count together. */
    int count(int team) {
        int n = 0;
        for (Guard g : all) if (g.team() == team) n += Watch.weight(g.monolith);
        return n;
    }

    /**
     * Wakes one. Null if its team has as many as it may.
     *
     * @param owner null for nobody's in particular: then it is Everyone's
     */
    @Nullable
    Guard wake(ServerLevel level, double x, double y, double z, float yaw, boolean monolith, double health, @Nullable Component name, @Nullable UUID owner) {
        Guard g = new Guard();
        g.owner = owner;
        g.monolith = monolith;
        if (!Watch.fits(count(g.team()), monolith, AllSettings.STONE_GUARDS.whole())) return null;
        g.health = Mth.clamp(health, 0.001, 1);
        g.name = name;
        g.land = level.dimension();
        g.x = x;
        g.y = y;
        g.z = z;
        g.yaw = yaw;
        g.post = BlockPos.containing(x, y, z);
        all.add(g);
        setDirty();
        if (Terrain.lives(level, x, y, z)) g.appear(level);
        Sounds.GUARD_WAKE.at(level, x, y + 1, z);
        return g;
    }

    /** The guards a player's orders on the map are for: those that follow them, or else the one of theirs that is nearest to the place. */
    private List<Guard> meant(ServerPlayer p, BlockPos at) {
        List<Guard> out = new ArrayList<>();
        Guard near = null;
        int team = Teams.team(p);
        for (Guard g : all) {
            if (g.order == Watch.Order.FOLLOW && p.getUUID().equals(g.owner)) {
                // Still in the world the player has come from: it has to be here before it can be sent anywhere here. Who flies has nothing for it to stand on yet
                if (g.land != p.level().dimension() && p.onGround() && p.isAlive()) g.bring(p.serverLevel(), p.getX(), p.getY(), p.getZ());
                if (g.land == p.level().dimension()) out.add(g);
            }
            if (g.team() != team || g.land != p.level().dimension()) continue;
            if (near == null || Math.hypot(g.x - at.getX(), g.z - at.getZ()) < Math.hypot(near.x - at.getX(), near.z - at.getZ())) near = g;
        }
        if (out.isEmpty() && near != null) out.add(near);
        return out;
    }

    /** The map knows heights only where it has been. */
    private static BlockPos ground(ServerPlayer p, BlockPos at) {
        return at.getY() != 0 ? at : at.atY(Lands.expected(p.serverLevel(), at.getX(), at.getZ(), p.getY(), p.getBlockY()));
    }

    private static void stand(ServerPlayer p, BlockPos at) {
        BlockPos to = ground(p, at);
        List<Guard> who = of(p.server).meant(p, to);
        for (Guard g : who) g.tell(Watch.Order.STAY, to);
        p.displayClientMessage(who.isEmpty() ? none() : Txt.of("guard.sent", "%s of your Stone Guards go there and guard it", who.size()), true);
    }

    private static MutableComponent none() {
        return Txt.of("guard.none", "You have no Stone Guards here");
    }

    /** Each click within half a minute of the last adds a point. */
    private static void patrol(ServerPlayer p, BlockPos at) {
        Guards all = of(p.server);
        BlockPos to = ground(p, at);
        long now = p.server.overworld().getGameTime();
        Sketch s = SKETCHES.get(p.getUUID());
        if (s == null || now - s.at > 600 || s.points.size() >= Watch.POINTS) {
            List<Guard> who = all.meant(p, to);
            if (who.isEmpty()) {
                p.displayClientMessage(none(), true);
                return;
            }
            s = new Sketch(who.stream().map(g -> g.id).toList(), new ArrayList<>(), now);
        } else if (Math.hypot(s.points.get(s.points.size() - 1).getX() - to.getX(), s.points.get(s.points.size() - 1).getZ() - to.getZ()) > Watch.FAR) {
            p.displayClientMessage(Txt.of("guard.far", "Too far from the last point. At most %s blocks", (int) Watch.FAR), true);
            return;
        }
        s.points.add(to);
        SKETCHES.put(p.getUUID(), new Sketch(s.who, s.points, now));
        for (Guard g : all.all) {
            if (!s.who.contains(g.id)) continue;
            g.route = s.points;
            if (s.points.size() < 2) continue;
            g.leg = 0;
            g.way = 1;
            g.tell(Watch.Order.PATROL, to);
        }
        p.displayClientMessage(s.points.size() < 2 ? Txt.of("guard.first", "First point of the patrol. Now the next one") : Txt.of("guard.points", "%s Stone Guards walk a patrol of %s points", s.who.size(), s.points.size()), true);
    }

    private static void call(ServerPlayer p, BlockPos at) {
        int n = 0;
        for (Guard g : of(p.server).all) {
            if (!p.getUUID().equals(g.owner)) continue;
            g.tell(Watch.Order.FOLLOW, at);
            n++;
        }
        p.displayClientMessage(n == 0 ? none() : Txt.of("guard.called", "%s Stone Guards come to you", n), true);
    }

    /** For the works map: where they are, and the ways of those on patrol. */
    private static void map(ServerLevel level, Works.MapSink out) {
        for (Guard g : of(level.getServer()).all) {
            if (g.land != level.dimension()) continue;
            if (out.sees(g.x, g.z)) out.mark(g.x, g.z, g.yaw, g.rests ? 0xFF6F7F7D : 0xFF2FB5AB, g.rests ? Txt.of("guard.map_rests", "%s: rests, there are too many", g.title())
                    : Txt.of("guard.map", "%s: %s%% whole", g.title(), Math.round(g.health * 100)));
            if (g.order != Watch.Order.PATROL) continue;
            for (int i = 0; i + 1 < g.route.size(); i++) line(out, g.route.get(i), g.route.get(i + 1));
            if (Watch.loops(flat(g.route))) line(out, g.route.get(g.route.size() - 1), g.route.get(0));
        }
    }

    private static void line(Works.MapSink out, BlockPos a, BlockPos b) {
        if (out.sees(a.getX(), a.getZ()) || out.sees(b.getX(), b.getZ())) out.line(a.getX() + 0.5, a.getZ() + 0.5, b.getX() + 0.5, b.getZ() + 0.5, 0x902FB5AB);
    }

    static void init() {
        Works.mapOrder("guard_post", Txt.of("guard.map_post", "Stone Guards: guard this place"), "clamorworks:tuned_ram", Guards::stand);
        Works.mapOrder("guard_patrol", Txt.of("guard.map_patrol", "Stone Guards: patrol, next point"), "clamorworks:tuned_monolith", Guards::patrol);
        Works.mapOrder("guard_call", Txt.of("guard.map_call", "Stone Guards: come to me"), "minecraft:bell", Guards::call);
        Works.mapLayer("guards", Txt.of("guard.layer", "Stone Guards"), "clamorworks:tuned_ram", Guards::map);
    }

    static void clear() {
        SKETCHES.clear();
    }

    // ------------------------------------------------------------------ for the demo

    /** How many there are within so many blocks of a place, bodies and all, and how whole they are together: {count, percent}. */
    public static int[] near(ServerLevel level, BlockPos at, double radius) {
        int n = 0;
        double whole = 0;
        for (Guard g : of(level.getServer()).all) {
            if (g.land != level.dimension() || Math.hypot(g.x - at.getX(), g.z - at.getZ()) > radius) continue;
            n++;
            whole += g.health;
        }
        return new int[] {n, n == 0 ? 0 : (int) Math.round(whole / n * 100)};
    }

    /** Wakes one that is nobody's, whatever the limit says; for the demo. */
    public static void put(ServerLevel level, BlockPos at, boolean monolith) {
        Guards g = of(level.getServer());
        Guard o = g.new Guard();
        o.monolith = monolith;
        o.land = level.dimension();
        o.x = at.getX() + 0.5;
        o.y = at.getY();
        o.z = at.getZ() + 0.5;
        o.post = at.immutable();
        g.all.add(o);
        g.setDirty();
        if (Terrain.lives(level, o.x, o.y, o.z)) o.appear(level);
    }

    /** Takes away all that are nobody's within so many blocks: before the demo is built again. */
    public static void clear(ServerLevel level, BlockPos at, double radius) {
        Guards g = of(level.getServer());
        g.all.removeIf(o -> {
            if (o.owner != null || o.land != level.dimension() || Math.hypot(o.x - at.getX(), o.z - at.getZ()) > radius) return false;
            if (o.body != null) o.body.discard();
            return true;
        });
        g.setDirty();
    }

    // ------------------------------------------------------------------ saving

    private static Guards load(CompoundTag tag, HolderLookup.Provider registries) {
        Guards out = new Guards();
        ListTag list = tag.getList("guards", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Guard g = out.new Guard();
            if (t.hasUUID("id")) g.id = t.getUUID("id");
            if (t.hasUUID("owner")) g.owner = t.getUUID("owner");
            g.monolith = t.getBoolean("monolith");
            if (t.contains("name")) g.name = Component.Serializer.fromJson(t.getString("name"), registries);
            g.health = Mth.clamp(t.getDouble("health"), 0.001, 1);
            ResourceLocation land = ResourceLocation.tryParse(t.getString("land"));
            if (land != null) g.land = ResourceKey.create(Registries.DIMENSION, land);
            g.x = t.getDouble("x");
            g.y = t.getDouble("y");
            g.z = t.getDouble("z");
            g.yaw = t.getFloat("yaw");
            g.order = Watch.Order.of(t.getInt("order"));
            g.post = Spot.get(t, "post");
            for (long p : io.github.pirut.clamorworks.core.Spots.in(t.getLongArray("route"))) if (g.route.size() < Watch.POINTS) g.route.add(Spot.of(p));
            g.leg = g.route.isEmpty() ? 0 : Math.floorMod(t.getInt("leg"), g.route.size());
            g.way = t.getInt("way") < 0 ? -1 : 1;
            out.all.add(g);
        }
        return out;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Guard g : all) {
            CompoundTag t = new CompoundTag();
            t.putUUID("id", g.id);
            if (g.owner != null) t.putUUID("owner", g.owner);
            t.putBoolean("monolith", g.monolith);
            if (g.name != null) t.putString("name", Component.Serializer.toJson(g.name, registries));
            t.putDouble("health", g.health);
            t.putString("land", g.land.location().toString());
            t.putDouble("x", g.x);
            t.putDouble("y", g.y);
            t.putDouble("z", g.z);
            t.putFloat("yaw", g.yaw);
            t.putInt("order", g.order.ordinal());
            Spot.put(t, "post", g.post);
            t.putLongArray("route", io.github.pirut.clamorworks.core.Spots.out(g.route.stream().mapToLong(Spot::key).toArray()));
            t.putInt("leg", g.leg);
            t.putInt("way", g.way);
            list.add(t);
        }
        tag.put("guards", list);
        return tag;
    }
}
