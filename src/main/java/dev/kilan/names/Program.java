package dev.kilan.names;

import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Parser;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** All modules of a program, checked together. */
public final class Program {

    /** A problem and the file that contains it. */
    public record Finding(String file, Diagnostic diagnostic) {

        @Override
        public String toString() {
            return file + ":" + diagnostic;
        }
    }

    private static final Module PRELUDE = prelude();

    private Program() {}

    /** @param sources the text of each file by its path from the root directory, such as policy/service.kl */
    public static List<Finding> check(Map<String, String> sources) {
        Map<String, List<Diagnostic>> diagnostics = new TreeMap<>();
        Map<String, Module> modules = new LinkedHashMap<>();
        Map<String, String> files = new LinkedHashMap<>();
        new TreeMap<>(sources).forEach((file, source) -> {
            Parser.Result result = Parser.parse(source);
            Module module = new Module(List.of(file.replaceFirst("\\.kl$", "").split("/")), result.file());
            diagnostics.put(file, new ArrayList<>(result.diagnostics()));
            modules.put(module.name(), module);
            files.put(module.name(), file);
        });
        for (Module module : modules.values()) {
            new Resolver(module, modules, PRELUDE, diagnostics.get(files.get(module.name()))).run();
        }
        List<Finding> findings = new ArrayList<>();
        diagnostics.forEach((file, list) -> list.stream()
            .sorted(Comparator.comparingInt((Diagnostic d) -> d.at().line()).thenComparingInt(d -> d.at().column()))
            .forEach(d -> findings.add(new Finding(file, d))));
        return findings;
    }

    private static Module prelude() {
        try (InputStream source = Program.class.getResourceAsStream("prelude.kl")) {
            return new Module(List.of("prelude"), Parser.parse(new String(source.readAllBytes(), StandardCharsets.UTF_8)).file());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
