package io.github.pirut.clamorworks.client.logic;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pirut.clamorworks.Clamorworks;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.material.MapColor;

/** What this client has been told of the Works Map in the level it is in: pictures of 8 x 8 chunks, and what stands where. Render thread only. */
final class MapStore {
    static final int SHEET = 128;
    /** Dark line with a light middle would be too fine at this size: belts are one plain bright colour. ABGR, as pictures have it. */
    private static final int BELT = 0xFF32A0F0;

    static final class Sheet {
        final ResourceLocation ground, belts;
        private final DynamicTexture groundPicture, beltPicture;
        private boolean dirty;

        private Sheet(long key) {
            String name = "works_map/" + (key & 0xFFFFFFFFL) + "_" + (key >>> 32);
            ground = Clamorworks.id(name + "_g");
            belts = Clamorworks.id(name + "_b");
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

        private void release() {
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
    /** Nothing has been asked for yet in this level. */
    static boolean fresh = true;

    /** Forgets everything if this is another level. */
    static void here() {
        ClientLevel now = Minecraft.getInstance().level;
        if (now == level) return;
        level = now;
        fresh = true;
        for (Sheet s : SHEETS.values()) s.release();
        SHEETS.clear();
        ORES.clear();
        TURRETS.clear();
        marks = new CompoundTag();
    }

    static void tiles(CompoundTag tag) {
        here();
        long[] chunks = tag.getLongArray("chunks"), belts = tag.getLongArray("belts");
        byte[] colors = tag.getByteArray("colors"), ores = tag.getByteArray("ores"), turrets = tag.getByteArray("turrets");
        int n = chunks.length, at = 0;
        if (colors.length < n * 256 || belts.length < n * 4 || ores.length < n) return;
        for (int i = 0; i < n; i++) {
            int cx = ChunkPos.getX(chunks[i]), cz = ChunkPos.getZ(chunks[i]);
            long key = ChunkPos.asLong(cx >> 3, cz >> 3);
            Sheet s = SHEETS.get(key);
            if (s == null) SHEETS.put(key, s = new Sheet(key));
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
