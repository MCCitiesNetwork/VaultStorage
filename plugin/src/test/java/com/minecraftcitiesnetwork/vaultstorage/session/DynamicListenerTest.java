package com.minecraftcitiesnetwork.vaultstorage.session;

import org.bukkit.event.Listener;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DynamicListenerTest {

    private final Listener first = new Listener() { };
    private final Listener second = new Listener() { };
    private final DynamicListener dynamic = new DynamicListener(listener -> { });

    @Test
    void aListenerRunsOnceItIsStarted() {
        this.dynamic.setListener(this.first);
        Assertions.assertFalse(this.dynamic.runs(this.first));

        this.dynamic.start();

        Assertions.assertTrue(this.dynamic.runs(this.first));
    }

    @Test
    void aListenerThatWasReplacedNoLongerRuns() {
        this.dynamic.setListener(this.first);
        this.dynamic.start();

        this.dynamic.setListener(this.second);
        this.dynamic.start();

        Assertions.assertFalse(this.dynamic.runs(this.first));
        Assertions.assertTrue(this.dynamic.runs(this.second));
    }

    @Test
    void aStoppedOrClosedListenerDoesNotRun() {
        this.dynamic.setListener(this.first);
        this.dynamic.start();
        this.dynamic.stop();
        Assertions.assertFalse(this.dynamic.runs(this.first));

        this.dynamic.start();
        this.dynamic.close();
        Assertions.assertFalse(this.dynamic.runs(this.first));
    }
}
