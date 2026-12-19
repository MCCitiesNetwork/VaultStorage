package com.minecraftcitiesnetwork.vaultstorage.vault;

import com.minecraftcitiesnetwork.vaultstorage.database.ReplaceResult;
import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import com.minecraftcitiesnetwork.vaultstorage.VaultStoragePlugin;
import com.minecraftcitiesnetwork.vaultstorage.database.Claim;
import com.minecraftcitiesnetwork.vaultstorage.database.ClaimResult;
import com.minecraftcitiesnetwork.vaultstorage.database.FindResult;
import com.minecraftcitiesnetwork.vaultstorage.database.StoredVault;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultItem;
import com.minecraftcitiesnetwork.vaultstorage.database.VaultItemEntity;
import com.minecraftcitiesnetwork.vaultstorage.menu.LoadingMenu;
import com.minecraftcitiesnetwork.vaultstorage.menu.ParentMenu;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Shows a vault as an inventory, to view it, copy from it or edit it.
 *
 * <p>One listener serves every open vault; it recognises them by their {@link VaultView} holder.
 * Editing claims the vault for as long as it is open, so two people cannot edit it, or edit it
 * while it is being placed, and saves the whole contents in one transaction on close.
 */
public final class VaultInventoryService implements Listener {

    private final @NotNull VaultStoragePlugin plugin;

    public VaultInventoryService(@NotNull VaultStoragePlugin plugin) {
        this.plugin = plugin;
    }

    private static final int MAX_SIZE = 54;
    private static final int ROW = 9;

    /** Opens the vault for the player with no menu around it; see the other overload for {@code owner}. */
    public void openVirtualInventory(@NotNull Player player, @NotNull UUID vaultId, @Nullable UUID owner,
                                     @NotNull VaultAction action) {
        openVirtualInventory(player, vaultId, owner, action, null, null);
    }

    /**
     * Opens the vault for the player, if they may use the action. With a parent menu, a loading
     * menu is shown meanwhile. Main thread.
     * {@code reopenCallback} runs on the main thread after the inventory closes.
     *
     * @param owner whose vault the player was shown or may open, or null when any owner's will do.
     *              A vault transferred meanwhile is answered as one that is gone.
     */
    public void openVirtualInventory(@NotNull Player player, @NotNull UUID vaultId, @Nullable UUID owner,
                                     @NotNull VaultAction action,
                                     @Nullable ParentMenu parentMenu, @Nullable Runnable reopenCallback) {
        // Checked here, where every way of opening a vault ends up. A menu lists only the actions
        // a player may use, but its answer comes from the client and can name any of them.
        if (!player.hasPermission(action.permission())) {
            player.sendMessage(plugin.text().of(MessageKeys.COMMAND_OPEN_NO_PERMISSION));
            return;
        }
        Executor mainThread = plugin.mainThread();
        if (parentMenu != null) {
            Map<String, String> placeholders = Map.of("%player%", player.getName(), "%vault%", String.valueOf(vaultId));
            mainThread.execute(() -> new LoadingMenu(player, parentMenu, placeholders).open());
        }
        boolean editing = VaultViewRules.savesOnClose(action);
        // Set once this open holds the vault. Without it there is nothing of this open's to release.
        AtomicReference<Claim> claimed = new AtomicReference<>();
        CompletableFuture
                .supplyAsync(() -> load(plugin, vaultId, owner, editing, claimed), plugin.databaseExecutor())
                .thenCompose(loaded -> {
                    if (loaded.vault().isEmpty()) {
                        return CompletableFuture.completedFuture(Map.entry(loaded, ""));
                    }
                    UUID current = loaded.vault().get().vault().ownerUuid();
                    return plugin.names().nameOf(current).thenApply(name ->
                            Map.entry(loaded, name.filter(found -> !found.isBlank()).orElse(current.toString())));
                })
                .thenAcceptAsync(entry -> {
                    Loaded loaded = entry.getKey();
                    if (loaded.vault().isEmpty()) {
                        closeLoading(player, parentMenu);
                        player.sendMessage(plugin.text().of(loaded.refusal()));
                        return;
                    }
                    if (!player.isOnline()) {
                        releaseIfClaimed(plugin, claimed);
                        return;
                    }
                    if (!show(player, loaded.vault().get(), claimed.get(), entry.getValue(), action, reopenCallback)) {
                        // Another plugin cancelled the open, so no close will come to release it.
                        openFailed(player, parentMenu, claimed);
                    }
                }, mainThread)
                .exceptionally(failure -> {
                    plugin.getLogger().log(Level.SEVERE, "Could not open vault " + vaultId + ".", failure);
                    mainThread.execute(() -> openFailed(player, parentMenu, claimed));
                    return null;
                });
    }

