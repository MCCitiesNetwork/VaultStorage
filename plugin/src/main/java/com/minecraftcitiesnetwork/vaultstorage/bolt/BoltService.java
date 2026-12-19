package com.minecraftcitiesnetwork.vaultstorage.bolt;


import org.jetbrains.annotations.Nullable;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.EntityProtection;
import org.popcraft.bolt.protection.Protection;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface BoltService {

    /** The lock's owner, or null when the block is not locked. */
    @Nullable UUID getOwner(@NotNull Block block);
    /** The lock's owner, or null when the entity is not locked. */
    @Nullable UUID getOwner(@NotNull Entity entity);




    /**
     * Removes the Bolt protection for the given block if one exists.
     * Implementations should be safe to call on the main thread.
     * @param block target block
     */
    void removeProtection(@NotNull Block block);




    /**
     * The locked entities that are loaded and wholly inside the box, each with its own lock.
     * Main thread. An entity in a chunk that is not loaded is not among them.
     */
    @NotNull Map<EntityProtection, Entity> getProtectedEntities(@NotNull World world, @NotNull BoundingBox boundingBox);

    /**
     * Creates a Bolt protection for the given block owned by the specified player.
     * Implementations should be safe to call on the main thread.
     * @param block target block
     * @param ownerUuid owner of the protection
     */
    void createProtection(@NotNull Block block, @NotNull UUID ownerUuid);

    void removeProtection(@NotNull Protection protection);

    /**
     * The block locks inside the box, answered on the main thread. Call on the main thread.
     * Every lock on the server is read to find them, on a worker and never on the caller's thread.
     */
    @NotNull CompletableFuture<List<BlockProtection>> blockProtectionsIn(@NotNull World world, @NotNull BoundingBox boundingBox);

}
