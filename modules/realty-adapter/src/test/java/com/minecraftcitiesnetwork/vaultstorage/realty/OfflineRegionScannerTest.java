package com.minecraftcitiesnetwork.vaultstorage.realty;

import com.minecraftcitiesnetwork.vaultstorage.realty.OfflineRegionScanner.DisplacedContainer;
import com.minecraftcitiesnetwork.vaultstorage.region.VaultRegion;
import com.minecraftcitiesnetwork.vaultstorage.region.VaultRegionImp;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.popcraft.bolt.protection.BlockProtection;

class OfflineRegionScannerTest {

    private static final UUID BUYER = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID PREVIOUS = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final int MIN_HEIGHT = -64;
    private static final int MAX_HEIGHT = 320;

    private static final VaultRegion PLOT = new VaultRegionImp("plot", List.of(), List.of(),
            new BoundingBox(0, -64, 0, 20, 320, 20));

    /** Everything is in the plot: what is left to decide is the owner and the height. */
    private final SweepFilter filter = SweepFilter.forSweep(PLOT, BUYER, (x, y, z) -> List.of(PLOT));

    private static BlockProtection lock(UUID owner, int x, int y, int z) {
        return new BlockProtection(UUID.randomUUID(), owner, "private", 0L, 0L, new HashMap<>(), "world", x, y, z, "CHEST");
    }

    @Test
    void thePreviousOccupantsLockIsDisplacedAndTheBuyersIsNot() {
        List<DisplacedContainer> displaced = OfflineRegionScanner.displaced(
                List.of(lock(PREVIOUS, 4, 64, 5), lock(BUYER, 6, 64, 7)), MIN_HEIGHT, MAX_HEIGHT, this.filter);

        Assertions.assertEquals(List.of(new DisplacedContainer(4, 64, 5, PREVIOUS)), displaced);
    }

    @Test
    void aLockOutsideTheWorldsHeightIsLeftOut() {
        List<DisplacedContainer> displaced = OfflineRegionScanner.displaced(
                List.of(lock(PREVIOUS, 1, MIN_HEIGHT - 1, 1), lock(PREVIOUS, 2, MIN_HEIGHT, 2),
                        lock(PREVIOUS, 3, MAX_HEIGHT - 1, 3), lock(PREVIOUS, 4, MAX_HEIGHT, 4)),
                MIN_HEIGHT, MAX_HEIGHT, this.filter);

        Assertions.assertEquals(List.of(new DisplacedContainer(2, MIN_HEIGHT, 2, PREVIOUS),
                new DisplacedContainer(3, MAX_HEIGHT - 1, 3, PREVIOUS)), displaced);
    }
}
