package dev.kilan.syntax;

/** A place in the source; both numbers start at 1. */
public record Position(int line, int column) {

    @Override
    public String toString() {
        return line + ":" + column;
    }
}
