package dev.kilan.types;

import dev.kilan.syntax.Ast.EnumDeclaration;
import dev.kilan.syntax.Ast.Variant;
import dev.kilan.types.Type.Named;
import dev.kilan.types.Type.Union;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Finds the values that no arm of a 'match' covers. */
final class Coverage {

    /** What a pattern covers. */
    sealed interface Shape {

        record Everything() implements Shape {}

        record OfType(Type type) implements Shape {}

        record Variant(Definition owner, String name) implements Shape {}

        /** @param content null if the content does not matter */
        record Content(Definition record, Shape content) implements Shape {}

        record Literal(Object value) implements Shape {}
    }

    /** Stands for values that cannot be listed, such as those of {@code Int}. */
    static final String OTHERS = "_";

    private final Types types;

    Coverage(Types types) {
        this.types = types;
    }

    /** Examples for all values that are left, such as {@code Some(None)} or {@code Cancelled}. */
    List<String> missing(Type subject, List<Shape> shapes) {
        Type type = types.resolve(subject);
        if (type == Type.Special.UNKNOWN || type == Type.Special.NEVER || shapes.stream().anyMatch(s -> covers(s, type))) {
            return List.of();
        }
        return switch (type) {
            case Union t -> t.members().stream().flatMap(m -> missing(m, shapes).stream()).toList();
            case Named t when t.isEnum() -> ((EnumDeclaration) t.definition().syntax()).variants().stream().map(Variant::name)
                .filter(v -> !shapes.contains(new Shape.Variant(t.definition(), v))).toList();
            case Named t when t.isRecord() -> {
                List<Shape> contents = new ArrayList<>();
                for (Shape shape : shapes) {
                    if (shape instanceof Shape.Content c && c.record() == t.definition()) {
                        contents.add(c.content());
                    }
                }
                yield contents.isEmpty() ? List.of(t.definition().name())
                    : missing(types.fields(t).getFirst().type(), contents).stream().map(m -> t.definition().name() + "(" + m + ")").toList();
            }
            case Type t when t == Type.BOOL -> List.of(true, false).stream().filter(b -> !shapes.contains(new Shape.Literal(b))).map(Objects::toString).toList();
            default -> List.of(OTHERS);
        };
    }

    private boolean covers(Shape shape, Type type) {
        return switch (shape) {
            case Shape.Everything s -> true;
            case Shape.OfType s -> {
                int mark = types.mark();
                boolean fits = types.fits(type, s.type());
                types.undo(mark);
                yield fits;
            }
            case Shape.Content s -> type instanceof Named n && n.definition() == s.record() && s.content() == null;
            default -> false;
        };
    }
}
