package dev.kilan.api;

import dev.kilan.names.Names;
import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.Declaration;
import dev.kilan.types.Facts.Exit;
import dev.kilan.types.Reach;
import dev.kilan.types.Type;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** What modules use from others, and where an error can leave their functions. Nothing at a call itself shows this. */
public final class Uses extends Modules {

    private final Reach reach;

    public Uses(Program.Analysis program) {
        super(program);
        reach = new Reach(program.files(), program.types());
    }

    @Override
    String describe(String module) {
        Set<Declaration> used = Collections.newSetFromMap(new IdentityHashMap<>());
        files(module).stream().flatMap(Modules::declarations).forEach(d -> used.addAll(reach.usedBy(d)));
        String user = module.isEmpty() ? "the root directory" : module;
        String declarations = program.files().stream().map(Names::moduleName).distinct().sorted().filter(m -> !m.equals(module))
            .map(m -> section("used by " + user + " from " + m, files(m).stream().flatMap(f -> declarations(f).filter(used::contains).map(d -> text(f, d))).toList()))
            .filter(t -> !t.isEmpty()).collect(Collectors.joining("\n"));
        List<String> exits = program.types().facts().exits().stream().filter(e -> e.file().moduleName().equals(module) && !types.errors(e.errors()).isEmpty())
            .sorted((a, b) -> a.file() == b.file() ? a.at().compareTo(b.at()) : a.file().file().name().compareTo(b.file().file().name()))
            .map(this::text).distinct().toList();
        return declarations + (declarations.isEmpty() || exits.isEmpty() ? "" : "\n") + section("errors that leave a function of " + user, exits);
    }

    private String text(Exit exit) {
        return "// " + exit.file().file().name() + ":" + exit.at() + ": " + exit.cause() + " raises "
            + types.errors(exit.errors()).stream().map(Type::toString).collect(Collectors.joining(" | "));
    }
}
