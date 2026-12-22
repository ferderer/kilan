package dev.kilan.syntax;

/** A problem in the source. The hint says how to fix it and is empty if there is no certain advice. */
public record Diagnostic(Position at, String message, String hint) {

    @Override
    public String toString() {
        return at + ": " + message + (hint.isEmpty() ? "" : " (" + hint + ")");
    }
}
