package io.github.pirut.chunks3;

import com.mojang.authlib.GameProfile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

/** Checks the saved destination while the connection is still in configuration, before creating a player. */
public final class LoginSaveCheck {
    private LoginSaveCheck() {}

    public static CompletableFuture<String> start(MinecraftServer server, GameProfile profile) {
        Path file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(profile.getId() + ".dat");
        CompoundTag embedded = server.isSingleplayerOwner(profile) ? server.getWorldData().getLoadedPlayerTag() : null;
        return CompletableFuture.supplyAsync(() -> {
            try {
                return embedded != null || Files.notExists(file) ? embedded : NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            } catch (java.io.IOException ex) { throw new java.util.concurrent.CompletionException(ex); }
        }).thenComposeAsync(tag -> {
            ResourceLocation id = tag == null ? null : ResourceLocation.tryParse(tag.getString("Dimension"));
            ServerLevel level = id == null ? server.overworld() : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
            if (level == null || !(CubicLevel.of(level) instanceof ServerCubeWorld world)) return CompletableFuture.completedFuture(null);
            var coords = tag == null ? null : tag.getList("Pos", Tag.TAG_DOUBLE);
            BlockPos pos = coords == null || coords.size() != 3 ? level.getSharedSpawnPos()
                    : BlockPos.containing(coords.getDouble(0), coords.getDouble(1), coords.getDouble(2));
            long key = CubeKey.pack(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
            return CompletableFuture.supplyAsync(() -> world.checkLoginSave(key));
        }, server).exceptionally(ex -> "Unable to check your saved position. Ask the server operator to inspect your player data: " + ex.getMessage());
    }
}
