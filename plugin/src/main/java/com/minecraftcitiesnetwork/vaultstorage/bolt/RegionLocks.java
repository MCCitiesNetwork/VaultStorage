package com.minecraftcitiesnetwork.vaultstorage.bolt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.Protection;

/**
 * The block locks inside a box.
 *
 * <p>Bolt keeps no index by place: {@code BoltAPI.findProtections} reads every lock on the
 * server, on the thread that asks, which froze the main thread for a quarter of a second on a
 * server with many locks. Here that read runs on a worker and only the few locks it finds are
 * looked at on the main thread.
 */
final class RegionLocks {

    private final @NotNull Supplier<Collection<Protection>> everyLock;
    private final @NotNull Executor worker;
    private final @NotNull Executor mainThread;

    /**
     * @param everyLock  every lock Bolt holds; called on the worker
     * @param worker     where every lock is read
     * @param mainThread where the answer is given
     */
    RegionLocks(@NotNull Supplier<Collection<Protection>> everyLock, @NotNull Executor worker,
                @NotNull Executor mainThread) {
        this.everyLock = everyLock;
        this.worker = worker;
        this.mainThread = mainThread;
    }

    /** The block locks of the world inside the box, answered on the main thread. */
    @NotNull CompletableFuture<List<BlockProtection>> in(@NotNull String worldName, @NotNull BoundingBox box) {
        BoundingBox asked = box.clone();
        CompletableFuture<List<BlockProtection>> found;
        try {
            found = CompletableFuture.supplyAsync(() -> inside(this.everyLock.get(), worldName, asked), this.worker);
        } catch (RejectedExecutionException stopped) {
            return CompletableFuture.failedFuture(stopped);
        }
        // A failure is handed to the main thread as well, so whoever asked hears of it there.
        return found.handleAsync((locks, failure) -> {
            if (failure != null) {
                throw failure instanceof CompletionException wrapped ? wrapped : new CompletionException(failure);
            }
            // Bolt moves a lock on the main thread, when a piston pushes its block or one half
            // of a double chest is broken. Read there, what the worker found is where it says.
            // A lock moved into the box since the worker looked is missed. That window is a
            // moment long, and closing it would take reading every lock here.
            return inside(locks, worldName, asked);
        }, this.mainThread);
    }

    /** As Bolt decides it: a block is inside from the box's lowest corner up to, not including, its highest. */
    static @NotNull List<BlockProtection> inside(@NotNull Collection<? extends Protection> locks,
                                                 @NotNull String worldName, @NotNull BoundingBox box) {
        List<BlockProtection> inside = new ArrayList<>();
        for (Protection lock : locks) {
            if (lock instanceof BlockProtection block && worldName.equals(block.getWorld())
                    && box.contains(block.getX(), block.getY(), block.getZ())) {
                inside.add(block);
            }
        }
        return inside;
    }
}
