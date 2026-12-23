package dev.kilan.names;

import java.util.List;

/** A directory with its source files. {@code policy.creation} is the directory policy/creation/. */
record Module(List<String> path, Reach reach, Package owner, List<SourceFile> files) {

    /** How far the 'pub' declarations of a module are visible. */
    enum Reach { PARENT, PACKAGE, WORLD }

    static String name(List<String> path) {
        return String.join(".", path);
    }

    static boolean isIn(List<String> path, List<String> directory) {
        return path.size() >= directory.size() && path.subList(0, directory.size()).equals(directory);
    }

    String name() {
        return name(path);
    }

    /** The directory in which the 'pub' declarations are visible, unless they are visible everywhere. */
    private List<String> region() {
        return reach == Reach.PACKAGE ? owner.path() : path.isEmpty() ? path : path.subList(0, path.size() - 1);
    }

    boolean isVisibleIn(Module other) {
        return reach == Reach.WORLD || isIn(other.path(), region());
    }

    /** Whether everyone who sees the 'pub' declarations of the other module also sees those of this one. */
    boolean reachesAsFarAs(Module other) {
        return reach == Reach.WORLD || other.reach != Reach.WORLD && isIn(other.region(), region());
    }

    /** Where the 'pub' declarations are visible, for messages. */
    String describeReach() {
        return reach == Reach.WORLD ? "everywhere"
            : reach == Reach.PACKAGE && owner.name() != null ? "in the package '" + owner.name() + "'"
            : region().isEmpty() ? "in the whole application"
            : "in '" + String.join("/", region()) + "/'";
    }
}
