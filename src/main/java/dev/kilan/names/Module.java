package dev.kilan.names;

import dev.kilan.syntax.Ast;
import java.util.List;

/** A source file. The path {@code policy.creation.validation} belongs to policy/creation/validation.kl. */
record Module(List<String> path, Ast.File file) {

    String name() {
        return String.join(".", path);
    }

    List<String> directory() {
        return path.subList(0, path.size() - 1);
    }

    /** The directory in which the 'pub' declarations of this module are visible: one level above its own. */
    List<String> reach() {
        List<String> directory = directory();
        return directory.isEmpty() ? directory : directory.subList(0, directory.size() - 1);
    }

    boolean isVisibleIn(Module other) {
        List<String> reach = reach();
        return other.directory().size() >= reach.size() && other.directory().subList(0, reach.size()).equals(reach);
    }
}
