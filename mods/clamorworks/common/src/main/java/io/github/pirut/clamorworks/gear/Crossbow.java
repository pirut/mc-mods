package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Clip;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.world.Works;
import java.util.Arrays;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * Five bores that fire one after another, and the clips that feed them: the crossbow turret has one ({@code skarn.BoltTurretBlockEntity}), and so has the
 * gun on a train ({@link WagonGun}). Eats clips in the order they came. A better clip hits harder and reaches farther: see {@link Clip}.
 */
public final class Crossbow {
    /** Bolts in a clip, and in a volley. */
    public static final int CLIP = 80, VOLLEY = 5;
    /** The tick of a volley on which each bolt leaves: the art's 0, 0.07, 0.14, 0.21 and 0.28 seconds. */
    public static final int[] SHOTS = {0, 1, 3, 4, 6};
    /** Ticks from volley to volley. */
    private static final int EVERY = 12;

    /** Who points it. */
    public interface Aim {
        /** Whom it points at; null for nobody, or for something that is no Skarn. */
        @Nullable
        SkarnEntity creature();

        /** It points at something that is no Skarn: then {@link #other} gets the bolts. */
        boolean aims();

        /** Whom it pointed at has fallen in the middle of a volley. Looks again; true if {@link #creature} is now somebody more or less before the barrel. */
        boolean again(ServerLevel level);

        /** A bolt for what is no Skarn. {@code damage} has everything in it. */
        void other(ServerLevel level, float damage);

        /** An amount of damage with what research adds. */
        float raised(ServerLevel level, double amount);

        /** Whose it is ({@link io.github.pirut.clamorworks.team.Teams}), for the ledger. */
        int team(ServerLevel level);

        /** A volley leaves: sound, noise, and something for the eye. */
        void volley(ServerLevel level, Clip clip);

        /** Something that has to be saved is different. */
        void changed();
    }

    private final ItemStack[] clips;
    private final int perSlot;
    private int bolts;
    /** What the loaded bolts came in. */
    private Clip loaded = Clip.STONE;
    private int volley = -1, wait;

    public Crossbow(int slots, int perSlot) {
        clips = new ItemStack[slots];
        Arrays.fill(clips, ItemStack.EMPTY);
        this.perSlot = perSlot;
    }

    // ------------------------------------------------------------------ what there is

    public boolean able() {
        if (bolts > 0) return true;
        for (ItemStack s : clips) if (!s.isEmpty()) return true;
        return false;
    }

    /** What it fires now, or will with the next volley. */
    public Clip next() {
        if (bolts >= VOLLEY) return loaded;
        for (ItemStack s : clips) {
            Clip c = Clip.of(s);
            if (c != null) return c;
        }
        return loaded;
    }

    /** Bolts it can still fire, loaded and in clips. */
    public int shots() {
        int n = bolts;
        for (ItemStack s : clips) n += s.getCount() * CLIP;
        return n;
    }

    public ItemStack clip(int slot) {
        return clips[slot];
    }

    public int slots() {
        return clips.length;
    }

    /** "Iron Clip, 412 bolts left. Reaches 26 blocks" */
    public static Component status(Clip next, long shots) {
        return shots <= 0 ? Txt.of("turret.empty", "Out of clips")
                : Txt.of("turret.bolts_range", "%s, %s bolts left. Reaches %s blocks", next.item().getDescription(), shots, (int) next.range);
    }

    // ------------------------------------------------------------------ firing

    /** A volley is on its way out. */
    public boolean firing() {
        return volley >= 0;
    }

    /** The next volley could leave now. */
    public boolean ready() {
        return volley < 0 && wait <= 0;
    }

