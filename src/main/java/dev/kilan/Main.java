package dev.kilan;

import dev.kilan.api.Interface;
import dev.kilan.api.Modules;
import dev.kilan.api.Uses;
import dev.kilan.names.Program;
import dev.kilan.run.Defect;
import dev.kilan.run.Interpreter;
import dev.kilan.run.Raised;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import dev.kilan.syntax.Formatter;
import dev.kilan.tests.GreenTests;
import dev.kilan.tests.TestRun;
import java.io.BufferedOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.stream.Stream;

/** The command line. */
public final class Main {

    private static final String USAGE = """
        usage: kilan check  [<directory or file>]
               kilan run    [<directory or file> [<argument>...]]
               kilan test   [--unreached] [<directory or file> [<module or test>]]
               kilan verify [--changed] [--unreached] [<directory or file> [<module or test>]]
               kilan api    [--uses] [<directory or file> [<module>]]
               kilan format [--check] [<directory or file>]""";
    private static final Map<String, List<String>> COMMANDS = Map.of("check", List.of(), "run", List.of(), "test", List.of("--unreached"),
        "verify", List.of("--changed", "--unreached"), "api", List.of("--uses"), "format", List.of("--check"));

    private Main() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        String command = args.length == 0 ? "" : args[0];
        // What follows the program belongs to it
        List<String> own = Stream.of(args).skip(1).limit(command.equals("run") ? 1 : args.length).toList();
        List<String> given = Stream.of(args).skip(1L + own.size()).toList();
        List<String> options = own.stream().filter(a -> a.startsWith("--")).toList();
        List<String> names = own.stream().filter(a -> !a.startsWith("--")).toList();
        boolean tests = command.equals("test") || command.equals("verify");
        if (!COMMANDS.containsKey(command) || !COMMANDS.get(command).containsAll(options) || names.size() > (tests || command.equals("api") ? 2 : 1)) {
            System.err.println(USAGE);
            System.exit(2);
        }
        Path root = Path.of(names.isEmpty() ? "." : names.getFirst());
        if (!Files.exists(root)) {
            System.err.println("there is no directory or file '" + root + "'");
            System.exit(2);
        }
        if (command.equals("format")) {
            System.exit(format(root, options.isEmpty()));
        }
        Program.Analysis program = Program.analyse(read(root));
        program.findings().forEach(command.equals("check") ? System.out::println : System.err::println);
        if (command.equals("api") && options.isEmpty()) {
            // It is also needed while something is still wrong
            System.exit(print(new Interface(program), names));
        }
        if (!program.findings().isEmpty() || command.equals("check")) {
            System.exit(program.findings().isEmpty() ? 0 : 1);
        }
        if (command.equals("api")) {
            System.exit(print(new Uses(program), names));
        }
        if (tests) {
            TestRun.Options chosen = new TestRun.Options(command.equals("verify"), command.equals("test") || options.contains("--changed"),
                names.size() > 1 ? names.get(1) : "", options.contains("--unreached"));
            System.exit(withDeepStack(() -> test(program, root, chosen)));
        }
        String file = Files.isRegularFile(root) ? root.getFileName().toString() : "main.kl";
        FunctionDeclaration main = program.files().stream().filter(n -> n.file().name().equals(file)).flatMap(n -> n.file().syntax().declarations().stream())
            .filter(d -> d instanceof FunctionDeclaration f && f.signature().name().equals("main")).map(d -> (FunctionDeclaration) d).findFirst().orElse(null);
        String problem = main == null ? "there is no function 'main' in '" + file + "'"
            : !main.signature().parameters().isEmpty() ? "'main' has no parameters" : null;
        if (problem != null) {
            System.err.println(problem);
            System.exit(2);
        }
        System.exit(withDeepStack(() -> run(program, main, given)));
    }

    /** @param names the directory and, if stated, the module */
    private static int print(Modules modules, List<String> names) {
        String text = modules.print(names.size() > 1 ? names.get(1) : null);
        if (text == null) {
            System.err.println("there is no module '" + names.get(1) + "'");
            return 2;
        }
        PrintStream output = new PrintStream(new FileOutputStream(FileDescriptor.out), false, StandardCharsets.UTF_8);
        output.print(text);
        output.flush();
        return 0;
    }

    /** Names every file that is not in the form of the {@link Formatter}, and changes it unless it is only to be checked. */
    private static int format(Path root, boolean change) throws IOException {
        int status = 0;
        for (Map.Entry<String, String> source : new TreeMap<>(read(root)).entrySet()) {
            if (!source.getKey().endsWith(".kl")) {
                continue;
            }
            Formatter.Result result = Formatter.format(source.getValue());
            result.diagnostics().forEach(d -> System.err.println(source.getKey() + ":" + d));
            boolean differs = !result.text().equals(source.getValue());
            if (differs) {
                System.out.println(source.getKey());
            }
            if (differs && change) {
                Files.writeString(Files.isRegularFile(root) ? root : root.resolve(source.getKey()), result.text());
            }
            if (!result.diagnostics().isEmpty() || differs && !change) {
                status = 1;
            }
        }
        return status;
    }

    /** Deep recursion needs more than the usual stack. */
    private static int withDeepStack(IntSupplier content) throws InterruptedException {
        int[] status = {70};       // if the interpreter itself fails
        Thread thread = new Thread(null, () -> status[0] = content.getAsInt(), "kilan", Interpreter.STACK);
        thread.start();
        thread.join();
        return status[0];
    }

    private static int test(Program.Analysis program, Path root, TestRun.Options options) {
        PrintStream report = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        try {
            Path directory = Files.isDirectory(root) ? root : root.toAbsolutePath().getParent();
            GreenTests known = GreenTests.in(directory.resolve(".kilan"));
            int status = new TestRun(program, compiler(), known, report).run(options);
            known.save();
            return status;
        } catch (IOException e) {
            System.err.println("the results of the tests cannot be read or written: " + e);
            return 2;
        }
    }

    /** Identifies this compiler. It contains the standard library. */
    private static String compiler() throws IOException {
        try {
            Path place = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            // Without a jar file, as during development, nothing tells whether the compiler has changed
            return Files.isRegularFile(place) ? HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(place))) : UUID.randomUUID().toString();
        } catch (URISyntaxException | NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static int run(Program.Analysis program, FunctionDeclaration main, List<String> arguments) {
        try (PrintStream output = new PrintStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16), false, StandardCharsets.UTF_8)) {
            try {
                new Interpreter(program.types(), output, arguments).run(main);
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
