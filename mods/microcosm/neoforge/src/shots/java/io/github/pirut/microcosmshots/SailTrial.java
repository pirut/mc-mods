package io.github.pirut.microcosmshots;

import static io.github.pirut.microcosmshots.ShotsMod.*;

import io.github.pirut.chunks3.CubicLevel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Samples the controlling player's actual movement after every client tick, including catch-up ticks. */
final class SailTrial {
    enum Test { GLIDE, RELEASE, CHANGE_HAND, WATER, LAUNCH }

    private static SailTrial active; // client thread only
    private final CompletableFuture<Double> done = new CompletableFuture<>();
    private CompletableFuture<Void> photo;
    private final Test test;
    private final BlockPos floor;
    private final Item sail;
    private final float health;
    private final double startY;
    private Vec3 last;
    private int ticks, heading, consecutive, longest, landed, wet;
    private boolean airborne, falling, cut, fastFall;
    private double peak, dropHeight;
    private float lowest, beforeFall;

    private SailTrial(Test test, BlockPos floor, Item sail) {
        this.test = test;
        this.floor = floor;
        this.sail = sail;
        var player = mc().player;
        last = player.position();
        startY = last.y;
        health = lowest = player.getHealth();
        check(player.onGround() && player.getMainHandItem().is(sail) && !player.isUsingItem(), "not ready");
        lookNow(-90, 8);
        if (test == Test.LAUNCH || test == Test.GLIDE) use();
        else mc().options.keyUp.setDown(true);
    }

    private static void use() {
        var key = mc().options.keyUse;
        key.setDown(true);
        KeyMapping.click(key.getKey());
    }

    static double fly(Test test, BlockPos floor, Item sail) throws Exception {
        var trial = call(() -> active = new SailTrial(test, floor, sail));
        try {
            double peak = trial.done.get(120, TimeUnit.SECONDS);
            if (trial.photo != null) trial.photo.get(120, TimeUnit.SECONDS);
            return peak;
        } finally {
            run(() -> {
                mc().options.keyUp.setDown(false);
                mc().options.keyUse.setDown(false);
                active = null;
            });
        }
    }

    static void tick(ShotsMod shots) {
        if (active == null || active.done.isDone()) return;
        try {
            active.sample(shots);
        } catch (Throwable error) {
            active.done.completeExceptionally(error);
        }
    }

