package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.gear.Crossbow;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Works;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Five bores that fire one after another: each volley is five bolts. Eats clips, from a hand or an arm, in the order they came. All of that is in
 * {@link Crossbow}, which the gun on a train has too; here is what makes a block of it.
 */
public class BoltTurretBlockEntity extends TurretBlockEntity implements ItemPort, Crossbow.Aim {
    public static final int SLOTS = 2, PER_SLOT = 10;
    /** Bolts in a clip, and in a volley, and the ticks on which those leave. */
    public static final int CLIP = Crossbow.CLIP, VOLLEY = Crossbow.VOLLEY;
    public static final int[] SHOTS = Crossbow.SHOTS;
    private static final int FIRE = 1;

    private final Crossbow bow = new Crossbow(SLOTS, PER_SLOT);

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
        return bow.next().range;
    }

    @Override
    public double pivotHeight() {
        return 25 / 16.0;
    }

    @Override
    protected boolean able() {
        return bow.able();
    }

    /** Bolts it can still fire, loaded and in clips. */
    public int shotsLeft() {
        return bow.shots();
    }

    @Override
    public void writeSignals(Out out) {
        for (int i = 0; i < SLOTS; i++) out.item(bow.clip(i));
        out.add(Sig.SHOTS, shotsLeft());
    }

    public ItemStack clip(int slot) {
        return bow.clip(slot);
    }

    @Override
    public Component status() {
        return Crossbow.status(bow.next(), bow.shots());
    }

    // ------------------------------------------------------------------ firing

    @Override
    protected void work(ServerLevel level, boolean onTarget) {
        if (!able() && (level.getGameTime() + worldPosition.hashCode()) % 100 == 0 && SkarnWorld.at(level, worldPosition).swarm().marching() > 0) {
            Works.alert(level, worldPosition, Works.Alert.NO_AMMO, getBlockState().getBlock().getName());
        }
        bow.tick(level, onTarget, this);
    }

    @Override
    public boolean aims() {
        return hasTarget();
    }

    @Nullable
    @Override
    public SkarnEntity creature() {
        return super.creature();
    }

    @Override
    public boolean again(ServerLevel level) {
        choose(level);
        SkarnEntity e = creature();
        return e != null && off(e) <= 40;
    }

    /** A nest. */
    @Override
    public void other(ServerLevel level, float damage) {
        hit(level, damage);
    }

    @Override
    public float raised(ServerLevel level, double amount) {
        return super.raised(level, amount);
    }

    @Override
    public int team(ServerLevel level) {
        return Teams.team(this);
    }

    @Override
    public void volley(ServerLevel level, Clip clip) {
        level.blockEvent(worldPosition, getBlockState().getBlock(), FIRE, (int) Math.min(255, distance() * 4));
        Sounds.TURRET_SHOOT.at(level, worldPosition, 1, clip.pitch);
        Din.emit(level, worldPosition, 1);
    }

    @Override
    public void changed() {
        setChanged();
    }

    // ------------------------------------------------------------------ clips in and out

    void loadFrom(Player player, ItemStack held) {
        ItemStack left = insert(held, 0, 0, false);
        int took = held.getCount() - left.getCount();
        if (took > 0) {
            if (!player.hasInfiniteMaterials()) held.shrink(took);
            if (level != null) Sounds.TURRET_LOAD.at(level, worldPosition);
        }
        player.displayClientMessage(status(), true);
    }

    void dropClips() {
        if (level == null) return;
        for (ItemStack s : bow.empty()) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, s);
    }

    /** It keeps what it is given. */
    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        ItemStack left = bow.insert(stack, simulate);
        if (!simulate && left != stack) setChanged();
        return left;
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
        bow.save(tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        bow.load(tag, registries);
    }
}
