package io.github.pirut.clamorworks.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** Where common client code hands its renderers and screens to the loader. Loaders implement the methods they need per event. */
public interface ClientSink {
    default <T extends BlockEntity> void blockEntity(BlockEntityType<? extends T> type, BlockEntityRendererProvider<T> renderer) {}

    default <T extends Entity> void entity(EntityType<? extends T> type, EntityRendererProvider<T> renderer) {}

    default <M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> void screen(MenuType<? extends M> type, ScreenFactory<M, S> factory) {}

    interface ScreenFactory<M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> {
        S create(M menu, Inventory inventory, Component title);
    }
}