    private void sample(ShotsMod shots) {
        var player = mc().player;
        check(++ticks < 350 && player != null && player.isAlive() && arrived() && mc().screen == null
                && mc().gameMode.getPlayerMode() == GameType.SURVIVAL && !player.getAbilities().mayfly,
                "lost control or timed out");
        Vec3 here = player.position();
        double dy = here.y - last.y;
        double speed = Math.hypot(here.x - last.x, here.z - last.z);
        double height = here.y - floor.getY();
        last = here;
        lowest = Math.min(lowest, player.getHealth());
        peak = Math.max(peak, height);
        check(height >= -2 && Math.abs(here.x - floor.getX()) < 14 && Math.abs(here.z - floor.getZ()) < 14,
                "left the course");
        if (!airborne) {
            // Require vertical motion away from the pad. A changing ground flag alone isn't a flight.
            if (player.onGround() || Math.abs(here.y - startY) < 0.001) {
                check(ticks < 50, "never left the ground");
                // Hold Use before stepping off. Only the other glide trials press it in midair.
                if (test == Test.GLIDE) {
                    check(mc().options.keyUse.isDown() && !player.isUsingItem(), "unexpected Petal use on ground");
                    if (ticks == 8) mc().options.keyUp.setDown(true);
                }
                return;
            }
            check(test == Test.LAUNCH ? here.y > startY : here.y < startY, "wrong takeoff direction");
            airborne = true;
            if (test != Test.LAUNCH) {
                mc().options.keyUp.setDown(false);
                if (test == Test.GLIDE) check(ticks > 8 && mc().options.keyUse.isDown(), "lost held glide input");
                else use();
            }
        }
        if (test == Test.WATER && player.isInWater()) {
            check(longest >= 10 && mc().options.keyUse.isDown(), "did not glide into the pool");
            if (++wet >= 4) {
                check(!player.isUsingItem(), "sail stayed open in water");
                finish();
            }
            return;
        }
        if (player.onGround()) {
            check(Math.abs(height) < 0.01 && test != Test.WATER, "missed landing");
            // Keep holding past the 80-tick Sun Sail cooldown to catch automatic relaunches.
            if (++landed >= 30 && (test != Test.LAUNCH || ticks >= 100)) {
                check(!player.isUsingItem(), "sail stayed open on the ground");
                if (test == Test.RELEASE || test == Test.CHANGE_HAND) {
                    float damage = beforeFall - lowest;
                    check(cut && fastFall && damage >= 2 && damage <= dropHeight - 1,
                            "expected normal fall damage from the interruption, got " + damage);
                    if (test == Test.CHANGE_HAND) check(player.getOffhandItem().is(sail), "swap never reached the server");
                } else {
                    check(lowest >= health && mc().options.keyUse.isDown(), "damage or lost Use on held landing");
                    if (test == Test.GLIDE) check(longest > 100 && heading >= 2, "short glide or missed turn");
                    else check(peak > 2 && longest >= 5, "launch missing or no glide after launch");
                }
                finish();
            }
            return;
        }
        check(landed == 0, "launched again without releasing");
        if (cut) {
            if (test == Test.CHANGE_HAND) {
                check(mc().options.keyUse.isDown(), "released Use during the hand swap");
            }
            if (dy < -0.45) {
                check(!player.isUsingItem(), "still using sail in free fall");
                fastFall = true;
            }
            return;
        }
        check(speed <= 0.425, "overspeed " + speed);
        if (dy < -0.02) falling = true;
        check(!falling || dy <= 0.001, "second lift in midair");
        var cubes = CubicLevel.of(mc().level);
        var feet = player.blockPosition();
        boolean open = cubes != null && cubes.isLoaded(feet.below()) && cubes.isLoaded(feet.above(2))
                && mc().level.isEmptyBlock(feet.below()) && mc().level.isEmptyBlock(feet) && mc().level.isEmptyBlock(feet.above());
        if (open && player.getUseItem().is(sail) && dy <= -0.13 && dy >= -0.19 && speed > 0.1) {
            longest = Math.max(longest, ++consecutive);
        } else consecutive = 0;
        if (test == Test.GLIDE && consecutive == 20 && photo == null)
            photo = shots.queueShot(mc().getSingleplayerServer() == null ? "duo-10a-petal-glide" : "67-petal-glide");
        if ((test == Test.RELEASE || test == Test.CHANGE_HAND) && height <= 7.5) {
            check(consecutive >= 10 && height >= 7, "missed controlled interruption");
            dropHeight = height;
            beforeFall = lowest = player.getHealth();
            cut = true;
            if (test == Test.RELEASE) mc().options.keyUse.setDown(false);
            else KeyMapping.click(mc().options.keySwapOffhand.getKey());
        }
        // Fly a square inside the loaded cubes. Each turn requires actual travel along the new axis.
        double x = here.x - floor.getX(), z = here.z - floor.getZ();
        boolean turn = switch (heading % 4) {
            case 0 -> x >= 5;
            case 1 -> z >= 5;
            case 2 -> x <= -5;
            default -> z <= -5;
        };
        if (turn) lookNow(-90 + (++heading % 4) * 90, 8);
    }

    private void finish() {
        LOG.info("[shots] {} passed, peak={}, longest glide={}, turns={}, cut at={}, health={} -> {}",
                test, peak, longest, heading, dropHeight, health, lowest);
        done.complete(peak);
    }

    private void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException(test + " tick " + ticks + " at " + last + " " + reason
                + ", peak=" + peak + ", glide=" + longest + ", cut=" + dropHeight + ", health=" + health + " -> " + lowest);
    }
}
