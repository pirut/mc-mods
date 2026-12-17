package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.pirut.microcosm.BellBlock;
import io.github.pirut.microcosm.BellStalkBlock;
import io.github.pirut.microcosm.BellStalkBlock.Part;
import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.Gardens;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.gen.Profile;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
import net.minecraft.client.renderer.block.model.BlockElementRotation;
import net.minecraft.client.renderer.block.model.BlockFaceUV;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The small worlds, seen in the normal world: on every block near a full-size player stand the trees of its small
 * world, 128 times smaller, right where they are for someone down there. So the small world is there to be seen
 * before the Shrink Ray is used, grows round the player as they shrink, and is what they arrive in.
 *
 * <p>The client makes them itself, with the same terrain code the server makes the small world with, from the
 * blocks it has loaded and the terrain's seed. Each block's trees are one mesh, made once and kept.
 */
public final class MiniWorlds {
    private MiniWorlds() {}

    /** How far from the player, in blocks, tiny worlds are shown: sideways, and up and down. */
    private static final int REACH = 5, REACH_UP = 3;
    /** Blocks whose tiny world is made in one tick. */
    private static final int A_TICK = 1;
    private static final Direction[] SIDES = Direction.values();

    /** One block's tiny world: its mesh (none where nothing stands) and what it was made from. */
    private record Mini(@Nullable VertexBuffer mesh, @Nullable VertexBuffer ground, int step, int stamp) {
        void close() {
            if (mesh != null) mesh.close();
            if (ground != null) ground.close();
        }
    }

    /** How far from the player, in blocks, a tiny world's ground is made as well as its trees: what a shrinking player sees close to. */
    private static final int NEAR = 2;
    /** How deep the small world's ground lies in the block under the player's feet; -1 where there is none. */
    private static int sunkUnderfoot = -1;
    /** The height of the top of the block under the player's feet. */
    private static double topUnderfoot;
    /** How coarse the ground of blocks further off is made: one square for this many small blocks each way. */
    private static final int COARSE = 8;

    /**
     * How far the small worlds have come up out of their blocks, in blocks. Their ground lies sunk in the block's top,
     * out of sight at full size; as the player shrinks it rises, until at the hand-off the lowest of it is level with
     * the block's top and all of it is to be seen, as it is from inside.
     */
    /** How far below where it will stand the small world is drawn now, in blocks: 0 at full size and once small. */
    public static double sink() {
        float w = weight();
        return w <= 0 ? 0 : (double) (1 - w) * Profile.DEEPEST / MicroSpace.SCALE;
    }

    static float rise() { return weight() * Profile.DEEPEST / MicroSpace.SCALE; }

