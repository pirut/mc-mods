package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Works;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Five bores that fire one after another: each volley is five bolts. Eats clips, from a hand or an arm, in the order they came. A better clip hits
 * harder and reaches farther: see {@link Clip}.
 */
public class BoltTurretBlockEntity extends TurretBlockEntity implements ItemPort {
    public static final int SLOTS = 2, PER_SLOT = 10;
    /** Bolts in a clip, and in a volley. */
    public static final int CLIP = 80, VOLLEY = 5;
    /** The tick of a volley on which each bolt leaves: the art's 0, 0.07, 0.14, 0.21 and 0.28 seconds. */
    public static final int[] SHOTS = {0, 1, 3, 4, 6};
    private static final int EVERY = 12, FIRE = 1;

    private final ItemStack[] clips = {ItemStack.EMPTY, ItemStack.EMPTY};
    private int bolts;
    /** What the loaded bolts came in. */
    private Clip loaded = Clip.STONE;
    private int volley = -1, wait;

    // Client
    private int age, fired = -1000;
    private float firedAt = 8;

    public BoltTurretBlockEntity(BlockPos pos, BlockState state) {
        super(SkarnContent.BOLT_TURRET_ENTITY.get(), pos, state);
    }

    public static boolean isClip(ItemStack stack) {
        return Clip.of(stack) != null;
    }

    @Override
    public double range() {
        return next().range;
    }

    @Override
    public double pivotHeight() {
        return 25 / 16.0;
    }

    @Override
    protected boolean able() {
        return bolts > 0 || !clips[0].isEmpty() || !clips[1].isEmpty();
    }

    /** What it fires now, or will with the next volley. */
    private Clip next() {
        if (bolts >= VOLLEY) return loaded;
        Clip c = Clip.of(clips[0].isEmpty() ? clips[1] : clips[0]);
        return c == null ? loaded : c;
    }

    /** Bolts it can still fire, loaded and in clips. */
    public int shotsLeft() {
        return bolts + (clips[0].getCount() + clips[1].getCount()) * CLIP;
    }

    @Override
    public void writeSignals(Out out) {
        for (ItemStack s : clips) out.item(s);
        out.add(Sig.SHOTS, shotsLeft());
    }

    public ItemStack clip(int slot) {
        return clips[slot];
    }

    @Override
    public Component status() {
        if (!able()) return Txt.of("turret.empty", "Out of clips");
        Clip next = next();
        return Txt.of("turret.bolts_range", "%s, %s bolts left. Reaches %s blocks", next.item().getDescription(), shotsLeft(), (int) next.range);
    }

    // ------------------------------------------------------------------ firing

    @Override
    protected void work(ServerLevel level, boolean onTarget) {
        if (wait > 0) wait--;
        if (volley >= 0) {
            for (int s : SHOTS) if (s == volley) bolt(level);
            if (++volley > SHOTS[SHOTS.length - 1]) {
                volley = -1;
                setChanged();
            }
            return;
        }
        long now = level.getGameTime();
        if (!able() && (now + worldPosition.hashCode()) % 100 == 0 && SkarnWorld.of(level).swarm().marching() > 0) {
            Works.alert(level, worldPosition, Works.Alert.NO_AMMO, getBlockState().getBlock().getName());
        }
        if (!onTarget || wait > 0) return;
        // The last few make a short volley
        if (bolts < VOLLEY) reload();
        if (bolts <= 0) return;
        volley = 0;
        wait = EVERY;
        if (creature() != null) creature().promise(now, Math.min(VOLLEY, bolts) * raised(level, loaded.damage), SHOTS[VOLLEY - 1] + 2);
        level.blockEvent(worldPosition, getBlockState().getBlock(), FIRE, (int) Math.min(255, distance() * 4));
        level.playSound(null, worldPosition, SoundEvents.CROSSBOW_SHOOT, SoundSource.BLOCKS, 0.8f, loaded.pitch);
        Din.emit(level, worldPosition, 1);
    }

