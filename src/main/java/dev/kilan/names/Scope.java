package dev.kilan.names;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** The local names at a point of a function. */
final class Scope {

    /** @param lambda number of lambdas around the declaration */
    record Local(boolean mutable, int lambda) {}

    private final Deque<Map<String, Local>> blocks = new ArrayDeque<>();
    int lambda = 0;

    void open() {
        blocks.push(new HashMap<>());
    }

    void close() {
        blocks.pop();
    }

    Local find(String name) {
        for (Map<String, Local> block : blocks) {
            Local local = block.get(name);
            if (local != null) {
                return local;
            }
        }
        return null;
    }

    void add(String name, boolean mutable) {
        blocks.element().put(name, new Local(mutable, lambda));
    }
}