    /** Main thread. Gives back what the open held, ends its loading dialog and tells the player. */
    private void openFailed(@NotNull Player player, @Nullable ParentMenu parentMenu,
                            @NotNull AtomicReference<Claim> claimed) {
        releaseIfClaimed(plugin, claimed);
        closeLoading(player, parentMenu);
        player.sendMessage(plugin.text().of(MessageKeys.INVENTORY_OPEN_FAILED));
    }

    /** Takes down the loading dialog this open put up, so a refusal is not hidden behind it. */
    private static void closeLoading(@NotNull Player player, @Nullable ParentMenu parentMenu) {
        if (parentMenu != null && player.isOnline()) {
            player.closeDialog();
        }
    }

    /** A loaded vault, or the messages.yml key of the reason there is none to show. */
    private record Loaded(@NotNull Optional<StoredVault> vault, @NotNull String refusal) {
    }

    private static @NotNull Loaded load(@NotNull VaultStoragePlugin plugin, @NotNull UUID vaultId, @Nullable UUID owner,
                                        boolean editing, @NotNull AtomicReference<Claim> claimed) {
        if (editing) {
            return switch (plugin.repository().claim(vaultId)) {
                // Asked of the claimed vault: a claim keeps it from being transferred.
                case ClaimResult.Claimed held when isSomeoneElses(held.vault(), owner) -> {
                    plugin.claimReleases().release(held.claim());
                    yield new Loaded(Optional.empty(), MessageKeys.INVENTORY_NOT_FOUND);
                }
                case ClaimResult.Claimed held -> {
                    claimed.set(held.claim());
                    yield new Loaded(Optional.of(held.vault()), "");
                }
                case ClaimResult.AlreadyClaimed inUse -> new Loaded(Optional.empty(), MessageKeys.INVENTORY_IN_USE);
                case ClaimResult.NoSuchVault missing -> new Loaded(Optional.empty(), MessageKeys.INVENTORY_NOT_FOUND);
            };
        }
        return switch (plugin.repository().find(vaultId)) {
            case FindResult.Found found when isSomeoneElses(found.vault(), owner) ->
                    new Loaded(Optional.empty(), MessageKeys.INVENTORY_NOT_FOUND);
            case FindResult.Found found -> new Loaded(Optional.of(found.vault()), "");
            case FindResult.NoSuchVault missing -> new Loaded(Optional.empty(), MessageKeys.INVENTORY_NOT_FOUND);
        };
    }

    private static boolean isSomeoneElses(@NotNull StoredVault stored, @Nullable UUID owner) {
        return owner != null && !owner.equals(stored.vault().ownerUuid());
    }

    private static void releaseIfClaimed(@NotNull VaultStoragePlugin plugin, @NotNull AtomicReference<Claim> claimed) {
        Claim claim = claimed.get();
        if (claim == null) {
            return;
        }
        CompletableFuture.runAsync(() -> plugin.claimReleases().release(claim), plugin.databaseExecutor())
                .exceptionally(failure -> {
                    plugin.getLogger().log(Level.SEVERE, "Could not release vault " + claim.vault() + ".", failure);
                    return null;
                });
    }

    /** Whether the inventory opened: another plugin may cancel the open. */
    private boolean show(@NotNull Player player, @NotNull StoredVault stored, @Nullable Claim claim, @NotNull String ownerName,
                             @NotNull VaultAction action, @Nullable Runnable reopenCallback) {
        int highestSlot = stored.items().stream().mapToInt(VaultItemEntity::slot).max().orElse(-1);
        int size = Math.min(MAX_SIZE, Math.max(ROW, ((highestSlot + 1 + ROW - 1) / ROW) * ROW));
        Component title = plugin.text().of(MessageKeys.INVENTORY_TITLE, Map.of("owner", ownerName, "action", action.name()));
        VaultView view = claim != null
                ? VaultView.editing(claim, reopenCallback)
                : VaultView.readOnly(stored.vault().uuid(), action, reopenCallback);
        Inventory inventory = Bukkit.createInventory(view, size, title);
        view.inventory(inventory);
        for (VaultItemEntity row : stored.items()) {
            if (row.slot() >= 0 && row.slot() < size) {
                inventory.setItem(row.slot(), ItemSerialization.fromBytes(row.item()));
            }
        }
        return player.openInventory(inventory) != null;
    }