    /** One bolt of a volley. If its target has fallen in the meantime it goes to the next one in front of the barrel, or stays in. */
    private void bolt(ServerLevel level) {
        SkarnEntity e = creature();
        if (e != null && !e.isAlive() || e == null && !hasTarget()) {
            choose(level);
            e = creature();
            if (e == null || off(e) > 40) return;
        }
        if (bolts <= 0) return;
        bolts--;
        if (e != null) {
            float dealt = raised(level, loaded.damage);
            e.kept(dealt);
            shoot(level, e, dealt);
        } else {
            damage(level, loaded.damage);
        }
    }

    /** Opens the next clip, in the order they were put in. */
    private boolean reload() {
        Clip c = Clip.of(clips[0]);
        if (c == null) {
            queue();
            c = Clip.of(clips[0]);
        }
        if (c == null) return false;
        loaded = c;
        if (level != null) Works.used(level, clips[0].copyWithCount(1));
        clips[0].shrink(1);
        queue();
        bolts += CLIP;
        return true;
    }

    /** Those that wait move up, so that what comes later stands behind them. */
    private void queue() {
        if (!clips[0].isEmpty()) return;
        clips[0] = clips[1];
        clips[1] = ItemStack.EMPTY;
    }

    // ------------------------------------------------------------------ clips in and out

    void loadFrom(Player player, ItemStack held) {
        ItemStack left = insert(held, 0, 0, false);
        int took = held.getCount() - left.getCount();
        if (took > 0) {
            if (!player.hasInfiniteMaterials()) held.shrink(took);
            if (level != null) level.playSound(null, worldPosition, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 0.7f, 1.2f);
        }
        player.displayClientMessage(status(), true);
    }

    void dropClips() {
        if (level == null) return;
        for (int i = 0; i < SLOTS; i++) {
            Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, clips[i]);
            clips[i] = ItemStack.EMPTY;
        }
    }

    /** It keeps what it is given. */
    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        if (!isClip(stack)) return stack;
        int left = stack.getCount();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < SLOTS && left > 0; i++) {
                if (clips[i].isEmpty() != (pass == 1) || pass == 0 && !ItemStack.isSameItemSameComponents(clips[i], stack)) continue;
                int n = Math.min(left, PER_SLOT - clips[i].getCount());
                if (n <= 0) continue;
                left -= n;
                if (simulate) continue;
                if (pass == 0) clips[i].grow(n);
                else clips[i] = stack.copyWithCount(n);
            }
        }
        if (left == stack.getCount()) return stack;
        if (!simulate) setChanged();
        return left == 0 ? ItemStack.EMPTY : stack.copyWithCount(left);
    }

    // ------------------------------------------------------------------ client

    @Override
    protected void animate(Level level) {
        age++;
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != FIRE) return super.triggerEvent(id, param);
        fired = age;
        firedAt = Math.max(1, param / 4f);
        return true;
    }

    /** Client: seconds since the last volley began. */
    public float firedSeconds(float partialTick) {
        return (age - fired + partialTick) / 20f;
    }

    public float idleSeconds(float partialTick) {
        return (age + partialTick) / 20f;
    }

    /** Client: how far away the target of the last volley was. */
    public float firedDistance() {
        return firedAt;
    }

    // ------------------------------------------------------------------ saving

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("bolts", bolts);
        tag.putString("loaded", loaded.name());
        for (int i = 0; i < SLOTS; i++) if (!clips[i].isEmpty()) tag.put("clip" + i, clips[i].save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("bolts")) return;
        bolts = tag.getInt("bolts");
        loaded = tag.getBoolean("hard") ? Clip.IRON : Clip.STONE;
        for (Clip c : Clip.values()) if (c.name().equals(tag.getString("loaded"))) loaded = c;
        for (int i = 0; i < SLOTS; i++) clips[i] = tag.contains("clip" + i) ? ItemStack.parseOptional(registries, tag.getCompound("clip" + i)) : ItemStack.EMPTY;
    }
}
