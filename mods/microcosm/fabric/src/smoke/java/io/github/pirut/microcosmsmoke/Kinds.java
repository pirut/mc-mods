package io.github.pirut.microcosmsmoke;

import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.slf4j.Logger;

/**
 * Every kind of block has its place in the small world: a row of blocks that are not plain whole cubes (a slab,
 * stairs, a slab in the upper half, a fence, a carpet, a chest, leaves, glass) is laid in the normal world a few blocks
 * from where the small player's world is, and each is then looked for in the small world's real blocks: its own shape,
 * the ground on its tops, and the ground of the block under it. A picture of each is taken from the air.
 */
final class Kinds {
    private Kinds() {}

    interface Shot {
        void take(String name) throws Exception;
    }

    private static final int SCALE = MicroSpace.SCALE;

    private static <T> T onServer(Callable<T> c) throws Exception {
        var server = Minecraft.getInstance().getSingleplayerServer();
        return server.submit(() -> {
            try {
                return c.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).get(120, TimeUnit.SECONDS);
    }

    private static ServerPlayer player() {
        return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().get(0);
    }

    private record Exhibit(String name, BlockState block, BlockState under) {}

    /** One thing looked for: a small block at a place in an exhibit's block space ({@code up} spaces above it), 0 to 127 each way. */
    private record Check(String what, int lx, int ly, int lz, int up, Predicate<BlockState> ok) {}

    private static Check check(String what, int lx, int ly, int lz, int up, Predicate<BlockState> ok) { return new Check(what, lx, ly, lz, up, ok); }

    static void run(Logger log, Shot shot) throws Exception {
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState(), grass = Blocks.GRASS_BLOCK.defaultBlockState();
        List<Exhibit> exhibits = List.of(
                new Exhibit("slab", Blocks.OAK_SLAB.defaultBlockState(), planks),
                new Exhibit("stairs", Blocks.STONE_STAIRS.defaultBlockState(), planks),
                new Exhibit("top-slab", Blocks.SPRUCE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP), grass),
                new Exhibit("fence", Blocks.OAK_FENCE.defaultBlockState(), grass),
                new Exhibit("carpet", Blocks.RED_CARPET.defaultBlockState(), planks),
                new Exhibit("chest", Blocks.CHEST.defaultBlockState(), planks),
                new Exhibit("leaves", Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT, true), planks),
                new Exhibit("glass", Blocks.GLASS.defaultBlockState(), planks));
        List<List<Check>> checks = List.of(
                List.of(check("the slab itself", 64, 32, 64, 0, s -> s.is(Blocks.OAK_PLANKS)),
                        check("ground on the slab", 64, 74, 64, 0, s -> s.is(Blocks.OAK_PLANKS)),
                        check("open air over the slab's ground", 64, 100, 64, 0, s -> !s.blocksMotion())),
                List.of(check("the stairs' foot", 64, 20, 32, 0, s -> s.blocksMotion()),
                        check("the stairs' foot", 64, 20, 96, 0, s -> s.blocksMotion())),
                List.of(check("the slab in the upper half", 64, 100, 64, 0, s -> s.is(Blocks.SPRUCE_PLANKS)),
                        check("ground on it, in the space above", 64, 10, 64, 1, s -> s.is(Blocks.SPRUCE_PLANKS)),
                        check("the grass's ground under it", 64, 1, 64, 0, s -> s.blocksMotion() && !s.is(Blocks.SPRUCE_PLANKS))),
                List.of(check("the fence post", 64, 64, 64, 0, s -> s.is(Blocks.OAK_PLANKS)),
                        check("open air beside the post", 20, 100, 20, 0, s -> !s.blocksMotion()),
                        check("the grass's ground round its foot", 30, 1, 30, 0, s -> s.blocksMotion() && !s.is(Blocks.OAK_PLANKS))),
                List.of(check("the carpet itself", 64, 4, 64, 0, s -> s.is(Blocks.RED_WOOL)),
                        check("ground on the carpet", 64, 18, 64, 0, s -> s.is(Blocks.RED_WOOL)),
                        check("open air over it", 64, 60, 64, 0, s -> !s.blocksMotion())),
                List.of(check("the chest itself", 64, 60, 64, 0, s -> s.blocksMotion() && !s.hasBlockEntity()),
                        check("ground on the chest", 64, 122, 64, 0, s -> s.blocksMotion() && !s.hasBlockEntity())),
                List.of(check("ground of leaves on the leaves", 64, 2, 64, 1, s -> s.is(BlockTags.LEAVES))),
                List.of(check("ground of glass on the glass", 64, 2, 64, 1, s -> s.is(Blocks.GLASS))));

        // Where the small player is, in the normal world; and where they stand now, to come back to.
        double[] home = onServer(() -> {
            ServerPlayer p = player();
            return new double[] {p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()};
        });
        int[] origin = onServer(() -> {
            ServerPlayer p = player();
            ServerLevel level = p.serverLevel();
            MicroGenerator generator = Microcosm.generator(level);
            if (generator == null) throw new IllegalStateException("no small world here");
            Slots.Slot slot = generator.slots().atReal(p.getBlockX(), p.getBlockZ());
            if (slot == null) throw new IllegalStateException("the player is in no slot of the small world");
            int nx = (int) Math.floor(slot.toNormalX(p.getX())), ny = (int) Math.floor(slot.toNormalY(p.getY())), nz = (int) Math.floor(slot.toNormalZ(p.getZ()));
            // A floor of planks four blocks east of them, the air over it cleared, and the exhibits in a row along its middle.
            int x0 = nx + 4, floor = ny - 1, z0 = nz - 2;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -1; dx <= exhibits.size() * 2; dx++) for (int dz = 0; dz < 5; dz++) {
                for (int dy = 4; dy >= 0; dy--) put(level, generator, pos.set(x0 + dx, floor + dy, z0 + dz), dy == 0 ? planks : Blocks.AIR.defaultBlockState());
            }
            for (int i = 0; i < exhibits.size(); i++) {
                put(level, generator, pos.set(x0 + i * 2, floor, z0 + 2), exhibits.get(i).under());
                put(level, generator, pos.set(x0 + i * 2, floor + 1, z0 + 2), exhibits.get(i).block());
            }
            return new int[] {x0, floor + 1, z0 + 2};
        });
        log.info("[smoke] kinds: exhibits laid in the normal world from {} {} {}, every second block east", origin[0], origin[1], origin[2]);
        Thread.sleep(2000);

