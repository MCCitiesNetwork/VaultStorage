package com.minecraftcitiesnetwork.vaultstorage.chestshop;

import com.minecraftcitiesnetwork.vaultstorage.capture.ContainerAttachments;
import com.minecraftcitiesnetwork.vaultstorage.capture.MarkedContainer;
import io.paradaux.treasury.api.ShopQueryApi;
import io.paradaux.treasury.api.market.ShopLocation;
import io.paradaux.treasury.api.market.ShopResult;
import io.paradaux.treasury.api.market.ShopSearchQuery;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** How the registry is read for a chunk: off the calling thread, and a failure is no shops. */
class TreasuryShopRegistryReadTest {

    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    private static final class FakeRegistry implements ShopQueryApi {

        private final @NotNull List<ShopResult> shops;
        private @Nullable RuntimeException failure;
        private int reads;

        private FakeRegistry(@NotNull List<ShopResult> shops) {
            this.shops = shops;
        }

        @Override
        public List<ShopResult> shopsInChunk(String world, int chunkX, int chunkZ) {
            this.reads++;
            if (this.failure != null) {
                throw this.failure;
            }
            return this.shops;
        }

        @Override
        public List<ShopResult> searchShops(ShopSearchQuery query) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ShopLocation> activeShopLocations(String world) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> matchingItemKeys(String text, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean previewVisible(UUID player, boolean fallback) {
            throw new UnsupportedOperationException();
        }
    }

    /** A chunk read asks no block for its signs, and these tests have no block to give. */
    private static @NotNull ContainerAttachments neverAsked() {
        return (ContainerAttachments) Proxy.newProxyInstance(ContainerAttachments.class.getClassLoader(),
                new Class<?>[] {ContainerAttachments.class}, (proxy, method, arguments) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private final Queue<Runnable> database = new ArrayDeque<>();

    private TreasuryShopOwners over(@NotNull FakeRegistry registry) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return new TreasuryShopOwners(registry, neverAsked(), this.database::add, logger);
    }

    private void runDatabaseTasks() {
        for (Runnable task = this.database.poll(); task != null; task = this.database.poll()) {
            task.run();
        }
    }

    private static ShopResult aliceShop() {
        return new ShopResult("world", null, 10, 65, -3, false, 7, "PERSONAL", null, ALICE, null,
                "DIAMOND", "Diamond", "Diamond", false, null, new BigDecimal("5.00"), null, 1, 3, 100, true, true);
    }

    @Test
    void theRegistryIsReadOnTheDatabaseExecutorAndNotByTheCaller() {
        FakeRegistry registry = new FakeRegistry(List.of(aliceShop()));

        CompletableFuture<List<MarkedContainer>> marked = over(registry).ownedIn("world", 0, -1);

        Assertions.assertEquals(0, registry.reads);
        Assertions.assertFalse(marked.isDone());
        runDatabaseTasks();
        Assertions.assertEquals(List.of(new MarkedContainer(10, 65, -3, ALICE)), marked.join());
    }

    @Test
    void aReadThatFailsAnswersWithNoShops() {
        FakeRegistry registry = new FakeRegistry(List.of(aliceShop()));
        registry.failure = new IllegalStateException("Treasury's database is down");

        CompletableFuture<List<MarkedContainer>> marked = over(registry).ownedIn("world", 0, -1);
        runDatabaseTasks();

        Assertions.assertEquals(List.of(), marked.join());
    }
}
