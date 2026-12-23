package dev.kilan;

import dev.kilan.names.Program;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Command line: {@code kilan check [<directory or file>]}. So far it checks the syntax and all names. */
public final class Main {

    private Main() {}

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args.length == 2 ? args[1] : ".");
        if (args.length < 1 || args.length > 2 || !args[0].equals("check") || !Files.exists(root)) {
            System.err.println("usage: kilan check [<directory or file>]");
            System.exit(2);
        }
        List<Program.Finding> findings = Program.check(read(root));
        findings.forEach(System.out::println);
        System.exit(findings.isEmpty() ? 0 : 1);
    }

    private static Map<String, String> read(Path root) throws IOException {
        if (Files.isRegularFile(root)) {
            return Map.of(root.getFileName().toString(), Files.readString(root));
        }
        Map<String, String> sources = new HashMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".kl") || f.endsWith("module.toml")).toList()) {
                sources.put(root.relativize(file).toString().replace('\\', '/'), Files.readString(file));
            }
        }
        return sources;
    }
}
