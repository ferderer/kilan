package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.syntax.Ast;
import dev.kilan.syntax.Ast.*;
import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Position;
import dev.kilan.types.Facts.Target;
import dev.kilan.types.Type.Named;
import java.lang.reflect.RecordComponent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks that nothing outlives the scope of a resource that it contains.
 *
 * <p>Every value has a level: the innermost 'with' block of the function whose resources it can contain, or 0. It must not leave this block.
 * Runs after all types are known, and only if the program has resources.
 */
final class Lifetimes {

    /** @param parameter whether something that the function has received can be part of the value */
    private record Bound(int level, boolean parameter) {

        static final Bound FREE = new Bound(0, false);

        Bound and(Bound other) {
            return new Bound(Math.max(level, other.level), parameter || other.parameter);
        }
    }

    private static final class Variable {

        /** The block that contains the variable. */
        final int declared;
        final int lambda;
        Bound bound;

        Variable(int declared, int lambda, Bound bound) {
            this.declared = declared;
            this.lambda = lambda;
            this.bound = bound;
        }
    }

    private final Types types;
    private final Facts facts;
    private final Map<Function, Boolean> creating = new IdentityHashMap<>();
    private final Map<Function, Definition> traits = new IdentityHashMap<>();
    private final Deque<Map<String, Variable>> blocks = new ArrayDeque<>();
    private List<Diagnostic> diagnostics;
    /** What ends the levels, for messages; level 0 is the function. */
    private List<String> levels = new ArrayList<>();
    /** The innermost level that a result can contain. */
    private int base;
    private int lambda;
    private Bound captured = Bound.FREE;
    private boolean ofTrait;

    Lifetimes(Types types, Facts facts) {
        this.types = types;
        this.facts = facts;
        types.traits().forEach(t -> types.functions(t).values().forEach(f -> traits.put(f, t)));
    }

    List<Diagnostic> check(Names file) {
        diagnostics = new ArrayList<>();
        for (Declaration declaration : file.file().syntax().declarations()) {
            switch (declaration) {
                case FunctionDeclaration d -> d.body().ifPresent(b -> function(types.function(d), b, false));
                case TestDeclaration d -> function(facts.function(d.function()), d.function().body().orElseThrow(), false);
                case ImplDeclaration d -> d.items().forEach(i -> {
                    if (i instanceof FunctionDeclaration f && facts.function(f) != null) {
                        f.body().ifPresent(b -> function(facts.function(f), b, true));
                    }
                });
                case TraitDeclaration d -> d.items().forEach(i -> {
                    if (i instanceof TraitFunction f) {
                        function(types.functions(types.definition(d)).get(f.signature().name()), f.body(), true);
                    }
                });
                default -> { }
            }
        }
        return diagnostics;
    }

    private void function(Function function, Block body, boolean ofTrait) {
        this.ofTrait = ofTrait;
        levels = new ArrayList<>(List.of(""));
        base = 0;
        lambda = 0;
        blocks.clear();
        blocks.push(new HashMap<>());
        if (function.receiver() != null) {
            declare("self", Bound.FREE);
        }
        function.parameters().forEach(p -> declare(p.name(), new Bound(0, true)));
        function.using().forEach(p -> declare(p.name(), Bound.FREE));
        statement(body);
    }

    private int current() {
        return levels.size() - 1;
    }

    private void declare(String name, Bound bound) {
        blocks.element().put(name, new Variable(current(), lambda, bound));
    }

    private Variable find(String name) {
        for (Map<String, Variable> block : blocks) {
            if (block.containsKey(name)) {
                return block.get(name);
            }
        }
        return null;
    }

    // Statements

