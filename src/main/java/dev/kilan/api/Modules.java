package dev.kilan.api;

import dev.kilan.names.Names;
import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.*;
import dev.kilan.syntax.Position;
import dev.kilan.syntax.SourceText;
import dev.kilan.types.Reach;
import dev.kilan.types.Type;
import dev.kilan.types.Type.Named;
import dev.kilan.types.Types;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Prints something about one module or all modules of a program, in the notation of Kilan. */
public abstract sealed class Modules permits Interface, Uses {

    /** What the compiler adds to a type because of its content. */
    private static final List<List<String>> AUTOMATIC = List.of(List.of("skl", "Equatable"), List.of("skl.collections", "Hashable"), List.of("skl", "ThreadSafe"), List.of("skl", "Value"));

    private static final Type FUNCTION = new Type.Function(false, List.of(), List.of(), Type.Special.NOTHING, Type.NONE);

    final Program.Analysis program;
    final Types types;

    Modules(Program.Analysis program) {
        this.program = program;
        this.types = program.types().types();
    }

    /** @param module null for all modules except those of the library. Returns null if there is no such module. */
    public final String print(String module) {
        List<String> names = program.files().stream().filter(f -> module == null ? !Reach.isLibrary(f) : f.moduleName().equals(module))
            .map(Names::moduleName).distinct().sorted().toList();
        return module != null && names.isEmpty() ? null
            : names.stream().map(this::describe).filter(t -> !t.isEmpty()).collect(Collectors.joining("\n"));
    }

    abstract String describe(String module);

    final List<Names> files(String module) {
        return program.files().stream().filter(f -> f.moduleName().equals(module)).sorted((a, b) -> a.file().name().compareTo(b.file().name())).toList();
    }

    /** A blank line sets apart what has comments or needs several lines. */
    static String section(String title, List<String> texts) {
        StringBuilder result = new StringBuilder("// " + title + "\n");
        boolean apart = true;
        for (String text : texts) {
            boolean large = text.contains("\n");
            result.append(apart || large ? "\n" : "").append(text).append('\n');
            apart = large;
        }
        return texts.isEmpty() ? "" : result.toString();
    }

    /** What others see of a declaration. */
    final String text(Names names, Declaration declaration) {
        SourceText source = names.file().text();
        Position at = declaration.at();
        return source.comments(at) + switch (declaration) {
            case RecordDeclaration d when d.opaque() -> source.head(at) + automatic(d);
            case TraitDeclaration d when !d.items().isEmpty() -> d.items().stream().map(i -> item(source, i)).collect(Collectors.joining("", source.head(at) + " {\n", "}"));
            case ImplDeclaration d -> source.head(at) + d.items().stream().filter(TypeDefinition.class::isInstance).map(i -> source.whole(i.at()))
                .reduce((a, b) -> a + "\n    " + b).map(t -> t.contains("\n") ? " {\n    " + t + "\n}" : " { " + t + " }").orElse("");
            case FunctionDeclaration d -> source.head(at);
            case TestDeclaration d -> source.head(at);
            case RecordDeclaration d -> source.whole(at);
            case TraitDeclaration d -> source.whole(at);
            case EnumDeclaration d -> source.whole(at);
            case TypeDeclaration d -> source.whole(at);
            case ValueDeclaration d -> source.whole(at);
        };
    }

    /** Whoever implements the trait has to know which functions have a body already. */
    private static String item(SourceText source, TraitItem item) {
        return source.comments(item.at()).lines().map(l -> "    " + l + "\n").collect(Collectors.joining())
            + "    " + source.head(item.at()) + (item instanceof TraitFunction ? " { ... }" : "") + "\n";
    }

    /** The fields decide which traits an opaque record satisfies, but nobody else sees them. */
    private String automatic(RecordDeclaration record) {
        List<Named> found = AUTOMATIC.stream().map(t -> new Named(types.library(t.get(0), t.get(1)), List.of()))
            .filter(t -> types.impls().stream().noneMatch(i -> i.trait().equals(t) && i.target() instanceof Named n && n.definition().syntax() == record)).toList();
        // An 'Int' satisfies all of them and a function none, so the difference is what depends on the arguments
        List<Named> always = found.stream().filter(t -> types.fits(types.typeOf(record, FUNCTION), t)).toList();
        List<Named> depending = found.stream().filter(t -> !always.contains(t) && types.fits(types.typeOf(record, Type.INT), t)).toList();
        String parameters = record.typeParameters().stream().map(TypeParameter::name).collect(Collectors.joining(" and "));
        return comment(always, "") + comment(depending, " if " + parameters + (record.typeParameters().size() == 1 ? " is" : " are"));
    }

    private static String comment(List<Named> traits, String condition) {
        return traits.isEmpty() ? "" : traits.stream().map(Named::toString).collect(Collectors.joining(", ", "\n// ", condition));
    }

    static boolean isExported(Declaration declaration) {
        return switch (declaration) {
            case RecordDeclaration d -> d.exported();
            case EnumDeclaration d -> d.exported();
            case TypeDeclaration d -> d.exported();
            case TraitDeclaration d -> d.exported();
            case ValueDeclaration d -> d.exported();
            case FunctionDeclaration d -> d.visibility() != Visibility.PRIVATE;
            case ImplDeclaration d -> false;
            case TestDeclaration d -> false;
        };
    }

    static Stream<Declaration> declarations(Names file) {
        return file.file().syntax().declarations().stream();
    }
}
