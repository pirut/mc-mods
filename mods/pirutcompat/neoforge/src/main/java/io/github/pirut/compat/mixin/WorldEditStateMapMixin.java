package io.github.pirut.compat.mixin;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extension.platform.Watchdog;
import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import io.github.pirut.compat.WorldEditLazyStates;
import io.github.pirut.compat.WorldEditStateMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Removes WorldEdit 7.3.8's multi-minute freeze on the server thread right after "Done".
 *
 * <p>In the server-started event WorldEdit registers every block state ({@code Capability.WORLD_EDITING.ready}),
 * which builds each block's complete state map in {@code BlockState.generateStateMap}. Two things made that slow:
 * <ol>
 *   <li>The map is a Guava {@code ImmutableMap} keyed by property-to-value maps, whose {@code hashCode()} collides
 *       massively for blocks with several boolean or integer properties (see {@link WorldEditStateMap}).</li>
 *   <li>WorldEdit then links every state to every other value of every property ({@code populate}): one map build,
 *       lookup and table cell per state, property and other value. A wide property makes that huge: Handcrafted's
 *       stackable book has a 256-value {@code seed} property, so its 4,096 states needed about 1.07 million lookups.</li>
 * </ol>
 * With the pack's 230 mods this held the server thread for 5 to 13 minutes and tripped the 60-second watchdog.
 *
 * <p>This builds the same states, in the same order, with the same keys, in a {@link WorldEditStateMap}. It skips
 * the eager linking: {@code BlockState.with(property, value)}, the only reader of the linked table, instead looks the
 * neighbouring state up in that map, which gives the same state, and {@code this} when there is none, as the table
 * did. Blocks without properties keep WorldEdit's own path.
 *
 * <p>Deliberately global (every dimension, not only Earth): it is WorldEdit start-up, not world behaviour.
 * Pinned to WorldEdit 7.3.8 exactly by {@code PirutCompatMixinPlugin}.
 */
@Pseudo
@Mixin(targets = "com.sk89q.worldedit.world.block.BlockState", remap = false)
public abstract class WorldEditStateMapMixin implements WorldEditLazyStates {
    @Unique
    private Map<Map<Property<?>, Object>, BlockState> pirutcompat$stateMap;

    @Override
    @SuppressWarnings("unchecked")
    public void pirutcompat$setStateMap(Map<?, ?> stateMap) {
        this.pirutcompat$stateMap = (Map<Map<Property<?>, Object>, BlockState>) stateMap;
    }

    @Inject(
        method = "generateStateMap(Lcom/sk89q/worldedit/world/block/BlockType;)Ljava/util/Map;",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private static void pirutcompat$hashStateMapWell(
        BlockType blockType,
        CallbackInfoReturnable<Map<Map<Property<?>, Object>, BlockState>> cir
    ) {
        List<? extends Property<?>> properties = blockType.getProperties();
        if (properties.isEmpty()) {
            return;
        }
        List<List<Object>> separatedValues = Lists.newArrayListWithCapacity(properties.size());
        for (Property<?> prop : properties) {
            separatedValues.add(ImmutableList.copyOf(prop.getValues()));
        }
        List<List<Object>> valueLists = Lists.cartesianProduct(separatedValues);
        List<Map<Property<?>, Object>> keys = new ArrayList<>(valueLists.size());
        List<BlockState> states = new ArrayList<>(valueLists.size());
        for (List<Object> valueList : valueLists) {
            Map<Property<?>, Object> valueMap = Maps.newTreeMap(Comparator.comparing(Property::getName));
            BlockState stateMaker = WorldEditBlockStateInvoker.pirutcompat$create(blockType);
            WorldEditBlockStateInvoker maker = (WorldEditBlockStateInvoker) (Object) stateMaker;
            int valueCount = valueList.size();
            for (int i = 0; i < valueCount; i++) {
                Property<?> property = properties.get(i);
                Object value = valueList.get(i);
                valueMap.put(property, value);
                maker.pirutcompat$setState(property, value);
            }
            keys.add(ImmutableMap.copyOf(valueMap));
            states.add(stateMaker);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        Map<Map<Property<?>, Object>, BlockState> stateMap = (Map) new WorldEditStateMap<>(keys, states);
        for (BlockState state : states) {
            ((WorldEditLazyStates) (Object) state).pirutcompat$setStateMap(stateMap);
        }
        Watchdog watchdog = WorldEdit.getInstance().getPlatformManager().queryCapability(Capability.GAME_HOOKS).getWatchdog();
        if (watchdog != null) {
            watchdog.tick();
        }
        cir.setReturnValue(stateMap);
    }

    /** WorldEdit's {@code with}: {@code states.get(property, value)}, or {@code this} when the table has no cell. */
    @Inject(
        method = "with(Lcom/sk89q/worldedit/registry/state/Property;Ljava/lang/Object;)Lcom/sk89q/worldedit/world/block/BlockState;",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void pirutcompat$withFromStateMap(Property<?> property, Object value, CallbackInfoReturnable<BlockState> cir) {
        Map<Map<Property<?>, Object>, BlockState> stateMap = this.pirutcompat$stateMap;
        if (stateMap == null) {
            return;
        }
        BlockState self = (BlockState) (Object) this;
        if (property == null || value == null) {
            cir.setReturnValue(self);
            return;
        }
        BlockState found = stateMap.get(((WorldEditBlockStateInvoker) (Object) this).pirutcompat$withValue(property, value));
        cir.setReturnValue(found == null ? self : found);
    }
}
