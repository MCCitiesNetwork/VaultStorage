package com.minecraftcitiesnetwork.vaultstorage.placement;

import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import com.minecraftcitiesnetwork.vaultstorage.database.Claim;
import com.minecraftcitiesnetwork.vaultstorage.database.ClaimResult;
import com.minecraftcitiesnetwork.vaultstorage.database.DeleteResult;
import com.minecraftcitiesnetwork.vaultstorage.database.StoredVault;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Places a vault back into the world.
 *
 * <ol>
 *   <li>Database: claim the vault. Of two actors, exactly one gets it.</li>
 *   <li>Main thread: place the block, fill it, protect it.</li>
 *   <li>Database: delete the vault if the block went in, or release the claim if it did not.</li>
 * </ol>
 *
 * <p>The vault is never deleted before its block exists, and a claimed vault cannot be placed a
 * second time, so a failure at any step leaves the items in at least one place and never two.
 */
public final class VaultPlacementService {

    private final @NotNull PlacementStore store;
    private final @NotNull PlacementWorld world;
    private final @NotNull Executor database;
    private final @NotNull Executor mainThread;
    private final @NotNull Logger logger;

    public VaultPlacementService(@NotNull PlacementStore store, @NotNull PlacementWorld world,
                                 @NotNull Executor database, @NotNull Executor mainThread, @NotNull Logger logger) {
        this.store = store;
        this.world = world;
        this.database = database;
        this.mainThread = mainThread;
        this.logger = logger;
    }

    /** {@code messageKey} names the line in messages.yml that tells the player what happened. */
    public record Result(boolean success, @NotNull String messageKey) {}

    /**
     * Places the vault at the target. The callback runs on the main thread.
     *
     * @param vaultUuid vault id
     * @param owner     whose vault the actor was shown, or null when any owner's will do. A vault
     *                  transferred meanwhile is answered as one that is gone.
     * @param targetLoc location to place (must be in a loaded world)
     * @param callback result consumer (main thread), may be null
     */
    public void placeFromDatabaseRelativeAsync(@NotNull UUID vaultUuid, @Nullable UUID owner,
                                               @NotNull Location targetLoc,
                                               @Nullable Consumer<Result> callback) {
        Consumer<Result> reply = callback == null ? result -> { } : callback;

        CompletableFuture.supplyAsync(() -> this.store.claim(vaultUuid), this.database)
                .thenComposeAsync(claim -> switch (claim) {
                    case ClaimResult.NoSuchVault missing ->
                            CompletableFuture.completedFuture(new Result(false, MessageKeys.INVENTORY_NOT_FOUND));
                    case ClaimResult.AlreadyClaimed held ->
                            CompletableFuture.completedFuture(new Result(false, MessageKeys.INVENTORY_IN_USE));
                    // Asked of the claimed vault: a claim keeps it from being transferred.
                    case ClaimResult.Claimed claimed when owner != null
                            && !owner.equals(claimed.vault().vault().ownerUuid()) ->
                            release(claimed.claim(), new Result(false, MessageKeys.INVENTORY_NOT_FOUND));
                    case ClaimResult.Claimed claimed -> placeClaimed(claimed.vault(), claimed.claim(), targetLoc);
                }, this.mainThread)
                .exceptionally(failure -> {
                    this.logger.log(Level.SEVERE, "Placing vault " + vaultUuid + " failed.", failure);
                    return new Result(false, MessageKeys.PLACEMENT_FAILED);
                })
                .thenAcceptAsync(reply, this.mainThread);
    }

    /** Main thread. The vault is claimed; it is deleted or released before this future completes. */
    private @NotNull CompletableFuture<Result> placeClaimed(@NotNull StoredVault stored, @NotNull Claim claim,
                                                            @NotNull Location targetLoc) {
        UUID vaultUuid = stored.vault().uuid();
        Result placed;
        try {
            placed = this.world.place(stored, targetLoc);
        } catch (RuntimeException ex) {
            this.logger.log(Level.SEVERE, "Placing vault " + vaultUuid + " failed; it stays in storage.", ex);
            placed = new Result(false, MessageKeys.PLACEMENT_FAILED);
        }
        if (!placed.success()) {
            return release(claim, placed);
        }
        try {
            this.world.protect(targetLoc, stored.vault().ownerUuid());
        } catch (RuntimeException ex) {
            this.logger.log(Level.WARNING, "Vault " + vaultUuid
                    + " was placed but could not be locked for its owner.", ex);
        }
        Result done = placed;
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (!(this.store.delete(claim) instanceof DeleteResult.Deleted)) {
                    // The claim was lost while the block was being placed: every claim is
                    // released when a server starts on this database.
                    this.logger.log(Level.SEVERE, "Vault " + vaultUuid + " was placed at " + describe(targetLoc)
                            + " but was no longer this placement's to delete. If it is still listed, delete it"
                            + " by hand.");
                }
            } catch (RuntimeException ex) {
                // The block is in the world. The vault stays claimed, so it cannot be placed again.
                this.logger.log(Level.SEVERE, "Vault " + vaultUuid + " was placed at " + describe(targetLoc)
                        + " but could not be deleted. Delete it by hand.", ex);
            }
            return done;
        }, this.database);
    }

    /** Gives the vault back, then answers with the refusal. */
    private @NotNull CompletableFuture<Result> release(@NotNull Claim claim, @NotNull Result refused) {
        return CompletableFuture.supplyAsync(() -> {
            this.store.release(claim);
            return refused;
        }, this.database);
    }

    private static @NotNull String describe(@NotNull Location location) {
        String world = location.getWorld() == null ? "an unloaded world" : location.getWorld().getName();
        return world + " " + location.getBlockX() + "," + location.getBlockY() + "," + location.getBlockZ();
    }
}
