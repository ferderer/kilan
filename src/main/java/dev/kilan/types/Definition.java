package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.syntax.Ast.Declaration;
import java.util.List;

/** A declared type and the names that are valid where it stands. There is one object for each declaration. */
public final class Definition {

    private final String name;
    private final Names names;
    private final Declaration syntax;
    /** The type parameters in their order. */
    List<Type.Parameter> parameters = List.of();
    /** Inside of a trait, the type that implements it. */
    final Type.Parameter self = new Type.Parameter("Self");

    Definition(String name, Names names, Declaration syntax) {
        this.name = name;
        this.names = names;
        this.syntax = syntax;
    }

    public String name() {
        return name;
    }

    public Names names() {
        return names;
    }

    public Declaration syntax() {
        return syntax;
    }

    public List<Type.Parameter> parameters() {
        return parameters;
    }

    public Type.Parameter self() {
        return self;
    }

    public boolean isFromLibrary(String module, String declaration) {
        return name.equals(declaration) && names.moduleName().equals(module);
    }

    @Override
    public String toString() {
        return name;
    }
}
