package com.minecraftcitiesnetwork.vaultstorage.scan;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;
import com.minecraftcitiesnetwork.vaultstorage.config.MessageKeys;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Chunk;
import com.minecraftcitiesnetwork.vaultstorage.VaultStoragePlugin;
import com.minecraftcitiesnetwork.vaultstorage.bolt.BoltService;
import com.minecraftcitiesnetwork.vaultstorage.region.WorldGuardService;
import com.minecraftcitiesnetwork.vaultstorage.capture.VaultCapturePolicy;
import com.minecraftcitiesnetwork.vaultstorage.menu.VaultUIContext;
import org.bukkit.World;
import com.minecraftcitiesnetwork.vaultstorage.region.VaultRegion;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.BoundingBox;
import org.popcraft.bolt.protection.BlockProtection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public final class VaultRegionScanner {

    private final @NotNull VaultStoragePlugin plugin;

    private final Player player;
    private final String regionId;
    private final VaultUIContext uiContext;
    private final Consumer<List<ScanResult>> callback;
    /** Each lets go of a chunk held loaded for this scan. Main thread only. */
    private final List<Runnable> heldChunks = new ArrayList<>();

    public VaultRegionScanner(@NotNull VaultStoragePlugin plugin, @NotNull Player player, @NotNull String regionId, @NotNull VaultUIContext uiContext, @NotNull Consumer<List<ScanResult>> callback) {
        this.plugin = plugin;
        this.player = player;
        this.regionId = regionId;
        this.uiContext = uiContext;
        this.callback = callback;
    }

    public void start() {
        World world = player.getWorld();
        WorldGuardService worldGuardService = plugin.worldGuard();
        BoltService boltService = plugin.bolt();

        VaultRegion region = worldGuardService.getRegionById(regionId, world);
        if (region == null) {
            player.closeDialog();
            player.sendMessage(plugin.text().of(MessageKeys.SCAN_REGION_NOT_FOUND, Map.of("%region%", regionId)));
            callback.accept(null);
            return;
        }

        BoundingBox boundingBox = region.boundingBox();

        // Bolt reads every lock on the server to find these, off the main thread.
        boltService.blockProtectionsIn(world, boundingBox).whenComplete((protections, failure) ->
                onLocks(protections, failure, regionId, plugin.getLogger(),
                        locks -> scan(world, worldGuardService, locks), () -> {
                            tellFailed(plugin, player);
                            callback.accept(null);
                        }));
    }

    /** Ends the loading dialog and says the scan could not run. The reason is in the log. */
    static void tellFailed(@NotNull VaultStoragePlugin plugin, @NotNull Player player) {
        player.closeDialog();
        player.sendMessage(plugin.text().of(MessageKeys.SCAN_FAILED));
    }

    /**
     * Goes on with the scan once the locks are read, or gives it up. Given up, it is still
     * answered: the scan service is waiting to clear its record of this scan.
     */
    static void onLocks(@Nullable List<BlockProtection> locks, @Nullable Throwable failure, @NotNull String regionId,
                        @NotNull Logger logger, @NotNull Consumer<List<BlockProtection>> scan, @NotNull Runnable giveUp) {
        if (failure != null) {
            logger.log(Level.SEVERE, "Bolt's locks could not be read for a scan of " + regionId + ".", failure);
            giveUp.run();
            return;
        }
        try {
            scan.accept(locks);
        } catch (RuntimeException ex) {
            // start() has returned, so the scan service no longer hears of this by itself.
            logger.log(Level.SEVERE, "The scan of " + regionId + " could not go on.", ex);
            giveUp.run();
        }
    }

    /** Main thread, with the locks inside the region's bounding box. */
    private void scan(@NotNull World world, @NotNull WorldGuardService worldGuardService,
                      @NotNull List<BlockProtection> protections) {
        if (protections.isEmpty()) {
            callback.accept(new ArrayList<>());
            return;
        }

        List<BlockProtection> blockProtections = new ArrayList<>();
        for (BlockProtection bp : protections) {
            // Bolt was asked by bounding box; the region's shape decides what is in it.
            if (worldGuardService.isInside(regionId, world.getBlockAt(bp.getX(), bp.getY(), bp.getZ()))) {
                blockProtections.add(bp);
            }
        }

        // Every chunk the scan reads is loaded off the main thread first and held until the scan
        // ends, so reading a block never loads a chunk on the main thread.
        Set<Long> chunkKeys = new LinkedHashSet<>();
        for (BlockProtection protection : blockProtections) {
            chunkKeys.add(Chunk.getChunkKey(protection.getX() >> 4, protection.getZ() >> 4));
        }
        List<CompletableFuture<Void>> loads = new ArrayList<>();
        for (long key : chunkKeys) {
            int chunkX = (int) key;
            int chunkZ = (int) (key >> 32);
            loads.add(world.getChunkAtAsync(chunkX, chunkZ).thenAccept(chunk -> {
                // Counted with the captures' holds: a chunk has one ticket, whoever asks for it.
                this.heldChunks.add(plugin.captureService().holdChunk(chunk));
            }));
        }
        CompletableFuture.allOf(loads.toArray(new CompletableFuture[0])).whenComplete((done, failure) -> {
            if (failure != null) {
                plugin.getLogger().log(Level.WARNING, "A chunk could not be loaded for a scan of " + regionId + ".", failure);
            }
            new ScanTask(blockProtections, world).runTaskTimer(plugin, 1L, 1L);
        });
    }

    private final class ScanTask extends BukkitRunnable {
        private final List<BlockProtection> protections;
        private final World world;
        private final List<ScanResult> results = new ArrayList<>();
        private int index = 0;
        private final int batchSize;

        public ScanTask(@NotNull List<BlockProtection> protections, @NotNull World world) {
            this.protections = protections;
            this.world = world;
            this.batchSize = plugin.settings().scan().batchSize();
        }

        @Override
        public void run() {
            if (!player.isOnline()) {
                // Still answer: the scan service is waiting to clear its record of this scan.
                finish(null);
                return;
            }

            long startTime = System.currentTimeMillis();
            int processed = 0;

            while (index < protections.size() && processed < batchSize) {
                if (System.currentTimeMillis() - startTime > 2) {
                    break;
                }

                BlockProtection bp = protections.get(index);
                index++;
                processed++;

                int x = bp.getX();
                int y = bp.getY();
                int z = bp.getZ();

                if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;

                // Loaded and held by start(). One that failed to load is skipped, not loaded here.
                if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                    continue;
                }

                Block block = world.getBlockAt(x, y, z);

                // Policy check
                VaultCapturePolicy.Decision decision = plugin.capturePolicy().evaluate(player, block);
                if (!decision.allowed()) continue;

                // Someone looking at one other player's things sees only that player's. A player
                // looking for themselves sees whatever the policy lets them vault.
                UUID onlyOwner = uiContext.filterOwner();
                if (onlyOwner != null && !onlyOwner.equals(uiContext.actorUuid()) && !onlyOwner.equals(bp.getOwner())) {
                    continue;
                }

                results.add(new ScanResult(block, bp.getOwner(), block.getType()));
            }

            if (index >= protections.size()) {
                finish(results);
            }
        }

        /** Ends the scan: stops the task, lets the chunks go, and answers exactly once. */
        private void finish(@Nullable List<ScanResult> answer) {
            this.cancel();
            heldChunks.forEach(Runnable::run);
            heldChunks.clear();
            callback.accept(answer);
        }
    }
}