        List<String> wrong = new ArrayList<>();
        for (int i = 0; i < exhibits.size(); i++) {
            Exhibit exhibit = exhibits.get(i);
            int ex = origin[0] + i * 2, ey = origin[1], ez = origin[2];
            List<Check> wanted = checks.get(i);
            List<String> found = onServer(() -> {
                ServerLevel level = player().serverLevel();
                MicroGenerator generator = Microcosm.generator(level);
                Slots.Slot slot = generator.slots().give(ex, ey, ez);
                if (slot == null) return List.of("no slot of the small world holds it");
                List<String> out = new ArrayList<>();
                for (Check check : wanted) {
                    BlockState state = small(generator, slot, ex, ey + check.up(), ez, check.lx(), check.ly(), check.lz());
                    out.add((check.ok().test(state) ? "ok " : "WRONG ") + check.what() + " at " + check.lx() + " " + (check.ly() + check.up() * SCALE) + " " + check.lz() + ": " + state);
                }
                // How high each half stands: the highest small block of a column in the north half and one in the south half.
                out.add("tops north " + top(generator, slot, ex, ey, ez, 64, 32) + " south " + top(generator, slot, ex, ey, ez, 64, 96) + " middle " + top(generator, slot, ex, ey, ez, 64, 64));
                return out;
            });
            for (String line : found) {
                log.info("[smoke] kinds: {} {}", exhibit.name(), line);
                if (line.startsWith("WRONG") || line.startsWith("no slot")) wrong.add(exhibit.name() + ": " + line);
            }
            if (exhibit.name().equals("stairs")) {
                int[] tops = onServer(() -> {
                    MicroGenerator generator = Microcosm.generator(player().serverLevel());
                    Slots.Slot slot = generator.slots().give(ex, ey, ez);
                    return slot == null ? new int[] {0, 0} : new int[] {top(generator, slot, ex, ey, ez, 64, 32), top(generator, slot, ex, ey, ez, 64, 96)};
                });
                int step = Math.abs(tops[0] - tops[1]);
                if (step < 50 || step > 80) wrong.add("stairs: the two terraces stand at " + tops[0] + " and " + tops[1] + ", not half a block apart");
            }
            // From the air to the south-west of it, looking down on it.
            onServer(() -> {
                ServerPlayer p = player();
                MicroGenerator generator = Microcosm.generator(p.serverLevel());
                Slots.Slot slot = generator.slots().give(ex, ey, ez);
                if (slot == null) return null;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(p.serverLevel(), slot.toRealX(ex - 0.35), slot.toRealY(ey + 1.25), slot.toRealZ(ez + 1.35), -135, 42);
                return null;
            });
            // The cubes there are made and drawn only now.
            Thread.sleep(i == 0 ? 20_000 : 12_000);
            shot.take("fabric-17-kinds-" + (i + 1) + "-" + exhibit.name());
        }
        // One from the ground, on the slab, looking along the row at the stairs.
        onServer(() -> {
            ServerPlayer p = player();
            MicroGenerator generator = Microcosm.generator(p.serverLevel());
            int ex = origin[0], ey = origin[1], ez = origin[2];
            Slots.Slot slot = generator.slots().give(ex, ey, ez);
            if (slot == null) return null;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            int stand = top(generator, slot, ex, ey, ez, 30, 64);
            p.teleportTo(p.serverLevel(), slot.toRealX(ex + 30.5 / SCALE), slot.toRealY(ey) + stand + 1.05, slot.toRealZ(ez + 64.5 / SCALE), -90, 0);
            return null;
        });
        Thread.sleep(12_000);
        shot.take("fabric-17-kinds-9-standing-on-the-slab");
        String on = onServer(() -> {
            ServerPlayer p = player();
            return p.serverLevel().getBlockState(p.getOnPos()) + " ground=" + p.onGround() + " y=" + p.getY();
        });
        log.info("[smoke] kinds: standing on the slab's ground: {}", on);

