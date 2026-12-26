package dev.kilan;

import dev.kilan.names.Program;
import dev.kilan.run.Defect;
import dev.kilan.run.Interpreter;
import dev.kilan.run.Raised;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import java.io.BufferedOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Command line: {@code kilan check [<directory or file>]} and {@code kilan run [<directory or file>]}. */
public final class Main {

    private static final long STACK = 512L * 1024 * 1024;

    private Main() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        Path root = Path.of(args.length == 2 ? args[1] : ".");
        if (args.length < 1 || args.length > 2 || !List.of("check", "run").contains(args[0]) || !Files.exists(root)) {
            System.err.println("usage: kilan check|run [<directory or file>]");
            System.exit(2);
        }
        Program.Analysis program = Program.analyse(read(root));
        program.findings().forEach(args[0].equals("run") ? System.err::println : System.out::println);
        if (!program.findings().isEmpty() || args[0].equals("check")) {
            System.exit(program.findings().isEmpty() ? 0 : 1);
        }
        String file = Files.isRegularFile(root) ? root.getFileName().toString() : "main.kl";
        FunctionDeclaration main = program.files().stream().filter(n -> n.file().name().equals(file)).flatMap(n -> n.file().syntax().declarations().stream())
            .filter(d -> d instanceof FunctionDeclaration f && f.signature().name().equals("main")).map(d -> (FunctionDeclaration) d).findFirst().orElse(null);
        String problem = main == null ? "there is no function 'main' in '" + file + "'"
            : !main.signature().parameters().isEmpty() ? "'main' has no parameters"
            : !main.signature().using().isEmpty() ? "services cannot run yet, so 'main' must do without 'using'" : null;
        if (problem != null) {
            System.err.println(problem);
            System.exit(2);
        }
        int[] status = {70};       // if the interpreter itself fails
        // Deep recursion needs more than the usual stack
        Thread thread = new Thread(null, () -> status[0] = run(program, main), "kilan", STACK);
        thread.start();
        thread.join();
        System.exit(status[0]);
    }

    private static int run(Program.Analysis program, FunctionDeclaration main) {
        try (PrintStream output = new PrintStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16), false, StandardCharsets.UTF_8)) {
            try {
                new Interpreter(program.types(), output).run(main);
                return 0;
            } catch (Raised e) {
                output.flush();
                System.err.println("error: " + e.getMessage());
                return 1;
            } catch (Defect e) {
                output.flush();
                System.err.println("defect: " + e.getMessage());
                e.trace().forEach(place -> System.err.println("    at " + place));
                return 3;
            }
        }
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
