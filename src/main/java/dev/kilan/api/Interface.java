package dev.kilan.api;

import dev.kilan.names.Names;
import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.Declaration;
import dev.kilan.syntax.Ast.ImplDeclaration;
import dev.kilan.types.Type;
import dev.kilan.types.Types.Impl;
import java.util.List;
import java.util.stream.Stream;

/** What modules offer: their 'pub' declarations, their services and which types satisfy which traits. */
public final class Interface extends Modules {

    public Interface(Program.Analysis program) {
        super(program);
    }

    @Override
    String describe(String module) {
        return section("module " + (module.isEmpty() ? "of the root directory" : module), files(module).stream()
            .flatMap(this::offered).toList());
    }

    /** An interface shows no imports, except for a name that only this file uses for something from elsewhere. */
    private Stream<String> offered(Names file) {
        List<String> texts = declarations(file).filter(this::isOffered).map(d -> text(file, d)).toList();
        Stream<String> aliases = file.file().syntax().imports().stream().flatMap(i -> i.names().stream()
            .filter(n -> n.alias().isPresent() && texts.stream().anyMatch(t -> t.matches("(?s).*\\b" + n.known() + "\\b.*")))
            .map(n -> "import " + String.join(".", i.module()) + " { " + n.name() + " as " + n.known() + " }"));
        return Stream.concat(aliases, texts.stream());
    }

    private boolean isOffered(Declaration declaration) {
        return declaration instanceof ImplDeclaration
            ? types.impls().stream().anyMatch(i -> i.syntax() == declaration && isExported(i.trait().definition().syntax()) && isVisible(i.target()))
            : isExported(declaration);
    }

    private static boolean isVisible(Type type) {
        return switch (type) {
            case Type.Named t -> isExported(t.definition().syntax());
            case Type.Union t -> t.members().stream().allMatch(Interface::isVisible);
            default -> true;
        };
    }
}
