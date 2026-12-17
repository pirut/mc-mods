package io.github.pirut.microcosmshots;

import static io.github.pirut.microcosmshots.SailTrial.Test.*;
import static io.github.pirut.microcosmshots.ShotsMod.*;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailProgress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Commands lay out a small course and provide equipment. All movement between takeoff and landing is vanilla input. */
final class FlightCourse {
    private final BlockPos floor;
    private final BlockPos start;

    private FlightCourse(BlockPos floor) {
        this.floor = floor;
        start = floor.offset(-7, 0, -7);
    }

    private static String xyz(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static void fill(BlockPos from, BlockPos to, String block) throws Exception {
        command("fill " + xyz(from) + " " + xyz(to) + " minecraft:" + block);
    }

    private static FlightCourse build() throws Exception {
        BlockPos floor = call(() -> feet().above(14));
        BlockPos low = floor.offset(-15, -1, -15), high = floor.offset(15, 24, 15);
        waitClient("loaded course", () -> {
            var cubes = CubicLevel.of(mc().level);
            for (int x = low.getX() >> 4; x <= high.getX() >> 4; x++)
                for (int z = low.getZ() >> 4; z <= high.getZ() >> 4; z++)
                    for (int y = low.getY() >> 4; y <= high.getY() >> 4; y++)
                        if (cubes.cubeAtBlock(x << 4, y << 4, z << 4) == null) return false;
            return true;
        });
        fill(low.above(), high, "air");
        fill(low, floor.offset(15, -1, 15), "smooth_sandstone");
        waitClient("landing pad", () -> mc().level.getBlockState(floor.below()).is(Blocks.SMOOTH_SANDSTONE));
        return new FlightCourse(floor);
    }

    private static void stand(BlockPos feet, int yaw) throws Exception {
        command(String.format(Locale.ROOT, "tp @s %.1f %d %.1f %d 10", feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, yaw));
        // The teleport acknowledgement can briefly report air while the player is still on the ledge.
        waitClient("arrival at " + feet, () -> mc().player.position().distanceToSqr(feet.getBottomCenter()) < 0.01);
        int arrival = call(() -> mc().player.tickCount);
        waitClient("steady feet at " + feet, () -> mc().player.tickCount >= arrival + 4 && mc().player.onGround()
                && mc().player.position().distanceToSqr(feet.getBottomCenter()) < 0.01
                && mc().player.getDeltaMovement().horizontalDistance() < 0.01 && !mc().player.isUsingItem());
    }

    static Item item(String name) {
        var item = BuiltInRegistries.ITEM.get(Microcosm.id(name));
        if (item == null || item == Items.AIR) throw new IllegalStateException("missing microcosm:" + name);
        return item;
    }

    static void equip(int slot, String name) throws Exception {
        Item item = item(name);
        command("item replace entity @s hotbar." + slot + " with microcosm:" + name);
        select(slot);
        waitClient(name, () -> mc().player.getMainHandItem().is(item));
    }

    private void glide(SailTrial.Test test, int height) throws Exception {
        BlockPos ledge = start.above(height);
        command("setblock " + xyz(ledge.below()) + " minecraft:oak_planks");
        waitClient("ledge", () -> mc().level.getBlockState(ledge.below()).is(Blocks.OAK_PLANKS));
        select(6);
        stand(ledge, -90);
        SailTrial.fly(test, floor, item("petal_sail"));
        command("setblock " + xyz(ledge.below()) + " minecraft:air");
    }

    static void solo() throws Exception {
        FlightCourse course = build();
        equip(6, "petal_sail");
        var camera = call(() -> mc().options.getCameraType());
        boolean hidden = call(() -> mc().options.hideGui);
        try {
            run(() -> {
                mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                mc().options.hideGui = true;
                mc().getToasts().clear();
            });
            course.glide(GLIDE, 21);
        } finally {
            run(() -> {
                mc().options.setCameraType(camera);
                mc().options.hideGui = hidden;
            });
        }
    }

    private static void awaitFlight(String marker) throws Exception {
        waitFor(marker, 300_000, () -> {
            if (Files.exists(sync().resolve("flight-failed"))) throw new IllegalStateException("other pilot failed");
            return Files.exists(sync().resolve(marker));
        });
    }

    static void duo(ShotsMod shots, boolean small) throws Exception {
        try {
            run(() -> {
                if (!arrived() || mc().getSingleplayerServer() != null
                        || !(mc().player.connection.getConnection().getRemoteAddress() instanceof InetSocketAddress peer)
                        || !peer.getAddress().isLoopbackAddress())
                    throw new IllegalStateException("expected a loopback dedicated server in the small world");
            });
            if (small) {
                FlightCourse course = build();
                Files.writeString(sync().resolve("course"), xyz(course.floor));
                mark("course-ready");
                course.lend(shots);
            } else {
                awaitFlight("course-ready");
                int[] pos = Arrays.stream(Files.readString(sync().resolve("course")).split(" ")).mapToInt(Integer::parseInt).toArray();
                new FlightCourse(new BlockPos(pos[0], pos[1], pos[2])).borrow(shots);
            }
        } catch (Exception failure) {
            mark("flight-failed");
            throw failure;
        } finally {
            select(0);
        }
    }

    private void lend(ShotsMod shots) throws Exception {
        equip(6, "petal_sail");
        awaitFlight("borrower-ready");
        glide(GLIDE, 21);
        glide(RELEASE, 12);
        glide(CHANGE_HAND, 12);
        run(() -> KeyMapping.click(mc().options.keySwapOffhand.getKey()));
        waitClient("Petal Sail back in hand", () -> mc().player.getMainHandItem().is(item("petal_sail")));
        requireRank(shots, "duo-11-small", 0);
        equip(7, "sun_sail"); // The only Sun Sail issued in either client.
        double basic = launch();
        Files.writeString(sync().resolve("basic-lift"), Double.toString(basic));
        stand(floor.offset(-9, 0, 0), 90);
        waitClient("Big in reach", () -> other("Big") != null && other("Big").distanceTo(mc().player) < 4);
        int aim = call(() -> {
            lookNow(90, 25);
            return mc().player.tickCount;
        });
        waitClient("aimed the throw", () -> mc().player.tickCount >= aim + 2);
        run(() -> KeyMapping.click(mc().options.keyDrop.getKey()));
        waitClient("sail dropped", () -> sailSlot() < 0);
        mark("sail-dropped");
        awaitFlight("borrowed-flight");
        // Water interrupts the held glide. Sink the pool into the landing pad after both launch trials.
        fill(floor.offset(-12, -2, -12), floor.offset(12, -2, 12), "sandstone");
        fill(floor.offset(-11, -1, -11), floor.offset(11, -1, 11), "water");
        waitClient("pool", () -> mc().level.getBlockState(floor.below()).is(Blocks.WATER));
        glide(WATER, 12);
        stand(floor.west(13), 90);
        mark("pool-done");
    }

    private static int sailSlot() {
        var inventory = mc().player.getInventory();
        for (int i = 0; i < 9; i++) if (inventory.getItem(i).is(item("sun_sail"))) return i;
        return -1;
    }

    private void borrow(ShotsMod shots) throws Exception {
        waitClient("Big sees the pad", () -> mc().level.getBlockState(floor.west(12).below()).is(Blocks.SMOOTH_SANDSTONE));
        stand(floor.west(12), -90);
        if (call(FlightCourse::sailSlot) >= 0) throw new IllegalStateException("Big already has a sail");
        for (int i = 0; i < 2; i++) command("advancement grant @s only microcosm:journal/" + i);
        requireRank(shots, "duo-12-big", 1);
        mark("borrower-ready");
        awaitFlight("sail-dropped");
        waitClient("Big picked up Small's sail", () -> sailSlot() >= 0);
        select(call(FlightCourse::sailSlot));
        double basic = Double.parseDouble(Files.readString(sync().resolve("basic-lift")));
        double middle = launch();
        for (int i = 2; i < 4; i++) command("advancement grant @s only microcosm:journal/" + i);
        requireRank(shots, "duo-13-big", 2);
        select(call(FlightCourse::sailSlot));
        double high = launch();
        LOG.info("[shots] same Sun Sail, Small rose {} blocks and Big rose {} then {}", basic, middle, high);
        if (!(middle > basic + 1 && high > middle + 1))
            throw new IllegalStateException("private advancement ranks did not improve launch");
        // Watch from the dry east rim near the second turn of the high launch.
        stand(floor.offset(13, 0, 5), 90);
        mark("borrowed-flight");
        awaitFlight("pool-done");
    }

    private double launch() throws Exception {
        stand(start, -90);
        return SailTrial.fly(LAUNCH, floor, item("sun_sail"));
    }

    private static void requireRank(ShotsMod shots, String name, int rank) throws Exception {
        select(0);
        long mask = shots.journal(name, true);
        if (SailProgress.rank(mask) != rank) throw new IllegalStateException(name + " expected rank " + rank + ", got mask " + mask);
    }
}
