package com.minecraftcitiesnetwork.vaultstorage.scan;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.popcraft.bolt.protection.BlockProtection;

/** What a scan does with the answer to its read of Bolt's locks. */
class VaultRegionScannerTest {

    private final List<LogRecord> logged = new ArrayList<>();
    private final Logger logger = Logger.getAnonymousLogger();
    private final AtomicInteger scans = new AtomicInteger();
    private final AtomicInteger givenUp = new AtomicInteger();

    VaultRegionScannerTest() {
        this.logger.setUseParentHandlers(false);
        this.logger.addHandler(new Handler() {
            @Override
            public void publish(@NotNull LogRecord record) {
                VaultRegionScannerTest.this.logged.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    private void answer(@Nullable Throwable failure, @Nullable RuntimeException fromTheScan) {
        VaultRegionScanner.onLocks(failure == null ? List.<BlockProtection>of() : null, failure, "plot", this.logger,
                locks -> {
                    this.scans.incrementAndGet();
                    if (fromTheScan != null) {
                        throw fromTheScan;
                    }
                }, this.givenUp::incrementAndGet);
    }

    @Test
    void locksThatWereReadAreScanned() {
        answer(null, null);

        Assertions.assertEquals(1, this.scans.get());
        Assertions.assertEquals(0, this.givenUp.get());
        Assertions.assertEquals(List.of(), this.logged);
    }

    @Test
    void aFailedReadGivesTheScanUpAndLogsIt() {
        IllegalStateException failure = new IllegalStateException("Bolt is gone");

        answer(failure, null);

        Assertions.assertEquals(0, this.scans.get());
        Assertions.assertEquals(1, this.givenUp.get());
        Assertions.assertEquals(Level.SEVERE, this.logged.getFirst().getLevel());
        Assertions.assertSame(failure, this.logged.getFirst().getThrown());
    }

    @Test
    void aScanThatThrowsIsStillGivenUp() {
        IllegalStateException failure = new IllegalStateException("WorldGuard is gone");

        answer(null, failure);

        Assertions.assertEquals(1, this.givenUp.get());
        Assertions.assertSame(failure, this.logged.getFirst().getThrown());
    }
}