    @EventHandler
    public void onClick(@NotNull InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof VaultView view)) {
            return;
        }
        boolean clickedVault = event.getClickedInventory() == event.getView().getTopInventory();
        ItemStack current = event.getCurrentItem();
        if (VaultViewRules.cancelsClick(view.action())) {
            event.setCancelled(true);
        }
        if (VaultViewRules.givesCopy(view.action(), clickedVault, current != null && !current.getType().isAir())
                && event.getWhoClicked() instanceof Player player) {
            for (ItemStack leftover : player.getInventory().addItem(current.clone()).values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
            }
        }
    }

    @EventHandler
    public void onDrag(@NotNull InventoryDragEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof VaultView view)) {
            return;
        }
        int vaultSlots = event.getView().getTopInventory().getSize();
        boolean touchesVault = event.getRawSlots().stream().anyMatch(slot -> slot < vaultSlots);
        if (VaultViewRules.cancelsDrag(view.action(), touchesVault)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(@NotNull InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof VaultView view)) {
            return;
        }
        Runnable afterClose = view.afterClose();
        Executor mainThread = plugin.mainThread();
        Claim claim = view.claim();
        if (claim == null) {
            if (afterClose != null) {
                mainThread.execute(afterClose);
            }
            return;
        }
        List<VaultItem> items = itemsOf(event.getInventory());
        CompletableFuture.supplyAsync(() -> saveAndRelease(plugin, claim, items), plugin.databaseExecutor())
                .handle((result, failure) -> {
                    if (!(result instanceof ReplaceResult.Replaced)) {
                        plugin.getLogger().log(Level.SEVERE, "Vault " + claim.vault() + " could not be saved after "
                                + event.getPlayer().getName() + " edited it: " + notSaved(result) + ". It keeps its"
                                + " previous contents; what they put in is lost and what they took out exists"
                                + " twice.", failure);
                        event.getPlayer().sendMessage(plugin.text().of(MessageKeys.INVENTORY_SAVE_FAILED));
                    }
                    return null;
                })
                .thenRunAsync(() -> {
                    if (afterClose != null) {
                        afterClose.run();
                    }
                }, mainThread);
    }

    private static @NotNull List<VaultItem> itemsOf(@NotNull Inventory inventory) {
        return ItemSerialization.toVaultItems(inventory.getContents());
    }

    /** Saves, then gives the vault back even if the save failed, so it is not held forever. */
    private static @NotNull ReplaceResult saveAndRelease(@NotNull VaultStoragePlugin plugin, @NotNull Claim claim,
                                                         @NotNull List<VaultItem> items) {
        try {
            return plugin.repository().replaceItems(claim, items);
        } finally {
            plugin.claimReleases().release(claim);
        }
    }

    /** Why a save did not happen, for the log. */
    private static @NotNull String notSaved(@Nullable ReplaceResult result) {
        return switch (result) {
            case ReplaceResult.NoSuchVault gone -> "the vault no longer exists";
            case ReplaceResult.NotHeld lost -> "this edit no longer holds the vault";
            case null, default -> "the database failed";
        };
    }

    /**
     * Saves every vault open for editing, on the calling thread. For shutdown only: the database
     * pool is about to close, so the save cannot be handed to it.
     */
    public void saveOpenViews() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Inventory open = player.getOpenInventory().getTopInventory();
            if (!(open.getHolder() instanceof VaultView view) || view.claim() == null) {
                continue;
            }
            try {
                ReplaceResult result = saveAndRelease(plugin, view.claim(), itemsOf(open));
                if (!(result instanceof ReplaceResult.Replaced)) {
                    plugin.getLogger().severe("Vault " + view.vault() + " could not be saved at shutdown: "
                            + notSaved(result) + ".");
                }
            } catch (RuntimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Vault " + view.vault() + " could not be saved at shutdown.", ex);
            }
        }
    }
}
