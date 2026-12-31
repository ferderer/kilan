package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.syntax.Ast;
import dev.kilan.syntax.Position;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** What the type checker has found out about each part of a program. Types can still contain variables, which are bound by now. */
public final class Facts {

    /** A function and the arguments for its type parameters. */
    public record Target(Function function, Map<Type.Parameter, Type> arguments) {}

    /** What an uppercase name stands for: a record, or a variant of an enum. */
    public record Case(Definition definition, String variant) {

        public String name() {
            return variant != null ? variant : definition.name();
        }
    }

    /** A place at which an error can leave a function, because nothing around it catches the error. */
    public record Exit(Names file, Position at, String cause, Type errors) {}

    final List<Exit> exits = new ArrayList<>();
    final Map<Ast.Expression, Type> types = new IdentityHashMap<>();
    final Map<Ast.Expression, Target> targets = new IdentityHashMap<>();
    final Map<Ast.Expression, Target> places = new IdentityHashMap<>();
    final Map<Ast, Case> cases = new IdentityHashMap<>();
    final Map<Ast.Pattern, Type> patterns = new IdentityHashMap<>();
    final Map<Ast.FunctionDeclaration, Function> functions = new IdentityHashMap<>();

    final Map<Ast, List<Service>> services = new IdentityHashMap<>();
    final Map<Ast.Expression, List<Service>> before = new IdentityHashMap<>();
    final Map<Ast.Parameter, Type.Parameter> anonymous = new IdentityHashMap<>();

    /** What a call, a function that is passed on, a 'with' or 'main' receives, in the order of its 'using'. Null where the call states the value. */
    public List<Service> services(Ast syntax) {
        return services.getOrDefault(syntax, List.of());
    }

    /** What must be built before a task with this callback starts, because it lives longer than the task. */
    public List<Service> before(Ast.Expression callback) {
        return before.getOrDefault(callback, List.of());
    }

    /** The unknown type of a service that is required by a trait, or null. */
    public Type.Parameter anonymous(Ast.Parameter service) {
        return anonymous.get(service);
    }

    /** Those of all functions and callbacks, except in tests. */
    public List<Exit> exits() {
        return exits;
    }

    public Type type(Ast.Expression expression) {
        return types.get(expression);
    }

    /** The function that a call, an index or the name of a function means, or null if a value is called. */
    public Target target(Ast.Expression expression) {
        return targets.get(expression);
    }

    /** The function that yields the place of an element. */
    public Target place(Ast.Index index) {
        return places.get(index);
    }

    /** The record or variant that an expression creates or a pattern looks for. */
    public Case caseOf(Ast syntax) {
        return cases.get(syntax);
    }

    /** The type that a pattern looks for. */
    public Type type(Ast.Pattern pattern) {
        return patterns.get(pattern);
    }

    /** The function of an impl or a test. */
    public Function function(Ast.FunctionDeclaration declaration) {
        return functions.get(declaration);
    }
}