    /** One tick. {@code fire}: there is something to shoot at, and the barrel points at it. */
    public void tick(ServerLevel level, boolean fire, Aim aim) {
        if (wait > 0) wait--;
        if (volley >= 0) {
            for (int s : SHOTS) if (s == volley) bolt(level, aim);
            if (++volley > SHOTS[SHOTS.length - 1]) {
                volley = -1;
                aim.changed();
            }
            return;
        }
        if (!fire || wait > 0) return;
        // The last few make a short volley
        if (bolts < VOLLEY) reload(level, aim.team(level));
        if (bolts <= 0) return;
        volley = 0;
        wait = EVERY;
        SkarnEntity e = aim.creature();
        if (e != null) e.promise(level.getGameTime(), Math.min(VOLLEY, bolts) * aim.raised(level, loaded.damage), SHOTS[VOLLEY - 1] + 2);
        aim.volley(level, loaded);
    }

    /** One bolt of a volley. If its target has fallen in the meantime it goes to the next one in front of the barrel, or stays in. */
    private void bolt(ServerLevel level, Aim aim) {
        SkarnEntity e = aim.creature();
        if (e != null && !e.isAlive() || e == null && !aim.aims()) {
            if (!aim.again(level)) return;
            e = aim.creature();
        }
        if (bolts <= 0) return;
        bolts--;
        float dealt = aim.raised(level, loaded.damage);
        if (e == null) {
            aim.other(level, dealt);
            return;
        }
        e.kept(dealt);
        // Turrets don't wait for the moment of grace after another hit
        e.invulnerableTime = 0;
        e.hurt(level.damageSources().generic(), dealt);
    }

    /** Opens the next clip, in the order they were put in. */
    private void reload(ServerLevel level, int team) {
        queue();
        Clip c = Clip.of(clips[0]);
        if (c == null) return;
        loaded = c;
        Works.used(level, clips[0].getItem(), 1, team);
        clips[0].shrink(1);
        queue();
        bolts += CLIP;
    }

    /** Those that wait move up, so that what comes later stands behind them. */
    private void queue() {
        int to = 0;
        for (int i = 0; i < clips.length; i++) {
            ItemStack s = clips[i];
            if (s.isEmpty()) continue;
            clips[i] = ItemStack.EMPTY;
            clips[to++] = s;
        }
        for (int i = to; i < clips.length; i++) clips[i] = ItemStack.EMPTY;
    }

    // ------------------------------------------------------------------ clips in and out

    /** Puts clips in and returns what didn't fit. Whoever calls saves. */
    public ItemStack insert(ItemStack stack, boolean simulate) {
        if (Clip.of(stack) == null) return stack;
        int left = stack.getCount();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < clips.length && left > 0; i++) {
                if (clips[i].isEmpty() != (pass == 1) || pass == 0 && !ItemStack.isSameItemSameComponents(clips[i], stack)) continue;
                int n = Math.min(left, perSlot - clips[i].getCount());
                if (n <= 0) continue;
                left -= n;
                if (simulate) continue;
                if (pass == 0) clips[i].grow(n);
                else clips[i] = stack.copyWithCount(n);
            }
        }
        return left == stack.getCount() ? stack : left == 0 ? ItemStack.EMPTY : stack.copyWithCount(left);
    }

    /** All of them, when it is taken apart. */
    public ItemStack[] empty() {
        ItemStack[] out = clips.clone();
        Arrays.fill(clips, ItemStack.EMPTY);
        return out;
    }

    // ------------------------------------------------------------------ saving

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("bolts", bolts);
        tag.putString("loaded", loaded.name());
        for (int i = 0; i < clips.length; i++) if (!clips[i].isEmpty()) tag.put("clip" + i, clips[i].save(registries));
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("bolts")) return;
        bolts = Math.max(0, tag.getInt("bolts"));
        loaded = tag.getBoolean("hard") ? Clip.IRON : Clip.STONE;
        for (Clip c : Clip.values()) if (c.name().equals(tag.getString("loaded"))) loaded = c;
        for (int i = 0; i < clips.length; i++) clips[i] = tag.contains("clip" + i) ? ItemStack.parseOptional(registries, tag.getCompound("clip" + i)) : ItemStack.EMPTY;
    }
}