    private void statement(Statement statement) {
        switch (statement) {
            case Block s -> {
                blocks.push(new HashMap<>());
                s.statements().forEach(this::statement);
                blocks.pop();
            }
            case Binding s -> declare(s.name(), bound(s.value()));
            case Assignment s -> {
                Bound value = bound(s.value());
                bound(s.target());
                store(s.target(), value, s.at(), false);
            }
            case If s -> {
                bound(s.condition());
                statement(s.then());
                s.otherwise().ifPresent(this::statement);
            }
            case While s -> {
                bound(s.condition());
                // Twice, because the end of the body can change what its beginning uses
                statement(s.body());
                statement(s.body());
            }
            case For s -> {
                Bound items = bound(s.items());
                blocks.push(new HashMap<>());
                declare(s.name(), items);
                statement(s.body());
                statement(s.body());
                blocks.pop();
            }
            case With s -> {
                levels.add("the 'with' block in line " + s.at().line());
                List<String> resources = new ArrayList<>();
                blocks.push(new HashMap<>());
                for (WithItem item : s.items()) {
                    switch (item) {
                        case Provision given -> {
                            Bound value = bound(given.value());
                            if (types.canHoldResource(type(given.value()))) {
                                resources.add("'" + given.name().orElseGet(() -> type(given.value()).toString()) + "'");
                            }
                            given.name().ifPresent(n -> declare(n, value.and(new Bound(current(), false))));
                        }
                        case Ast.Parameter required -> declare(required.name(), of(facts.services(required).getFirst()));
                    }
                }
                if (!resources.isEmpty()) {
                    levels.set(current(), levels.getLast() + " with " + String.join(", ", resources));
                }
                statement(s.body());
                blocks.pop();
                levels.removeLast();
            }
            case Return s -> s.value().ifPresent(v -> leaves(v, bound(v), "returned"));
            case Raise s -> leaves(s.error(), bound(s.error()), "raised");
            case Break s -> { }
            case Continue s -> { }
            case ExpressionStatement s -> bound(s.expression());
        }
    }

    private void leaves(Expression value, Bound bound, String how) {
        if (bound.level() > base) {
            error(value.at(), "this value can contain a resource that is closed before the value is " + how,
                levels.get(bound.level()) + " closes it; return what was read from it, or open it outside of the block");
        }
    }

    /** @param object whether the value goes into an object behind the place and not into the place itself */
    private void store(Expression place, Bound value, Position at, boolean object) {
        if (!types.canHoldResource(type(place))) {
            return;
        }
        Name root = place.root().orElse(null);
        Variable variable = root == null ? null : find(root.name());
        if (variable == null) {
            return;
        }
        if (object || types.behindObject(place, facts)) {
            if (value.level() > variable.bound.level()) {
                error(at, "'" + root.name() + "' can live longer than a resource in this value",
                    levels.get(value.level()) + " closes it");
            } else if (ofTrait && root.name().equals("self") && value.parameter()) {
                error(at, "the object behind 'self' can live longer than a resource in this value",
                    "whoever calls the trait cannot see that it is kept; let its type build on 'Value'");
            }
        } else if (value.level() > variable.declared) {
            error(at, "'" + root.name() + "' lives longer than a resource in this value", levels.get(value.level()) + " closes it");
        } else {
            variable.bound = variable.bound.and(value);
        }
    }

    // Expressions

    private Type type(Expression expression) {
        Type type = facts.type(expression);
        return type == null ? Type.Special.UNKNOWN : types.complete(type);
    }

    /** Checks an expression and finds out what its value can contain. */
    private Bound bound(Expression expression) {
        Bound bound = parts(expression);
        return types.canHoldResource(type(expression)) ? bound : Bound.FREE;
    }

