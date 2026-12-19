package com.minecraftcitiesnetwork.vaultstorage.names;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class UniqueIdentifierResolverTest {

    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    /** Knows one player, and records what it was asked. */
    private static final class OnlyAlice implements NameSource {

        private final List<String> asked = new ArrayList<>();

        @Override
        public @NotNull CompletableFuture<Optional<String>> nameOf(@NotNull UUID player) {
            return CompletableFuture.completedFuture(Optional.empty());
        }

        @Override
        public @NotNull CompletableFuture<Optional<UUID>> uuidOf(@NotNull String name) {
            this.asked.add(name);
            return CompletableFuture.completedFuture(
                    "Alice".equals(name) ? Optional.of(ALICE) : Optional.empty());
        }
    }

    private final OnlyAlice names = new OnlyAlice();
    private final UniqueIdentifierResolver resolver = new UniqueIdentifierResolver(this.names);

    @Test
    void aTypedUuidIsTakenAsItIsWithoutALookup() {
        UUID typed = UUID.randomUUID();

        Assertions.assertEquals(typed, this.resolver.resolveUuid(typed.toString()).join());
        Assertions.assertEquals(List.of(), this.names.asked);
    }

    @Test
    void aNameIsLookedUp() {
        Assertions.assertEquals(ALICE, this.resolver.resolveUuid("Alice").join());
        Assertions.assertEquals(List.of("Alice"), this.names.asked);
    }

    @Test
    void aNameNobodyHasIsNull() {
        Assertions.assertNull(this.resolver.resolveUuid("Nobody").join());
    }

    @Test
    void noIdAndTheAllZeroIdAreNotUsable() {
        Assertions.assertFalse(UniqueIdentifierResolver.isValidUUID(null));
        Assertions.assertFalse(UniqueIdentifierResolver.isValidUUID(new UUID(0L, 0L)));
    }

    @Test
    void anIdWithEitherHalfSetIsUsable() {
        Assertions.assertTrue(UniqueIdentifierResolver.isValidUUID(new UUID(0L, 1L)));
        Assertions.assertTrue(UniqueIdentifierResolver.isValidUUID(new UUID(1L, 0L)));
    }
}
