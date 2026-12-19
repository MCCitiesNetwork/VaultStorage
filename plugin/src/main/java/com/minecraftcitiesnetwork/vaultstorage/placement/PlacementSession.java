package com.minecraftcitiesnetwork.vaultstorage.placement;

import com.minecraftcitiesnetwork.vaultstorage.VaultStoragePlugin;
import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultSummary;
import com.minecraftcitiesnetwork.vaultstorage.permission.Permissions;
import com.minecraftcitiesnetwork.vaultstorage.session.VaultSessionManager;
import com.minecraftcitiesnetwork.vaultstorage.session.VaultSessionManager.Mode;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One player's Place-all mode: each right-click places the next vault of a {@link PlacementQueue},
 * a left-click ends the mode. No dialog opens while it lasts, because a dialog would be in the
 * way of the next click; {@link PlacementActionBar} says what is going on.
 */
public final class PlacementSession implements Listener {

    /** A left-click this soon after a right-click is another plugin's echo of the right-click, not a stop. */
    private static final long CANCEL_COOLDOWN_MILLIS = 100L;

    private final @NotNull VaultStoragePlugin plugin;
    private final @NotNull Player actor;
    private final VaultSessionManager.@NotNull Session session;
    private final @NotNull UUID owner;
    private final @NotNull PlacementQueue queue;

    // Only the main thread touches the fields below.
    /** The vault the next right-click places. Null until the first read is in. */
    private @Nullable VaultSummary next;
    /** How many vaults the owner had stored at the last read. */
    private int stored;
    /** True while the queue is being read or a placement is under way, so that one vault is not placed twice. */
    private boolean busy;
    private long cancelCooldownUntil;

    private PlacementSession(@NotNull VaultStoragePlugin plugin, @NotNull Player actor,
                             VaultSessionManager.@NotNull Session session, @NotNull UUID owner,
                             @NotNull PlacementQueue queue) {
        this.plugin = plugin;
        this.actor = actor;
        this.session = session;
        this.owner = owner;
        this.queue = queue;
    }

    /**
     * Puts the player in the mode. Main thread.
     *
     * @param owner whose vaults are placed
     * @param start the position in the owner's list to begin at, zero-based
     */
    public static void start(@NotNull VaultStoragePlugin plugin, @NotNull Player actor, @NotNull UUID owner, int start) {
        if (!actor.hasPermission(Permissions.ACTION_PLACE)) {
            actor.sendMessage(plugin.text().of(MessageKeys.PLACEMENT_NO_PERMISSION));
            return;
        }
        VaultSessionManager.Session session = plugin.sessionManager().getOrCreate(actor.getUniqueId());
        session.switchTo(Mode.PLACEMENT);
        PlacementSession placing = new PlacementSession(plugin, actor, session, owner,
                new PlacementQueue(plugin.repository()::page, owner, start));
        session.dynamicListener().setListener(placing);
        session.setActionBarTask(new PlacementActionBar(plugin, actor, placing).start());
        session.dynamicListener().start();

        actor.closeDialog();
        actor.sendMessage(plugin.text().of(MessageKeys.PLACEMENT_ALL_STARTED));
        placing.readNext();
    }

    /** The vault a right-click would place now, or null while the mode is working. */
    @Nullable VaultSummary ready() {
        return this.busy ? null : this.next;
    }

    int stored() {
        return this.stored;
    }

