package com.minecraftcitiesnetwork.vaultstorage.realty;

import com.minecraftcitiesnetwork.vaultstorage.region.RegionGeometry;
import java.util.List;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** Which chunks a sweep visits for a region. */
class SweptChunksTest {

    private static List<List<Integer>> chunks(int minX, int minZ, int maxX, int maxZ) {
        return AutoVaultService.chunksOf(RegionGeometry.aroundBlocks(minX, 0, minZ, maxX, 10, maxZ)).stream()
                .map(chunk -> List.of(chunk[0], chunk[1])).toList();
    }

    @Test
    void aRegionEndingOnAChunksLastBlockDoesNotReachTheNextChunk() {
        Assertions.assertEquals(List.of(List.of(0, 0)), chunks(0, 0, 15, 15));
        Assertions.assertEquals(List.of(List.of(-1, -1)), chunks(-16, -16, -1, -1));
    }

    @Test
    void aRegionEndingOnAChunksFirstBlockReachesThatChunk() {
        Assertions.assertEquals(List.of(List.of(0, 0), List.of(0, 1), List.of(1, 0), List.of(1, 1)),
                chunks(0, 0, 16, 16));
    }
}
