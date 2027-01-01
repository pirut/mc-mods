package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.skarn.Din;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Strike it to hear how loud the land is here and which way the nearest geode lies. Sneak to open the Din map. */
public final class TuningForkItem extends TipItem {
    private static final String[] WAYS = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};

    public TuningForkItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isSecondaryUseActive()) {
            if (level.isClientSide) MachineNet.openDinMap.run();
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (level instanceof ServerLevel server) {
            BlockPos at = player.blockPosition();
            double din = Din.at(server, at);
            MutableComponent line = Txt.of("fork.din", "Din here: %s", Component.literal(String.valueOf(Mth.floor(din))).withStyle(ChatFormatting.GOLD));
            BlockPos geode = Din.nearestGeode(server, at);
            line.append("  ");
            if (geode == null) {
                line.append(Txt.of("fork.quiet", "No geode answers"));
            } else {
                double dx = geode.getX() + 0.5 - player.getX(), dz = geode.getZ() + 0.5 - player.getZ();
                int away = Mth.floor(Math.sqrt(dx * dx + dz * dz));
                line.append(away < 6 ? Txt.of("fork.close", "A geode is right here") : Txt.of("fork.geode", "A geode hums %s blocks %s", away, way(dx, dz)));
            }
            player.displayClientMessage(line, true);
            // The louder the land, the lower it rings
            float pitch = 1.9f - (float) Math.min(1.1, din / 40);
            level.playSound(null, at, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.8f, pitch);
            player.getCooldowns().addCooldown(this, 15);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /** A compass word for a step across the map. */
    public static Component way(double dx, double dz) {
        int i = Math.floorMod(Math.round((float) (Math.toDegrees(Math.atan2(-dx, dz)) / 45)), 8);
        return Txt.of("way." + WAYS[i].replace('-', '_'), WAYS[i]);
    }
}
