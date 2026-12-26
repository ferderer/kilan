package dev.kilan.run;

import java.util.ArrayList;
import java.util.List;

/** An error in the program itself, such as an index outside of a buffer. It cannot be caught and stops the program. */
public final class Defect extends RuntimeException {

    private static final int LONGEST_TRACE = 20;

    private final List<String> trace = new ArrayList<>();
    private Object last;

    Defect(String message) {
        super(message, null, false, false);
    }

    /** Adds the innermost statement of each running function. */
    void passes(Object function, String place) {
        if (function != last && trace.size() < LONGEST_TRACE) {
            trace.add(place);
        }
        last = function;
    }

    /** Where it happened, the innermost function first. */
    public List<String> trace() {
        return trace;
    }
}
