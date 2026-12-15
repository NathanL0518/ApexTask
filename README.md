# ApexTask

ApexTask is a Java task scheduler that processes work in priority order. Add tasks with a priority number — higher numbers go first. If two tasks have the same priority, whichever was created first runs first.

It's thread-safe, meaning multiple threads can add and consume tasks at the same time without anything breaking. It also has a built-in safeguard that automatically bumps up the priority of tasks that have been waiting too long, so nothing ever gets permanently stuck at the back of the line.

---

## How it works

You create a task with an ID and a priority number, hand it to the manager, and then ask for the next task when you're ready to process it.

```java
PriorityTaskManager manager = new PriorityTaskManager();

manager.addTask(new Task("cleanup-logs",    1));
manager.addTask(new Task("send-email",      5));
manager.addTask(new Task("critical-alert", 10));

Task next = manager.getNextTask(); // returns "critical-alert"
```

`getNextTask()` will wait (block) if the queue is empty, so you can safely call it in a loop without burning CPU.

When you're done, call `shutdown()` to stop the background thread:

```java
manager.shutdown();
```

---

## Running the demo

From the `ApexTask` folder in PowerShell:

```powershell
mvn compile exec:java
```

You'll see all five sample tasks drain in priority order, then watch a low-priority task get automatically promoted after sitting in the queue too long.

---

## Running the tests

```powershell
mvn test
```

Tests cover priority ordering, FIFO tie-breaking, starvation promotion (including the priority ceiling), blocking takes, shutdown, and rejection of null or blank task ids.

---

## Configuration

The defaults work for most cases. If you need to tune the starvation prevention:

```java
PriorityTaskManager manager = new PriorityTaskManager(
    10_000L,  // how old (ms) a task must be before getting a priority bump
    5L,       // how often (seconds) the check runs
    100       // the highest priority a task can ever reach
);
```

The priority ceiling exists so that a task promoted by starvation prevention can never leapfrog a genuinely urgent task that was added later.

---

## Requirements

- Java 17 or newer
- Maven 3.8 or newer

---

## Further reading

See [`implementation.md`](implementation.md) for the full design breakdown — why `ReentrantLock` was chosen, how the starvation sweep works under the hood, and the trade-offs considered along the way.
