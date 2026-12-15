package com.apextask;

/**
 * A unit of work scheduled by {@link PriorityTaskManager}.
 * Higher {@code priority} values run first. The manager assigns the sequence
 * number that keeps equal-priority tasks in creation order.
 */
public class Task {

    private final String id;
    private int priority;
    private long sequence = -1L;
    private long enqueuedAtMillis;
    private boolean queued;

    public Task(String id, int priority) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Task id must not be null or blank");
        }
        this.id = id;
        this.priority = priority;
    }

    public String getId() {
        return id;
    }

    public int getPriority() {
        return priority;
    }

    void setPriority(int priority) {
        this.priority = priority;
    }

    long getSequence() {
        return sequence;
    }

    void setSequence(long sequence) {
        this.sequence = sequence;
    }

    long getEnqueuedAtMillis() {
        return enqueuedAtMillis;
    }

    void setEnqueuedAtMillis(long enqueuedAtMillis) {
        this.enqueuedAtMillis = enqueuedAtMillis;
    }

    boolean isQueued() {
        return queued;
    }

    void setQueued(boolean queued) {
        this.queued = queued;
    }
}
