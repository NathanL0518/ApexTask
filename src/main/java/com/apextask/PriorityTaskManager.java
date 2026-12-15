package com.apextask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/**
 * Thread-safe scheduler that hands out tasks in priority order.
 * Higher priority values run first. Tasks with the same priority run in the
 * order they were added.
 *
 * <p>A background sweep raises the priority of tasks that have waited at least
 * {@code promotionAgeMs}. Each sweep adds one priority point, and a task never
 * climbs past {@code maxPriority}. The sweep runs every {@code checkIntervalSeconds}.
 */
public class PriorityTaskManager {

    private static final Comparator<Task> SCHEDULE_ORDER = Comparator
            .comparingInt(Task::getPriority).reversed()
            .thenComparingLong(Task::getSequence);

    private final long promotionAgeMs;
    private final int maxPriority;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();
    private final PriorityQueue<Task> queue = new PriorityQueue<>(SCHEDULE_ORDER);
    private final ScheduledExecutorService promotionExecutor;

    private long nextSequence;
    private int waitingConsumers;
    private volatile boolean shutDown;
    private volatile LongSupplier clock = System::currentTimeMillis;

    public PriorityTaskManager() {
        this(10_000L, 5L, 100);
    }

    public PriorityTaskManager(long promotionAgeMs, long checkIntervalSeconds, int maxPriority) {
        if (promotionAgeMs < 0) {
            throw new IllegalArgumentException("promotionAgeMs must be >= 0");
        }
        if (checkIntervalSeconds <= 0) {
            throw new IllegalArgumentException("checkIntervalSeconds must be > 0");
        }
        this.promotionAgeMs = promotionAgeMs;
        this.maxPriority = maxPriority;
        this.promotionExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "apextask-promotion");
            thread.setDaemon(true);
            return thread;
        });
        promotionExecutor.scheduleAtFixedRate(
                () -> promoteDueTasks(now()),
                checkIntervalSeconds,
                checkIntervalSeconds,
                TimeUnit.SECONDS);
    }

    public void addTask(Task task) {
        Objects.requireNonNull(task, "task");
        lock.lock();
        try {
            if (shutDown) {
                throw new IllegalStateException("PriorityTaskManager is shut down");
            }
            if (task.isQueued()) {
                throw new IllegalStateException("Task is already queued: " + task.getId());
            }
            if (task.getPriority() > maxPriority) {
                task.setPriority(maxPriority);
            }
            task.setSequence(nextSequence++);
            task.setEnqueuedAtMillis(now());
            task.setQueued(true);
            queue.add(task);
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the next task, waiting while the queue is empty.
     * Returns {@code null} when the manager is shut down and no tasks remain,
     * or when the waiting thread is interrupted.
     */
    public Task getNextTask() {
        lock.lock();
        try {
            while (queue.isEmpty() && !shutDown) {
                waitingConsumers++;
                try {
                    notEmpty.await();
                } finally {
                    waitingConsumers--;
                }
            }
            if (queue.isEmpty()) {
                return null;
            }
            Task next = queue.poll();
            next.setQueued(false);
            return next;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            lock.unlock();
        }
    }

    public void shutdown() {
        lock.lock();
        try {
            if (shutDown) {
                return;
            }
            shutDown = true;
            notEmpty.signalAll();
        } finally {
            lock.unlock();
        }
        promotionExecutor.shutdownNow();
    }

    /**
     * Promotes every queued task whose age at {@code nowMillis} has reached the
     * configured threshold. Each call raises a due task by one priority point,
     * stopping at {@code maxPriority}. Package-visible so tests can drive the
     * sweep without waiting for the background interval.
     */
    void promoteDueTasks(long nowMillis) {
        lock.lock();
        try {
            if (queue.isEmpty()) {
                return;
            }
            List<Task> pending = new ArrayList<>(queue);
            queue.clear();
            for (Task task : pending) {
                long ageMillis = nowMillis - task.getEnqueuedAtMillis();
                if (ageMillis >= promotionAgeMs && task.getPriority() < maxPriority) {
                    task.setPriority(task.getPriority() + 1);
                }
                queue.add(task);
            }
        } finally {
            lock.unlock();
        }
    }

    boolean hasWaitingConsumer() {
        lock.lock();
        try {
            return waitingConsumers > 0;
        } finally {
            lock.unlock();
        }
    }

    Task peekNext() {
        lock.lock();
        try {
            return queue.peek();
        } finally {
            lock.unlock();
        }
    }

    void setClock(LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    private long now() {
        return clock.getAsLong();
    }
}
