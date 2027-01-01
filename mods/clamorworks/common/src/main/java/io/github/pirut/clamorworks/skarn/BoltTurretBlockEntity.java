package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.ModItems;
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

/** Five bores that fire one after another: each volley is five bolts. Eats clips, from a hand or an arm. */
public class BoltTurretBlockEntity extends TurretBlockEntity implements ItemPort {
    public static final int SLOTS = 2, PER_SLOT = 10;
    /** Bolts in a clip, and in a volley. */
    public static final int CLIP = 60, VOLLEY = 5;
    /** The tick of a volley on which each bolt leaves: the art's 0, 0.07, 0.14, 0.21 and 0.28 seconds. */
    public static final int[] SHOTS = {0, 1, 3, 4, 6};
    private static final int EVERY = 14, FIRE = 1;
    private static final double BOLT = 3, HARD = 5.5;

    private final ItemStack[] clips = {ItemStack.EMPTY, ItemStack.EMPTY};
    private int bolts;
    private boolean hard;
    private int volley = -1, wait;

    // Client
    private int age, fired = -1000;
    private float firedAt = 8;

    public BoltTurretBlockEntity(BlockPos pos, BlockState state) {
        super(SkarnContent.BOLT_TURRET_ENTITY.get(), pos, state);
    }

    public static boolean isClip(ItemStack stack) {
        return stack.is(ModItems.BOLT_CLIP.get()) || stack.is(ModItems.HARD_CLIP.get());
    }

    @Override
    public double range() {
        return 24;
    }

    @Override
    public double pivotHeight() {
        return 25 / 16.0;
    }

    @Override
    protected boolean able() {
        return bolts > 0 || !clips[0].isEmpty() || !clips[1].isEmpty();
    }

    /** Bolts it can still fire, loaded and in clips. */
    public int shotsLeft() {
        return bolts + (clips[0].getCount() + clips[1].getCount()) * CLIP;
    }

    public ItemStack clip(int slot) {
        return clips[slot];
    }

    @Override
    public Component status() {
        if (!able()) return Txt.of("turret.empty", "Out of clips");
        ItemStack next = !clips[0].isEmpty() ? clips[0] : clips[1];
        Component kind = bolts > 0 ? (hard ? ModItems.HARD_CLIP : ModItems.BOLT_CLIP).get().getDescription() : next.getHoverName();
        return Txt.of("turret.bolts", "%s, %s bolts left", kind, shotsLeft());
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
        if (!onTarget || wait > 0 || bolts < VOLLEY && !reload()) return;
        volley = 0;
        wait = EVERY;
        if (creature() != null) creature().promise(now, VOLLEY * raised(level, hard ? HARD : BOLT), SHOTS[VOLLEY - 1] + 2);
        level.blockEvent(worldPosition, getBlockState().getBlock(), FIRE, (int) Math.min(255, distance() * 4));
        level.playSound(null, worldPosition, SoundEvents.CROSSBOW_SHOOT, SoundSource.BLOCKS, 0.8f, hard ? 0.7f : 0.9f);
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
            float dealt = raised(level, hard ? HARD : BOLT);
            e.kept(dealt);
            shoot(level, e, dealt);
        } else {
            damage(level, hard ? HARD : BOLT);
        }
    }

    /** Opens the next clip, hard ones first. */
    private boolean reload() {
        int slot = !clips[1].isEmpty() && (clips[0].isEmpty() || clips[1].is(ModItems.HARD_CLIP.get())) ? 1 : 0;
        if (clips[slot].isEmpty()) return false;
        hard = clips[slot].is(ModItems.HARD_CLIP.get());
        if (level != null) Works.used(level, clips[slot].copyWithCount(1));
        clips[slot].shrink(1);
        bolts += CLIP;
        return true;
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
        tag.putBoolean("hard", hard);
        for (int i = 0; i < SLOTS; i++) if (!clips[i].isEmpty()) tag.put("clip" + i, clips[i].save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("bolts")) return;
        bolts = tag.getInt("bolts");
        hard = tag.getBoolean("hard");
        for (int i = 0; i < SLOTS; i++) clips[i] = tag.contains("clip" + i) ? ItemStack.parseOptional(registries, tag.getCompound("clip" + i)) : ItemStack.EMPTY;
    }
}
