package dev.kilan.names;

import dev.kilan.names.ModuleSettings.Reach;
import java.util.List;

/** A directory with its source files. {@code policy.creation} is the directory policy/creation/. */
record Module(List<String> path, ModuleSettings settings, List<SourceFile> files) {

    static String name(List<String> path) {
        return String.join(".", path);
    }

    String name() {
        return name(path);
    }

    /** One level above the own directory: where the 'pub' declarations are visible without any settings. */
    private List<String> parent() {
        return path.isEmpty() ? path : path.subList(0, path.size() - 1);
    }

    boolean isVisibleIn(Module other) {
        return settings.reach() != Reach.PARENT || other.isIn(parent());
    }

    boolean isIn(List<String> directory) {
        return path.size() >= directory.size() && path.subList(0, directory.size()).equals(directory);
    }

    /** Whether everyone who sees the 'pub' declarations of the other module also sees those of this one. */
    boolean reachesAsFarAs(Module other) {
        if (settings.reach() == Reach.WORLD || other.settings.reach() == Reach.WORLD) {
            return settings.reach() == Reach.WORLD;
        }
        if (settings.reach() == Reach.APPLICATION || parent().isEmpty()) {
            return true;
        }
        List<String> theirs = other.parent();
        return other.settings.reach() == Reach.PARENT && theirs.size() >= parent().size()
            && theirs.subList(0, parent().size()).equals(parent());
    }

    /** Where the 'pub' declarations are visible, for messages. */
    String describeReach() {
        return switch (settings.reach()) {
            case WORLD -> "everywhere";
            case APPLICATION -> "in the whole application";
            case PARENT -> parent().isEmpty() ? "in the whole application" : "in '" + String.join("/", parent()) + "/'";
        };
    }
}
