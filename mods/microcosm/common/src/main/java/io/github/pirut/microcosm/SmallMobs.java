package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import io.github.pirut.microcosm.mixin.MobAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The small world has animals and monsters of its own, the size of a small player: sheep, cows, pigs and chickens
 * graze on the small meadows by day, and zombies and spiders come out on them in the dark. They are the game's own
 * mobs, made small: they walk the small ground, are hit and killed, hit back, and drop what they always drop. They are
 * there only round small players, and are gone again when no small player is near.
 *
 * <p>The game's own mobs find their way block by block of the normal world, where a small mob is always in the one
 * block. So these are steered here instead: straight towards where they are going, hopping whatever small block is
 * in the way.
 */
public final class SmallMobs {
    private SmallMobs() {}

    /** The tag on a small mob: one that turns up with the tag but was not made in this run of the game is from a save, and is removed. */
    public static final String TAG = "microcosm.small_mob";
    private static final ResourceLocation SIZE = Microcosm.id("small_mob");
    /** How many there are round one small player at the most, and how far from them, in small blocks, they are made and kept. */
    private static final int MOST = 10;
    private static final double NEAR = 18, FAR = 70, GONE = 150;
    private static final double SMALL = InPlace.SMALL;
    private static final Set<UUID> MADE = new HashSet<>();
    private static final List<EntityType<? extends Mob>> BY_DAY = List.of(EntityType.SHEEP, EntityType.SHEEP, EntityType.COW, EntityType.PIG, EntityType.CHICKEN, EntityType.CHICKEN);
    private static final List<EntityType<? extends Mob>> BY_NIGHT = List.of(EntityType.ZOMBIE, EntityType.ZOMBIE, EntityType.SPIDER);
    private static int made;

    /** How many small mobs have been made since the game started, for tests. */
    public static int made() { return made; }