    /** The place permission, and somewhere the player may place: any grant, or the override. */
    PlacementRules.@NotNull Decision decide(@NotNull Location target) {
        return PlacementRules.decide(actor.hasPermission(Permissions.ACTION_PLACE),
                actor.hasPermission(Permissions.BYPASS_REGION),
                () -> plugin.integrations().mayPlace(actor.getUniqueId(), target));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onInteract(@NotNull PlayerInteractEvent event) {
        if (!event.getPlayer().getUniqueId().equals(actor.getUniqueId())) return;
        if (session.mode() != Mode.PLACEMENT) return;

        Action action = event.getAction();
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            // The same click a second time. Refused, or what is in that hand would be put down
            // where the vault is about to go.
            if (action == Action.RIGHT_CLICK_BLOCK) event.setCancelled(true);
            return;
        }
        if (action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK) {
            event.setCancelled(true);
            if (System.currentTimeMillis() >= cancelCooldownUntil) {
                stop();
            }
            return;
        }
        if (action != Action.RIGHT_CLICK_BLOCK) return;
        event.setCancelled(true);
        // For a click that is refused or ignored too: its echo must not end the mode either.
        cancelCooldownUntil = System.currentTimeMillis() + CANCEL_COOLDOWN_MILLIS;
        Block clicked = event.getClickedBlock();
        VaultSummary vault = ready();
        if (clicked == null || vault == null) return;

        Location target = clicked.getRelative(event.getBlockFace()).getLocation();
        switch (decide(target)) {
            case NO_PERMISSION -> {
                actor.sendMessage(plugin.text().of(MessageKeys.PLACEMENT_NO_PERMISSION));
                end();
            }
            case NOT_HERE -> actor.sendMessage(plugin.text().of(MessageKeys.PLACEMENT_NOT_ALLOWED));
            case ALLOWED -> {
                busy = true;
                // The reply comes on the main thread.
                plugin.placementService().placeFromDatabaseRelativeAsync(vault.uuid(), owner, target,
                        result -> placed(result, target));
            }
        }
    }

    /** Main thread. Ends a right-click, however its placement went. */
    private void placed(VaultPlacementService.@NotNull Result result, @NotNull Location target) {
        if (!actor.isOnline()) {
            return;
        }
        if (result.success()) {
            new PlayerPlaceVaultEvent(actor, target).callEvent();
        }
        if (!active()) {
            // They stopped the mode while the vault was being placed. They still hear if it was not.
            if (!result.success()) {
                actor.sendMessage(plugin.text().of(result.messageKey()));
            }
            return;
        }
        switch (queue.after(result)) {
            // A placement that worked shows on the action bar: a chat line each would bury the rest.
            case NEXT -> readNext();
            case SKIPPED -> {
                actor.sendMessage(plugin.text().of(MessageKeys.PLACEMENT_ALL_SKIPPED_IN_USE));
                readNext();
            }
            case SAME -> {
                actor.sendMessage(plugin.text().of(result.messageKey()));
                busy = false;
            }
        }
    }

    /** Main thread. Finds the vault the next click places, or ends the mode at the end of the list. */
    private void readNext() {
        busy = true;
        CompletableFuture.supplyAsync(queue.nextRead(), plugin.databaseExecutor())
                .whenCompleteAsync((read, failure) -> {
                    if (!active()) {
                        return;
                    }
                    if (failure != null) {
                        plugin.getLogger().log(Level.SEVERE, "Could not read the next vault to place for "
                                + actor.getName() + ".", failure);
                        // Not "could not be placed": the vault before this one may just have been.
                        actor.sendMessage(plugin.text().of(MessageKeys.LIST_LOAD_FAILED));
                        end();
                        return;
                    }
                    stored = read.stored();
                    next = read.vault();
                    if (next == null) {
                        actor.sendMessage(stored == 0
                                ? plugin.text().of(MessageKeys.PLACEMENT_NONE_LEFT)
                                : plugin.text().of(MessageKeys.PLACEMENT_ALL_FINISHED, storedPlaceholder(stored)));
                        end();
                        return;
                    }
                    busy = false;
                }, plugin.mainThread());
    }

    /** Whether this is still the player's mode: they are here and nothing has replaced or ended it. */
    private boolean active() {
        return actor.isOnline() && session.mode() == Mode.PLACEMENT && session.dynamicListener().runs(this);
    }

    /** Ends the mode and says how many vaults are still stored, counted again: a placement may just have ended. */
    private void stop() {
        end();
        int lastKnown = stored;
        CompletableFuture.supplyAsync(queue.nextRead(), plugin.databaseExecutor())
                .handle((read, failure) -> {
                    if (failure != null) {
                        plugin.getLogger().log(Level.WARNING, "Could not count the vaults still stored.", failure);
                        return lastKnown;
                    }
                    return read.stored();
                })
                .thenAcceptAsync(count -> {
                    if (actor.isOnline()) {
                        actor.sendMessage(plugin.text().of(MessageKeys.PLACEMENT_ALL_STOPPED, storedPlaceholder(count)));
                    }
                }, plugin.mainThread());
    }

    /** Stops the listener and the action bar. */
    private void end() {
        session.switchTo(Mode.NONE);
    }

    private static @NotNull Map<String, String> storedPlaceholder(int count) {
        return Map.of("stored", String.valueOf(count));
    }
}
