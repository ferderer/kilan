package dev.kilan.names;

import dev.kilan.syntax.Ast;
import java.util.List;

/** @param name path from the root directory, such as policy/creation/validation.kl */
public record SourceFile(String name, Ast.File syntax) {

    public List<String> directory() {
        return directoryOf(name);
    }

    static List<String> directoryOf(String file) {
        List<String> path = List.of(file.split("/"));
        return path.subList(0, path.size() - 1);
    }
}
