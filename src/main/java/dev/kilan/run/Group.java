package dev.kilan.run;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/** Tasks that are started together. The object is the lock for everything that changes while they run. */
final class Group {

    /** One of its tasks. Everything except {@link #cancelled} is guarded by the group. */
    static final class Task {

        final Group group;
        private final int index;
        /** The thread that runs it, or null if it runs inside of the one that has started it. */
        private Thread thread;
        /** Seen by its own thread, which ends the next time it waits. */
        volatile boolean cancelled = false;
        boolean ended = false;
        Object result;
        Throwable failure;

        private Task(Group group, int index) {
            this.group = group;
            this.index = index;
        }

        private void cancel() {
            cancelled = true;
            if (thread != null) {
                thread.interrupt();
            }
        }
    }

    private final long limit;
    private final boolean inOrder;
    private final Set<Task> running = new LinkedHashSet<>();
    private int started = 0;
    /** The task whose failure counts, or null. */
    private Task failed;

    /** @param inOrder whether a failure concerns only the tasks that were started later, as in a loop */
    Group(long limit, boolean inOrder) {
        if (limit < 1) {
            throw new Defect("at least 1 task must be allowed to run, not " + limit);
        }
        this.limit = limit;
        this.inOrder = inOrder;
    }

    boolean hasRoom() {
        return running.size() < limit;
    }

    boolean hasFailed() {
        return failed != null;
    }

    boolean isEmpty() {
        return running.isEmpty();
    }

    /** A new task. It has ended already if another one has failed before. */
    synchronized Task add() {
        Task task = new Task(this, started++);
        if (failed == null) {
            running.add(task);
        } else {
            task.ended = true;
            task.failure = new Cancelled();
        }
        return task;
    }

    synchronized void runIn(Thread thread, Task task) {
        task.thread = thread;
        thread.start();
    }

    synchronized void end(Task task, Object result, Throwable failure) {
        task.result = result;
        task.failure = failure;
        task.ended = true;
        running.remove(task);
        if (failure != null && !(failure instanceof Cancelled) && (failed == null || inOrder && task.index < failed.index)) {
            failed = task;
            running.stream().filter(t -> !inOrder || t.index > task.index).forEach(Task::cancel);
        }
        notifyAll();
    }

    synchronized void cancel() {
        new ArrayList<>(running).forEach(Task::cancel);
    }

    /** Whether the outcome of a task is known. */
    boolean isDecided(Task task) {
        return task.ended || !inOrder && failed != null;
    }

    /** What the one who waits for the task gets to see, or null if there is a result. */
    Throwable failureOf(Task task) {
        return !inOrder && failed != null ? failed.failure : task.failure;
    }
}
