package com.minecraftcitiesnetwork.vaultstorage.region;

import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class RegionGeometryTest {

    private static final BoundingBox BOX = RegionGeometry.aroundBlocks(-5, 0, -5, 10, 20, 10);

    @Test
    void theLowestAndHighestBlocksAreInTheBox() {
        Assertions.assertTrue(BOX.contains(-5, 0, -5));
        Assertions.assertTrue(BOX.contains(10, 20, 10));
    }

    @Test
    void aBlockPastTheHighestOnAnyAxisIsNot() {
        Assertions.assertFalse(BOX.contains(11, 20, 10));
        Assertions.assertFalse(BOX.contains(10, 21, 10));
        Assertions.assertFalse(BOX.contains(10, 20, 11));
    }

    @Test
    void whatFillsTheHighestBlockIsInTheBox() {
        Assertions.assertTrue(BOX.contains(new BoundingBox(10, 20, 10, 11, 21, 11)));
    }

    @Test
    void aRegionSharingTheOthersHighestRowsIsNestedInIt() {
        BoundingBox corner = RegionGeometry.aroundBlocks(8, 15, 8, 10, 20, 10);

        Assertions.assertTrue(RegionGeometry.nestedInside(BOX, corner));
        Assertions.assertFalse(RegionGeometry.nestedInside(corner, BOX));
    }

    @Test
    void aRegionReachingOneBlockFurtherIsNotNested() {
        Assertions.assertFalse(RegionGeometry.nestedInside(BOX, RegionGeometry.aroundBlocks(8, 15, 8, 11, 20, 10)));
    }

    @Test
    void regionsWithTheSameBlocksAreNestedInNeither() {
        Assertions.assertFalse(RegionGeometry.nestedInside(BOX, RegionGeometry.aroundBlocks(-5, 0, -5, 10, 20, 10)));
    }
}
