package com.minecraftcitiesnetwork.vaultstorage.capture;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The counting of holds. A ticket itself needs a server. */
class ChunkHoldsTest {

    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID NETHER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");

    // The count never touches the plugin, and no test here has one.
    private final ChunkHolds holds = new ChunkHolds(noPlugin());
    private final List<String> tickets = new ArrayList<>();

    private static @NotNull Plugin noPlugin() {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(),
                new Class<?>[] {Plugin.class}, (proxy, method, arguments) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private @NotNull Runnable hold(@NotNull UUID world, long chunk, @NotNull String name) {
        return this.holds.hold(world, chunk, () -> this.tickets.add("take " + name),
                () -> this.tickets.add("drop " + name));
    }

    @Test
    void theTicketGoesWithTheLastOfTwoHolders() {
        Runnable first = hold(WORLD, 1L, "chunk");
        Runnable second = hold(WORLD, 1L, "chunk");
        Assertions.assertEquals(List.of("take chunk"), this.tickets);

        first.run();
        Assertions.assertEquals(List.of("take chunk"), this.tickets);

        second.run();
        Assertions.assertEquals(List.of("take chunk", "drop chunk"), this.tickets);
    }

    @Test
    void aChunkHeldAgainAfterItWasLetGoGetsANewTicket() {
        hold(WORLD, 1L, "chunk").run();
        hold(WORLD, 1L, "chunk");

        Assertions.assertEquals(List.of("take chunk", "drop chunk", "take chunk"), this.tickets);
    }

    @Test
    void chunksAndWorldsAreCountedApart() {
        Runnable here = hold(WORLD, 1L, "here");
        hold(WORLD, 2L, "next");
        hold(NETHER, 1L, "nether");

        here.run();

        Assertions.assertEquals(List.of("take here", "take next", "take nether", "drop here"), this.tickets);
    }
}
