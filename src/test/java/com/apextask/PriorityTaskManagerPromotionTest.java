package com.apextask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PriorityTaskManagerPromotionTest {

    private static final long START = 1_000_000L;
    private static final long AGE_THRESHOLD_MS = 10_000L;

    private PriorityTaskManager manager;

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.shutdown();
        }
    }

    @Test
    void agedTaskIsPromotedAheadOfANewerHigherPriorityTask() {
        AtomicLong now = frozenClock(100);
        manager.addTask(new Task("older-low", 1));
        now.addAndGet(AGE_THRESHOLD_MS);
        manager.addTask(new Task("newer-high", 2));

        assertEquals("newer-high", manager.peekNext().getId());

        manager.promoteDueTasks(now.get());

        Task next = manager.getNextTask();
        assertEquals("older-low", next.getId());
        assertEquals(2, next.getPriority());
        assertEquals("newer-high", manager.getNextTask().getId());
    }

    @Test
    void taskYoungerThanTheThresholdKeepsItsPriority() {
        AtomicLong now = frozenClock(100);
        manager.addTask(new Task("older-low", 1));
        now.addAndGet(AGE_THRESHOLD_MS - 1);
        manager.addTask(new Task("newer-high", 2));

        manager.promoteDueTasks(now.get());

        assertEquals("newer-high", manager.getNextTask().getId());
        Task low = manager.getNextTask();
        assertEquals("older-low", low.getId());
        assertEquals(1, low.getPriority());
    }

    @Test
    void eachSweepIncrementsPriorityByOneUntilTheOlderTaskLeads() {
        AtomicLong now = frozenClock(100);
        Task older = new Task("older", 1);
        manager.addTask(older);
        now.addAndGet(AGE_THRESHOLD_MS);
        Task newer = new Task("newer", 4);
        manager.addTask(newer);

        manager.promoteDueTasks(now.get());
        assertEquals("newer", manager.peekNext().getId());
        assertEquals(2, older.getPriority());
        assertEquals(4, newer.getPriority());

        manager.promoteDueTasks(now.get());
        assertEquals("newer", manager.peekNext().getId());
        assertEquals(3, older.getPriority());

        manager.promoteDueTasks(now.get());
        Task next = manager.getNextTask();
        assertEquals("older", next.getId());
        assertEquals(4, next.getPriority());
        assertEquals("newer", manager.getNextTask().getId());
    }

    @Test
    void tasksPromotedTogetherKeepTheirFifoOrder() {
        AtomicLong now = frozenClock(100);
        Task first = new Task("a", 1);
        Task second = new Task("b", 1);
        Task third = new Task("c", 1);
        manager.addTask(first);
        manager.addTask(second);
        manager.addTask(third);
        now.addAndGet(AGE_THRESHOLD_MS);

        manager.promoteDueTasks(now.get());

        assertEquals(List.of(2, 2, 2), List.of(first.getPriority(), second.getPriority(), third.getPriority()));
        assertEquals("a", manager.getNextTask().getId());
        assertEquals("b", manager.getNextTask().getId());
        assertEquals("c", manager.getNextTask().getId());
    }

    @Test
    void promotionDoesNotExceedTheConfiguredCeiling() {
        AtomicLong now = new AtomicLong(START);
        manager = new PriorityTaskManager(1_000L, 3_600L, 5);
        manager.setClock(now::get);

        manager.addTask(new Task("urgent", 5));
        now.addAndGet(5_000L);
        manager.addTask(new Task("low", 1));
        now.addAndGet(5_000L);

        for (int sweep = 0; sweep < 20; sweep++) {
            manager.promoteDueTasks(now.get());
        }

        assertEquals("urgent", manager.getNextTask().getId());
        Task low = manager.getNextTask();
        assertEquals("low", low.getId());
        assertEquals(5, low.getPriority());
    }

    @Test
    void oncePromotionTiesTheCeilingTheEarlierTaskWinsFifo() {
        AtomicLong now = frozenClock(5);
        manager.addTask(new Task("older-low", 1));
        now.addAndGet(AGE_THRESHOLD_MS);
        manager.addTask(new Task("later-urgent", 5));

        assertEquals("later-urgent", manager.peekNext().getId());

        for (int sweep = 0; sweep < 4; sweep++) {
            manager.promoteDueTasks(now.get());
        }

        Task next = manager.getNextTask();
        assertEquals("older-low", next.getId());
        assertEquals(5, next.getPriority());
        assertEquals("later-urgent", manager.getNextTask().getId());
    }

    @Test
    void taskSubmittedAboveTheCeilingIsClampedAndDoesNotPassAnOlderCeilingTask() {
        manager = new PriorityTaskManager(AGE_THRESHOLD_MS, 3_600L, 5);
        manager.addTask(new Task("already-at-ceiling", 5));
        manager.addTask(new Task("submitted-too-high", 40));

        Task first = manager.getNextTask();
        assertEquals("already-at-ceiling", first.getId());
        assertEquals(5, first.getPriority());

        Task second = manager.getNextTask();
        assertEquals("submitted-too-high", second.getId());
        assertEquals(5, second.getPriority());
    }

    @Test
    void backgroundSweepPromotesOnlyTasksOlderThanTheThreshold() throws Exception {
        AtomicLong now = new AtomicLong(START);
        manager = new PriorityTaskManager(AGE_THRESHOLD_MS, 1L, 10);
        manager.setClock(now::get);

        manager.addTask(new Task("older-low", 1));
        now.addAndGet(AGE_THRESHOLD_MS);
        manager.addTask(new Task("newer-high", 2));

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            Task next = manager.peekNext();
            if (next != null && "older-low".equals(next.getId()) && next.getPriority() >= 2) {
                Task promoted = manager.getNextTask();
                assertEquals("older-low", promoted.getId());
                assertTrue(promoted.getPriority() >= 2);
                Task waiting = manager.getNextTask();
                assertEquals("newer-high", waiting.getId());
                assertEquals(2, waiting.getPriority());
                return;
            }
            Thread.sleep(50);
        }
        Task next = manager.peekNext();
        fail("background sweep did not promote older-low ahead of newer-high; head is "
                + (next == null ? "empty" : next.getId() + " priority " + next.getPriority()));
    }

    private AtomicLong frozenClock(int maxPriority) {
        AtomicLong now = new AtomicLong(START);
        manager = new PriorityTaskManager(AGE_THRESHOLD_MS, 3_600L, maxPriority);
        manager.setClock(now::get);
        return now;
    }
}
