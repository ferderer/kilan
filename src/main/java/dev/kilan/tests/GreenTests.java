package dev.kilan.tests;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Remembers which tests were green, by the hash of what they reach. A test that was red is not in it and therefore runs again.
 * Older states stay in it, so that going back to one, for example to another branch, needs no new run.
 */
public final class GreenTests {

    private static final int MOST = 20_000;

    private final Path file;
    /** The ones used last stand at the end. */
    private final Set<String> hashes = new LinkedHashSet<>();

    private GreenTests(Path file) {
        this.file = file;
    }

    /** @param directory where the file belongs, usually {@code .kilan} in the root directory of the program */
    public static GreenTests in(Path directory) throws IOException {
        GreenTests result = new GreenTests(directory.resolve("green"));
        if (Files.exists(result.file)) {
            result.hashes.addAll(Files.readAllLines(result.file));
        }
        return result;
    }

    boolean contains(String hash) {
        return hashes.contains(hash);
    }

    void add(String hash) {
        hashes.remove(hash);
        hashes.add(hash);
    }

    public void save() throws IOException {
        Path directory = file.getParent();
        Files.createDirectories(directory);
        Files.writeString(directory.resolve(".gitignore"), "*\n");
        List<String> all = List.copyOf(hashes);
        Path temporary = Files.createTempFile(directory, "green", ".tmp");
        Files.write(temporary, all.subList(Math.max(0, all.size() - MOST), all.size()));
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
