package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Sized;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/**
 * The light of the normal world, as the small world in it is lit by it. The game lights a block space with one number;
 * to someone 128 times smaller a block space is a whole landscape, so here the light runs evenly through it, from the
 * light at its eight corners, as the game's own smooth lighting runs over the face of a block. It is given to whatever
 * is drawn small as the game's own light is given, in the light map's two numbers for every vertex, so night, torches,
 * their flicker, the brightness setting and night vision all do to the small world just what they do to the big one.
 * The shade the game puts in the corners where blocks meet is here too: small ground at the foot of a wall of full
 * blocks is shaded as the full block under it would be.
 *
 * <p>Looked up on the client thread only; a {@link Field} once made is never changed and may be read from any thread.
 */
public final class SmallLight {
    private SmallLight() {}

    /** The light of one block space: at each of its eight corners (x, then y, then z in the corner's number), 0 to 1. */
    public static final class Field {
        final float[] sky = new float[8], lamp = new float[8], shade = new float[8];

        /** The light at a place in the space (each of u, v, w from 0 to 1), as the light map's numbers: lamp light low, sky light high, 0 to 240 each. */
        public int packed(float u, float v, float w) {
            return Math.round(mix(lamp, u, v, w) * 240) | Math.round(mix(sky, u, v, w) * 240) << 16;
        }

        /** How much the corners where full blocks meet shade a place in the space: one in the open. */
        public float shade(float u, float v, float w) { return mix(shade, u, v, w); }

        boolean same(Field other) {
            return Arrays.equals(sky, other.sky) && Arrays.equals(lamp, other.lamp) && Arrays.equals(shade, other.shade);
        }

        int stamp() { return (Arrays.hashCode(sky) * 31 + Arrays.hashCode(lamp)) * 31 + Arrays.hashCode(shade); }
    }

    private static final Field OPEN = new Field();

    static {
        Arrays.fill(OPEN.sky, 1);
        Arrays.fill(OPEN.shade, 1);
    }

    private static float mix(float[] at, float u, float v, float w) {
        u = Mth.clamp(u, 0, 1);
        v = Mth.clamp(v, 0, 1);
        w = Mth.clamp(w, 0, 1);
        float low = (at[0] * (1 - u) + at[1] * u) * (1 - v) + (at[2] * (1 - u) + at[3] * u) * v;
        float high = (at[4] * (1 - u) + at[5] * u) * (1 - v) + (at[6] * (1 - u) + at[7] * u) * v;
        return low * (1 - w) + high * w;
    }

    /** What was looked up lately: each space and corner is asked for by many things in a frame. Thrown away five times a second. */
    private static final Long2ObjectOpenHashMap<Field> FIELDS = new Long2ObjectOpenHashMap<>();
    private static final Long2IntOpenHashMap SPACES = new Long2IntOpenHashMap(), CORNERS = new Long2IntOpenHashMap();
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static ClientLevel world;
    private static long looked;
    /** A space light does not enter: a full block. And one this client has not been sent: nothing is known of it. */
    private static final int SOLID = -1, UNKNOWN = -2;

    static {
        SPACES.defaultReturnValue(Integer.MIN_VALUE);
        CORNERS.defaultReturnValue(Integer.MIN_VALUE);
    }

    /** Forgets what was looked up, so the next look is at the world as it is now. */
    static void fresh() { looked = 0; }

    /** The light of a block space. Client thread. */
    public static Field of(ClientLevel level, int bx, int by, int bz) {
        if (level == null) return OPEN;
        long now = System.nanoTime();
        if (level != world || now - looked > 200_000_000L) {
            FIELDS.clear();
            SPACES.clear();
            CORNERS.clear();
            world = level;
            looked = now;
        }
        long key = BlockPos.asLong(bx, by, bz);
        Field field = FIELDS.get(key);
        if (field != null) return field;
        field = new Field();
        for (int corner = 0; corner < 8; corner++) {
            int x = bx + (corner & 1), y = by + (corner >> 1 & 1), z = bz + (corner >> 2 & 1);
            int light = corner(level, x, y, z);
            if (light == SOLID) {
                // Shut in by full blocks on every side of this corner: the space's own light, such as it is.
                int own = space(level, bx, by, bz);
                // (Nothing known round it at all: the open sky, until the world arrives.)
                light = own == UNKNOWN ? 255 << 8 : own == SOLID ? 0 : (own >> 8 & 15) * 17 << 8 | (own & 15) * 17;
            }
            field.sky[corner] = (light >> 8 & 255) / 255.0F;
            field.lamp[corner] = (light & 255) / 255.0F;
            // The shade of the layer of spaces the corner's side of this one lies in.
            field.shade[corner] = shade(level, x, y - (corner >> 1 & 1), z);
        }
        FIELDS.put(key, field);
        return field;
    }

    /** The light the normal world has in a block space, sky light and lamp light each 0 to 15 in a byte, or {@link #SOLID}. */
    private static int space(ClientLevel level, int bx, int by, int bz) {
        long key = BlockPos.asLong(bx, by, bz);
        int light = SPACES.get(key);
        if (light != Integer.MIN_VALUE) return light;
        POS.set(bx, by, bz);
        // A space not sent yet reads as air in the dark, the ground itself too: a small player just handed back out of
        // the small world was drawn half in the dark until the ground under them arrived. It is left out of the reckoning.
        if (io.github.pirut.chunks3.CubicLevel.at(level, bx, bz) instanceof io.github.pirut.chunks3.CubeWorld cubes
                && cubes.cube(io.github.pirut.chunks3.CubeKey.pack(bx >> 4, by >> 4, bz >> 4)) == null) light = UNKNOWN;
        else light = level.getBlockState(POS).isSolidRender(level, POS) ? SOLID
                : level.getBrightness(LightLayer.SKY, POS) << 8 | level.getBrightness(LightLayer.BLOCK, POS);
        SPACES.put(key, light);
        return light;
    }

