package com.apextask;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PriorityTaskManagerEdgeTest {

    private PriorityTaskManager manager;

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.shutdown();
        }
    }

    @Test
    void nullTaskIdIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Task(null, 1));
    }

    @Test
    void blankTaskIdIsRejected() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> new Task("", 1));
        assertEquals("Task id must not be null or blank", error.getMessage());
    }

    @Test
    void whitespaceTaskIdIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Task("   ", 1));
    }

    @Test
    void nullTaskIsRejected() {
        manager = new PriorityTaskManager();
        assertThrows(NullPointerException.class, () -> manager.addTask(null));
    }

    @Test
    void getNextTaskBlocksUntilATaskIsAdded() throws Exception {
        manager = new PriorityTaskManager();
        ExecutorService consumer = daemonExecutor("test-consumer");
        try {
            CountDownLatch entered = new CountDownLatch(1);
            Future<Task> waiting = consumer.submit(() -> {
                entered.countDown();
                return manager.getNextTask();
            });
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            waitUntilBlocked(waiting);
            assertFalse(waiting.isDone());

            manager.addTask(new Task("late", 1));

            Task task = waiting.get(2, TimeUnit.SECONDS);
            assertEquals("late", task.getId());
        } finally {
            consumer.shutdownNow();
        }
    }

    @Test
    void shutdownUnblocksAWaitingConsumer() throws Exception {
        manager = new PriorityTaskManager();
        ExecutorService consumer = daemonExecutor("test-consumer");
        try {
            CountDownLatch entered = new CountDownLatch(1);
            Future<Task> waiting = consumer.submit(() -> {
                entered.countDown();
                return manager.getNextTask();
            });
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            waitUntilBlocked(waiting);
            assertFalse(waiting.isDone());

            manager.shutdown();

            assertNull(waiting.get(2, TimeUnit.SECONDS));
        } finally {
            consumer.shutdownNow();
        }
    }

    @Test
    void addTaskAfterShutdownIsRejected() {
        manager = new PriorityTaskManager();
        manager.shutdown();

        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> manager.addTask(new Task("too-late", 1)));
        assertEquals("PriorityTaskManager is shut down", error.getMessage());
    }

    private void waitUntilBlocked(Future<Task> waiting) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (manager.hasWaitingConsumer()) {
                return;
            }
            if (waiting.isDone()) {
                break;
            }
            Thread.sleep(10);
        }
        assertTrue(manager.hasWaitingConsumer(), "getNextTask did not block on an empty queue");
    }

    private static ExecutorService daemonExecutor(String threadName) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, threadName);
            thread.setDaemon(true);
            return thread;
        });
    }
}
