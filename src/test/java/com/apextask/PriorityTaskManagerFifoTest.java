package com.apextask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PriorityTaskManagerFifoTest {

    private PriorityTaskManager manager;

    @BeforeEach
    void setUp() {
        // Promotion stays out of these tests: the age threshold is a day and the
        // sweep interval is an hour, so ordering comes only from priority and FIFO.
        manager = new PriorityTaskManager(86_400_000L, 3_600L, 100);
    }

    @AfterEach
    void tearDown() {
        manager.shutdown();
    }

    @Test
    void equalPriorityTasksComeOutInInsertionOrder() {
        manager.addTask(new Task("first", 5));
        manager.addTask(new Task("second", 5));
        manager.addTask(new Task("third", 5));

        assertEquals(List.of("first", "second", "third"), drainIds(3));
    }

    @Test
    void higherPriorityRunsBeforeAnEarlierLowerPriorityTask() {
        manager.addTask(new Task("early-low", 1));
        manager.addTask(new Task("later-high", 10));

        assertEquals(List.of("later-high", "early-low"), drainIds(2));
    }

    @Test
    void mixedPrioritiesAreOrderedByPriorityThenFifo() {
        manager.addTask(new Task("low-a", 1));
        manager.addTask(new Task("high-a", 5));
        manager.addTask(new Task("high-b", 5));
        manager.addTask(new Task("low-b", 1));
        manager.addTask(new Task("urgent", 10));

        assertEquals(List.of("urgent", "high-a", "high-b", "low-a", "low-b"), drainIds(5));
    }

    @Test
    void tieBreakUsesInsertionOrderRatherThanTaskId() {
        manager.addTask(new Task("z", 4));
        manager.addTask(new Task("a", 4));

        assertEquals(List.of("z", "a"), drainIds(2));
    }

    @Test
    void fifoWithinAPriorityBandSurvivesRemovingAHigherPriorityTask() {
        manager.addTask(new Task("low-first", 1));
        manager.addTask(new Task("high", 8));
        manager.addTask(new Task("low-second", 1));

        assertEquals(List.of("high", "low-first", "low-second"), drainIds(3));
    }

    @Test
    void requeuedTaskTakesANewPlaceAtTheBackOfItsPriorityBand() {
        Task first = new Task("first", 3);
        manager.addTask(first);
        manager.addTask(new Task("second", 3));

        assertEquals("first", manager.getNextTask().getId());
        manager.addTask(first);

        assertEquals(List.of("second", "first"), drainIds(2));
    }

    @Test
    void addingATaskThatIsStillQueuedIsRejected() {
        Task task = new Task("once", 1);
        manager.addTask(task);

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> manager.addTask(task));
        assertEquals("Task is already queued: once", error.getMessage());
        assertEquals("once", manager.getNextTask().getId());
    }

    private List<String> drainIds(int count) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(manager.getNextTask().getId());
        }
        return ids;
    }
}