    private Bound parts(Expression expression) {
        return switch (expression) {
            case Interpolation e -> {
                e.parts().forEach(this::bound);
                yield Bound.FREE;
            }
            case Name e -> {
                Variable variable = find(e.name());
                if (variable == null) {
                    Target target = facts.target(e);
                    if (isTask(e) && creates(target.function()) && types.canHoldResource(((Type.Function) type(e)).result())) {
                        error(e.at(), "'" + e.name() + "' returns a resource of its own, which is closed at the end of the task", "return what was read from it");
                    }
                    yield all(facts.services(e));
                }
                if (variable.lambda < lambda && types.canHoldResource(type(e))) {
                    captured = captured.and(variable.bound);
                }
                yield variable.bound;
            }
            case Member e -> facts.caseOf(e) != null ? Bound.FREE : bound(e.target());
            case Index e -> {
                bound(e.index());
                yield bound(e.target());
            }
            case RecordLiteral e -> {
                Bound all = Bound.FREE;
                for (FieldValue field : e.fields()) {
                    all = all.and(bound(field.value()));
                }
                yield all.and(created(e));
            }
            case TypeName e -> created(e);
            case ListLiteral e -> {
                Bound all = Bound.FREE;
                for (Item item : e.items()) {
                    all = all.and(bound(item.value()));
                    if (item.key().isPresent()) {
                        all = all.and(bound(item.key().get()));
                    }
                }
                yield all;
            }
            case Changed e -> bound(e.place());
            case Call e -> call(e);
            case Unary e -> bound(e.operand());
            case Binary e -> {
                bound(e.left());
                yield bound(e.right());
            }
            case Choice e -> {
                bound(e.condition());
                yield bound(e.then()).and(bound(e.otherwise()));
            }
            case Lambda e -> lambda(e);
            case Match e -> arms(e.arms(), bound(e.subject()));
            // An error can come from any call inside, so it can contain a resource of the current block
            case Catch e -> bound(e.expression()).and(arms(e.arms(), new Bound(current(), true)));
            case IntegerLiteral e -> Bound.FREE;
            case DecimalLiteral e -> Bound.FREE;
            case FloatLiteral e -> Bound.FREE;
            case BooleanLiteral e -> Bound.FREE;
            case CharLiteral e -> Bound.FREE;
            case ByteLiteral e -> Bound.FREE;
            case StringLiteral e -> Bound.FREE;
        };
    }

    /** A new resource belongs to the innermost block. */
    private Bound created(Expression expression) {
        return type(expression) instanceof Named n && types.isResource(n.definition()) ? new Bound(current(), false) : Bound.FREE;
    }

    private Bound arms(List<Arm> arms, Bound subject) {
        Bound all = Bound.FREE;
        for (Arm arm : arms) {
            blocks.push(new HashMap<>());
            names(arm.pattern(), subject);
            if (arm.body() instanceof ExpressionStatement s) {
                all = all.and(bound(s.expression()));
            } else {
                statement(arm.body());
            }
            blocks.pop();
        }
        return all;
    }

    private void names(Pattern pattern, Bound subject) {
        switch (pattern) {
            case VariablePattern p -> declare(p.name(), subject);
            case CasePattern p -> p.content().ifPresent(c -> names(c, subject));
            case LiteralPattern p -> { }
        }
    }

    private boolean isTask(Expression expression) {
        return facts.type(expression) != null && type(expression) instanceof Type.Function f && f.task();
    }

    /** A lambda contains what it uses from outside. */
    private Bound lambda(Lambda expression) {
        Bound outer = captured;
        int outerBase = base;
        captured = Bound.FREE;
        boolean task = isTask(expression);
        boolean supplied = facts.type(expression) != null && type(expression) instanceof Type.Function f && !f.using().isEmpty();
        if (task || supplied) {
            levels.add("the end of the callback in line " + expression.at().line());
        }
        // A task is a scope of its own, so its resources must not be in the result
        base = task ? current() - 1 : current();
        lambda++;
        blocks.push(new HashMap<>());
        expression.parameters().forEach(p -> declare(p, new Bound(current(), true)));
        if (expression.body() instanceof ExpressionStatement s) {
            leaves(s.expression(), bound(s.expression()), "returned");
        } else {
            statement(expression.body());
        }
        blocks.pop();
        lambda--;
        base = outerBase;
        if (task || supplied) {
            levels.removeLast();
        }
        Bound own = new Bound(Math.min(captured.level(), current()), captured.parameter());
        captured = outer.and(own);
        return own;
    }

    private Bound of(Service service) {
        return switch (service) {
            case null -> Bound.FREE;
            case Service.Given s -> new Bound(Math.min(s.level(), current()), false);
            case Service.Spread s -> new Bound(Math.min(s.level(), current()), false);
            case Service.Built s -> new Bound(Math.min(s.level(), current()), false);
            case Service.Collected s -> new Bound(Math.min(s.level(), current()), false);
        };
    }

    private Bound all(List<Service> services) {
        Bound all = Bound.FREE;
        for (Service service : services) {
            all = all.and(of(service));
        }
        return all;
    }

