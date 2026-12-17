package io.github.pirut.microcosm;

import com.google.common.collect.MapMaker;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Both sails glide while held. Only a fresh use of the Sun Sail on solid ground can launch. */
public final class SailItem extends Item {
    // Vanilla item cooldowns would also prevent a new glide. Weak identity keys follow the live player across stacks.
    private static final Map<ServerPlayer, Long> READY = new MapMaker().weakKeys().makeMap();
    private static final int COOLDOWN = 80;
    private final boolean sun;

    public SailItem(Properties properties, boolean sun) {
        super(properties.stacksTo(1));
        this.sun = sun;
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(Component.translatable(sun ? "item.microcosm.sun_sail.launch" : "item.microcosm.petal_sail.ledge")
                .withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("item.microcosm.sail.glide").withStyle(ChatFormatting.GRAY));
        if (sun) lines.add(Component.translatable("item.microcosm.sun_sail.lift", COOLDOWN / 20).withStyle(ChatFormatting.GOLD));
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return 72000; }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isUsingItem() || !eligible(player)) return InteractionResultHolder.fail(stack);
        if (player.onGround()) {
            if (!sun) return refuse(player, stack, "microcosm.sail.ledge");
            // Wait for the server's use flag and impulse. A rejected launch never opens the sail.
            if (player instanceof ServerPlayer server) return launch(server, stack, hand);
        } else {
            player.startUsingItem(hand);
            if (player.getUseItem() != stack) return InteractionResultHolder.fail(stack);
            player.resetFallDistance();
        }
        return InteractionResultHolder.consume(stack);
    }

    private static InteractionResultHolder<ItemStack> refuse(Player player, ItemStack stack, String key) {
        if (player instanceof ServerPlayer server) SmallBlocks.say(server, key);
        return InteractionResultHolder.fail(stack);
    }

    private static InteractionResultHolder<ItemStack> launch(ServerPlayer player, ItemStack stack, InteractionHand hand) {
        Level level = player.level();
        long now = level.getGameTime();
        if (now < READY.getOrDefault(player, 0L)) return refuse(player, stack, "microcosm.sail.cooling");
        AABB room = player.getBoundingBox().expandTowards(0, 2, 0).deflate(1.0E-6);
        if (!SailFlight.supported(level, player.position()) || !clear(player, room) || !level.noCollision(player, room))
            return refuse(player, stack, "microcosm.sail.clearance");

        player.startUsingItem(hand);
        if (player.getUseItem() != stack) return InteractionResultHolder.fail(stack);
        int rank = SailProgress.rank(FieldJournal.seen(player));
        READY.put(player, now + COOLDOWN);
        player.resetFallDistance();
        player.setDeltaMovement(0, SailFlight.lift(rank), 0);
        // Send before vanilla travel can subtract gravity. Steering never sends a correction.
        player.connection.send(new ClientboundSetEntityMotionPacket(player));
        var flight = player.server.getAdvancements().get(Microcosm.id("first_flight"));
        if (flight != null && flight.value().criteria().containsKey("launched"))
            player.getAdvancements().award(flight, "launched");
        if (Extras.SMALL_SOUNDS.on())
            player.playNotifySound(SoundEvents.ARMOR_EQUIP_ELYTRA.value(), SoundSource.PLAYERS, 0.42F, 1.35F);
        return InteractionResultHolder.consume(stack);
    }

    @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
        if (!(user instanceof Player player) || level.isClientSide() && !player.isLocalPlayer()) return;
        Vec3 motion = player.getDeltaMovement();
        // The first tick can still have both feet on the ground with the launch impulse already applied.
        if (player.getItemInHand(player.getUsedItemHand()) != stack || !eligible(player)
                || player.onGround() && !(sun && motion.y > 0)) {
            player.stopUsingItem();
            return;
        }
        player.resetFallDistance();
        player.setDeltaMovement(SailFlight.steer(motion, player.getYRot()));
    }

    /** A held retry waits for clear air. The server still checks eligibility on every use. */
    public static boolean clearDescent(Player player) {
        return !player.onGround() && player.getDeltaMovement().y <= 0 && !player.isUsingItem() && eligible(player);
    }

    private static boolean eligible(Player player) {
        if (!Shrinking.inside(player) || !player.isAlive() || player.isSleeping() || player.isSpectator()
                || player.isPassenger() || player.noPhysics || player.isNoGravity() || player.getAbilities().flying
                || player.isFallFlying() || player.isAutoSpinAttack()
                || player.isSwimming() || player.isVisuallySwimming() || player.isInLiquid() || player.isInPowderSnow
                || player.onClimbable() || player.hasEffect(MobEffects.LEVITATION)
                || Shrinking.onTrip(player) || player.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(Shrinking.HOLD))
            return false;
        return clear(player, player.getBoundingBox().deflate(1.0E-6));
    }

    private static boolean clear(Player player, AABB box) {
        Level level = player.level();
        CubeWorld cubes = CubicLevel.at(level, player.getBlockX(), player.getBlockZ());
        if (cubes == null) return false;
        Slots slots;
        if (player instanceof ServerPlayer server) {
            var generator = Microcosm.generator(server.serverLevel());
            if (generator == null) return false;
            slots = generator.slots();
        } else if (level.isClientSide() && player.isLocalPlayer()) {
            slots = Slots.CLIENT;
        } else return false;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (!SailFlight.mapped(slots, pos.getX(), pos.getY(), pos.getZ()) || !cubes.isLoaded(pos)
                    || SailFlight.unsafe(level.getBlockState(pos))) return false;
        }
        return true;
    }

    /** The controlling client only checks this for the optional wake. */
    public boolean highLaunch(double speed) { return sun && speed == SailFlight.lift(2); }
}
