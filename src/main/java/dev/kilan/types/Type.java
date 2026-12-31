package dev.kilan.types;

import dev.kilan.syntax.Ast.EnumDeclaration;
import dev.kilan.syntax.Ast.RecordDeclaration;
import dev.kilan.syntax.Ast.TraitDeclaration;
import dev.kilan.syntax.Position;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** The type of a value. */
public sealed interface Type {

    Type BOOL = new Basic("Bool");
    Type INT = new Basic("Int");
    Type DECIMAL = new Basic("Decimal");
    Type FLOAT = new Basic("Float");
    /** A Unicode scalar value. */
    Type CHAR = new Basic("Char");
    Type BYTE = new Basic("Byte");
    Type STRING = new Basic("String");
    /** The empty union, as in {@code InputIterator<T, none>}. */
    Type NONE = new Union(new LinkedHashSet<>(), null);

    enum Special implements Type {
        /** Not known, because something is wrong already or not checked yet. Fits everywhere. */
        UNKNOWN,
        /** The result of a function without '->'. */
        NOTHING,
        /** The type of 'return', 'raise', 'break' and 'continue': no value ever arrives. */
        NEVER;

        @Override
        public String toString() {
            return this == UNKNOWN ? "?" : "nothing";
        }
    }

    record Basic(String name) implements Type {

        @Override
        public String toString() {
            return name;
        }
    }

    /** A record, an enum or a trait. */
    record Named(Definition definition, List<Type> arguments) implements Type {

        boolean isRecord() {
            return definition.syntax() instanceof RecordDeclaration;
        }

        boolean isEnum() {
            return definition.syntax() instanceof EnumDeclaration;
        }

        boolean isTrait() {
            return definition.syntax() instanceof TraitDeclaration;
        }

        @Override
        public String toString() {
            return definition.name() + (arguments.isEmpty() ? "" : arguments.stream().map(Object::toString).collect(Collectors.joining(", ", "<", ">")));
        }
    }

    /** @param label the declared type that it was written as, or null; only for messages */
    record Union(Set<Type> members, Named label) implements Type {

        @Override
        public boolean equals(Object other) {
            return other instanceof Union union && union.members.equals(members);
        }

        @Override
        public int hashCode() {
            return members.hashCode();
        }

        @Override
        public String toString() {
            return label != null ? label.toString() : members.isEmpty() ? "none" : members.stream().map(Object::toString).collect(Collectors.joining(" | "));
        }
    }

    /** @param task whether it has captured only what several tasks can use at once */
    record Function(boolean task, List<Type> parameters, List<Type> using, Type result, Type raises) implements Type {

        @Override
        public String toString() {
            return (task ? "task fn" : "fn") + parameters.stream().map(Object::toString).collect(Collectors.joining(", ", "(", ")"))
                + (result == Special.NOTHING ? "" : " -> " + result)
                + (using.isEmpty() ? "" : using.stream().map(Object::toString).collect(Collectors.joining(", ", " using (", ")"))) + (raises.equals(NONE) ? "" : " raises " + raises);
        }
    }

    /** A type parameter inside of its declaration. Two parameters are equal only if they are the same. */
    final class Parameter implements Type {

        private final String name;
        List<Type> bounds = List.of();

        Parameter(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** {@code R.Position}, as long as {@code R} is not known. */
    record Associated(Type owner, String name) implements Type {

        @Override
        public String toString() {
            return owner instanceof Parameter p && p.name.equals("Self") ? name : owner + "." + name;
        }
    }

    /** A type that is still to be found, such as the type argument of a call. */
    final class Variable implements Type {

        final String name;
        final Position at;
        Type bound;

        Variable(String name, Position at) {
            this.name = name;
            this.at = at;
        }

        @Override
        public String toString() {
            return bound == null ? "_" : bound.toString();
        }
    }
}
