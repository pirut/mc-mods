package io.github.pirut.microcosmsmoke;

import static io.github.pirut.microcosmsmoke.Smoke.call;
import static io.github.pirut.microcosmsmoke.Smoke.mc;
import static io.github.pirut.microcosmsmoke.Smoke.onServer;
import static io.github.pirut.microcosmsmoke.Smoke.run;
import static io.github.pirut.microcosmsmoke.Smoke.serverPlayer;
import static io.github.pirut.microcosmsmoke.Survival.await;
import static io.github.pirut.microcosmsmoke.Survival.check;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.Microcosm;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.slf4j.LoggerFactory;

/** Locate the seeded flowers, then interact with the blocks and loose items in the live world. */
final class GardenSmoke {
    private GardenSmoke() {}

    private record View(BlockPos feet, BlockPos head, double score) {}

    static void gather(Expedition expedition, BlockPos patch, Block bell, Item drop, String name) throws Exception {
        var views = onServer(() -> views(patch, bell));
        check(views.size() >= 3, "too few reachable " + bell + " on " + patch + ": " + views);
        var first = views.getFirst();
        stand(first.feet);
        await("natural glowing " + name, () -> call(() -> mc().level.getBlockState(first.head).is(bell)
                && mc().level.getBrightness(LightLayer.BLOCK, first.head.above()) > 0)
                && onServer(() -> serverPlayer().serverLevel().getBrightness(LightLayer.BLOCK, first.head.above()) > 0));
        // Leave room above the blossom and put the stem and the rest of its clump against the sky.
        run(() -> look(Vec3.atCenterOf(first.head).add(0, -0.65, 0)));
        expedition.hero(name + "-day", 5000);
        expedition.hero(name + "-dusk", 12600);
        for (int i = 0; i < 3; i++) {
            View view = views.get(i);
            if (i != 0) stand(view.feet);
            dig(view.head, bell, drop);
            if (i == 0) {
                Survival.earned(name.equals("dewbell") ? "dew_silk" : "sun_resin");
                Expedition.unlocked(name.equals("dewbell") ? "petal_sail" : "sun_sail");
                if (name.equals("dewbell")) Expedition.unlocked("field_lantern");
            }
        }
    }

    // Use the layout only to locate candidates. Require the generated cube to contain the very same head.
    private static List<View> views(BlockPos patch, Block bell) {
        var level = serverPlayer().serverLevel();
        var generator = Microcosm.generator(level);
        var slot = generator.slots().of(patch.getX(), patch.getY(), patch.getZ());
        var base = BlockPos.containing(slot.toRealX(patch.getX()), slot.toRealY(patch.getY()), slot.toRealZ(patch.getZ()));
        var heads = new ArrayList<BlockPos>();
        generator.terrain().garden(patch.getX(), patch.getY(), patch.getZ()).each((x, y, z, foot, state) -> {
            if (state.is(bell)) heads.add(base.offset(x, y, z));
        });
        check(!heads.isEmpty() && heads.size() <= 24 && bell.asItem() == Items.AIR, "invalid garden " + bell + " " + heads);
        var views = new ArrayList<View>();
        for (var head : heads) {
            ((ServerCubeWorld) CubicLevel.of(level)).loadAround(head);
            check(level.getBlockState(head).is(bell), "garden missing live head at " + head);
            View best = vantage(level, heads, head);
            if (best != null) views.add(best);
        }
        views.sort(Comparator.comparingDouble(View::score).reversed());
        LoggerFactory.getLogger("microcosmsmoke").info("[smoke] Expedition {} at {}: {} natural, {} reachable",
                bell, patch, heads.size(), views.size());
        return views;
    }