    /** Run once a server tick. */
    static void tick(MinecraftServer server, ServerLevel level, MicroTerrain terrain) {
        int time = server.getTickCount();
        if (time % 20 == 7) {
            for (ServerPlayer player : level.players()) {
                if (!Shrinking.small(player) || player.isSpectator() || Shrinking.onTrip(player)) continue;
                try {
                    spawnNear(level, terrain, player);
                    if (Extras.VILLAGERS.on()) settle(level, terrain, player);
                } catch (RuntimeException failure) {
                    Microcosm.LOGGER.debug("No small mob could be made near {}", player.getScoreboardName(), failure);
                }
            }
        }
        if (time % 40 == 13) {
            List<Mob> gone = new java.util.ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (!(entity instanceof Mob mob) || !mob.getTags().contains(TAG)) continue;
                if (!MADE.contains(mob.getUUID()) || !nearSmallPlayer(level, mob, GONE)) gone.add(mob);
            }
            for (Mob mob : gone) mob.discard();
            if (MADE.size() > 4096) MADE.clear();
        }
    }

    private static boolean nearSmallPlayer(ServerLevel level, Entity entity, double within) {
        double reach = within * SMALL;
        for (ServerPlayer player : level.players()) {
            if (Shrinking.small(player) && player.distanceToSqr(entity) <= reach * reach) return true;
        }
        return false;
    }

    private static void spawnNear(ServerLevel level, MicroTerrain terrain, ServerPlayer player) {
        AABB round = player.getBoundingBox().inflate(GONE * SMALL);
        int have = level.getEntitiesOfClass(Mob.class, round, mob -> mob.getTags().contains(TAG) && !mob.getTags().contains(VILLAGER)).size();
        if (have >= MOST) return;
        RandomSource random = player.getRandom();
        boolean dark = level.isNight() || level.getMaxLocalRawBrightness(player.blockPosition()) < 5;
        for (int tries = 0; tries < 6; tries++) {
            double angle = random.nextDouble() * Math.PI * 2, far = (NEAR + random.nextDouble() * (FAR - NEAR)) * SMALL;
            double x = player.getX() + Math.cos(angle) * far, z = player.getZ() + Math.sin(angle) * far;
            Vec3 spot = standing(level, terrain, x, player.getY(), z);
            if (spot == null) continue;
            List<EntityType<? extends Mob>> kinds = dark ? BY_NIGHT : BY_DAY;
            if (!(dark ? Extras.MONSTERS : Extras.ANIMALS).on()) return;
            Mob mob = spawn(level, kinds.get(random.nextInt(kinds.size())), spot, random.nextFloat() * 360);
            if (mob != null) return;
        }
    }

    /** The tag on a small villager, who lives in a village and is not counted among the animals. */
    private static final String VILLAGER = "microcosm.small_villager";
    private static final int VILLAGERS = 4;
    private static final List<net.minecraft.world.entity.npc.VillagerProfession> TRADES = List.of(net.minecraft.world.entity.npc.VillagerProfession.FARMER,
            net.minecraft.world.entity.npc.VillagerProfession.LIBRARIAN, net.minecraft.world.entity.npc.VillagerProfession.CLERIC,
            net.minecraft.world.entity.npc.VillagerProfession.TOOLSMITH, net.minecraft.world.entity.npc.VillagerProfession.CARTOGRAPHER,
            net.minecraft.world.entity.npc.VillagerProfession.FLETCHER);

    /** A small village a small player comes near has small villagers in it: each with a trade, ambling about between the houses. */
    private static void settle(ServerLevel level, MicroTerrain terrain, ServerPlayer player) {
        int scale = MicroSpace.SCALE;
        net.minecraft.core.BlockPos feet = player.blockPosition();
        for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            int bx = feet.getX() + dx, by = feet.getY() + dy, bz = feet.getZ() + dz;
            io.github.pirut.microcosm.gen.Wonders.Built built = io.github.pirut.microcosm.gen.Wonders.of(terrain, bx, by, bz);
            if (built == null || built.kind != io.github.pirut.microcosm.gen.Wonders.Kind.VILLAGE) continue;
            double cx = bx + 0.5, cy = by + (double) built.floor() / scale, cz = bz + 0.5;
            // Only where they would not be sent away again for being far from anyone small.
            if (player.distanceToSqr(cx, cy, cz) > (GONE - 45) * SMALL * (GONE - 45) * SMALL) continue;
            AABB village = new AABB(bx, by, bz, bx + 1, by + 1, bz + 1);
            if (level.getEntitiesOfClass(Mob.class, village, mob -> mob.getTags().contains(VILLAGER)).size() >= VILLAGERS) continue;
            RandomSource random = player.getRandom();
            double angle = random.nextDouble() * Math.PI * 2, far = (4 + random.nextDouble() * 9) * SMALL;
            Vec3 spot = standing(level, terrain, cx + Math.cos(angle) * far, cy, cz + Math.sin(angle) * far);
            if (spot == null) continue;
            Mob mob = spawn(level, EntityType.VILLAGER, spot, random.nextFloat() * 360);
            if (mob instanceof net.minecraft.world.entity.npc.Villager villager) {
                villager.addTag(VILLAGER);
                // What a villager does all day is worked out block by block of the normal world; a small one ambles instead, and keeps its trade.
                villager.getBrain().removeAllBehaviors();
                villager.setVillagerData(villager.getVillagerData().setProfession(TRADES.get(random.nextInt(TRADES.size()))).setLevel(2));
                villager.setVillagerXp(10);
            }
            return;
        }
    }

    /** A place to stand near a spot: on solid small ground, in the open, with room for a body; null where there is none. */
    private static @Nullable Vec3 standing(ServerLevel level, MicroTerrain terrain, double x, double y, double z) {
        int scale = MicroSpace.SCALE;
        terrain = terrain.near(net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(z));
        int ix = MicroSpace.small(x), iz = MicroSpace.small(z), feet = (int) Math.floor(y * scale);
        for (int iy = feet + 14; iy >= feet - 14; iy--) {
            BlockState under = InPlace.block(level, terrain, ix, iy - 1, iz);
            if (under == null || !under.blocksMotion()) continue;
            for (int up = 0; up < 3; up++) {
                BlockState here = InPlace.block(level, terrain, ix, iy + up, iz);
                // Not in the sea, a wall or a plant's stalk.
                if (here == null || here.blocksMotion() || !here.getFluidState().isEmpty()) return null;
            }
            return new Vec3(terrain.placeX(ix) + 0.5 / scale, (double) iy / scale, terrain.placeZ(iz) + 0.5 / scale);
        }
        return null;
    }

    /** Makes one small mob of a kind at a spot of the normal world, standing; null where it cannot be made. For tests too. */
    public static @Nullable Mob spawn(ServerLevel level, EntityType<? extends Mob> kind, Vec3 spot, float yaw) {
        Mob mob = kind.create(level);
        if (mob == null) return null;
        AttributeInstance size = mob.getAttribute(Attributes.SCALE);
        if (size == null) {
            mob.discard();
            return null;
        }
        size.setBaseValue(SMALL);
        // It steps up as little as it is tall, and a fall off a block's edge, 128 small blocks, is slow and harmless.
        modify(mob.getAttribute(Attributes.STEP_HEIGHT), SMALL - 1);
        modify(mob.getAttribute(Attributes.FALL_DAMAGE_MULTIPLIER), -1);
        modify(mob.getAttribute(Attributes.FOLLOW_RANGE), SMALL - 1);
        mob.moveTo(spot.x, spot.y, spot.z, yaw, 0);
        mob.addTag(TAG);
        MobAccess mind = (MobAccess) mob;
        mind.microcosm$goals().removeAllGoals(goal -> true);
        mind.microcosm$targets().removeAllGoals(goal -> true);
        mind.microcosm$goals().addGoal(1, mob instanceof Enemy ? new Hunt(mob) : new Graze(mob));
        MADE.add(mob.getUUID());
        if (!level.addFreshEntity(mob)) return null;
        made++;
        return mob;
    }

    private static void modify(@Nullable AttributeInstance attribute, double amount) {
        if (attribute != null) attribute.addOrUpdateTransientModifier(new AttributeModifier(SIZE, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    /** Steering: straight for a spot at the mob's own height, with a hop when something small is in the way. */
    private abstract static class Steered extends Goal {
        final Mob mob;
        private int stuck;

        Steered(Mob mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override public boolean canUse() { return true; }
        @Override public boolean requiresUpdateEveryTick() { return true; }

        void walkTo(double x, double z, double speed) {
            mob.getMoveControl().setWantedPosition(x, mob.getY(), z, speed);
            if (mob.horizontalCollision && mob.onGround()) {
                mob.getJumpControl().jump();
                stuck++;
            } else if (stuck > 0) {
                stuck--;
            }
        }

        /** Whether it has been hopping at a wall for a while: time to go somewhere else. */
        boolean walled() {
            if (stuck < 30) return false;
            stuck = 0;
            return true;
        }
    }

    /** An animal: ambles to a spot a little way off, stands a while, ambles on. */
    private static final class Graze extends Steered {
        private double toX, toZ;
        private int walking, standing = 20;

        Graze(Mob mob) { super(mob); }

        @Override public void tick() {
            if (standing > 0) {
                standing--;
                return;
            }
            if (walking <= 0) {
                double angle = mob.getRandom().nextDouble() * Math.PI * 2, far = (4 + mob.getRandom().nextDouble() * 12) * SMALL;
                toX = mob.getX() + Math.cos(angle) * far;
                toZ = mob.getZ() + Math.sin(angle) * far;
                walking = 160;
            }
            double dx = toX - mob.getX(), dz = toZ - mob.getZ();
            if (--walking <= 0 || dx * dx + dz * dz < SMALL * SMALL * 0.5 || walled()) {
                walking = 0;
                standing = 40 + mob.getRandom().nextInt(120);
                return;
            }
            walkTo(toX, toZ, 1.0);
        }
    }

    /** A monster: makes for the nearest small player in sight of it and hits them when it is on them; else it ambles. */
    private static final class Hunt extends Steered {
        private double toX, toZ;
        private int walking, rest;

        Hunt(Mob mob) { super(mob); }

        @Override public void tick() {
            if (rest > 0) rest--;
            ServerPlayer prey = null;
            double best = 24 * SMALL;
            best *= best;
            if (mob.level() instanceof ServerLevel level) {
                for (ServerPlayer player : level.players()) {
                    if (!Shrinking.small(player) || player.isCreative() || player.isSpectator() || !player.isAlive()) continue;
                    double far = player.distanceToSqr(mob);
                    if (far < best) {
                        best = far;
                        prey = player;
                    }
                }
            }
            if (prey != null) {
                mob.getLookControl().setLookAt(prey, 30, 30);
                double reach = (mob.getBbWidth() + prey.getBbWidth()) * 0.5 + 0.7 * SMALL;
                if (best <= reach * reach) {
                    if (rest <= 0) {
                        rest = 20;
                        mob.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                        mob.doHurtTarget(prey);
                    }
                } else {
                    walkTo(prey.getX(), prey.getZ(), 1.15);
                }
                return;
            }
            if (walking <= 0) {
                double angle = mob.getRandom().nextDouble() * Math.PI * 2, far = (6 + mob.getRandom().nextDouble() * 14) * SMALL;
                toX = mob.getX() + Math.cos(angle) * far;
                toZ = mob.getZ() + Math.sin(angle) * far;
                walking = 120 + mob.getRandom().nextInt(200);
            }
            double dx = toX - mob.getX(), dz = toZ - mob.getZ();
            if (--walking < 100 || dx * dx + dz * dz < SMALL * SMALL * 0.5 || walled()) {
                // Standing about for the rest of the time.
                if (walking <= 0) walking = 0;
                return;
            }
            walkTo(toX, toZ, 0.8);
        }
    }
}
