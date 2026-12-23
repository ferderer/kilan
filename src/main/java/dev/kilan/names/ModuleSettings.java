package dev.kilan.names;

import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Position;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The content of module.toml.
 *
 * @param open whether the module is visible in its whole package
 * @param foreign whether the package may declare foreign functions
 * @param packageName coordinates of a package, or null if the module is none
 * @param dependencies versions by package name
 * @param exports modules visible outside of the package, relative to its directory, with the line that names them
 */
record ModuleSettings(boolean open, boolean foreign, String packageName, Map<String, String> dependencies, Map<String, Integer> exports) {

    static final String FILE = "module.toml";
    static final ModuleSettings NONE = new ModuleSettings(false, false, null, Map.of(), Map.of());

    private static final Pattern OPEN_LIST = Pattern.compile("[^#\"]*=\\s*\\[[^]]*");
    private static final Pattern LINE = Pattern.compile(
        "\\s*(?:\\[(?<table>[\\w-]+)]|(?:\"(?<quoted>[^\"]+)\"|(?<key>[\\w-]+))\\s*=\\s*(?<value>\"[^\"]*\"|\\[[^]]*]|[^\\s\"#]+))?\\s*(?:#.*)?");
    private static final Pattern MODULE = Pattern.compile("[a-z_][a-z0-9_]*(\\.[a-z_][a-z0-9_]*)*");
    private static final Pattern NAME = Pattern.compile("\"[a-z][a-z0-9_-]*(\\.[a-z][a-z0-9_-]*)+\"");
    private static final Pattern VERSION = Pattern.compile("\"\\d+(\\.\\d+){1,2}\"");

    static ModuleSettings read(String text, boolean root, List<Diagnostic> diagnostics) {
        Map<String, String> values = new HashMap<>();
        Map<String, Integer> tables = new HashMap<>();
        Map<String, String> dependencies = new HashMap<>();
        String table = "";
        int foreignLine = 0;
        Map<String, Integer> exports = new LinkedHashMap<>();
        List<String> lines = text.lines().toList();
        int next = 0;
        while (next < lines.size()) {
            int number = next + 1;
            String content = lines.get(next++);
            while (OPEN_LIST.matcher(content).matches() && next < lines.size()) {
                content = content.replaceFirst("#.*", "") + " " + lines.get(next++);
            }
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
            if (table.equals("dependencies") ? !NAME.matcher('"' + key + '"').matches() : !Set.of("public", "foreign", "package.name", "package.version", "package.export").contains(name)) {
                error(diagnostics, number, table.equals("dependencies") ? "'" + key + "' is not the name of a package" : "unknown setting '" + key + "'", "");
            } else if (target.putIfAbsent(name, value) != null) {
                error(diagnostics, number, "'" + key + "' is set twice", "");
            } else if ((name.equals("public") || name.equals("foreign")) && !table.equals("dependencies")) {
                if (!value.equals("true") && !value.equals("false")) {
                    error(diagnostics, number, "'" + name + "' must be 'true' or 'false'", "");
                } else if (name.equals("foreign")) {
                    foreignLine = number;
                } else if (root) {
                    error(diagnostics, number, "'public' has no meaning in the root directory", "it is visible in the whole application anyway");
                }
            } else if (name.equals("package.export")) {
                readExports(value, number, exports, diagnostics);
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
        if (foreignLine > 0 && packaged == null && !root) {
            error(diagnostics, foreignLine, "'foreign' belongs to a package or the root directory", "");
        }
        String name = values.getOrDefault("package.name", "").replace("\"", "");
        return new ModuleSettings("true".equals(values.get("public")), "true".equals(values.get("foreign")), packaged != null ? name : null, dependencies, exports);
    }

    private static void readExports(String value, int line, Map<String, Integer> exports, List<Diagnostic> diagnostics) {
        if (!value.matches("\\[\\s*(\"[^\"]*\"\\s*(,\\s*\"[^\"]*\"\\s*)*,?\\s*)?]")) {
            error(diagnostics, line, "'export' is a list such as [\"collections\", \"iteration\"]", "");
            return;
        }
        Matcher items = Pattern.compile("\"([^\"]*)\"").matcher(value);
        while (items.find()) {
            String module = items.group(1);
            if (!MODULE.matcher(module).matches()) {
                error(diagnostics, line, "'" + module + "' is not the name of a module", "only whole modules can be exported");
            } else if (exports.putIfAbsent(module, line) != null) {
                error(diagnostics, line, "'" + module + "' is exported twice", "");
            }
        }
    }

    private static void error(List<Diagnostic> diagnostics, int line, String message, String hint) {
        diagnostics.add(new Diagnostic(new Position(line, 1), message, hint));
    }
}
