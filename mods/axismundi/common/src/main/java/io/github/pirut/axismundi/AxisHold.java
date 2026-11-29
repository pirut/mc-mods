package io.github.pirut.axismundi;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/**
 * Axis-owned safe-wait state for players whose real landing is not known yet (first join, rejoin
 * mid-wait, or deferred world-spawn respawn).
 *
 * <p>State lives in {@link SavedData} on {@code axismundi:world} keyed by player UUID rather than in
 * vanilla entity tags, so it:
 * <ul>
 *   <li>never touches non-Axis worlds;</li>
 *   <li>cannot break at vanilla's 1024-tag limit;</li>
 *   <li>is never copied across death by vanilla's entity-tag copy;</li>
 *   <li>records the player's pre-existing {@code noGravity} and {@code invulnerable} flags once when a
 *       hold begins and restores those exact values on release or disconnect.</li>
 * </ul>
 */
public final class AxisHold {
    private static final String DATA_NAME = "axismundi_hold";

    private AxisHold() {}

    record HoldRecord(boolean origNoGravity, boolean origInvulnerable, long holdId) {}

    private static final class HoldSavedData extends SavedData {
        private static final SavedData.Factory<HoldSavedData> FACTORY = new SavedData.Factory<>(
                HoldSavedData::new,
                HoldSavedData::load,
                DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

        private long nextHoldId = 1L;
        private final Map<UUID, HoldRecord> holds = new HashMap<>();
        private final Set<UUID> settled = new HashSet<>();

        private HoldSavedData() {}

        private static HoldSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
            HoldSavedData data = new HoldSavedData();
            long savedNext = tag.getLong("nextHoldId");
            data.nextHoldId = savedNext > 0L ? savedNext : 1L;

            ListTag holdsList = tag.getList("holds", Tag.TAG_COMPOUND);
            for (int i = 0; i < holdsList.size(); i++) {
                CompoundTag entry = holdsList.getCompound(i);
                if (!entry.hasUUID("uuid")) continue;
                UUID uuid = entry.getUUID("uuid");
                boolean origNoGravity = entry.getBoolean("origNoGravity");
                boolean origInvulnerable = entry.getBoolean("origInvulnerable");
                long holdId = entry.getLong("holdId");
                data.holds.put(uuid, new HoldRecord(origNoGravity, origInvulnerable, holdId));
                if (holdId >= data.nextHoldId) {
                    data.nextHoldId = holdId + 1L;
                }
            }

            ListTag settledList = tag.getList("settled", Tag.TAG_STRING);
            for (int i = 0; i < settledList.size(); i++) {
                try {
                    data.settled.add(UUID.fromString(settledList.getString(i)));
                } catch (IllegalArgumentException ignored) {
                    // Ignore malformed entries from external edits.
                }
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putLong("nextHoldId", this.nextHoldId);

            ListTag holdsList = new ListTag();
            for (Map.Entry<UUID, HoldRecord> entry : this.holds.entrySet()) {
                CompoundTag item = new CompoundTag();
                item.putUUID("uuid", entry.getKey());
                HoldRecord rec = entry.getValue();
                item.putBoolean("origNoGravity", rec.origNoGravity());
                item.putBoolean("origInvulnerable", rec.origInvulnerable());
                item.putLong("holdId", rec.holdId());
                holdsList.add(item);
            }
            tag.put("holds", holdsList);

            ListTag settledList = new ListTag();
            for (UUID uuid : this.settled) {
                settledList.add(StringTag.valueOf(uuid.toString()));
            }
            tag.put("settled", settledList);
            return tag;
        }
    }

    @Nullable
    private static HoldSavedData data(@Nullable ServerLevel axis) {
        if (axis == null || !AxisWorlds.isAxisWorld(axis)) {
            return null;
        }
        return axis.getDataStorage().computeIfAbsent(HoldSavedData.FACTORY, DATA_NAME);
    }

    @Nullable
    private static HoldSavedData dataFor(@Nullable ServerPlayer player) {
        if (player == null) return null;
        return data(AxisWorlds.world(player.getServer()));
    }

    /** Whether {@code player} currently has an Axis Mundi hold record. */
    public static boolean isHeld(@Nullable ServerPlayer player) {
        HoldSavedData d = dataFor(player);
        return d != null && d.holds.containsKey(player.getUUID());
    }

    /** Whether {@code uuid} has completed or explicitly exited its initial Axis Mundi placement. */
    static boolean isSettled(@Nullable ServerLevel axis, UUID uuid) {
        HoldSavedData d = data(axis);
        return d != null && d.settled.contains(uuid);
    }

    /** Records that {@code uuid} no longer needs first-join placement (independent of vanilla tag limits). */
    static void markSettled(@Nullable ServerLevel axis, UUID uuid) {
        HoldSavedData d = data(axis);
        if (d != null && d.settled.add(uuid)) {
            d.setDirty();
        }
    }

    /**
     * Starts (or resumes) the safe wait: records the player's pre-existing {@code noGravity} and
     * {@code invulnerable} flags once, then applies hold protection. Never overwrites saved originals
     * if called again while already held (including across rejoin/restart).
     */
    public static void begin(ServerPlayer player) {
        HoldSavedData d = dataFor(player);
        if (d == null) return;
        UUID uuid = player.getUUID();
        if (!d.holds.containsKey(uuid)) {
            d.holds.put(uuid, new HoldRecord(player.isNoGravity(), player.isInvulnerable(), d.nextHoldId++));
            d.setDirty();
        }
        player.setNoGravity(true);
        player.setInvulnerable(true);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    /**
     * Ends the safe wait, restoring the recorded original {@code noGravity} and {@code invulnerable}
     * values and clearing the Axis hold record. A no-op for a player who is not held.
     */
    public static void release(ServerPlayer player) {
        HoldSavedData d = dataFor(player);
        if (d == null) return;
        HoldRecord rec = d.holds.remove(player.getUUID());
        if (rec == null) return;
        d.setDirty();
        player.setNoGravity(rec.origNoGravity());
        player.setInvulnerable(rec.origInvulnerable());
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    /**
     * Suspends an active hold on disconnect BEFORE vanilla saves player NBT: restores the recorded
     * original flags onto the disconnecting player so no hold flags leak into {@code playerdata},
     * while keeping the Axis hold record intact so the player resumes the wait on rejoin.
     */
    static void suspendForDisconnect(ServerPlayer player) {
        HoldSavedData d = dataFor(player);
        if (d == null) return;
        HoldRecord rec = d.holds.get(player.getUUID());
        if (rec == null) return;
        d.setDirty();
        player.setNoGravity(rec.origNoGravity());
        player.setInvulnerable(rec.origInvulnerable());
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }
}
