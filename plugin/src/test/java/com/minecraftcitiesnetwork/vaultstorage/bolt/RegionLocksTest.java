package com.minecraftcitiesnetwork.vaultstorage.bolt;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.EntityProtection;
import org.popcraft.bolt.protection.Protection;

class RegionLocksTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    /** Blocks 0..9 on every axis: like Bolt, the box has its lowest corner and not its highest. */
    private static final BoundingBox BOX = new BoundingBox(0, 0, 0, 10, 10, 10);

    /** Tasks wait here until the test runs them, so it can see what happens on which thread. */
    private final Queue<Runnable> worker = new ArrayDeque<>();
    private final Queue<Runnable> mainThread = new ArrayDeque<>();

    private static BlockProtection lock(String world, int x, int y, int z) {
        return new BlockProtection(UUID.randomUUID(), OWNER, "private", 0L, 0L, new HashMap<>(), world, x, y, z, "CHEST");
    }

    private static void runAll(Queue<Runnable> tasks) {
        for (Runnable task = tasks.poll(); task != null; task = tasks.poll()) {
            task.run();
        }
    }

    private RegionLocks over(Collection<Protection> everyLock) {
        return new RegionLocks(() -> everyLock, this.worker::add, this.mainThread::add);
    }

    @Test
    void onlyBlockLocksOfThatWorldInsideTheBoxAreKept() {
        BlockProtection inside = lock("world", 5, 5, 5);
        BlockProtection lowestCorner = lock("world", 0, 0, 0);
        BlockProtection lastBlock = lock("world", 9, 9, 9);
        BlockProtection justPast = lock("world", 10, 5, 5);
        BlockProtection otherWorld = lock("world_nether", 5, 5, 5);
        Protection entity = new EntityProtection(UUID.randomUUID(), OWNER, "private", 0L, 0L, new HashMap<>(), "ITEM_FRAME");

        List<BlockProtection> found = RegionLocks.inside(
                List.of(inside, lowestCorner, lastBlock, justPast, otherWorld, entity), "world", BOX);

        Assertions.assertEquals(List.of(inside, lowestCorner, lastBlock), found);
    }

    @Test
    void theCallerReadsNoLocksItself() {
        AtomicInteger reads = new AtomicInteger();
        BlockProtection inside = lock("world", 5, 5, 5);
        RegionLocks locks = new RegionLocks(() -> {
            reads.incrementAndGet();
            return List.of(inside);
        }, this.worker::add, this.mainThread::add);

        CompletableFuture<List<BlockProtection>> answer = locks.in("world", BOX);

        // Every lock on the server is read on the worker, never by whoever asked.
        Assertions.assertEquals(0, reads.get());
        Assertions.assertFalse(answer.isDone());

        runAll(this.worker);
        Assertions.assertEquals(1, reads.get());
        // The answer is given on the main thread.
        Assertions.assertFalse(answer.isDone());

        runAll(this.mainThread);
        Assertions.assertEquals(List.of(inside), answer.join());
    }

    @Test
    void aLockMovedOutOfTheBoxWhileTheWorkerReadIsNotAnswered() {
        BlockProtection stays = lock("world", 5, 5, 5);
        BlockProtection moves = lock("world", 9, 5, 5);
        CompletableFuture<List<BlockProtection>> answer = over(List.of(stays, moves)).in("world", BOX);

        runAll(this.worker);
        // A piston pushes it one block on, on the main thread, before the answer is given there.
        moves.setX(10);
        runAll(this.mainThread);

        Assertions.assertEquals(List.of(stays), answer.join());
    }

    @Test
    void aReadThatFailsFailsTheAnswer() {
        RegionLocks locks = new RegionLocks(() -> {
            throw new IllegalStateException("Bolt is gone");
        }, this.worker::add, this.mainThread::add);

        CompletableFuture<List<BlockProtection>> answer = locks.in("world", BOX);
        runAll(this.worker);
        // A failure is answered on the main thread too: whoever asked works there.
        Assertions.assertFalse(answer.isDone());
        runAll(this.mainThread);

        Assertions.assertTrue(answer.isCompletedExceptionally());
        Assertions.assertThrows(CompletionException.class, answer::join);
    }

    @Test
    void aWorkerThatTakesNoMoreWorkFailsTheAnswerAndDoesNotThrow() {
        RegionLocks locks = new RegionLocks(List::of, task -> {
            throw new RejectedExecutionException("stopped");
        }, this.mainThread::add);

        CompletableFuture<List<BlockProtection>> answer = locks.in("world", BOX);

        Assertions.assertTrue(answer.isCompletedExceptionally());
    }
}
