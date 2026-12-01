package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.commands.SetWorldSpawnCommand;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Allows {@code /setworldspawn} from {@code axismundi:world} (and routes console calls in Axis saves
 * through {@code axismundi:world} rather than the hidden source Overworld) so world spawn changes
 * persist and broadcast to connected clients.
 */
@Mixin(SetWorldSpawnCommand.class)
abstract class AxisSetWorldSpawnCommandMixin {
    @Inject(method = "setSpawn", at = @At("HEAD"), cancellable = true)
    private static void axismundi$allowSetWorldSpawnInAxis(
            CommandSourceStack source, BlockPos pos, float angle, CallbackInfoReturnable<Integer> cir) {
        ServerLevel level = source.getLevel();
        if (AxisWorlds.isAxis(source.getServer())
                && (AxisWorlds.isAxisWorld(level) || Level.OVERWORLD.equals(level.dimension()))) {
            ServerLevel axis = AxisWorlds.world(source.getServer());
            if (axis != null) {
                axis.setDefaultSpawnPos(pos, angle);
                source.sendSuccess(
                        () -> Component.translatable(
                                "commands.setworldspawn.success", pos.getX(), pos.getY(), pos.getZ(), angle),
                        true);
                cir.setReturnValue(1);
            }
        }
    }
}
