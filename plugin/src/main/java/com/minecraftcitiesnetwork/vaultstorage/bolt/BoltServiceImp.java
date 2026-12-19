package com.minecraftcitiesnetwork.vaultstorage.bolt;

import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.popcraft.bolt.BoltAPI;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.EntityProtection;
import org.popcraft.bolt.protection.Protection;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Service implementation that integrates with Bolt to query and manage block protections.
 * This implementation delegates double chest handling to higher-level services.
 */
public final class BoltServiceImp implements BoltService {

    private final BoltAPI api;
    private final RegionLocks regionLocks;

    /**
     * Constructs a new BoltService implementation that integrates with the Bolt plugin.
     *
     * @param server     where Bolt registers its API
     * @param worker     where every lock is read to find those in a region
     * @param mainThread where those found are answered
     * @throws IllegalStateException if the BoltAPI is not found or not registered
     */
    public BoltServiceImp(@NotNull Server server, @NotNull Executor worker, @NotNull Executor mainThread) {
        BoltAPI loaded = server.getServicesManager().load(BoltAPI.class);
        if (loaded == null) {
            throw new IllegalStateException("BoltAPI service not found. Ensure the Bolt plugin is installed and registered.");
        }
        this.api = loaded;
        this.regionLocks = new RegionLocks(loaded::loadProtections, worker, mainThread);
    }


    /**
     * Gets the owner of the given block's protection, if one exists.
     *
     * @param block the block to check (not null)
     * @return the owner's UUID, or null if the block is not protected
     */
    @Override
    public @Nullable UUID getOwner(@NotNull Block block) {
        Objects.requireNonNull(block, "block");
        Protection protection = api.findProtection(block);
        return protection != null ? protection.getOwner() : null;
    }

    /**
     * Gets the owner of the given entity's protection, if one exists.
     *
     * @param entity the entity to check (not null)
     * @return the owner's UUID, or null if the block is not protected
     */
    @Override
    public @Nullable UUID getOwner(@NotNull Entity entity) {
        Objects.requireNonNull(entity, "entity");
        Protection protection = api.findProtection(entity);
        return protection != null ? protection.getOwner() : null;
    }






    @Override
    public @NotNull Map<EntityProtection, Entity> getProtectedEntities(@NotNull World world, @NotNull BoundingBox boundingBox) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(boundingBox, "boundingBox");

        // Asked of the entities in the box, each a single lookup. Bolt's own search by box reads
        // every lock on the server. Like it, this sees loaded entities only and loads no chunk.
        Map<EntityProtection, Entity> protectedEntities = new HashMap<>();
        for (Entity entity : world.getNearbyEntities(boundingBox)) {
            if (!boundingBox.contains(entity.getBoundingBox())) {
                continue;
            }
            // The entity's own lock, not one it would be matched to.
            EntityProtection protection = api.loadProtection(entity);
            if (protection != null) {
                protectedEntities.put(protection, entity);
            }
        }
        return protectedEntities;
    }



    /**
     * Removes a protection for the given block using BoltAPI.
     *
     * @param block the block whose protection should be removed (not null)
     */
    @Override
    public void removeProtection(@NotNull Block block) {
        Objects.requireNonNull(block, "block");
        Protection protection = api.findProtection(block);
        if (protection != null) {
            api.removeProtection(protection);
        }
    }

    /**
     * Creates a protection for the given block owned by the specified player.
     *
     * @param block     the block to protect (not null)
     * @param ownerUuid the UUID of the protection owner (not null)
     */
    @Override
    public void createProtection(@NotNull Block block, @NotNull UUID ownerUuid) {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(ownerUuid, "ownerUuid");
        BlockProtection protection = api.createProtection(block, ownerUuid, "private");
        api.saveProtection(protection);
    }

    @Override
    public void removeProtection(@NotNull Protection protection) {
        api.removeProtection(protection);
    }

    @Override
    public @NotNull CompletableFuture<List<BlockProtection>> blockProtectionsIn(@NotNull World world, @NotNull BoundingBox boundingBox) {
        return this.regionLocks.in(world.getName(), boundingBox);
    }
}
