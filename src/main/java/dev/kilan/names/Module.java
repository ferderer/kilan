package dev.kilan.names;

import java.util.List;

/**
 * A directory with its source files. {@code policy.creation} is the directory policy/creation/.
 *
 * @param open whether module.toml makes the module public
 */
record Module(List<String> path, boolean open, List<SourceFile> files) {

    static String name(List<String> path) {
        return String.join(".", path);
    }

    String name() {
        return name(path);
    }

    /** The directory in which the 'pub' declarations are visible unless the module is public: one level above its own. */
    List<String> reach() {
        return path.isEmpty() ? path : path.subList(0, path.size() - 1);
    }

    boolean isVisibleIn(Module other) {
        List<String> reach = reach();
        return open || other.path().size() >= reach.size() && other.path().subList(0, reach.size()).equals(reach);
    }
}
