package dev.kilan.tests;

import dev.kilan.names.Names;
import dev.kilan.names.Program;
import dev.kilan.run.Defect;
import dev.kilan.run.Interpreter;
import dev.kilan.run.Raised;
import dev.kilan.syntax.Ast.Declaration;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import dev.kilan.syntax.Ast.TestDeclaration;
import dev.kilan.types.Reach;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Runs the tests of a program and reports what is red. */
public final class TestRun {

    /**
     * @param outside whether to run the tests with 'verify' instead of those with 'test'
     * @param skipGreen whether to leave out what was green in the same state
     * @param filter a module, which includes the modules below it, or a single test; empty for all
     * @param listUnreached whether to name the functions that no test reaches
     */
    public record Options(boolean outside, boolean skipGreen, String filter, boolean listUnreached) {}

    private record Test(Names names, TestDeclaration syntax) {

        String module() {
            return names.moduleName();
        }

        String name() {
            return module().isEmpty() ? syntax.name() : module() + "." + syntax.name();
        }

        boolean matches(String filter) {
            return filter.isEmpty() || name().equals(filter) || name().startsWith(filter + ".");
        }
    }

    private static final class Count {

        int green;
        int red;
        int unchanged;

        @Override
        public String toString() {
            List<String> parts = new ArrayList<>();
            if (red > 0) {
                parts.add(red + " red");
            }
            if (green > 0) {
                parts.add(green + " green");
            }
            if (unchanged > 0) {
                parts.add(unchanged + " green and unchanged");
            }
            return String.join(", ", parts);
        }
    }

    private final Program.Analysis program;
    private final String compiler;
    private final GreenTests known;
    private final PrintStream report;

    /** @param compiler identifies the compiler with its standard library; whatever another one has found out does not count */
    public TestRun(Program.Analysis program, String compiler, GreenTests known, PrintStream report) {
        this.program = program;
        this.compiler = compiler;
        this.known = known;
        this.report = report;
    }

    /** The exit code: 0 if everything is green, 1 if something is red, 2 if there is nothing to run. */
    public int run(Options options) {
        List<Test> all = new ArrayList<>();
        for (Names names : program.files()) {
            for (Declaration declaration : names.file().syntax().declarations()) {
                if (declaration instanceof TestDeclaration t) {
                    all.add(new Test(names, t));
                }
            }
        }
        List<Test> chosen = all.stream().filter(t -> t.syntax().outside() == options.outside() && t.matches(options.filter())).toList();
        if (chosen.isEmpty()) {
            report.println("there is no '" + (options.outside() ? "verify" : "test") + "'" + (options.filter().isEmpty() ? "" : " in '" + options.filter() + "'"));
            return 2;
        }
        Reach reach = new Reach(program.files(), program.types());
        Interpreter interpreter = new Interpreter(program.types(), report, List.of());
        Map<String, Count> modules = new TreeMap<>();
        Count total = new Count();
        for (Test test : chosen) {
            Count module = modules.computeIfAbsent(test.module(), m -> new Count());
            String hash = reach.hash(test.syntax(), compiler);
            if (options.skipGreen() && known.contains(hash)) {
                known.add(hash);
                module.unchanged++;
                total.unchanged++;
            } else if (run(test, interpreter)) {
                known.add(hash);
                module.green++;
                total.green++;
            } else {
                module.red++;
                total.red++;
            }
        }
        modules.forEach((module, count) -> report.println((module.isEmpty() ? "root directory" : module) + ": " + count));
        if (modules.size() > 1) {
            report.println("total: " + total);
        }
        reportUnreached(all, reach, options.listUnreached());
        return total.red > 0 ? 1 : 0;
    }

    /** Whether the test is green. Its output appears only if it is not. */
    private boolean run(Test test, Interpreter interpreter) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream output = new PrintStream(bytes, false, StandardCharsets.UTF_8);
        String problem;
        List<String> trace = List.of();
        try {
            interpreter.test(test.syntax(), output);
            return true;
        } catch (Raised e) {
            problem = "error: " + e.getMessage();
        } catch (Defect e) {
            problem = "defect: " + e.getMessage();
            trace = e.trace();
        }
        output.flush();
        report.println("red: " + test.name() + " (" + test.names().file().name() + ":" + test.syntax().at() + ")");
        report.println("    " + problem);
        trace.forEach(place -> report.println("        at " + place));
        bytes.toString(StandardCharsets.UTF_8).lines().forEach(line -> report.println("    | " + line));
        return false;
    }

    private void reportUnreached(List<Test> tests, Reach reach, boolean list) {
        Set<Declaration> reached = Collections.newSetFromMap(new IdentityHashMap<>());
        tests.forEach(t -> reached.addAll(reach.of(t.syntax())));
        List<String> unreached = new ArrayList<>();
        for (Names names : program.files()) {
            for (Declaration declaration : names.file().syntax().declarations()) {
                if (declaration instanceof FunctionDeclaration f && !reached.contains(f) && !Reach.isLibrary(names) && !f.signature().name().equals("main")) {
                    unreached.add(names.file().name() + ":" + f.at() + ": no test reaches '" + f.signature().name() + "'");
                }
            }
        }
        if (list) {
            unreached.forEach(report::println);
        } else if (!unreached.isEmpty()) {
            report.println("no test reaches " + unreached.size() + (unreached.size() == 1 ? " function" : " functions") + " (list with --unreached)");
        }
    }
}
