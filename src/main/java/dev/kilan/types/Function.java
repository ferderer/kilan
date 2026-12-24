package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.syntax.Ast.Signature;
import dev.kilan.syntax.Ast.Visibility;
import java.util.List;
import java.util.Map;

/**
 * A declared function with the types of its signature.
 *
 * @param scope the type names that are valid inside of it
 * @param typeParameters all parameters that a call has to find, including those of a surrounding trait or impl
 * @param receiver the parameter 'self', or null
 */
record Function(Names names, Signature syntax, Visibility visibility, Map<String, Type> scope, List<Type.Parameter> typeParameters, Argument receiver,
    List<Argument> parameters, List<Argument> using, Type result, Type raises) {

    record Argument(String name, Type type, boolean mutable) {}

    String name() {
        return syntax.name();
    }
}
