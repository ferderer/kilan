package dev.kilan.api;

import dev.kilan.names.Names;
import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.Declaration;
import dev.kilan.syntax.Ast.ImplDeclaration;
import dev.kilan.types.Type;
import dev.kilan.types.Types.Impl;
import java.util.List;

/** What modules offer: their 'pub' declarations, their services and which types satisfy which traits. */
public final class Interface extends Modules {

    public Interface(Program.Analysis program) {
        super(program);
    }

    @Override
    String describe(String module) {
        return section("module " + (module.isEmpty() ? "of the root directory" : module), files(module).stream()
            .flatMap(f -> declarations(f).filter(this::isOffered).map(d -> text(f, d))).toList());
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
