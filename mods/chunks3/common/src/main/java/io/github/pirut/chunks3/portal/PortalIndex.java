package io.github.pirut.chunks3.portal;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Every Nether portal block of a cubic level, and the reciprocal links between portal frames, saved with the
 * dimension. Vanilla finds portals through a point-of-interest store that spans only the carrier's few blocks of
 * height, so the engine keeps this list itself, in step with the level's blocks. Server thread only.
 *
 * <p>A frame is named by its anchor: the lowest corner of its portal blocks ({@link CubicPortals#anchor}), a full
 * block position, so two frames stacked at the same X and Z are two different frames. A link pairs two anchors both
 * ways; linking either again replaces its old pair.
 */
public final class PortalIndex extends SavedData {
    /** Earth Platform's name for the list, kept so its saves read the same. */
    private static final String NAME = "earthplatform_cubic_portals";
    private final Set<BlockPos> portals = new HashSet<>();
    private final Map<BlockPos, BlockPos> links = new HashMap<>();

    public PortalIndex() {}

    /** The index of a cubic level, read from its save on first use. */
    public static PortalIndex of(ServerLevel cubic) {
        return cubic.getDataStorage().computeIfAbsent(new SavedData.Factory<>(PortalIndex::new, PortalIndex::load, null), NAME);
    }

    /** Every indexed portal block. Read only; the engine keeps it in step with the blocks. */
    public Set<BlockPos> portals() { return Collections.unmodifiableSet(portals); }

    public boolean contains(BlockPos pos) { return portals.contains(pos); }

    public void add(BlockPos pos) { if (portals.add(pos.immutable())) setDirty(); }

    public void remove(BlockPos pos) { if (portals.remove(pos)) setDirty(); }

    /**
     * The indexed portal block nearest a target column within a square of {@code search} blocks, by distance across
     * then lowest first, or null. The index only: check the block is still a portal before using it.
     */
    @Nullable public BlockPos nearest(BlockPos target, int search) {
        BlockPos best = null;
        long bestDistance = Long.MAX_VALUE;
        for (BlockPos pos : portals) {
            long dx = pos.getX() - target.getX(), dz = pos.getZ() - target.getZ();
            if (Math.abs(dx) > search || Math.abs(dz) > search) continue;
            long distance = (dx * dx + dz * dz) * 65536L + (pos.getY() - (long) io.github.pirut.chunks3.CubeWorld.MIN_Y);
            if (distance < bestDistance) { bestDistance = distance; best = pos; }
        }
        return best;
    }

    /** Pairs two frames, both ways, by their anchors; their old pairs, if any, are unlinked. */
    public void link(BlockPos a, BlockPos b) {
        BlockPos first = a.immutable(), second = b.immutable();
        if (first.equals(second)) throw new IllegalArgumentException("A portal frame can't be linked to itself: " + first);
        if (second.equals(links.get(first)) && first.equals(links.get(second))) return;
        unlink(first);
        unlink(second);
        links.put(first, second);
        links.put(second, first);
        setDirty();
    }

    /** The anchor of the frame linked to this one, or null. The frame may have been broken since: check it. */
    @Nullable public BlockPos linked(BlockPos anchor) { return links.get(anchor); }

    /** Unlinks a frame and its pair. */
    public void unlink(BlockPos anchor) {
        BlockPos other = links.remove(anchor);
        if (other != null) {
            links.remove(other);
            setDirty();
        }
    }

    /** Every link, each pair both ways. Read only. */
    public Map<BlockPos, BlockPos> links() { return Collections.unmodifiableMap(links); }

    static PortalIndex load(CompoundTag tag, HolderLookup.Provider registries) {
        PortalIndex index = new PortalIndex();
        int[] packed = tag.getIntArray("portals");
        for (int i = 0; i + 2 < packed.length; i += 3) index.portals.add(new BlockPos(packed[i], packed[i + 1], packed[i + 2]));
        int[] pairs = tag.getIntArray("links");
        for (int i = 0; i + 5 < pairs.length; i += 6) {
            BlockPos a = new BlockPos(pairs[i], pairs[i + 1], pairs[i + 2]), b = new BlockPos(pairs[i + 3], pairs[i + 4], pairs[i + 5]);
            index.links.put(a, b);
            index.links.put(b, a);
        }
        return index;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        int[] packed = new int[portals.size() * 3];
        int i = 0;
        for (BlockPos pos : portals) { packed[i++] = pos.getX(); packed[i++] = pos.getY(); packed[i++] = pos.getZ(); }
        tag.putIntArray("portals", packed);
        if (!links.isEmpty()) {
            // Each pair once.
            int[] pairs = new int[links.size() * 3];
            int j = 0;
            for (Map.Entry<BlockPos, BlockPos> link : links.entrySet()) {
                BlockPos a = link.getKey(), b = link.getValue();
                if (a.compareTo(b) > 0) continue;
                pairs[j++] = a.getX(); pairs[j++] = a.getY(); pairs[j++] = a.getZ();
                pairs[j++] = b.getX(); pairs[j++] = b.getY(); pairs[j++] = b.getZ();
            }
            tag.putIntArray("links", java.util.Arrays.copyOf(pairs, j));
        }
        return tag;
    }
}