    private Bound call(Call call) {
        Target target = facts.target(call);
        if (target == null && facts.caseOf(call) != null) {
            return bound(call.arguments().getFirst()).and(created(call));
        }
        Bound services = all(facts.services(call));
        if (lambda > 0) {
            captured = captured.and(services);
        }
        for (Provision stated : call.using()) {
            services = services.and(bound(stated.value()));
        }
        List<Bound> arguments = call.arguments().stream().map(this::bound).toList();
        if (target == null) {
            // The result of a 'task fn' contains no resource that was created inside
            Bound all = bound(call.target()).and(services).and(isTask(call.target()) ? Bound.FREE : new Bound(current(), false));
            for (Bound argument : arguments) {
                all = all.and(argument);
            }
            return all;
        }
        Function function = target.function();
        Expression object = function.receiver() == null ? null : ((Member) call.target()).target();
        Bound receiver = object == null ? Bound.FREE : bound(object);
        Bound fresh = services.and(creates(function) ? new Bound(current(), false) : Bound.FREE);
        // What a function receives can be kept in every object that it changes
        if (object != null && (function.receiver().mutable() || types.showsObject(type(object)))) {
            store(object, others(arguments, -1).and(fresh), call.at(), !function.receiver().mutable() || types.isObject(type(object)));
        }
        for (int i = 0; i < arguments.size(); i++) {
            Expression argument = call.arguments().get(i);
            Bound others = others(arguments, i).and(receiver).and(fresh);
            if (argument instanceof Changed c) {
                store(c.place(), others, call.at(), types.isObject(type(c.place())));
            } else if (types.showsObject(type(argument))) {
                store(argument, others, call.at(), true);
            }
        }
        return others(arguments, -1).and(receiver).and(fresh);
    }

    private static Bound others(List<Bound> arguments, int except) {
        Bound all = Bound.FREE;
        for (int i = 0; i < arguments.size(); i++) {
            if (i != except) {
                all = all.and(arguments.get(i));
            }
        }
        return all;
    }

    // Which functions can create resources

    private boolean creates(Function function) {
        Boolean known = creating.get(function);
        if (known != null) {
            return known;
        }
        creating.put(function, false);
        boolean result = bodies(function).stream().anyMatch(this::createsIn);
        creating.put(function, result);
        return result;
    }

    /** The bodies that a call can reach: for a function of a trait those of all impls. */
    private List<Block> bodies(Function function) {
        List<Block> bodies = new ArrayList<>();
        Definition trait = traits.get(function);
        if (trait == null) {
            function.names().file().syntax().declarations().stream().filter(d -> d instanceof FunctionDeclaration f && f.signature() == function.syntax())
                .forEach(d -> ((FunctionDeclaration) d).body().ifPresent(bodies::add));
            return bodies;
        }
        TraitFunction inTrait = Types.body(trait, function.name());
        if (inTrait != null) {
            bodies.add(inTrait.body());
        }
        types.impls().stream().filter(i -> i.trait().definition() == trait).flatMap(i -> i.syntax().items().stream())
            .filter(i -> i instanceof FunctionDeclaration f && f.signature().name().equals(function.name()))
            .forEach(i -> ((FunctionDeclaration) i).body().ifPresent(bodies::add));
        return bodies;
    }

    private boolean createsIn(Object syntax) {
        return switch (syntax) {
            case Collection<?> all -> all.stream().anyMatch(this::createsIn);
            case Optional<?> content -> content.isPresent() && createsIn(content.get());
            case Expression e when isCreating(e) -> true;
            case Ast node -> {
                for (RecordComponent part : node.getClass().getRecordComponents()) {
                    try {
                        if (createsIn(part.getAccessor().invoke(node))) {
                            yield true;
                        }
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                }
                yield false;
            }
            default -> false;
        };
    }

    private boolean isCreating(Expression expression) {
        if (facts.caseOf(expression) != null) {
            return type(expression) instanceof Named n && types.isResource(n.definition());
        }
        if (!(expression instanceof Call call) || !types.canHoldResource(type(call)) && call.arguments().stream().noneMatch(a -> a instanceof Changed)) {
            return false;
        }
        Target target = facts.target(call);
        return target == null ? !isTask(call.target()) : creates(target.function());
    }

    private void error(Position at, String message, String hint) {
        if (diagnostics.stream().noneMatch(d -> d.at().equals(at) && d.message().equals(message))) {
            diagnostics.add(new Diagnostic(at, message, hint));
        }
    }
}
