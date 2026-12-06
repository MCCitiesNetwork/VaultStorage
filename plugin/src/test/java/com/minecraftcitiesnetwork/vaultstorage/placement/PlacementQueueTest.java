package com.minecraftcitiesnetwork.vaultstorage.placement;

import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultFilter;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultPage;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultSummary;
import com.minecraftcitiesnetwork.vaultstorage.placement.PlacementQueue.Next;
import com.minecraftcitiesnetwork.vaultstorage.placement.PlacementQueue.Step;
import com.minecraftcitiesnetwork.vaultstorage.placement.VaultPlacementService.Result;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class PlacementQueueTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final Result PLACED = new Result(true, MessageKeys.PLACEMENT_VAULT_PLACED);

    /** One owner's vaults in list order, as the database pages them. Records every filter asked for. */
    private static final class FakeSource implements PlacementQueue.Source {
        final List<VaultSummary> vaults = new ArrayList<>();
        final List<VaultFilter> asked = new ArrayList<>();

        @Override
        public @NotNull VaultPage page(@NotNull VaultFilter filter, int offset, int limit) {
            this.asked.add(filter);
            int from = Math.min(offset, this.vaults.size());
            int to = Math.min(from + limit, this.vaults.size());
            return new VaultPage(List.copyOf(this.vaults.subList(from, to)), this.vaults.size());
        }
    }

    private final FakeSource source = new FakeSource();

    private VaultSummary vault(int number) {
        VaultSummary vault = new VaultSummary(new UUID(0, number), OWNER, new UUID(1, 1), number, 64, 0, "CHEST",
                Instant.EPOCH.plusSeconds(number), 1);
        this.source.vaults.add(vault);
        return vault;
    }

    /** What a placement that worked does to the database. */
    private void placed(VaultSummary vault) {
        this.source.vaults.remove(vault);
    }

    @Test
    void theFirstReadIsTheVaultAtTheStartWithHowManyAreStored() {
        vault(1);
        VaultSummary second = vault(2);
        vault(3);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 1);

        Assertions.assertEquals(new Next(second, 3), queue.nextRead().get());
    }

    @Test
    void onlyTheOwnersVaultsAreAskedFor() {
        vault(1);

        new PlacementQueue(this.source, OWNER, 0).nextRead().get();

        Assertions.assertEquals(List.of(new VaultFilter(OWNER, null)), this.source.asked);
    }

    @Test
    void afterAPlacementTheNextVaultIsAtTheSamePosition() {
        VaultSummary first = vault(1);
        VaultSummary second = vault(2);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);
        queue.nextRead().get();

        placed(first);

        Assertions.assertEquals(Step.NEXT, queue.after(PLACED));
        Assertions.assertEquals(new Next(second, 1), queue.nextRead().get());
    }

    @Test
    void aVaultThatNoLongerExistsIsReplacedByTheOneNowAtItsPosition() {
        VaultSummary first = vault(1);
        VaultSummary second = vault(2);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);
        queue.nextRead().get();

        placed(first);

        Assertions.assertEquals(Step.NEXT, queue.after(new Result(false, MessageKeys.INVENTORY_NOT_FOUND)));
        Assertions.assertEquals(new Next(second, 1), queue.nextRead().get());
    }

    @Test
    void aVaultInUseIsSkipped() {
        vault(1);
        VaultSummary second = vault(2);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);
        queue.nextRead().get();

        Assertions.assertEquals(Step.SKIPPED, queue.after(new Result(false, MessageKeys.INVENTORY_IN_USE)));
        Assertions.assertEquals(new Next(second, 2), queue.nextRead().get());
    }

    @Test
    void aRefusedSpotKeepsTheSameVault() {
        VaultSummary first = vault(1);
        vault(2);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);
        queue.nextRead().get();

        Assertions.assertEquals(Step.SAME, queue.after(new Result(false, MessageKeys.PLACEMENT_TARGET_NOT_EMPTY)));
        Assertions.assertEquals(new Next(first, 2), queue.nextRead().get());
    }

    @Test
    void aFailedPlacementKeepsTheSameVault() {
        VaultSummary first = vault(1);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);
        queue.nextRead().get();

        Assertions.assertEquals(Step.SAME, queue.after(new Result(false, MessageKeys.PLACEMENT_FAILED)));
        Assertions.assertEquals(new Next(first, 1), queue.nextRead().get());
    }

    @Test
    void pastTheLastVaultThereIsNoneAndTheSkippedOnesAreStillCounted() {
        vault(1);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);
        queue.nextRead().get();
        queue.after(new Result(false, MessageKeys.INVENTORY_IN_USE));

        Assertions.assertEquals(new Next(null, 1), queue.nextRead().get());
    }

    @Test
    void anEmptiedListHasNoneAndNothingStored() {
        VaultSummary only = vault(1);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);
        queue.nextRead().get();
        placed(only);
        queue.after(PLACED);

        Assertions.assertEquals(new Next(null, 0), queue.nextRead().get());
    }

    @Test
    void aListThatShrankBelowThePositionHasNone() {
        VaultSummary first = vault(1);
        vault(2);
        vault(3);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 2);

        placed(first);

        Assertions.assertEquals(new Next(null, 2), queue.nextRead().get());
    }

    @Test
    void aReadTakenBeforeASkipStillReadsTheOldPosition() {
        VaultSummary first = vault(1);
        vault(2);
        PlacementQueue queue = new PlacementQueue(this.source, OWNER, 0);

        var read = queue.nextRead();
        queue.after(new Result(false, MessageKeys.INVENTORY_IN_USE));

        Assertions.assertEquals(new Next(first, 2), read.get());
    }

    @Test
    void aStartBelowZeroIsTheFirstVault() {
        VaultSummary first = vault(1);

        Assertions.assertEquals(new Next(first, 1), new PlacementQueue(this.source, OWNER, -3).nextRead().get());
    }
}
