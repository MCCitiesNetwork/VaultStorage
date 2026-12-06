package com.minecraftcitiesnetwork.vaultstorage.placement;

import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultFilter;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultPage;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultSummary;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Which of one owner's vaults is placed next, when a player places them one after another.
 *
 * <p>The queue is a position in the owner's list, in the list's order. A placed vault leaves
 * the list, so the next one is then at the same position; only a vault that cannot be had moves
 * the position on. Names no Bukkit type.
 */
public final class PlacementQueue {

    /** The owner's list, a page at a time. It blocks: the database thread. */
    public interface Source {
        @NotNull VaultPage page(@NotNull VaultFilter filter, int offset, int limit);
    }

    /**
     * @param vault  the vault to place next, or null at the end of the list
     * @param stored how many vaults the owner still has stored, this one included
     */
    public record Next(@Nullable VaultSummary vault, int stored) {
    }

    /** What a placement's outcome means for the queue. */
    public enum Step {
        /** The vault is gone from the list: read the one now at its position. */
        NEXT,
        /** Someone else has the vault: the queue has moved past it. */
        SKIPPED,
        /** The vault is still next: the player tries again. */
        SAME
    }

    private final @NotNull Source source;
    private final @NotNull VaultFilter filter;
    /** Only the main thread touches this. */
    private int position;

    /** @param start the position in the owner's list to begin at, zero-based */
    public PlacementQueue(@NotNull Source source, @NotNull UUID owner, int start) {
        this.source = source;
        this.filter = new VaultFilter(owner, null);
        this.position = Math.max(0, start);
    }

    /** Main thread. What it returns reads the vault at the position as it is now, on the database thread. */
    public @NotNull Supplier<Next> nextRead() {
        int at = this.position;
        return () -> {
            VaultPage page = this.source.page(this.filter, at, 1);
            return new Next(page.vaults().isEmpty() ? null : page.vaults().getFirst(), page.total());
        };
    }

    /** Main thread. Moves the queue on as the outcome of placing its vault requires. */
    public @NotNull Step after(VaultPlacementService.@NotNull Result result) {
        if (result.success() || MessageKeys.INVENTORY_NOT_FOUND.equals(result.messageKey())) {
            return Step.NEXT;
        }
        if (MessageKeys.INVENTORY_IN_USE.equals(result.messageKey())) {
            this.position++;
            return Step.SKIPPED;
        }
        return Step.SAME;
    }
}