        // Back where they were.
        onServer(() -> {
            ServerPlayer p = player();
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(p.serverLevel(), home[0], home[1] + 0.1, home[2], (float) home[3], (float) home[4]);
            return null;
        });
        Thread.sleep(8000);
        if (!wrong.isEmpty()) throw new IllegalStateException(wrong.size() + " things are not as they should be: " + String.join("; ", wrong));
    }

    private static void put(ServerLevel level, MicroGenerator generator, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, 3);
        // Told outright as well: whatever the small world worked out about this block before is of the old one.
        generator.normalBlockChanged(pos.immutable(), state);
    }

    /** The small block the generator makes at a place in a normal block's space. */
    private static BlockState small(MicroGenerator generator, Slots.Slot slot, int nx, int ny, int nz, int lx, int ly, int lz) {
        return generator.real(slot, slot.realX(nx * SCALE + lx), slot.realY(ny * SCALE + ly), slot.realZ(nz * SCALE + lz), true);
    }

    /** How high the highest solid small block of a column stands over the floor of a normal block's space, up to 60 into the space above; -1 for none. */
    private static int top(MicroGenerator generator, Slots.Slot slot, int nx, int ny, int nz, int lx, int lz) {
        for (int ly = SCALE + 60; ly >= 0; ly--) {
            if (generator.real(slot, slot.realX(nx * SCALE + lx), slot.realY(ny * SCALE + ly), slot.realZ(nz * SCALE + lz), true).blocksMotion()) return ly;
        }
        return -1;
    }
}
