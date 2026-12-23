package dev.kilan.names;

import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Position;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads module.toml. The only setting so far is {@code public}. */
final class ModuleSettings {

    static final String FILE = "module.toml";

    private static final Pattern LINE = Pattern.compile("\\s*(?:([\\w-]+)\\s*=\\s*([^#]*?))?\\s*(?:#.*)?");

    private ModuleSettings() {}

    static boolean isPublic(String text, boolean root, List<Diagnostic> diagnostics) {
        Boolean result = null;
        List<String> lines = text.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            Matcher line = LINE.matcher(lines.get(i));
            String message = null;
            if (!line.matches()) {
                message = "expected a setting such as 'public = true'";
            } else if (line.group(1) == null) {
                continue;
            } else if (!line.group(1).equals("public")) {
                message = "unknown setting '" + line.group(1) + "'";
            } else if (!line.group(2).equals("true") && !line.group(2).equals("false")) {
                message = "'public' must be 'true' or 'false'";
            } else if (result != null) {
                message = "'public' is set twice";
            } else if (root) {
                message = "the root directory is always public";
            } else {
                result = line.group(2).equals("true");
            }
            if (message != null) {
                diagnostics.add(new Diagnostic(new Position(i + 1, 1), message, ""));
            }
        }
        return result != null && result;
    }
}
