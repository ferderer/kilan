package dev.kilan.names;

import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Parser;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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

    private static final SourceFile PRELUDE = prelude();

    private Program() {}

    /** @param sources the text of each .kl file and module.toml by its path from the root directory, such as policy/service.kl */
    public static List<Finding> check(Map<String, String> sources) {
        Map<String, List<Diagnostic>> diagnostics = new TreeMap<>();
        Map<List<String>, List<SourceFile>> directories = new LinkedHashMap<>();
        Map<List<String>, ModuleSettings> settings = new HashMap<>();
        new TreeMap<>(sources).forEach((name, text) -> {
            List<Diagnostic> found = new ArrayList<>();
            diagnostics.put(name, found);
            List<String> directory = SourceFile.directoryOf(name);
            if (name.endsWith(ModuleSettings.FILE)) {
                settings.put(directory, ModuleSettings.read(text, directory.isEmpty(), found));
                return;
            }
            Parser.Result result = Parser.parse(text);
            found.addAll(result.diagnostics());
            directories.computeIfAbsent(directory, d -> new ArrayList<>()).add(new SourceFile(name, result.file()));
        });
        Map<String, Module> modules = new LinkedHashMap<>();
        settings.keySet().forEach(path -> directories.computeIfAbsent(path, d -> new ArrayList<>()));
        directories.forEach((path, files) ->
            modules.put(Module.name(path), new Module(path, settings.getOrDefault(path, ModuleSettings.NONE), files)));
        for (Module module : modules.values()) {
            for (SourceFile file : module.files()) {
                new Resolver(file, module, modules, PRELUDE, diagnostics.get(file.name())).run();
            }
        }
        List<Finding> findings = new ArrayList<>();
        diagnostics.forEach((file, list) -> list.stream()
            .sorted(Comparator.comparingInt((Diagnostic d) -> d.at().line()).thenComparingInt(d -> d.at().column()))
            .forEach(d -> findings.add(new Finding(file, d))));
        return findings;
    }

    private static SourceFile prelude() {
        try (InputStream source = Program.class.getResourceAsStream("prelude.kl")) {
            return new SourceFile("prelude.kl", Parser.parse(new String(source.readAllBytes(), StandardCharsets.UTF_8)).file());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
