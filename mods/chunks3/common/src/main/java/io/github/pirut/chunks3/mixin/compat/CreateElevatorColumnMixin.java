package io.github.pirut.chunks3.mixin.compat;

import io.github.pirut.chunks3.compat.create.CreateElevators;
import io.github.pirut.chunks3.compat.create.ElevatorFloors;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Create's elevator column in a cubic level keeps its far floors: saved, not dropped when a contact's cube unloads,
 * their cubes loaded when the floors are listed or numbered or the elevator is assembled. See {@link CreateElevators}.
 * {@code chunks3$column} is null for a column outside a cubic level, which keeps Create's behaviour.
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.elevator.ElevatorColumn", remap = false)
abstract class CreateElevatorColumnMixin {
    @Shadow protected LevelAccessor level;
    @Shadow protected List<Integer> contacts;
    @Shadow protected int targetedYLevel;
    @Shadow protected boolean targetAvailable;
    @Shadow public abstract void remove(BlockPos contactPos);

    @Unique private ElevatorFloors.Column chunks3$column;
    @Unique private Integer chunks3$sentBefore;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void chunks3$restore(LevelAccessor level, @Coerce Object coords, CallbackInfo info) {
        chunks3$column = CreateElevators.column(level, coords);
        if (chunks3$column == null) return;
        Integer sent = CreateElevators.restore(level, chunks3$column, contacts);
        if (sent != null) {
            targetedYLevel = sent;
            targetAvailable = true;
        }
    }

    @Inject(method = "add(Lnet/minecraft/core/BlockPos;)V", at = @At("RETURN"), require = 0)
    private void chunks3$added(BlockPos pos, CallbackInfo info) {
        if (chunks3$column != null && contacts.contains(pos.getY())) CreateElevators.added(level, chunks3$column, pos.getY());
    }

    @Inject(method = "remove(Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void chunks3$keepUnloaded(BlockPos pos, CallbackInfo info) {
        if (chunks3$column != null && CreateElevators.unloading(level, chunks3$column, pos)) info.cancel();
    }

    @Inject(method = "remove(Lnet/minecraft/core/BlockPos;)V", at = @At("RETURN"), require = 0)
    private void chunks3$removed(BlockPos pos, CallbackInfo info) {
        if (chunks3$column != null) CreateElevators.removed(level, chunks3$column, pos.getY());
    }

    @Inject(method = "target(I)V", at = @At("HEAD"), require = 0)
    private void chunks3$sentFrom(int y, CallbackInfo info) {
        chunks3$sentBefore = targetAvailable ? targetedYLevel : null;
    }

    @Inject(method = "target(I)V", at = @At("RETURN"), require = 0)
    private void chunks3$sent(int y, CallbackInfo info) {
        if (chunks3$column != null) CreateElevators.targeted(level, chunks3$column, y, chunks3$sentBefore);
    }

    @Inject(method = "setActive(Z)V", at = @At("RETURN"), require = 0)
    private void chunks3$active(boolean active, CallbackInfo info) {
        if (chunks3$column != null) CreateElevators.active(level, chunks3$column, active);
    }

    @Inject(method = "compileNamesList()Ljava/util/List;", at = @At("HEAD"), require = 0)
    private void chunks3$loadFloorsToList(CallbackInfoReturnable<List<?>> info) {
        chunks3$loadFloors();
    }

    @Inject(method = "initNames(Lnet/minecraft/world/level/Level;)V", at = @At("HEAD"), require = 0)
    private void chunks3$loadFloorsToNumber(net.minecraft.world.level.Level world, CallbackInfo info) {
        chunks3$loadFloors();
    }

    private void chunks3$loadFloors() {
        if (chunks3$column == null) return;
        for (BlockPos gone : CreateElevators.loadFloors(level, chunks3$column, contacts)) remove(gone);
    }

    @Inject(method = "gatherAll()V", at = @At("HEAD"), require = 0)
    private void chunks3$loadColumn(CallbackInfo info) {
        if (chunks3$column != null) CreateElevators.gather(level, chunks3$column);
    }
}
