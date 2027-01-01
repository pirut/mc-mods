package io.github.pirut.clamorworks.gear;

// For a gun on anything else (the rail agent's Gun Car): all of its aiming, loading, firing and scouting is in LongGunCore. Implement its Mount and follow its class comment.

import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.PowerNode;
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
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Drops heavy shells on nests far away: by itself on what is in reach, or where a player points. Shells come by arm or by hand, and it
 * takes power to load and turn. Whoever lives in a nest it hits comes to see where that came from.
 */
public final class LongGunBlockEntity extends DefenceBlockEntity implements ItemPort, PowerNode, Builder, LongGunCore.Mount {
    private static final int FIRE = 1;

    public final LongGunCore gun = new LongGunCore(this);
    private double power;

    public LongGunBlockEntity(BlockPos pos, BlockState state) {
        super(GearContent.LONG_GUN_ENTITY.get(), pos, state);
        gun.face(yaw, 35);
    }

    // ------------------------------------------------------------------ what the gun stands on

    @Override
    public Vec3 pivot() {
        return new Vec3(worldPosition.getX() + 0.5, worldPosition.getY() + 26 / 16.0, worldPosition.getZ() + 0.5);
    }

    @Override
    public BlockPos home() {
        return worldPosition;
    }

    @Override
    public Component name() {
        return getBlockState().getBlock().getName();
    }

    @Override
    public void changed() {
        setChanged();
    }

    @Override
    public void stale() {
        markStale();
    }

    @Override
    public void fired() {
        if (level != null) level.blockEvent(worldPosition, getBlockState().getBlock(), FIRE, 0);
    }

    // ------------------------------------------------------------------ every tick

    @Override
    public double demand() {
        return gun.wants() && allowed() ? LongGunCore.POWER : 0;
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        power = satisfaction;
    }

    @Override
    protected void serve(ServerLevel level) {
        gun.serve(level, allowed() ? power : 0, true);
    }

    @Override
    protected void show(Level level) {
        gun.show();
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id != FIRE) return super.triggerEvent(id, param);
        gun.recoil();
        return true;
    }

    @Override
    public float yaw(float partial) {
        return gun.yaw(partial);
    }

    @Override
    public float pitch(float partial) {
        return gun.pitch(partial);
    }

    // ------------------------------------------------------------------ for players, arms and cables

    @Override
    void touched(Player player) {
        if (player.isSecondaryUseActive()) gun.nextMode();
    }

    @Override
    public Component status() {
        return gun.status();
    }

    @Override
    public int comparator() {
        int n = gun.shells().getCount();
        return n == 0 ? 0 : 1 + n * 14 / LongGunCore.SHELLS;
    }

    @Override
    public void writeSignals(Out out) {
        out.item(gun.shells());
        out.add(Sig.SHOTS, gun.shells().getCount());
    }

    @Override
    public boolean takes(ItemStack stack) {
        return LongGunCore.takes(stack);
    }

    @Override
    void loadFrom(Player player, ItemStack held) {
        int took = held.getCount() - gun.insert(held, false).getCount();
        if (took > 0) {
            held.consume(took, player);
            if (level != null) level.playSound(null, worldPosition, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 0.9f, 0.7f);
        }
        player.displayClientMessage(status(), true);
    }

    @Override
    void dropAll() {
        if (level != null) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, gun.empty());
    }

    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        return gun.insert(stack, simulate);
    }

    // ------------------------------------------------------------------ plans

    @Override
    public void copySettings(CompoundTag out) {
        if (gun.mode() != 0) out.putByte("mode", (byte) gun.mode());
    }

    @Override
    public void pasteSettings(CompoundTag in, Mirror mirror, Rotation rotation) {
        gun.mode(in.getByte("mode"));
    }

    // ------------------------------------------------------------------ saving and sending

    @Override
    protected void writeShown(CompoundTag tag) {
        gun.writeShown(tag);
    }

    @Override
    protected void readShown(CompoundTag tag) {
        gun.readShown(tag);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        gun.save(tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.getBoolean("shown")) gun.load(tag, registries);
    }
}
