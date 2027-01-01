package io.github.pirut.clamorworks.client.logic;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.logic.MapPlans;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

/**
 * What this client has been told of one sheet of the Works Map, that of the world the player is in or one they picked: pictures of 8 x 8
 * chunks, and what stands where. Render thread only.
 */
final class MapStore {
    static final int SHEET = 128;
    /** Dark line with a light middle would be too fine at this size: belts are one plain bright colour. ABGR, as pictures have it. */
    private static final int BELT = 0xFF32A0F0;
    /** Planned blocks: to be built, taken down, changed; by {@link MapPlans}' numbers. ABGR too. */
    private static final int[] PLANNED = {0xD0FFC88F, 0xD03A56D0, 0xD093B06F};

    static final class Sheet {
        final ResourceLocation ground, belts;
        private final DynamicTexture groundPicture, beltPicture;
        private boolean dirty;
        /** Planned blocks; not there as long as there never were any. */
        @Nullable
        private DynamicTexture planPicture;
        private final ResourceLocation planned;
        private boolean anyPlanned;

        private Sheet(long key) {
            String name = "works_map/" + (key & 0xFFFFFFFFL) + "_" + (key >>> 32);
            ground = Clamorworks.id(name + "_g");
            belts = Clamorworks.id(name + "_b");
            planned = Clamorworks.id(name + "_p");
            groundPicture = new DynamicTexture(new NativeImage(SHEET, SHEET, true));
            beltPicture = new DynamicTexture(new NativeImage(SHEET, SHEET, true));
            Minecraft.getInstance().getTextureManager().register(ground, groundPicture);
            Minecraft.getInstance().getTextureManager().register(belts, beltPicture);
        }

        /** Before it is drawn: puts what came in since onto the graphics card. */
        void ready() {
            if (!dirty) return;
            dirty = false;
            groundPicture.upload();
            beltPicture.upload();
        }

        /** The picture of planned blocks; null if there are none here. */
        @Nullable
        ResourceLocation planned() {
            return anyPlanned ? planned : null;
        }

        private void wipe() {
            NativeImage p = anyPlanned && planPicture != null ? planPicture.getPixels() : null;
            if (p != null) p.fillRect(0, 0, SHEET, SHEET, 0);
            anyPlanned = false;
        }

        private void plan(int x, int z, int color) {
            if (planPicture == null) {
                planPicture = new DynamicTexture(new NativeImage(SHEET, SHEET, true));
                Minecraft.getInstance().getTextureManager().register(planned, planPicture);
            }
            NativeImage p = planPicture.getPixels();
            if (p != null) p.setPixelRGBA(x, z, color);
            anyPlanned = true;
        }

        private void release() {
            if (planPicture != null) Minecraft.getInstance().getTextureManager().release(planned);
            Minecraft.getInstance().getTextureManager().release(ground);
            Minecraft.getInstance().getTextureManager().release(belts);
        }
    }

    /** By {@link ChunkPos#asLong} of an eighth of the chunk's place. */
    static final Long2ObjectOpenHashMap<Sheet> SHEETS = new Long2ObjectOpenHashMap<>();
    /** By chunk. */
    static final Long2ByteOpenHashMap ORES = new Long2ByteOpenHashMap();
    static final Long2ObjectOpenHashMap<byte[]> TURRETS = new Long2ObjectOpenHashMap<>();
    static CompoundTag marks = new CompoundTag();
    private static ClientLevel level;
    /** Nothing has been asked for yet on this sheet. */
    static boolean fresh = true;
    /** The sheet the player picked, empty for wherever they are; the one that is here; and the one they are on. Ids as the server has them. */
    static String wanted = "", shown = "", where = "";

    /** The player stands on the sheet that is shown, as far as is known. */
    static boolean home() {
        return where.isEmpty() || where.equals(shown);
    }

    /** Another sheet from now on. */
    static void pick(String world) {
        if (world.equals(wanted) && (!world.isEmpty() || home())) return;
        wanted = world;
        shown = "";
        forget();
    }

