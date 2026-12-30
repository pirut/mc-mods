package io.github.pirut.chunks3.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Makes {@code ensureStructuresGenerated} safe to call from many threads at once. Vanilla lays a state's structure and
 * ring maps out on first use with no lock, and calls it once as a level starts. Chunks3 makes placement checks on many
 * workers against a state of its own, and any of them can be the first to ask: through an exclusion zone, a chain of
 * them, or a mod's own placement type.
 *
 * <p>One thread lays the maps out while the others wait, and a throw leaves the next caller to try again. Nothing
 * inside waits for another thread: ring searches are only submitted to the background executor.
 *
 * <p>The two instructions are wrapped rather than the whole method because NeoForge before 21.1.22 ships a
 * MixinExtras without {@code WrapMethod}. Neither is required, so a mod that rewrites the method cannot stop the game.
 */
@Mixin(ChunkGeneratorStructureState.class)
public abstract class CubicStructureStateMixin {
    @Unique private final Object chunks3$positionsLock = new Object();
    /** Set after the maps are filled, so a thread that reads it sees them filled. Vanilla's own flag is a plain field. */
    @Unique private volatile boolean chunks3$positionsReady;

    @WrapOperation(method = "ensureStructuresGenerated", require = 0, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/level/chunk/ChunkGeneratorStructureState;hasGeneratedPositions:Z"))
    private boolean chunks3$seeFilledMaps(ChunkGeneratorStructureState state, Operation<Boolean> original) {
        if (chunks3$positionsReady) return true;
        synchronized (chunks3$positionsLock) {
            return chunks3$positionsReady || original.call(state);
        }
    }

    @WrapOperation(method = "ensureStructuresGenerated", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkGeneratorStructureState;generatePositions()V"))
    private void chunks3$generateOnce(ChunkGeneratorStructureState state, Operation<Void> original) {
        synchronized (chunks3$positionsLock) {
            if (chunks3$positionsReady) return;
            original.call(state);
            chunks3$positionsReady = true;
        }
    }
}
