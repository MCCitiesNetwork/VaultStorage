package com.minecraftcitiesnetwork.vaultstorage.realty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** How a sweep ends: what is told, and whether it stays stored to run again. */
class SweepEndTest {

    private final List<String> done = new ArrayList<>();
    private final Logger logger = Logger.getAnonymousLogger();

    SweepEndTest() {
        this.logger.setLevel(Level.OFF);
    }

    @Test
    void aSweepThatRanIsToldAndForgotten() {
        AutoVaultService.sweepEnded(null, "plot", this.logger, () -> this.done.add("told"),
                () -> this.done.add("forgotten"));

        Assertions.assertEquals(List.of("told", "forgotten"), this.done);
    }

    @Test
    void aSweepThatFailedStaysStoredAndStillTellsWhatItVaulted() {
        AutoVaultService.sweepEnded(new CompletionException(new IllegalStateException("Bolt is gone")), "plot",
                this.logger, () -> this.done.add("told"), () -> this.done.add("forgotten"));

        Assertions.assertEquals(List.of("told"), this.done);
    }
}
