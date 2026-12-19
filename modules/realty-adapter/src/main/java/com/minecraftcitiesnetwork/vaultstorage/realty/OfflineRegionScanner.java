package com.minecraftcitiesnetwork.vaultstorage.realty;

import org.jetbrains.annotations.NotNull;
import org.popcraft.bolt.protection.BlockProtection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * In-memory filter over a region's Bolt protections. Returns the locked blocks the {@link SweepFilter} says
 * should be vaulted, using only Bolt's stored coordinates/owner — no block reads or chunk loads. The caller
 * has the locks found off the main thread and loads chunks asynchronously when vaulting the results.
 */
public final class OfflineRegionScanner {

    private OfflineRegionScanner() {}

    /** A locked container flagged for vaulting: its coordinates and Bolt owner. */
    public record DisplacedContainer(int x, int y, int z, @NotNull UUID owner) {}

    /**
     * Filters the Bolt locks inside a region's bounding box to displaced containers. Main thread:
     * the filter asks WorldGuard.
     *
     * @param minHeight the world's lowest block
     * @param maxHeight one above the world's highest block
     */
    public static @NotNull List<DisplacedContainer> displaced(@NotNull Collection<BlockProtection> protections,
                                                              int minHeight, int maxHeight,
                                                              @NotNull SweepFilter filter) {
        List<DisplacedContainer> displaced = new ArrayList<>();
        for (BlockProtection bp : protections) {
            if (bp.getY() < minHeight || bp.getY() >= maxHeight) continue;
            UUID owner = bp.getOwner();
            if (!filter.shouldVault(owner, bp.getX(), bp.getY(), bp.getZ())) continue;
            displaced.add(new DisplacedContainer(bp.getX(), bp.getY(), bp.getZ(), owner));
        }
        return displaced;
    }
}
