package dev.kilan.names;

import dev.kilan.names.Module.Reach;
import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Parser;
import dev.kilan.syntax.Position;
import dev.kilan.types.TypeChecker;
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

    /** The Standard Kilan Library. The compiler contains it as source code. */
    private static final String LIBRARY = "skl";
    private static final Map<String, String> LIBRARY_SOURCES = library("module.toml", "option.kl", "defect.kl", "comparison.kl", "output.kl", "string.kl", "chars.kl", "number.kl", "ref.kl", "resource.kl", "system.kl", "path.kl",
        "iteration/iterator.kl", "iteration/position.kl", "iteration/range.kl", "inspection/inspection.kl", "collections/literals.kl", "collections/hashing.kl",
        "collections/deque.kl", "collections/map.kl", "collections/queue.kl", "collections/sorted.kl", "collections/text.kl", "collections/vector.kl", "memory/buffer.kl", "memory/view.kl", "json/json.kl", "json/structure.kl", "json/parser.kl", "json/writer.kl", "algorithms/search.kl", "algorithms/order.kl", "concurrent/tasks.kl", "concurrent/shared.kl", "time/time.kl", "time/clock.kl",
        "files/files.kl", "files/computer.kl", "files/memory.kl", "files/texts.kl", "csv/rows.kl", "csv/records.kl");

    private Program() {}

    /** @param sources the text of each .kl file and module.toml by its path from the root directory, such as policy/service.kl */
    public static List<Finding> check(Map<String, String> sources) {
        return check(sources, true);
    }

    /** The findings and, if there are none, what is needed to run the program. */
    public record Analysis(List<Finding> findings, List<Names> files, TypeChecker.Result types) {}

    static List<Finding> check(Map<String, String> sources, boolean withTypes) {
        return analyse(sources, withTypes).findings();
    }

    public static Analysis analyse(Map<String, String> sources) {
        return analyse(sources, true);
    }

    private static Analysis analyse(Map<String, String> sources, boolean withTypes) {
        Map<String, List<Diagnostic>> diagnostics = new TreeMap<>();
        Map<List<String>, List<SourceFile>> directories = new LinkedHashMap<>();
        Map<List<String>, ModuleSettings> settings = new HashMap<>();
        Map<String, String> all = new LinkedHashMap<>(new TreeMap<>(sources));
        all.keySet().removeIf(name -> {
            boolean reserved = name.startsWith(LIBRARY + "/");
            if (reserved) {
                diagnostics.put(name, List.of(new Diagnostic(new Position(1, 1), "the directory '" + LIBRARY + "/' belongs to the standard library", "")));
            }
            return reserved;
        });
        all.putAll(LIBRARY_SOURCES);
        all.forEach((name, text) -> {
            List<Diagnostic> found = new ArrayList<>();
            diagnostics.put(name, found);
            List<String> directory = SourceFile.directoryOf(name);
            if (name.endsWith(ModuleSettings.FILE)) {
                settings.put(directory, ModuleSettings.read(text, directory.isEmpty(), found));
                return;
            }
            Parser.Result result = Parser.parse(text);
            found.addAll(result.diagnostics());
            directories.computeIfAbsent(directory, d -> new ArrayList<>()).add(new SourceFile(name, result.file(), result.text()));
        });
        Map<String, Module> modules = new LinkedHashMap<>();
        settings.keySet().forEach(path -> directories.computeIfAbsent(path, d -> new ArrayList<>()));
        directories.forEach((path, files) -> modules.put(Module.name(path), module(path, files, settings)));
        settings.forEach((path, s) -> checkExports(path, s, modules, diagnostics));
        List<Names> names = new ArrayList<>();
        for (Module module : modules.values()) {
            for (SourceFile file : module.files()) {
                Resolver resolver = new Resolver(file, module, modules, diagnostics.get(file.name()));
                resolver.run();
                names.add(resolver.names());
            }
        }
        TypeChecker.Result types = withTypes ? TypeChecker.check(names, diagnostics) : null;
        List<Finding> findings = new ArrayList<>();
        diagnostics.forEach((file, list) -> list.stream()
            .sorted(Comparator.comparingInt((Diagnostic d) -> d.at().line()).thenComparingInt(d -> d.at().column()))
            .forEach(d -> findings.add(new Finding(file, d))));
        return new Analysis(findings, names, types);
    }

    private static Module module(List<String> path, List<SourceFile> files, Map<List<String>, ModuleSettings> settings) {
        ModuleSettings root = settings.getOrDefault(List.of(), ModuleSettings.NONE);
        Package owner = new Package(List.of(), root.packageName(), root.dependencies(), root.foreign());
        boolean exported = root.packageName() != null && (path.isEmpty() || root.exports().containsKey(Module.name(path)));
        for (int length = 1; length <= path.size(); length++) {
            List<String> directory = path.subList(0, length);
            ModuleSettings s = settings.getOrDefault(directory, ModuleSettings.NONE);
            if (s.packageName() != null) {
                owner = new Package(directory, s.packageName(), s.dependencies(), s.foreign());
                exported = length == path.size() || s.exports().containsKey(Module.name(path.subList(length, path.size())));
            }
        }
        boolean open = settings.getOrDefault(path, ModuleSettings.NONE).open();
        return new Module(path, exported ? Reach.WORLD : open ? Reach.PACKAGE : Reach.PARENT, owner, files);
    }

    private static void checkExports(List<String> path, ModuleSettings settings, Map<String, Module> modules, Map<String, List<Diagnostic>> diagnostics) {
        settings.exports().forEach((export, line) -> {
            Module module = modules.get(path.isEmpty() ? export : Module.name(path) + "." + export);
            if (module == null || !module.owner().path().equals(path)) {
                diagnostics.get(String.join("/", path) + (path.isEmpty() ? "" : "/") + ModuleSettings.FILE).add(new Diagnostic(new Position(line, 1),
                    "the package has no module '" + export + "'", module == null ? "" : "it belongs to the package '" + module.owner().name() + "'"));
            }
        });
    }

    private static Map<String, String> library(String... files) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (String file : files) {
            try (InputStream source = Program.class.getResourceAsStream("/dev/kilan/skl/" + file)) {
                sources.put(LIBRARY + "/" + file, new String(source.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return sources;
    }

    static boolean isLibrary(Module module) {
        return module.owner().path().equals(List.of(LIBRARY));
    }
}
