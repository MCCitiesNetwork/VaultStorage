package com.minecraftcitiesnetwork.vaultstorage.placement;

import com.minecraftcitiesnetwork.vaultstorage.VaultStoragePlugin;
import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultSummary;
import com.minecraftcitiesnetwork.vaultstorage.menu.VaultLabel;
import java.util.Map;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The action bar a player sees in Place-all mode: which vault is next, how many are stored, and
 * whether a click on the block they look at would place it somewhere they may. It draws from what the session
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

    /** Where a right-click would place now: against the face looked at. Null when no block is in reach. */
    public static @Nullable Location spotLookedAt(@NotNull Player player) {
        RayTraceResult hit = player.rayTraceBlocks(REACH);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null) {
            return null;
        }
        return hit.getHitBlock().getRelative(hit.getHitBlockFace()).getLocation();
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
        Location target = spotLookedAt(actor);
        if (target == null) {
            return plugin.text().of(MessageKeys.PLACEMENT_ALL_ACTION_BAR_IDLE, placeholders);
        }
        boolean allowed = placing.decide(target) == PlacementRules.Decision.ALLOWED;
        return plugin.text().of(allowed
                ? MessageKeys.PLACEMENT_ALL_ACTION_BAR_PLACEABLE : MessageKeys.PLACEMENT_ALL_ACTION_BAR_NOT_PLACEABLE,
                placeholders);
    }
}
