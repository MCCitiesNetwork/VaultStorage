package com.minecraftcitiesnetwork.vaultstorage.region;

import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;

/**
 * Bounding boxes of WorldGuard regions. A region's maximum point is a block that belongs to it,
 * so its box ends one past that block: {@link BoundingBox#contains} leaves the far side out.
 */
public final class RegionGeometry {

    private RegionGeometry() {
    }

    /** The box around every block from the lowest to the highest, both included. */
    public static @NotNull BoundingBox aroundBlocks(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return new BoundingBox(minX, minY, minZ, maxX + 1.0, maxY + 1.0, maxZ + 1.0);
    }

    /**
     * True if {@code inner} lies inside {@code outer} and is not the same box. Two regions with
     * the same bounds are neither nested in the other.
     */
    public static boolean nestedInside(@NotNull BoundingBox outer, @NotNull BoundingBox inner) {
        return outer.getMinX() <= inner.getMinX() && outer.getMaxX() >= inner.getMaxX()
                && outer.getMinY() <= inner.getMinY() && outer.getMaxY() >= inner.getMaxY()
                && outer.getMinZ() <= inner.getMinZ() && outer.getMaxZ() >= inner.getMaxZ()
                && !outer.equals(inner);
    }
}