    /** 0 at full size, 1 at the size of the hand-off. */
    private static float weight() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0;
        // All the way up a little before the smallest size, so that the ground is where it stays when the shrinking ends.
        return (float) Math.clamp(Math.log(1 / Math.max(mc.player.getScale(), 1.0e-3)) / Math.log(100), 0, 1);
    }

    /** How far the eye is carried up by the ground rising under the player's feet, in blocks. */
    public static double cameraLift(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        // Against the feet as drawn this frame (between ticks), not the last tick's: the ground rises every frame,
        // the player only steps up each tick, and the gap between the two showed as a shudder.
        if (mc.player == null) return 0;
        // A player small enough to walk the small world stands on it where it truly is, while it is drawn as far under
        // that as it has still to rise (or has sunk already, for one who grows): the eye goes down with what is drawn.
        // Else the eye stood too high until the player outgrew the small ground, and dropped on to the drawn one.
        float size = mc.player.getScale();
        double under = Math.max(0, (double) Profile.DEEPEST / MicroSpace.SCALE - rise());
        if (known && !broken && size <= io.github.pirut.microcosm.InPlace.WALKS && size >= io.github.pirut.microcosm.InPlace.SMALL * 1.02) return -under;
        // Past that size a growing player comes down on to the drawn ground over a few ticks: the eye is there already.
        double feet = net.minecraft.util.Mth.lerp(partialTick, mc.player.yo, mc.player.getY()), lift = lift(mc.player, feet);
        if (lift > 0 || !known || broken || sunkUnderfoot < 0 || mc.player.level() != world || size > 0.999F || size < io.github.pirut.microcosm.InPlace.SMALL * 1.02) return lift;
        double ground = topUnderfoot + Math.max(0, weight() * Profile.DEEPEST - sunkUnderfoot) / MicroSpace.SCALE;
        return Math.clamp(ground - feet, -under, 0);
    }

    /**
     * How far below the risen ground under their feet a player is, in blocks: 0 when they are on it or above it, or
     * when it has not begun to rise. The player is put up on it (see the local player mixin); the camera follows too.
     */
    public static double groundLift(net.minecraft.world.entity.player.Player player) {
        return lift(player, player.getY());
    }

    private static double lift(net.minecraft.world.entity.player.Player player, double feet) {
        if (!known || broken || sunkUnderfoot < 0 || player.level() != world) return 0;
        // Only while the size is changing: once small, the player walks the small world itself, holes they dug included.
        if (player.getScale() < io.github.pirut.microcosm.InPlace.SMALL * 1.02 || player.getScale() > 0.999F) return 0;
        // Up to where the ground under the feet has risen, until the player is stood on it for good.
        double ground = topUnderfoot + Math.max(0, weight() * Profile.DEEPEST - sunkUnderfoot) / MicroSpace.SCALE;
        return Math.clamp(ground - feet, 0, (double) Profile.DEEPEST / MicroSpace.SCALE);
    }

    private static final Long2ObjectOpenHashMap<Mini> MINIS = new Long2ObjectOpenHashMap<>();
    private static boolean known, broken;
    private static long seed;
    private static ClientLevel world;
    private static Cells cells;
    private static MicroTerrain terrain;
    /** The terrain as seen from where the player is, and the terrain it is a view of. */
    private static volatile MicroTerrain seen, viewOf;

    static {
        io.github.pirut.microcosm.InPlace.clientTerrain = level -> {
            if (!known || broken || level != world) return null;
            // As seen from where the player is: small-block ints wrap far from X 0 and Z 0.
            net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
            MicroTerrain all = terrain, view = seen;
            if (player == null || all == null) return all;
            // The same view for as long as it will do, so that what was made with it stays good.
            if (view == null || viewOf != all || !view.sees(player.getBlockX(), player.getBlockZ())) {
                seen = view = all.near(player.getBlockX(), player.getBlockZ());
                viewOf = all;
            }
            return view;
        };
    }

    /** The terrain's seed from the server. Client thread. */
    public static void handle(long terrainSeed, int extras) { handle(terrainSeed, extras, new int[0]); }

    public static void handle(long terrainSeed, int extras, int[] slots) { handle(terrainSeed, extras, slots, io.github.pirut.microcosm.Slots.zoneStart()); }

    /** As above, with where the world keeps its hidden zone (see {@code Slots.layout}): told before the slots, which lie in it. */
    public static void handle(long terrainSeed, int extras, int[] slots, int zone) {
        io.github.pirut.microcosm.Extras.told(extras);
        if (zone != io.github.pirut.microcosm.Slots.zoneStart()) io.github.pirut.microcosm.Slots.layout(zone);
        // Another world than the last (or the first word of this one): its slots are not the last world's.
        if (!known || seed != terrainSeed) io.github.pirut.microcosm.Slots.CLIENT.forget();
        io.github.pirut.microcosm.Slots.CLIENT.told(slots);
        // Told again only for a new slot: what is shown stays as it is.
        if (known && seed == terrainSeed) return;
        handle(terrainSeed);
    }

    public static void handle(long terrainSeed) {
        seed = terrainSeed;
        known = true;
        clear();
        world = null;
    }

    private static void clear() {
        for (Mini mini : MINIS.values()) mini.close();
        MINIS.clear();
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!known || broken) return;
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            if (!MINIS.isEmpty()) clear();
            if (level == null) known = false;
            return;
        }
        if (level != world) {
            clear();
            world = level;
            tintsFor = null;
            tints = null;
            cells = new Cells((x, y, z) -> level.getBlockState(new BlockPos(x, y, z)));
            terrain = new MicroTerrain(cells, seed);
        }
        BlockPos feet = mc.player.blockPosition();
        try {
            // The ground of the block the player stands on, under the very spot.
            BlockPos on = BlockPos.containing(mc.player.getX(), mc.player.getY() - 0.25, mc.player.getZ());
            topUnderfoot = on.getY() + 1;
            int mx = MicroSpace.ORIGIN_X + MicroSpace.small(mc.player.getX()), mz = MicroSpace.small(mc.player.getZ());
            int top = MicroSpace.microY(on.getY()) + MicroSpace.SCALE - 1, ground = terrain.near(on.getX(), on.getZ()).groundY(mx, mz, top + 2);
            sunkUnderfoot = ground == Integer.MIN_VALUE || ground > top ? -1 : Math.min(top - ground, Profile.DEEPEST);
        } catch (RuntimeException failure) {
            sunkUnderfoot = -1;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // The ground is only for a player on the way down or up: it is a great deal to make, and unseen at full size.
        boolean small = weight() > 0;
        // Once the player is small for good the cubes are the small world, made off this thread. Making every block's
        // fine ground here as well, again each time the player walked on to the next block, was what made walking
        // stutter: now only coarse ground is made, one block a tick, for what the cubes have not reached yet.
        boolean cubes = SmallCubes.drawing();
        try {
            for (int made = 0; made < (small && !cubes ? 3 : A_TICK); made++) {
                long best = 0;
                int bestFar = Integer.MAX_VALUE, bestStamp = 0;
                for (int dy = -REACH_UP; dy <= REACH_UP; dy++) for (int dx = -REACH; dx <= REACH; dx++) for (int dz = -REACH; dz <= REACH; dz++) {
                    pos.set(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz);
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        Mini gone = MINIS.remove(pos.asLong());
                        if (gone != null) gone.close();
                        continue;
                    }
                    if (!MicroSpace.covers(pos.getX(), pos.getY(), pos.getZ())) continue;
                    // Blocks the cubes cover are made too, coarse: they are what is seen the moment the cubes are put away.
                    int stamp = stamp(level, pos, state);
                    Mini mini = MINIS.get(pos.asLong());
                    int step = !small ? 0 : cubes ? COARSE : step(dx, dy, dz);
                    if (mini != null && mini.stamp == stamp && canReuse(mini.step, step)) continue;
                    int far = dx * dx + dy * dy + dz * dz;
                    if (far < bestFar) {
                        bestFar = far;
                        best = pos.asLong();
                        bestStamp = stamp;
                    }
                }
                if (bestFar == Integer.MAX_VALUE) break;
                Mini old = MINIS.remove(best);
                if (old != null) old.close();
                // Whatever was worked out about this block before may be of an older block.
                BlockPos block = BlockPos.of(best);
                int reach = Gardens.supports(level.getBlockState(block).getBlock()) ? 1 : 0;
                for (int dx = -reach; dx <= reach; dx++) for (int dz = -reach; dz <= reach; dz++) {
                    cells.changed(block.getX() + dx, block.getY(), block.getZ() + dz);
                }
                int step = !small ? 0 : cubes ? COARSE : step(block.getX() - feet.getX(), block.getY() - feet.getY(), block.getZ() - feet.getZ());
                MINIS.put(best, new Mini(make(level, block, step == 0), step == 0 ? null : ground(level, block, step), step, bestStamp));
            }
            if (mc.player.tickCount % 40 == 0) {
                var each = MINIS.long2ObjectEntrySet().iterator();
                while (each.hasNext()) {
                    var entry = each.next();
                    long at = entry.getLongKey();
                    if (Math.abs(BlockPos.getX(at) - feet.getX()) <= REACH + 3 && Math.abs(BlockPos.getZ(at) - feet.getZ()) <= REACH + 3
                            && Math.abs(BlockPos.getY(at) - feet.getY()) <= REACH_UP + 3) continue;
                    entry.getValue().close();
                    each.remove();
                }
            }
        } catch (RuntimeException failure) {
            broken = true;
            clear();
            Microcosm.LOGGER.warn("The tiny worlds cannot be shown here; leaving them out", failure);
        }
    }

    /** Flat previews lift trees and flowers to the block top. Only ground meshes can stand in for coarser ground. */
    static boolean canReuse(int built, int requested) {
        return requested == 0 ? built == 0 : built > 0 && built <= requested;
    }

    /** What a block's tiny world depends on: the block, what is on it, and the light it stands in. */
    private static int stamp(ClientLevel level, BlockPos.MutableBlockPos pos, BlockState state) {
        int stamp = Block.getId(state) * 31;
        pos.move(0, 1, 0);
        BlockState cover = level.getBlockState(pos);
        stamp = (stamp + Block.getId(cover)) * 31 + SmallLight.of(level, pos.getX(), pos.getY(), pos.getZ()).stamp();
        // And on what was dug out of it, which is kept with the space over the block.
        stamp = stamp * 31 + TinyBuilds.version(pos.asLong());
        pos.move(0, -1, 0);
        // A garden follows slopes blended with the surrounding columns at patch edges.
        if (Gardens.supports(state.getBlock()) && cover.is(Blocks.AIR)) {
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                stamp = stamp * 31 + Block.getId(level.getBlockState(pos.set(x + dx, y, z + dz)));
                stamp = stamp * 31 + Block.getId(level.getBlockState(pos.set(x + dx, y + 1, z + dz)));
            }
            pos.set(x, y, z);
        }
        return stamp;
    }

    /** Trees reach down into the block with the ground they stand on, so heights are kept from 64 under its top. */
    /** How coarse the ground of a block is made, by how far it is from the player's: every small block of the nearest, fewer further off. */
    private static int step(int dx, int dy, int dz) {
        int far = Math.max(Math.max(Math.abs(dx), Math.abs(dz)), Math.abs(dy) - 1);
        return far == 0 ? 1 : far == 1 ? 2 : far == 2 ? 4 : COARSE;
    }

    /**
     * For films: how many small blocks of tree stand above the top of a block, and the middle of them in the world, as
     * {count, x, y, z}; null where nothing is known of the small worlds here.
     */
    public static @Nullable double[] treesOn(BlockPos block) {
        if (!known || broken || terrain == null) return null;
        double[] sum = new double[4];
        treesOn(terrain, block, true, (x, up, z, state) -> {
            sum[0]++;
            sum[1] += x + 0.5;
            sum[2] += up + 0.5;
            sum[3] += z + 0.5;
        });
        if (sum[0] == 0) return new double[] {0, block.getX() + 0.5, block.getY() + 1, block.getZ() + 0.5};
        int n = MicroSpace.SCALE;
        return new double[] {sum[0], block.getX() + sum[1] / sum[0] / n, block.getY() + 1 + sum[2] / sum[0] / n, block.getZ() + sum[3] / sum[0] / n};
    }

    private static int key(int x, int y, int z) { return x | z << 7 | (y + 64) << 14; }

    static void treesOn(MicroTerrain source, BlockPos block, boolean flat, MicroTerrain.TreeBlocks out) {
        long space = block.above().asLong();
        boolean edited = TinyBuilds.any(space);
        source.trees(block.getX(), block.getY(), block.getZ(), (x, up, z, sunk, state) -> {
            // Edits stay at the real height. At full size lift the entire crown by the depth of its trunk.
            if (edited && TinyBuilds.at(space, Builds.local(x, up + Profile.DEEPEST, z)) != null) return;
            out.block(x, flat ? up + sunk : up, z, state);
        });
    }

    private static @Nullable VertexBuffer make(ClientLevel level, BlockPos block, boolean flat) {
        Int2ObjectOpenHashMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
        treesOn(terrain, block, flat, (x, up, z, state) -> blocks.put(key(x, up, z), state));
        int relief = Profile.DEEPEST;
        // At full size the ground mesh is skipped and the real surface is inside the normal block.
        // Lift each stalk by its own root depth, checking edits at the original small coordinates.
        long space = block.above().asLong();
        terrain.garden(block.getX(), block.getY() + 1, block.getZ()).each((x, y, z, foot, state) -> {
            if (TinyBuilds.at(space, Builds.local(x, y, z)) == null) blocks.put(key(x, y - (flat ? foot : relief), z), state);
        });
        if (blocks.isEmpty()) return null;
        Minecraft mc = Minecraft.getInstance();
        SmallLight.Field light = SmallLight.of(level, block.getX(), block.getY() + 1, block.getZ());
        RandomSource random = RandomSource.create(42);
        PoseStack pose = new PoseStack();
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 18)) {
            BufferBuilder builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            // Keep baked sprites local to this upload. With rising ground we want the real models again.
            var preview = new IdentityHashMap<BlockState, List<BakedQuad>>();
            for (Int2ObjectMap.Entry<BlockState> entry : blocks.int2ObjectEntrySet()) {
                BlockState state = entry.getValue();
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                int at = entry.getIntKey(), x = at & 127, z = at >> 7 & 127, y = (at >> 14) - 64;
                BakedModel model = mc.getBlockRenderer().getBlockModel(state);
                pose.pushPose();
                pose.translate(x, y, z);
                if (flat && (state.getBlock() instanceof BellBlock || state.getBlock() instanceof BellStalkBlock)) {
                    for (BakedQuad face : preview.computeIfAbsent(state, part -> miniature(part, model.getParticleIcon()))) {
                        quad(level, block, state, face, pose, builder, light);
                    }
                    pose.popPose();
                    continue;
                }
                for (Direction side : SIDES) {
                    int bx = x + side.getStepX(), by = y + side.getStepY(), bz = z + side.getStepZ();
                    // A bell head has gaps around its base. Leave the top of the stem visible.
                    if (bx >= 0 && bx < 128 && bz >= 0 && bz < 128) {
                        BlockState other = blocks.get(key(bx, by, bz));
                        if (other != null && other.getLightEmission() == 0) continue;
                    }
                    random.setSeed(42);
                    for (BakedQuad quad : model.getQuads(state, side, random)) quad(level, block, state, quad, pose, builder, light);
                }
                random.setSeed(42);
                for (BakedQuad quad : model.getQuads(state, null, random)) quad(level, block, state, quad, pose, builder, light);
                pose.popPose();
            }
            return upload(builder);
        }
    }

    /** A flower is only a few pixels tall at full size. Use the same atlas, lighting and local joints as its model. */
    private static List<BakedQuad> miniature(BlockState state, TextureAtlasSprite sprite) {
        List<BakedQuad> faces = new ArrayList<>(12);
        if (state.getBlock() instanceof BellBlock) {
            boolean sun = BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(Microcosm.id("sunbell"));
            // Crossed petals with a stepped crown. The upper strip of each bloom sprite is cyan or orange.
            float radius = sun ? 9 : 6, height = sun ? 8 : 12;
            box(faces, sprite, BlockModelRotation.X0_Y0, null, new Vector3f(8 - radius, 2, 5),
                    new Vector3f(8 + radius, height, 11), new float[]{4, 2, 8, 5});
            box(faces, sprite, BlockModelRotation.X0_Y0, null, new Vector3f(5, 0, 8 - radius),
                    new Vector3f(11, height + 2, 8 + radius), new float[]{7, 2, 10, 5});
            return faces;
        }
        BellStalkBlock stalk = (BellStalkBlock) state.getBlock();
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockModelRotation turn = BlockModelRotation.by(0, (int) facing.getOpposite().toYRot());
        boolean root = state == stalk.state(Part.ROOT, facing);
        boolean leaf = state == stalk.state(Part.LEAF, facing);
        if (!leaf) {
            boolean bend = state == stalk.state(Part.BEND, facing), neck = state == stalk.state(Part.NECK, facing);
            // Rescaled 45-degree halves meet at the middle of their shared face. Overlap the upright ends.
            var lean = bend || neck ? new BlockElementRotation(new Vector3f(0.5F, bend ? 0 : 1, 0.5F),
                    Direction.Axis.X, -45, true) : null;
            box(faces, sprite, turn, lean, new Vector3f(6, bend ? -1 : neck ? 8 : 0, 6),
                    new Vector3f(10, bend ? 8 : neck ? 17 : 16, 10), new float[]{0, 0, 8, 16});
        }
        if (leaf || root || state == stalk.state(Part.SHAFT, facing)) {
            // Two-sided blade. The root's tip and the neighbouring blade share the edge at y=9.
            float width = leaf ? 6 : root ? 3 : 5;
            var tilt = new BlockElementRotation(new Vector3f(0.5F, 9 / 16F, leaf ? 1 : 0), Direction.Axis.X, 22.5F, true);
            box(faces, sprite, turn, tilt, new Vector3f(8 - width, 9, 0),
                    new Vector3f(8 + width, 9, leaf ? 16 : 8), new float[]{12, 8, 16, 12});
        }
        return faces;
    }

    private static void box(List<BakedQuad> faces, TextureAtlasSprite sprite, BlockModelRotation turn,
                            @Nullable BlockElementRotation tilt, Vector3f from, Vector3f to, float[] uv) {
        FaceBakery bakery = new FaceBakery();
        var face = new BlockElementFace(null, -1, "", new BlockFaceUV(uv, 0));
        for (Direction side : SIDES) {
            if (from.y == to.y && side.getAxis() != Direction.Axis.Y) continue;
            faces.add(bakery.bakeQuad(from, to, face, sprite, side, turn, tilt, true));
        }
    }

    private static @Nullable VertexBuffer upload(BufferBuilder builder) {
        MeshData mesh = builder.build();
        if (mesh == null) return null;
        VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        buffer.upload(mesh);
        VertexBuffer.unbind();
        return buffer;
    }

    private static final int[][] BESIDE = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
    private static final Direction[] BESIDE_FACE = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    /** The ground of one block's tiny world: the top of every column, the steps between them, and the small plants on them. */
    private static @Nullable VertexBuffer ground(ClientLevel level, BlockPos block, int step) {
        int n = MicroSpace.SCALE;
        int[] sunk = new int[n * n];
        Profile[] surfaces = new Profile[n * n];
        BlockState[] plants = new BlockState[n * n];
        if (!terrain.surface(block.getX(), block.getY(), block.getZ(), step, (x, z, deep, surface, plant) -> {
            sunk[z * n + x] = deep;
            surfaces[z * n + x] = surface;
            plants[z * n + x] = plant;
        })) return null;
        // What was dug out of the ground: a column is as much lower as was dug from its top down.
        boolean[] dug = new boolean[n * n];
        boolean anyDug = false;
        long over = block.above().asLong();
        if (TinyBuilds.any(over)) {
            for (int z = 0; z < n; z += step) for (int x = 0; x < n; x += step) {
                int i = z * n + x, deep = sunk[i];
                // A plant that was broken, or has something built in its place, is not drawn.
                if (plants[i] != null && TinyBuilds.at(over, Builds.local(x, Profile.DEEPEST - deep, z)) != null) plants[i] = null;
                while (deep < Profile.DEEPEST) {
                    BlockState there = TinyBuilds.at(over, Builds.local(x, Profile.DEEPEST - 1 - deep, z));
                    if (there == null || !there.isAir()) break;
                    deep++;
                }
                if (deep == sunk[i]) continue;
                sunk[i] = deep;
                dug[i] = true;
                plants[i] = null;
                anyDug = true;
            }
        }
        Minecraft mc = Minecraft.getInstance();
        SmallLight.Field light = SmallLight.of(level, block.getX(), block.getY() + 1, block.getZ());
        RandomSource random = RandomSource.create(42);
        PoseStack pose = new PoseStack();
        try (ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 21)) {
            BufferBuilder builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            for (int z = 0; z < n; z += step) for (int x = 0; x < n; x += step) {
                int i = z * n + x, deep = sunk[i];
                // Dug right down to the block: its own top is the floor there.
                if (deep >= Profile.DEEPEST) continue;
                Profile surface = surfaces[i];
                BlockState top = dug[i] ? surface.filler() : surface.top();
                BakedModel model = mc.getBlockRenderer().getBlockModel(top);
                pose.pushPose();
                pose.translate(x, -deep - 1, z);
                // Coarse ground: one column stands for a square of them.
                pose.scale(step, 1, step);
                random.setSeed(42);
                for (BakedQuad quad : model.getQuads(top, Direction.UP, random)) quad(level, block, top, quad, pose, builder, light);
                // The steps down to lower columns beside this one: the top block's side, then the filler under it.
                for (int side = 0; side < 4; side++) {
                    int bx = x + BESIDE[side][0] * step, bz = z + BESIDE[side][1] * step;
                    if (bx < 0 || bx >= n || bz < 0 || bz >= n) continue;
                    int drop = Math.min(sunk[bz * n + bx] - deep, step == 1 && !anyDug ? 6 : Profile.DEEPEST);
                    for (int down = 0; down < drop; down++) {
                        BlockState state = down == 0 ? top : surface.filler();
                        BakedModel stepModel = down == 0 ? model : mc.getBlockRenderer().getBlockModel(state);
                        pose.pushPose();
                        pose.translate(0, -down, 0);
                        random.setSeed(42);
                        for (BakedQuad quad : stepModel.getQuads(state, BESIDE_FACE[side], random)) quad(level, block, state, quad, pose, builder, light);
                        pose.popPose();
                    }
                }
                BlockState plant = plants[i];
                if (step == 1 && plant != null && plant.getRenderShape() == RenderShape.MODEL) {
                    BakedModel plantModel = mc.getBlockRenderer().getBlockModel(plant);
                    pose.translate(0, 1, 0);
                    random.setSeed(42);
                    for (BakedQuad quad : plantModel.getQuads(plant, null, random)) quad(level, block, plant, quad, pose, builder, light);
                }
                pose.popPose();
            }
            return upload(builder);
        }
    }

    private static final float[] BRIGHT = new float[4];
    private static final int[] LIT = new int[4];
    private static final org.joml.Vector3f CORNER = new org.joml.Vector3f();

    /** One face, each corner of it in the light of the place in the block space where it is (see {@link SmallLight}). */
    private static void quad(ClientLevel level, BlockPos block, BlockState state, BakedQuad quad, PoseStack pose, BufferBuilder builder, SmallLight.Field light) {
        float shade = level.getShade(quad.getDirection(), quad.isShade()), red = 1, green = 1, blue = 1;
        if (quad.isTinted()) {
            // Leaves take the colour of the place the block is in.
            int tint = Minecraft.getInstance().getBlockColors().getColor(state, tints(level, block), block, quad.getTintIndex());
            if (tint != -1) {
                red = (tint >> 16 & 255) / 255.0F;
                green = (tint >> 8 & 255) / 255.0F;
                blue = (tint & 255) / 255.0F;
            }
        }
        int[] vertices = quad.getVertices();
        float small = 1.0F / MicroSpace.SCALE;
        for (int i = 0; i < 4; i++) {
            int at = i * (vertices.length / 4);
            pose.last().pose().transformPosition(CORNER.set(Float.intBitsToFloat(vertices[at]), Float.intBitsToFloat(vertices[at + 1]), Float.intBitsToFloat(vertices[at + 2])));
            // The ground lies in the space over its block, from the block's top up.
            float u = CORNER.x * small, v = (CORNER.y + Profile.DEEPEST) * small, w = CORNER.z * small;
            BRIGHT[i] = shade * light.shade(u, v, w);
            int packed = light.packed(u, v, w);
            LIT[i] = (packed & 0xFFFF0000) | Math.max(packed & 0xFFFF, state.getLightEmission() << 4);
        }
        builder.putBulkData(pose.last(), quad, BRIGHT, red, green, blue, 1.0F, LIT, OverlayTexture.NO_OVERLAY, false);
    }

    private static BlockPos tintsFor;
    private static net.minecraft.world.level.BlockAndTintGetter tints;

    /** The level, but coloured as the small world on this block is: its grass and leaves are its own biome's. */
    /** The colours of the small world on a block: its own biome's grass and leaves, not those of the biome the block lies in. */
    static net.minecraft.world.level.BlockAndTintGetter tints(ClientLevel level, BlockPos block) {
        if (block.equals(tintsFor) && tints != null) return tints;
        Profile profile = cells.at(block.getX(), block.getY(), block.getZ()).profile();
        net.minecraft.world.level.biome.Biome biome = profile == null ? null
                : level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME).get(profile.biome());
        tintsFor = block.immutable();
        tints = biome == null ? level : new net.minecraft.world.level.BlockAndTintGetter() {
            @Override public float getShade(Direction direction, boolean shade) { return level.getShade(direction, shade); }
            @Override public net.minecraft.world.level.lighting.LevelLightEngine getLightEngine() { return level.getLightEngine(); }
            @Override public int getBlockTint(BlockPos pos, net.minecraft.world.level.ColorResolver resolver) { return resolver.getColor(biome, pos.getX(), pos.getZ()); }
            @Override public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public BlockState getBlockState(BlockPos pos) { return level.getBlockState(pos); }
            @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) { return level.getFluidState(pos); }
            @Override public int getHeight() { return level.getHeight(); }
            @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
        };
        return tints;
    }

    /** Draws the tiny worlds round the camera. {@code pose} is already turned to the camera's view where the game has not done so. */
    static void render(PoseStack pose, Vec3 eye) {
        if (MINIS.isEmpty() || broken) return;
        RenderType type = RenderType.cutoutMipped();
        type.setupRenderState();
        try {
            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) return;
            Waters.begin();
            float size = 1.0F / MicroSpace.SCALE, rise = rise();
            for (var entry : MINIS.long2ObjectEntrySet()) {
                Mini mini = entry.getValue();
                // The ground is inside its block until it has begun to rise.
                VertexBuffer ground = rise > 0 ? mini.ground : null;
                if (mini.mesh == null && ground == null) continue;
                long at = entry.getLongKey();
                // Close to a small player the space over the block is drawn as true cubes of blocks instead.
                if (SmallCubes.covers(BlockPos.asLong(BlockPos.getX(at), BlockPos.getY(at) + 1, BlockPos.getZ(at)))) continue;
                if (Depths.beyond(BlockPos.getX(at) - eye.x, BlockPos.getY(at) + rise - eye.y, BlockPos.getZ(at) - eye.z, 2)) continue;
                Matrix4f view = Waters.place(shader, pose, BlockPos.getX(at) - eye.x, BlockPos.getY(at) + 1 + (mini.step == 0 ? 0 : rise) - eye.y, BlockPos.getZ(at) - eye.z, size);
                if (mini.mesh != null) {
                    mini.mesh.bind();
                    mini.mesh.drawWithShader(view, RenderSystem.getProjectionMatrix(), shader);
                }
                if (ground != null) {
                    ground.bind();
                    ground.drawWithShader(view, RenderSystem.getProjectionMatrix(), shader);
                }
            }
            VertexBuffer.unbind();
        } catch (RuntimeException failure) {
            broken = true;
            Microcosm.LOGGER.warn("The tiny worlds cannot be drawn here; leaving them out", failure);
        } finally {
            Waters.placed(RenderSystem.getShader());
            Waters.done();
            type.clearRenderState();
        }
    }

    /** Whether the small world under a small player's feet is ready to be seen: so the way up is not shown without it. */
    public static boolean settled() {
        Minecraft mc = Minecraft.getInstance();
        if (!known || broken || mc.player == null || mc.level == null || mc.level != world) return !known || broken;
        BlockPos on = BlockPos.containing(mc.player.getX(), mc.player.getY() - 0.01, mc.player.getZ());
        if (mc.level.getBlockState(on).isAir() || !MicroSpace.covers(on.getX(), on.getY(), on.getZ())) return true;
        Mini mini = MINIS.get(on.asLong());
        return mini != null && mini.step == 1;
    }

    /** How many blocks have a tiny world with something standing in it, for tests. */
    public static int count() {
        int count = 0;
        for (Mini mini : MINIS.values()) if (mini.mesh != null) count++;
        return count;
    }
}
