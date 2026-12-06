package com.minecraftcitiesnetwork.vaultstorage.placement;

import com.minecraftcitiesnetwork.vaultstorage.VaultStoragePlugin;
import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultSummary;
import com.minecraftcitiesnetwork.vaultstorage.menu.VaultLabel;
import java.util.Map;
import net.kyori.adventure.text.Component;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;

/**
 * The action bar a player sees in Place-all mode: which vault is next, how many are stored, and
 * whether the block they look at is somewhere they may place. It draws from what the session
 * holds and never reads the database.
 */
public final class PlacementActionBar {

    private static final long PERIOD_TICKS = 5L;
    private static final int REACH = 6;

    private final @NotNull VaultStoragePlugin plugin;
    private final @NotNull Player actor;
    private final @NotNull PlacementSession placing;

    PlacementActionBar(@NotNull VaultStoragePlugin plugin, @NotNull Player actor, @NotNull PlacementSession placing) {
        this.plugin = plugin;
        this.actor = actor;
        this.placing = placing;
    }

    /** Shows the bar until the task is cancelled or the player leaves. */
    @NotNull BukkitTask start() {
        return new BukkitRunnable() {
            @Override
            public void run() {
                if (!actor.isOnline()) {
                    cancel();
                    return;
                }
                actor.sendActionBar(render());
            }
        }.runTaskTimer(this.plugin, 0L, PERIOD_TICKS);
    }

    private @NotNull Component render() {
        VaultSummary next = placing.ready();
        if (next == null) {
            return plugin.text().of(MessageKeys.PLACEMENT_ALL_ACTION_BAR_BUSY);
        }
        Map<String, String> placeholders = Map.of(
                "material", VaultLabel.materialName(next.material()),
                "x", String.valueOf(next.x()),
                "y", String.valueOf(next.y()),
                "z", String.valueOf(next.z()),
                "stored", String.valueOf(placing.stored()));
        Block target = actor.getTargetBlockExact(REACH);
        if (target == null) {
            return plugin.text().of(MessageKeys.PLACEMENT_ALL_ACTION_BAR_IDLE, placeholders);
        }
        boolean allowed = placing.decide(target.getLocation()) == PlacementRules.Decision.ALLOWED;
        return plugin.text().of(allowed
                ? MessageKeys.PLACEMENT_ALL_ACTION_BAR_PLACEABLE : MessageKeys.PLACEMENT_ALL_ACTION_BAR_NOT_PLACEABLE,
                placeholders);
    }
}
