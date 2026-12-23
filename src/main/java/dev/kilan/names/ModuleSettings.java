package dev.kilan.names;

import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Position;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The content of module.toml.
 *
 * @param packageName coordinates of a package, or null if the module is none
 * @param dependencies versions by package name
 */
record ModuleSettings(Reach reach, String packageName, Map<String, String> dependencies) {

    /** How far the 'pub' declarations of a module are visible. */
    enum Reach { PARENT, APPLICATION, WORLD }

    static final String FILE = "module.toml";
    static final ModuleSettings NONE = new ModuleSettings(Reach.PARENT, null, Map.of());

    private static final Pattern LINE = Pattern.compile(
        "\\s*(?:\\[(?<table>[\\w-]+)]|(?:\"(?<quoted>[^\"]+)\"|(?<key>[\\w-]+))\\s*=\\s*(?<value>\"[^\"]*\"|[^\\s\"#]+))?\\s*(?:#.*)?");
    private static final Pattern NAME = Pattern.compile("\"[a-z][a-z0-9_-]*(\\.[a-z][a-z0-9_-]*)+\"");
    private static final Pattern VERSION = Pattern.compile("\"\\d+(\\.\\d+){1,2}\"");

    static ModuleSettings read(String text, boolean root, List<Diagnostic> diagnostics) {
        Map<String, String> values = new HashMap<>();
        Map<String, Integer> tables = new HashMap<>();
        Map<String, String> dependencies = new HashMap<>();
        String table = "";
        int number = 0;
        for (String content : text.lines().toList()) {
            number++;
            Matcher line = LINE.matcher(content);
            if (!line.matches()) {
                error(diagnostics, number, "expected a table such as '[package]' or a setting such as 'public = true'", "");
                continue;
            }
            if (line.group("table") != null) {
                table = line.group("table");
                if (!Set.of("package", "dependencies").contains(table)) {
                    error(diagnostics, number, "unknown table '" + table + "'", "");
                } else if (tables.putIfAbsent(table, number) != null) {
                    error(diagnostics, number, "the table '" + table + "' appears twice", "");
                }
                continue;
            }
            String key = line.group("quoted") != null ? line.group("quoted") : line.group("key");
            if (key == null) {
                continue;
            }
            String value = line.group("value");
            Map<String, String> target = table.equals("dependencies") ? dependencies : values;
            String name = table.equals("package") ? "package." + key : key;
            if (table.equals("dependencies") ? !NAME.matcher('"' + key + '"').matches() : !Set.of("public", "package.name", "package.version").contains(name)) {
                error(diagnostics, number, table.equals("dependencies") ? "'" + key + "' is not the name of a package" : "unknown setting '" + key + "'", "");
            } else if (target.putIfAbsent(name, value) != null) {
                error(diagnostics, number, "'" + key + "' is set twice", "");
            } else if (name.equals("public") && !table.equals("dependencies")) {
                if (!value.equals("true") && !value.equals("false")) {
                    error(diagnostics, number, "'public' must be 'true' or 'false'", "");
                } else if (root) {
                    error(diagnostics, number, "'public' has no meaning in the root directory", "it is visible in the whole application anyway");
                }
            } else if (name.equals("package.name") && !NAME.matcher(value).matches()) {
                error(diagnostics, number, "a package needs a name such as \"dev.example.policy\"", "");
            } else if (!name.equals("package.name") && !VERSION.matcher(value).matches()) {
                error(diagnostics, number, "expected a version such as \"1.2.0\"", "");
            }
        }
        Integer packaged = tables.get("package");
        if (packaged != null) {
            for (String required : List.of("name", "version")) {
                if (!values.containsKey("package." + required)) {
                    error(diagnostics, packaged, "a package needs a " + required, "");
                }
            }
            if (values.containsKey("public")) {
                error(diagnostics, packaged, "a package is always public", "remove 'public'");
            }
        } else if (tables.containsKey("dependencies") && !root) {
            error(diagnostics, tables.get("dependencies"), "only packages and the root directory have dependencies", "");
        }
        String name = values.getOrDefault("package.name", "").replace("\"", "");
        return new ModuleSettings(
            packaged != null ? Reach.WORLD : "true".equals(values.get("public")) ? Reach.APPLICATION : Reach.PARENT,
            packaged != null ? name : null, dependencies);
    }

    private static void error(List<Diagnostic> diagnostics, int line, String message, String hint) {
        diagnostics.add(new Diagnostic(new Position(line, 1), message, hint));
    }
}
