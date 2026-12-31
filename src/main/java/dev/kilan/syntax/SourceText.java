package dev.kilan.syntax;

import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;

/** Finds the text of declarations, and of the functions and types in them, as the author has written it. */
public final class SourceText {

    private final String[] lines;
    private final NavigableMap<Position, Position> ends;
    /** The '{' by the start of what it belongs to. */
    private final Map<Position, Position> braces = new HashMap<>();

    SourceText(String[] lines, NavigableMap<Position, Position> ends, Map<Position, Position> bodies) {
        this.lines = lines;
        this.ends = ends;
        bodies.forEach((brace, head) -> braces.put(head, brace));
    }

    /** @param at the place that the syntax tree contains, which stands after 'pub' */
    public String whole(Position at) {
        return between(ends.floorKey(at), ends.floorEntry(at).getValue());
    }

    /** The declaration without its body. */
    public String head(Position at) {
        return braces.containsKey(at) ? between(ends.floorKey(at), braces.get(at)).stripTrailing() : whole(at);
    }

    /** The comments on the lines directly above, each with its line break. */
    public String comments(Position at) {
        StringBuilder result = new StringBuilder();
        for (int i = ends.floorKey(at).line() - 2; i >= 0 && lines[i].strip().startsWith("//"); i--) {
            result.insert(0, lines[i].strip() + "\n");
        }
        return result.toString();
    }

    private String between(Position start, Position end) {
        StringBuilder result = new StringBuilder();
        for (int i = start.line(); i <= end.line(); i++) {
            String line = i == end.line() ? lines[i - 1].substring(0, end.column() - 1) : lines[i - 1];
            result.append(i == start.line() ? line.substring(start.column() - 1) : line).append(i == end.line() ? "" : "\n");
        }
        return result.toString();
    }
}