    /** Forgets everything if this is another level. */
    static void here() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now == level) return;
        level = now;
        wanted = shown = where = "";
        Chosen.forget();
        MapBuild.forget();
        Footprint.forget();
        forget();
    }

    private static void forget() {
        fresh = true;
        for (Sheet s : SHEETS.values()) s.release();
        SHEETS.clear();
        ORES.clear();
        TURRETS.clear();
        marks = new CompoundTag();
    }

    /** Whether a message is about the sheet that is wanted: one may still be on its way from the one before. */
    private static boolean takes(CompoundTag tag) {
        here();
        String world = tag.getString("world");
        if (!wanted.isEmpty() && !wanted.equals(world)) return false;
        if (!shown.isEmpty() && !shown.equals(world)) {
            // The player went from the open land into the Nether below it. The server has noticed by itself
            forget();
            fresh = false;
        }
        shown = world;
        return true;
    }

    static void marks(CompoundTag tag) {
        if (!takes(tag)) return;
        marks = tag;
        where = tag.getString("here");
        if (tag.contains("cells")) planned(tag.getLongArray("cells"));
    }

    /** See {@link MapPlans}: chunk, which looks, 256 bits for each of them; all there are. */
    private static void planned(long[] c) {
        for (Sheet s : SHEETS.values()) s.wipe();
        for (int i = 0; i + 1 < c.length; ) {
            int cx = ChunkPos.getX(c[i]), cz = ChunkPos.getZ(c[i++]), has = (int) c[i++];
            Sheet s = sheet(cx, cz);
            for (int look = 0; look < PLANNED.length; look++) {
                if ((has >> look & 1) == 0) continue;
                for (int k = 0; k < 256 && i + 3 < c.length; k++) {
                    if ((c[i + (k >> 6)] >>> (k & 63) & 1) != 0) s.plan((cx & 7) * 16 + (k & 15), (cz & 7) * 16 + (k >> 4), PLANNED[look]);
                }
                i += 4;
            }
        }
        for (Sheet s : SHEETS.values()) if (s.anyPlanned) s.planPicture.upload();
    }

    private static Sheet sheet(int cx, int cz) {
        long key = ChunkPos.asLong(cx >> 3, cz >> 3);
        Sheet s = SHEETS.get(key);
        if (s == null) SHEETS.put(key, s = new Sheet(key));
        return s;
    }

    static void tiles(CompoundTag tag) {
        if (!takes(tag)) return;
        long[] chunks = tag.getLongArray("chunks"), belts = tag.getLongArray("belts");
        byte[] colors = tag.getByteArray("colors"), ores = tag.getByteArray("ores"), turrets = tag.getByteArray("turrets");
        int n = chunks.length, at = 0;
        if (colors.length < n * 256 || belts.length < n * 4 || ores.length < n) return;
        for (int i = 0; i < n; i++) {
            int cx = ChunkPos.getX(chunks[i]), cz = ChunkPos.getZ(chunks[i]);
            Sheet s = sheet(cx, cz);
            NativeImage ground = s.groundPicture.getPixels(), belt = s.beltPicture.getPixels();
            if (ground == null || belt == null) return;
            int x0 = (cx & 7) * 16, z0 = (cz & 7) * 16;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    ground.setPixelRGBA(x0 + x, z0 + z, MapColor.getColorFromPackedId(colors[i * 256 + z * 16 + x] & 255));
                    boolean b = (belts[i * 4 + (z >> 2)] >>> (z & 3) * 16 + x & 1) != 0;
                    belt.setPixelRGBA(x0 + x, z0 + z, b ? BELT : 0);
                }
            }
            s.dirty = true;
            ORES.put(chunks[i], ores[i]);
            int k = at < turrets.length ? turrets[at++] : 0;
            if (k <= 0 || at + k > turrets.length) {
                TURRETS.remove(chunks[i]);
                continue;
            }
            byte[] list = new byte[k];
            System.arraycopy(turrets, at, list, 0, k);
            at += k;
            TURRETS.put(chunks[i], list);
        }
    }

    private MapStore() {}
}