    /**
     * The light at a corner where eight block spaces meet: the mean of those light enters, as the game's own smooth
     * lighting has it. Sky light and lamp light each 0 to 255 in a byte; {@link #SOLID} where all eight are full blocks.
     */
    private static int corner(ClientLevel level, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        int known = CORNERS.get(key);
        if (known != Integer.MIN_VALUE) return known;
        int sky = 0, lamp = 0, count = 0;
        for (int dy = -1; dy <= 0; dy++) for (int dz = -1; dz <= 0; dz++) for (int dx = -1; dx <= 0; dx++) {
            int light = space(level, x + dx, y + dy, z + dz);
            if (light < 0) continue;
            sky += light >> 8 & 15;
            lamp += light & 15;
            count++;
        }
        int light = count == 0 ? SOLID : sky * 17 / count << 8 | lamp * 17 / count;
        CORNERS.put(key, light);
        return light;
    }

    /**
     * The shade at an upright edge between four block spaces of one layer: the game's own, a fifth of the light for
     * each of the four that is a full block, so 0.6 along the foot of a wall and 0.4 in an inside corner.
     */
    private static float shade(ClientLevel level, int x, int y, int z) {
        int full = 0;
        for (int dz = -1; dz <= 0; dz++) for (int dx = -1; dx <= 0; dx++) if (space(level, x + dx, y, z + dz) == SOLID) full++;
        return 1 - 0.2F * full;
    }

    /** The light at a place in the world, as the light map's numbers. Client thread. */
    public static int at(ClientLevel level, double x, double y, double z) {
        int bx = Mth.floor(x), by = Mth.floor(y), bz = Mth.floor(z);
        return of(level, bx, by, bz).packed((float) (x - bx), (float) (y - by), (float) (z - bz));
    }

    /**
     * The light a small thing is drawn in: the light of the place in its block space where it is, less the sky the
     * small world itself keeps off it, down a small tunnel or under a small tree. The game's own is the one number of
     * the whole space, so a small player's hand stayed as bright down a hole they dug as up in the sun.
     */
    public static int entity(Entity entity, float partialTick, int usual) {
        if (!(entity.level() instanceof ClientLevel level)) return usual;
        float size = entity instanceof LivingEntity living ? living.getScale() : entity instanceof Sized sized ? sized.microcosm$size() : 1;
        if (size > InPlace.WALKS) return usual;
        Vec3 probe = entity.getLightProbePosition(partialTick);
        int lit = at(level, probe.x, probe.y, probe.z);
        int sky = Math.round((lit >> 16) * SmallCubes.sky(probe.x, probe.y, probe.z));
        int lamp = Math.max(lit & 0xFFFF, LightTexture.block(usual) == 15 ? 240 : 0);
        return lamp | sky << 16;
    }

    /**
     * Lights a mesh of small blocks by the block space it lies in. The mesh comes lit as it would be under the open
     * sky with no lamp but its own: its sky light is cut down to what reaches the place of each vertex, the lamp light
     * of the place is added, and its colour is shaded where full blocks meet. Any thread.
     *
     * @param u0  where in the space the mesh's own corner is, with {@code v0} and {@code w0}, 0 to 1
     * @param per how much of the space one unit of the mesh is across
     */
    static void bake(MeshData mesh, Field field, float u0, float v0, float w0, float per) {
        VertexFormat format = mesh.drawState().format();
        int size = format.getVertexSize(), count = mesh.drawState().vertexCount();
        if (!format.contains(VertexFormatElement.UV2) || !format.contains(VertexFormatElement.COLOR)) return;
        int lightAt = format.getOffset(VertexFormatElement.UV2), colourAt = format.getOffset(VertexFormatElement.COLOR);
        ByteBuffer from = mesh.vertexBuffer();
        ByteBuffer bytes = from.duplicate().order(ByteOrder.nativeOrder());
        int base = from.position();
        if (from.remaining() < count * size) return;
        for (int i = 0; i < count; i++) {
            int at = base + i * size;
            float u = u0 + bytes.getFloat(at) * per, v = v0 + bytes.getFloat(at + 4) * per, w = w0 + bytes.getFloat(at + 8) * per;
            int lamp = bytes.getShort(at + lightAt) & 0xFFFF, sky = bytes.getShort(at + lightAt + 2) & 0xFFFF;
            bytes.putShort(at + lightAt, (short) Math.max(lamp, Math.round(mix(field.lamp, u, v, w) * 240)));
            bytes.putShort(at + lightAt + 2, (short) Math.round(sky * mix(field.sky, u, v, w)));
            float shade = mix(field.shade, u, v, w);
            if (shade < 0.999F) for (int c = 0; c < 3; c++) bytes.put(at + colourAt + c, (byte) Math.round((bytes.get(at + colourAt + c) & 255) * shade));
        }
    }
}