    private static View vantage(BlockGetter level, List<BlockPos> heads, BlockPos head) {
        View best = null;
        for (var pos : BlockPos.betweenClosed(head.offset(-4, -5, -4), head.offset(4, 0, 4))) {
            var eyes = Vec3.atBottomCenterOf(pos).add(0, 1.62, 0);
            var delta = Vec3.atCenterOf(head).subtract(eyes);
            if (delta.length() > 4.4 || delta.horizontalDistance() < 1.5
                    || !level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()
                    || !level.getBlockState(pos.below()).isCollisionShapeFullBlock(level, pos.below())) continue;
            var hit = level.clip(new ClipContext(eyes, eyes.add(delta), ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (!hits(hit, head)) continue;
            // Prefer three-quarter views toward sunset, with other blooms behind the subject.
            double score = -Math.abs(delta.length() - 3.1) - Math.abs(delta.y - 1.25)
                    - Math.abs(delta.x + 2.5) - Math.abs(Math.abs(delta.z) - 1);
            for (var other : heads) {
                var back = Vec3.atCenterOf(other).subtract(eyes);
                if (back.length() < 14 && back.length() > 4 && back.normalize().dot(delta.normalize()) > 0.78) score++;
            }
            if (best == null || score > best.score) best = new View(pos.immutable(), head, score);
        }
        return best;
    }

    static void stand(BlockPos feet) throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            ((ServerCubeWorld) CubicLevel.of(p.serverLevel())).loadAround(feet);
            p.teleportTo(p.serverLevel(), feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0, 0);
            return null;
        });
        await("standing at " + feet, () -> call(() -> standing(mc().player, feet))
                && onServer(() -> standing(serverPlayer(), feet)));
    }

    private static boolean standing(Player p, BlockPos feet) {
        return p.onGround() && p.blockPosition().equals(feet) && !p.isCrouching() && !p.isInWater();
    }

    static void look(Vec3 target) {
        var p = mc().player;
        var d = target.subtract(p.getEyePosition());
        p.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
        p.setXRot((float) Math.toDegrees(Math.atan2(-d.y, d.horizontalDistance())));
    }

    static boolean hits(HitResult hit, BlockPos target) {
        return hit.getType() == HitResult.Type.BLOCK && ((BlockHitResult) hit).getBlockPos().equals(target);
    }

    static BlockHitResult pick(BlockPos target) {
        var p = mc().player;
        var hit = p.pick(p.blockInteractionRange(), 1, false);
        check(hits(hit, target), "missed " + target + " with " + hit);
        return (BlockHitResult) hit;
    }

    // Send the vanilla mining gesture over the connection. Wait out the real hand break time on the
    // server clock, so a long frame or an unfocused window cannot abort the break or dig into the stalk.
    static void dig(BlockPos target, Block block, Item drop) throws Exception {
        Expedition.hold(Items.AIR);
        await("dig target " + target, () -> call(() -> mc().level.getBlockState(target).is(block)));
        run(() -> look(Vec3.atCenterOf(target)));
        await("server reach " + target, () -> onServer(() -> {
            var p = serverPlayer();
            return p.getMainHandItem().isEmpty() && hits(p.pick(p.blockInteractionRange(), 1, false), target);
        }));
        int before = onServer(() -> {
            var p = serverPlayer();
            check(p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && p.serverLevel().getBlockState(target).is(block),
                    "expected Survival and " + block + " at " + target);
            return p.getInventory().countItem(drop);
        });
        int ticks = call(() -> {
            var p = mc().player;
            var hit = pick(target);
            float progress = mc().level.getBlockState(target).getDestroyProgress(p, mc().level, target);
            check(progress > 0 && p.getMainHandItem().isEmpty(), "cannot dig by hand");
            p.connection.send(new ServerboundPlayerActionPacket(Action.START_DESTROY_BLOCK, target, hit.getDirection()));
            p.swing(InteractionHand.MAIN_HAND);
            return (int) Math.ceil(1 / progress);
        });
        int start = onServer(() -> serverPlayer().tickCount);
        await("hand mining " + target, () -> onServer(() -> serverPlayer().tickCount >= start + ticks + 1));
        run(() -> {
            if (mc().level.getBlockState(target).is(block)) mc().player.connection.send(new ServerboundPlayerActionPacket(
                    Action.STOP_DESTROY_BLOCK, target, pick(target).getDirection()));
        });
        await("broken " + target, () -> onServer(() -> serverPlayer().serverLevel().isEmptyBlock(target))
                && call(() -> mc().level.isEmptyBlock(target)));
        // Drops bounce off the stalk. Follow the actual item and let normal player collision collect it.
        var loggedMissing = new AtomicBoolean();
        await("one " + drop + " from " + target, () -> onServer(() -> {
            var p = serverPlayer();
            var loose = p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(target).inflate(8), e -> e.getItem().is(drop));
            int picked = p.getInventory().countItem(drop) - before;
            int dropped = loose.stream().mapToInt(e -> e.getItem().getCount()).sum();
            // The block can be gone before the new item appears in server entity queries.
            if (picked == 0 && dropped == 0) {
                if (!loggedMissing.getAndSet(true)) LoggerFactory.getLogger("microcosmsmoke").info(
                        "[smoke] Waiting for {} from {} at player tick {}: picked 0, loose 0", drop, target, p.tickCount);
                return false;
            }
            check(picked >= 0 && picked + dropped == 1, "wrong yield at " + target + ": picked " + picked + ", loose " + dropped);
            if (picked == 1) return true;
            var item = loose.getFirst();
            if (item.onGround() && !item.hasPickUpDelay() && p.distanceToSqr(item) > 0.25)
                p.teleportTo(p.serverLevel(), item.getX(), item.getY(), item.getZ(), 0, 0);
            return false;
        }) && call(() -> mc().player.getInventory().countItem(drop) == before + 1));
        LoggerFactory.getLogger("microcosmsmoke").info("[smoke] Expedition hand mined {} at {} for one {}", block, target, drop);
    }
}
