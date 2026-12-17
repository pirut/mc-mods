package io.github.pirut.microcosmshots;

import static io.github.pirut.microcosmshots.ShotsMod.*;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.microcosm.Giants;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.net.GiantsPayload;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** A full-size cow walks west over a stationary Survival player. Only the cow receives movement inputs. */
final class CowWalk extends Goal {
    private final Vec3 spot;
    private final CompletableFuture<Void> visible = new CompletableFuture<>();
    private final CompletableFuture<Void> approaching = new CompletableFuture<>();
    private final CompletableFuture<Void> landed = new CompletableFuture<>();
    private Cow cow;
    private BlockPos feet;
    private Vec3 home;
    private float yaw, pitch, health, beforeBrush;
    private int damageBefore, groundedSamples, sentSamples;
    private boolean flying;
    private ListTag inventory;
    private GameType mode;
    private BiConsumer<ServerPlayer, GiantsPayload> send;
    private boolean walking, brushed;
    private double peak;

    CowWalk(BlockPos start) {
        spot = start.offset(1, 0, 5).getBottomCenter();
    }

    // Just south of the tour patch. The pumpkin, wall and the other animals are all off the sight line.
    static void meadow(ServerLevel level, BlockPos start) {
        for (BlockPos pos : BlockPos.betweenClosed(start.offset(0, 0, 4), start.offset(5, 0, 6))) {
            for (int dy = 0; dy < 4; dy++) level.setBlock(pos.above(dy), Blocks.AIR.defaultBlockState(), 18);
            level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 18);
        }
    }

    Vec3 prepare() throws Exception {
        feet = call(() -> {
            var slot = Slots.CLIENT.atReal(mc().player.getBlockX(), mc().player.getBlockZ());
            return BlockPos.containing(slot.toRealX(spot.x), slot.toRealY(spot.y) + InPlace.RELIEF, slot.toRealZ(spot.z));
        });
        server((level, p) -> {
            home = p.position();
            mode = p.gameMode.getGameModeForPlayer();
            yaw = p.getYRot();
            pitch = p.getXRot();
            health = p.getHealth();
            flying = p.getAbilities().flying;
            inventory = p.getInventory().save(new ListTag());
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(level, feet.getX(), feet.getY() + 12, feet.getZ(), -90, -17);
        });
        waitClient("tiny meadow loaded", () -> {
            var cubes = CubicLevel.of(mc().level);
            for (int dx = -32; dx <= 32; dx += 16)
                for (int dz : new int[] {-12, 12})
                    for (int dy : new int[] {-1, 15, 31})
                        if (!cubes.isLoaded(feet.offset(dx, dy, dz))) return false;
            return true;
        });
        server((level, p) -> {
            // Level the landing strip above the hills and clear nearby trees out of the frame.
            for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-32, 0, -4), feet.offset(32, 0, 4))) {
                level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), 18);
            }
            // The near edge of a cap can cover the cow's face while leaving the centre ray clear.
            for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-32, 0, -12), feet.offset(32, 31, 12)))
                if (!level.getBlockState(pos).isAir()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
        });
        waitClient("level grass underfoot", () -> mc().level.getBlockState(feet.below()).is(Blocks.GRASS_BLOCK)
                && mc().level.getBlockState(feet.west(24).below()).is(Blocks.GRASS_BLOCK));
        server((level, p) -> {
            p.setGameMode(GameType.SURVIVAL);
            p.teleportTo(level, feet.getX(), feet.getY(), feet.getZ(), -90, -17);
            cow = EntityType.COW.create(level);
            cow.moveTo(spot.x + 2.5, spot.y, spot.z, 135, 0);
            cow.yHeadRot = cow.yBodyRot = 135;
            cow.goalSelector.removeAllGoals(goal -> true);
            cow.goalSelector.addGoal(0, this);
            if (!level.addFreshEntity(cow)) throw new IllegalStateException("could not add the meadow cow");
            // Giants sends its list immediately after brush(), before the marked velocity goes to the client.
            send = Giants.sender;
            Giants.sender = (player, payload) -> {
                send.accept(player, payload);
                if (player == p && !payload.tiny() && payload.giants().stream().anyMatch(g -> g.id() == cow.getId())) sample(player);
            };
        });
        visible.get(30, TimeUnit.SECONDS);
        waitClient("standing on the meadow in Survival", () -> standing(mc().player, mc().gameMode.getPlayerMode())
                && mc().player.position().distanceToSqr(Vec3.atLowerCornerOf(feet)) < 0.01);
        // Let the renderer replace the old foreground meshes after the teleport and clearing.
        Thread.sleep(3000);
        return Vec3.atLowerCornerOf(feet).add(2.5 * MicroSpace.SCALE, MicroSpace.SCALE - InPlace.RELIEF, 0);
    }

    void approach() throws Exception {
        server((level, p) -> {
            if (!standing(p, p.gameMode.getGameModeForPlayer()) || p.position().distanceToSqr(Vec3.atLowerCornerOf(feet)) >= 0.01
                    || !cow.onGround() || cow.getScale() != 1)
                throw new IllegalStateException("cow or player not standing on the meadow");
            beforeBrush = p.getHealth();
            damageBefore = p.getStats().getValue(Stats.CUSTOM, Stats.DAMAGE_TAKEN);
            LOG.info("[shots] cow walking from {} towards {}, Survival health {}, damage stat {}", cow.position(), spot, beforeBrush, damageBefore);
            walking = true;
        });
        approaching.get(15, TimeUnit.SECONDS);
    }

    @Override public boolean canUse() { return walking && cow.getX() > spot.x; }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void tick() {
        cow.getMoveControl().setWantedPosition(spot.x - 1, spot.y, spot.z, 0.75);
    }

    private void sample(ServerPlayer p) {
        sentSamples++;
        if (cow.onGround()) visible.complete(null);
        if ((!walking && !brushed) || landed.isDone()) return;
        double gap = cow.getX() - spot.x;
        if (gap < 1.7 && approaching.complete(null)) LOG.info("[shots] cow approaching at {}", cow.position());
        if (!brushed) {
            Vec3 impulse = p.getDeltaMovement();
            if (gap < 0) {
                walking = false;
                landed.completeExceptionally(new IllegalStateException("cow passed the player without a server brush"));
                return;
            }
            if (gap > 0.5 || cow.xo <= cow.getX() || !p.hurtMarked || impulse.x >= -0.1) return;
            LOG.info("[shots] cow brushed player at {}, server impulse {}", cow.position(), impulse);
            brushed = true;
            walking = false;
        }
        peak = Math.max(peak, p.getY() - feet.getY());
        // The server can report onGround one movement packet before the final descent.
        if (!clearOfCow(p, p.gameMode.getGameModeForPlayer())) groundedSamples = 0;
        else if (++groundedSamples == 3) landed.complete(null);
    }

    private boolean standing(Player p, GameType game) {
        var abilities = p.getAbilities();
        return game == GameType.SURVIVAL && p.isAlive() && !abilities.flying && !p.mayFly() && !abilities.invulnerable
                && p.onGround() && p.getY() == feet.getY()
                && Math.abs(p.getBlockX() - feet.getX()) <= 32 && Math.abs(p.getBlockZ() - feet.getZ()) <= 4
                && p.level().getBlockState(p.blockPosition().below()).is(Blocks.GRASS_BLOCK);
    }

    private boolean clearOfCow(Player p, GameType game) {
        return p.getX() < feet.getX() - 1 && standing(p, game);
    }

    void checkLanding() throws Exception {
        try {
            landed.get(15, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            throw new IllegalStateException("no stable server landing after the cow approached", timeout);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        int previous = -1, stable = 0;
        while (System.nanoTime() < deadline) {
            int tick = call(() -> clearOfCow(mc().player, mc().gameMode.getPlayerMode()) ? mc().player.tickCount : -1);
            if (tick < 0) stable = 0;
            else if (tick != previous && ++stable == 3) return;
            previous = tick;
            Thread.sleep(50);
        }
        throw new IllegalStateException("client missed the level Survival landing");
    }

    // Take the aftermath picture first. Regeneration can hide a hit from the health bar, but not the stat.
    void checkDamage() throws Exception {
        boolean clientLanded = call(() -> clearOfCow(mc().player, mc().gameMode.getPlayerMode()));
        server((level, p) -> {
            int damage = p.getStats().getValue(Stats.CUSTOM, Stats.DAMAGE_TAKEN);
            LOG.info("[shots] cow shove moved {} west, rose {}, Survival health {} -> {}, damage stat {} -> {}",
                    feet.getX() - p.getX(), peak, beforeBrush, p.getHealth(), damageBefore, damage);
            if (!clientLanded || !clearOfCow(p, p.gameMode.getGameModeForPlayer()))
                throw new IllegalStateException("missed the level Survival landing");
            if (damage != damageBefore || p.getHealth() < beforeBrush)
                throw new IllegalStateException("cow shove hurt the player on a level landing");
        });
    }

    void restore(ServerLevel level, ServerPlayer p) {
        if (send != null) Giants.sender = send;
        if (cow != null) {
            BlockPos pos = cow.blockPosition();
            var cubes = CubicLevel.of(level);
            LOG.info("[shots] cow ageTicks={} sentToPlayer={} grounded={} cowCubeLoaded={} footingCubeLoaded={} tracked={} entityTicking={}",
                    cow.tickCount, sentSamples, cow.onGround(), cubes.isLoaded(pos), cubes.isLoaded(pos.below()),
                    level.getEntity(cow.getId()) == cow, level.isPositionEntityTicking(pos));
            BlockPos under = BlockPos.containing(p.getX(), p.getY() - 0.01, p.getZ());
            LOG.info("[shots] cow ended at {}, brushed={}, server={} expected Y={} ground={} on {} flying={} mayfly={} health={} damage stat={}",
                    cow.position(), brushed, p.position(), feet.getY(), p.onGround(), level.getBlockState(under).getBlock(),
                    p.getAbilities().flying, p.mayFly(), p.getHealth(), p.getStats().getValue(Stats.CUSTOM, Stats.DAMAGE_TAKEN));
            cow.discard();
        }
        if (home == null) return;
        p.setGameMode(mode);
        p.setHealth(health);
        if (!inventory.equals(p.getInventory().save(new ListTag()))) p.getInventory().load(inventory);
        p.getAbilities().flying = flying;
        p.onUpdateAbilities();
        p.teleportTo(level, home.x, home.y, home.z, yaw, pitch);
    }
}
