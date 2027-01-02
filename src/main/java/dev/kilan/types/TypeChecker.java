package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.names.Places;
import dev.kilan.names.Symbol;
import dev.kilan.syntax.Ast;
import dev.kilan.syntax.Ast.*;
import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Position;
import dev.kilan.types.Coverage.Shape;
import dev.kilan.types.Facts.Case;
import dev.kilan.types.Function.Argument;
import dev.kilan.types.Services.Answer;
import dev.kilan.types.Services.Entry;
import dev.kilan.types.Services.Level;
import dev.kilan.types.Services.Need;
import dev.kilan.types.Type.Named;
import dev.kilan.types.Type.Special;
import dev.kilan.types.Type.Union;
import dev.kilan.types.Types.Field;
import dev.kilan.types.Types.Impl;
import dev.kilan.types.Types.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Checks the types of one file. {@link Flow} and {@link Lifetimes} follow with what needs all of them.
 * Whatever depends on them has the type {@link Special#UNKNOWN} and causes no messages.
 */
public final class TypeChecker {

    /** @param lambda number of lambdas around the declaration */
    /** Whatever was declared below this depth of lambdas and levels of services enters the task from outside.
     *
     * @param escapes the errors around the callback, to which those of the services belong that are built before the task starts
     * @param before the services that are built before the task starts
     */
    private record Task(int lambda, int level, Task outer, List<Escape> escapes, List<Service> before) {}

    private record Entering(Position at, String name, Type type) {}

    private record Local(Type type, boolean mutable, int lambda) {}

    /** A type and the place where it comes from. */
    private record Found(Position at, Type type) {}

    /**
     * Errors that leave a call or a 'raise'.
     *
     * @param cause what raises them, for messages
     * @param uncaught what a 'catch' around it has left out, or an empty text
     */
    private record Escape(Position at, String cause, Type errors, String uncaught) {}

    /** All types of a program and what was found out about its parts. */
    public record Result(Types types, Facts facts) {}

    private static final String TEXT_HINT = "'chars' offers the characters of a text, 'bytes' its bytes in UTF-8";

    private final Types types;
    private final Facts facts;
    private final Services services;
    private final Coverage coverage;
    private final Names names;
    private final Map<Names, TypeChecker> checkers;
    private final List<Diagnostic> diagnostics;

    private final Map<ValueDeclaration, Type> constants = new IdentityHashMap<>();
    private final Deque<Map<String, Local>> blocks = new ArrayDeque<>();
    private final List<Type.Variable> open = new ArrayList<>();
    /** Those among them that name errors. If nothing determines them, there are none. */
    private final Set<Type.Variable> errors = new HashSet<>();
    private Map<String, Type> scope = Map.of();
    /** What 'return' has to deliver. */
    private Type result = Special.NOTHING;
    /** The values that a lambda returns, if its result is not known. Null outside of such a lambda. */
    private List<Found> returned;
    private List<Escape> escapes = new ArrayList<>();
    /** The 'using' of the function and the 'with' blocks around the current place. */
    private List<Level> levels = new ArrayList<>();
    /** Whether every service can be built here. */
    private boolean root = false;
    /** Whether the body of a test is being checked. */
    private boolean inTest = false;
    private int lambda = 0;
    /** The innermost callback for a task around the current place, or null. */
    private Task task;
    /** What enters a task. Its types are known only at the end of the function. */
    private final List<Entering> entering = new ArrayList<>();
    private boolean leavesLoop = false;

    private TypeChecker(Types types, Facts facts, Services services, Names names, Map<Names, TypeChecker> checkers, List<Diagnostic> diagnostics) {
        this.types = types;
        this.facts = facts;
        this.services = services;
        this.coverage = new Coverage(types);
        this.names = names;
        this.checkers = checkers;
        this.diagnostics = diagnostics;
    }

    /** Checks every file that has no other problems. */
    public static Result check(List<Names> files, Map<String, List<Diagnostic>> diagnostics) {
        Types types = new Types(files);
        Facts facts = new Facts();
        Services services = new Services(types, types.functions());
        Map<Names, TypeChecker> checkers = new HashMap<>();
        files.forEach(f -> checkers.put(f, new TypeChecker(types, facts, services, f, checkers, new ArrayList<>())));
        for (Names file : files) {
            List<Diagnostic> found = diagnostics.get(file.file().name());
            if (found.isEmpty()) {
                TypeChecker checker = checkers.get(file);
                checker.run();
                found.addAll(checker.diagnostics);
                if (found.isEmpty()) {
                    found.addAll(Flow.check(types, facts, file));
                }
            }
        }
        if (types.hasResources() && diagnostics.values().stream().allMatch(List::isEmpty)) {
            Lifetimes lifetimes = new Lifetimes(types, facts);
            files.forEach(f -> diagnostics.get(f.file().name()).addAll(lifetimes.check(f)));
        }
        Result result = new Result(types, facts);
        if (diagnostics.values().stream().allMatch(List::isEmpty)) {
            checkTests(files, result, diagnostics);
        }
        return result;
    }

    /** A 'test' depends only on the program, so that its result stays valid until something in the program changes. */
    private static void checkTests(List<Names> files, Result program, Map<String, List<Diagnostic>> diagnostics) {
        Reach reach = null;
        for (Names file : files) {
            for (Declaration declaration : file.file().syntax().declarations()) {
                if (declaration instanceof TestDeclaration t && !t.outside()) {
                    reach = reach == null ? new Reach(files, program) : reach;
                    List<String> way = reach.wayOutside(t);
                    if (way != null) {
                        diagnostics.get(file.file().name()).add(new Diagnostic(t.at(), "'" + t.name() + "' reaches the outside world: " + String.join(" -> ", way),
                            "give a replacement with 'with', or write 'verify' instead of 'test'"));
                    }
                }
            }
        }
    }

    private void run() {
        types.viewFrom(names);
        names.file().syntax().declarations().forEach(this::declaration);
        types.viewFrom(null);
    }

    // Declarations

    private void declaration(Declaration declaration) {
        switch (declaration) {
            case RecordDeclaration d -> {
                Definition definition = types.definition(d);
                within(types.scope(definition), () -> {
                    d.fields().forEach(f -> {
                        Type type = written(f.type());
                        f.defaultValue().ifPresent(v -> require(v, type));
                    });
                });
                if (cannotBeCreated(definition, new HashSet<>())) {
                    error(d.at(), "'" + d.name() + "' contains itself, so no value of it can be created", "use 'Option<" + d.name() + ">' or a collection");
                }
            }
            case EnumDeclaration d -> enumeration(d);
            case TypeDeclaration d -> {
                Definition definition = types.definition(d);
                if (types.isEndless(definition)) {
                    error(d.at(), "'" + d.name() + "' contains itself", "only a field of a record can contain the union again");
                    return;
                }
                within(types.scope(definition), () -> written(d.type()));
            }
            case TraitDeclaration d -> within(types.scope(types.definition(d)), () -> {
                d.bases().forEach(this::trait);
                for (TraitItem item : d.items()) {
                    switch (item) {
                        case AssociatedType a -> a.bounds().forEach(this::trait);
                        case Signature s -> signature(types.functions(types.definition(d)).get(s.name()));
                        case TraitFunction f -> {
                            Function function = types.functions(types.definition(d)).get(f.signature().name());
                            signature(function);
                            body(function, f.body());
                        }
                    }
                }
            });
            case ImplDeclaration d -> implementation(d);
            case FunctionDeclaration d -> {
                Function function = types.function(d);
                signature(function);
                d.body().ifPresent(b -> body(function, b));
            }
            case TestDeclaration d -> {
                Function function = types.function(names, d.function().signature(), d.function().visibility(), Map.of(), List.of());
                facts.functions.put(d.function(), function);
                inTest = true;
                body(function, d.function().body().orElseThrow());
                inTest = false;
            }
            case ValueDeclaration d -> {
                d.binding().type().ifPresent(this::written);
                constant(d);
                finish();
            }
        }
    }

    private void within(Map<String, Type> scope, Runnable content) {
        Map<String, Type> outer = this.scope;
        this.scope = scope;
        content.run();
        this.scope = outer;
        finish();
    }

    /** Whether the record needs a value of itself, so that none can be the first. */
    private boolean cannotBeCreated(Definition definition, Set<Definition> path) {
        if (!path.add(definition)) {
            return true;
        }
        Named type = new Named(definition, List.copyOf(definition.parameters));
        boolean endless = types.fields(type).stream().filter(f -> !f.hasDefault())
            .anyMatch(f -> types.resolve(f.type()) instanceof Named n && n.isRecord() && cannotBeCreated(n.definition(), path));
        path.remove(definition);
        return endless;
    }

    private void enumeration(EnumDeclaration declaration) {
        Type underlying = declaration.underlying().map(this::written).orElse(null);
        List<Field> fields = underlying instanceof Named n && n.isRecord() ? types.fields(n) : null;
        int number = declaration.variants().stream().findFirst().map(v -> v.values().size()).orElse(0);
        for (Variant variant : declaration.variants()) {
            int size = variant.values().size();
            if (underlying == null && size > 0) {
                error(variant.at(), "'" + variant.name() + "' has a value, but '" + declaration.name() + "' has no underlying type",
                    "write 'enum " + declaration.name() + ": Int'");
            } else if (underlying != null && fields == null && size != 1) {
                error(variant.at(), "'" + variant.name() + "' needs exactly one value of type '" + underlying + "'", "");
            } else if (fields != null && size > fields.size()) {
                error(variant.at(), "'" + variant.name() + "' has more values than '" + underlying + "' has fields", "");
            } else if (fields != null && size != number) {
                error(variant.at(), "'" + variant.name() + "' predefines " + Types.count(size, "field") + ", '" + declaration.variants().getFirst().name() + "' "
                    + number, "every variant of an enum predefines the same fields");
            } else if (underlying != null) {
                for (int i = 0; i < size; i++) {
                    require(variant.values().get(i), fields == null ? underlying : fields.get(i).type());
                }
            }
        }
        finish();
    }

    private void implementation(ImplDeclaration declaration) {
        Impl impl = types.implOf(declaration);
        if (impl == null) {
            if (types.convert(declaration.trait(), names, Map.of(), Types.Reporter.SILENT) instanceof Named n && !n.isTrait()) {
                error(declaration.trait().at(), "'" + n.definition().name() + "' is not a trait", "");
            }
            return;
        }
        within(impl.scope(), () -> {
            trait(declaration.trait());
            written(declaration.target());
        });
        Definition trait = impl.trait().definition();
        if (trait.isFromLibrary("skl", "Resource") && !(impl.target() instanceof Named n && n.isRecord())) {
            error(declaration.at(), "only a record can be a resource", "");
        }
        if (trait.isFromLibrary("skl", "ThreadSafe") && !(impl.target() instanceof Named n
                && (types.isResource(n.definition()) || n.definition().syntax() instanceof RecordDeclaration r && r.opaque()))) {
            error(declaration.at(), "'ThreadSafe' can be promised only for a resource or an opaque record", "the compiler finds it out for all other types");
        }
        String target = types.complete(impl.target()).toString();
        for (Impl other : types.impls()) {
            int mark = types.mark();
            if (other != impl && other.trait().definition() == trait && comesFirst(other, impl)
                && types.unify(fresh(other), fresh(impl))) {
                error(declaration.at(), "'" + trait.name() + "' is already implemented for '" + target + "'", "see '" + other.names().file().name() + "'");
            }
            types.undo(mark);
        }
        for (Named base : types.closure(impl.trait())) {
            if (base.definition() != trait && !types.fits(impl.target(), base)) {
                error(declaration.at(), "'" + target + "' does not implement '" + base + "'", "'" + trait.name() + "' builds on it"
                    + (base.definition().isFromLibrary("skl", "ThreadSafe") ? "; " + types.whyNotThreadSafe(impl.target()) : ""));
            }
        }
        Map<String, Function> wanted = new LinkedHashMap<>(types.functions(trait));
        Set<String> associated = ((TraitDeclaration) trait.syntax()).items().stream().filter(i -> i instanceof AssociatedType)
            .map(i -> ((AssociatedType) i).name()).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        for (ImplItem item : declaration.items()) {
            switch (item) {
                case TypeDefinition t -> {
                    if (!associated.remove(t.name())) {
                        error(t.at(), "'" + trait.name() + "' has no type '" + t.name() + "'", "");
                    }
                    within(impl.scope(), () -> written(t.type()));
                }
                case FunctionDeclaration f -> {
                    Function function = types.function(names, f.signature(), f.visibility(), impl.scope(), impl.parameters());
                    facts.functions.put(f, function);
                    Function declared = wanted.remove(f.signature().name());
                    if (declared == null) {
                        error(f.at(), "'" + trait.name() + "' has no function '" + f.signature().name() + "'", "declare it outside of the 'impl'");
                    } else if (Types.isFixed(trait, f.signature().name())) {
                        error(f.at(), "'" + trait.name() + "' does not allow to replace '" + f.signature().name() + "'", "only functions with 'default' can be replaced");
                    } else {
                        compare(impl, declared, function);
                    }
                    signature(function);
                    f.body().ifPresent(b -> body(function, b));
                }
            }
        }
        List<String> missing = new ArrayList<>(associated.stream().map(n -> "type " + n).toList());
        missing.addAll(wanted.keySet().stream().filter(n -> Types.body(trait, n) == null).map(n -> "fn " + n).toList());
        if (!missing.isEmpty()) {
            error(declaration.at(), "'" + target + "' does not implement all of '" + trait.name() + "'", "missing: " + String.join(", ", missing));
        }
    }

    private static boolean comesFirst(Impl first, Impl second) {
        int files = first.names().file().name().compareTo(second.names().file().name());
        return files < 0 || files == 0 && first.syntax().at().line() < second.syntax().at().line();
    }

    /** Trait arguments may differ, as in {@code FromItems<Int>} and {@code FromItems<String>}. */
    private Type fresh(Impl impl) {
        Map<Type.Parameter, Type> substitution = types.variables(impl.parameters(), impl.syntax().at());
        return new Type.Function(false, List.of(types.substitute(impl.target(), substitution), types.substitute(impl.trait(), substitution)), List.of(),
            Special.NOTHING, Type.NONE);
    }

    /** Whether a function of an impl has the signature that the trait asks for. */
    private void compare(Impl impl, Function declared, Function function) {
        Map<Type.Parameter, Type> substitution = new HashMap<>(Types.arguments(impl.trait()));
        substitution.put(impl.trait().definition().self, impl.target());
        int own = function.typeParameters().size() - impl.parameters().size();
        boolean same = declared.typeParameters().size() == own && declared.parameters().size() == function.parameters().size()
            && declared.syntax().returnsPlace() == function.syntax().returnsPlace()
            && (declared.receiver() == null) == (function.receiver() == null)
            && (declared.receiver() == null || declared.receiver().mutable() == function.receiver().mutable());
        if (same) {
            for (int i = 0; i < own; i++) {
                substitution.put(declared.typeParameters().get(i), function.typeParameters().get(impl.parameters().size() + i));
            }
            for (int i = 0; i < own; i++) {
                List<Type> a = declared.typeParameters().get(i).bounds;
                List<Type> b = function.typeParameters().get(impl.parameters().size() + i).bounds;
                same &= a.size() == b.size();
                for (int j = 0; same && j < a.size(); j++) {
                    same = types.unify(types.substitute(a.get(j), substitution), b.get(j));
                }
            }
            for (int i = 0; i < declared.parameters().size(); i++) {
                Argument a = declared.parameters().get(i);
                Argument b = function.parameters().get(i);
                same &= a.mutable() == b.mutable() && types.unify(types.substitute(a.type(), substitution), b.type());
            }
            same &= types.unify(types.substitute(declared.result(), substitution), function.result());
        }
        if (!same) {
            error(function.syntax().at(), "'" + function.name() + "' differs from its declaration in '" + impl.trait().definition().name() + "'",
                "expected '" + describe(declared, substitution) + "'");
        } else if (!types.errorsFit(function.raises(), types.substitute(declared.raises(), substitution))) {
            error(function.syntax().at(), "'" + function.name() + "' raises more than '" + impl.trait().definition().name() + "' declares",
                "expected '" + describe(declared, substitution) + "'");
        }
    }

    private String describe(Function function, Map<Type.Parameter, Type> substitution) {
        List<String> parameters = new ArrayList<>();
        if (function.receiver() != null) {
            parameters.add(function.receiver().mutable() ? "var self" : "self");
        }
        function.parameters().forEach(p -> parameters.add((p.mutable() ? "var " : "") + p.name() + ": " + types.complete(types.substitute(p.type(), substitution))));
        Type result = types.complete(types.substitute(function.result(), substitution));
        return "fn " + function.name() + "(" + String.join(", ", parameters) + ")"
            + (result == Special.NOTHING ? "" : " -> " + (function.syntax().returnsPlace() ? "var " : "") + result)
            + (function.raises().equals(Type.NONE) ? "" : " raises " + types.complete(types.substitute(function.raises(), substitution)));
    }

    private void signature(Function function) {
        within(function.scope(), () -> {
            Signature syntax = function.syntax();
            syntax.typeParameters().forEach(p -> p.bounds().forEach(this::trait));
            syntax.parameters().forEach(p -> p.type().ifPresent(this::written));
            syntax.using().forEach(p -> p.type().ifPresent(this::service));
            syntax.result().ifPresent(function.visibility().isProvided() ? this::service : this::written);
            if (function.visibility().isProvided()) {
                checkProvided(syntax.at(), function.result());
            }
            syntax.raises().ifPresent(this::raised);
        });
    }

    /** Converts a type of the source and reports what is wrong with it. */
    private Type written(Ast.Type syntax) {
        Type type = types.convert(syntax, names, scope, this::error);
        checkMembers(syntax);
        return type;
    }

    /** A service can be named by a trait, because the compiler knows the one type that is meant. */
    private Type service(Ast.Type syntax) {
        Type type = types.convert(syntax, names, scope, this::error);
        if (!(syntax instanceof AllType all ? isTrait(all.service()) : isTrait(syntax))) {
            checkMembers(syntax);
        }
        return type;
    }

    private boolean isTrait(Ast.Type syntax) {
        return types.convert(syntax, names, scope, Types.Reporter.SILENT) instanceof Named n && n.isTrait();
    }

    /** Reports traits that are used as types and what cannot be part of a union. */
    private void checkMembers(Ast.Type syntax) {
        if (isTrait(syntax)) {
            error(syntax.at(), "the trait '" + ((NamedType) syntax).name() + "' is not the type of a value", "use a type parameter, as in 'fn f<T: " + ((NamedType) syntax).name() + ">(value: T)'");
        }
        switch (syntax) {
            case UnionType u -> u.members().forEach(m -> {
                Type member = types.resolve(types.convert(m, names, scope, Types.Reporter.SILENT));
                if (member instanceof Named n && n.isTrait()) {
                    error(m.at(), "the trait '" + n.definition().name() + "' cannot be part of a union", "a value could belong to several members");
                } else if (member instanceof Type.Parameter || member instanceof Type.Function) {
                    error(m.at(), "'" + member + "' cannot be part of a union", "members are records, enums, basic types and other unions");
                }
                if (!isTrait(m)) {
                    checkMembers(m);
                }
            });
            case NamedType t -> t.arguments().forEach(this::checkMembers);
            case AllType t -> checkMembers(t.service());
            case FunctionType t -> {
                t.parameters().forEach(this::checkMembers);
                t.result().ifPresent(this::checkMembers);
                t.raises().ifPresent(r -> {
                    raised(r);
                    if (types.errors(types.convert(r, names, scope, Types.Reporter.SILENT)).stream().filter(e -> e instanceof Type.Parameter).count() > 1) {
                        error(r.at(), "a callback can have only one type parameter after 'raises'", "it stands for all errors that are not named");
                    }
                });
            }
        }
    }

    private void trait(Ast.Type syntax) {
        Type type = types.convert(syntax, names, scope, this::error);
        if (type != Special.UNKNOWN && !(type instanceof Named n && n.isTrait())) {
            error(syntax.at(), "'" + type + "' is not a trait", "");
        }
    }

    /** After 'raises' stand enums, unions of them and type parameters. */
    private void raised(Ast.Type syntax) {
        checkError(syntax.at(), types.convert(syntax, names, scope, this::error));
    }

    private boolean checkError(Position at, Type type) {
        for (Type member : type instanceof Union u ? u.members() : List.of(type)) {
            Type error = types.resolve(member);
            if (!(error instanceof Special || error instanceof Type.Parameter || error instanceof Type.Variable || error instanceof Named n && n.isEnum())) {
                error(at, "'" + types.complete(error) + "' is not an enum", "errors are values of enums");
                return false;
            }
        }
        return true;
    }

    private void body(Function function, Block body) {
        within(function.scope(), () -> {
            blocks.push(new HashMap<>());
            if (function.receiver() != null) {
                declare("self", function.receiver().type(), function.receiver().mutable());
            }
            function.parameters().forEach(p -> declare(p.name(), p.type(), p.mutable()));
            for (int i = 0; i < function.using().size(); i++) {
                declareService(function.syntax().using().get(i), function.using().get(i).type());
            }
            result = function.result();
            escapes = new ArrayList<>();
            enter(function);
            boolean completes = block(body);
            blocks.pop();
            if (!inTest) {
                checkEscapes(function.raises(), "'" + function.name() + "'");
            }
            if (completes && result != Special.NOTHING) {
                error(function.syntax().at(), "'" + function.name() + "' can end without 'return'", "every path must return a value of type '" + result + "'");
            }
        });
    }

    private void declareService(Ast.Parameter syntax, Type type) {
        Type anonymous = types.anonymous(type, syntax.name());
        if (anonymous != type) {
            facts.anonymous.put(syntax, (Type.Parameter) (anonymous instanceof Named n ? n.arguments().getFirst() : anonymous));
        }
        declare(syntax.name(), anonymous, false);
    }

    private void enter(Function function) {
        Level own = new Level();
        Services.needs(function).forEach(n -> own.entries.add(new Entry(n.name(), n.type(), n.all())));
        root = inTest || function.name().equals("main") && names.file().directory().isEmpty() && function.receiver() == null;
        levels = new ArrayList<>();
        if (root && !inTest) {
            // Nobody calls 'main', so the program itself provides what it needs
            levels.add(new Level());
            facts.services.put(function.syntax(), supply(function.syntax().at(), "'main'", Services.needs(function), Set.of()));
            levels.clear();
        }
        levels.add(own);
    }

    /** Finds a value for everything that is needed. The errors of 'provide' functions belong to the place that needs the service. */
    private List<Service> supply(Position at, String who, List<Need> needs, Set<String> stated) {
        List<Service> result = new ArrayList<>();
        for (Need need : needs) {
            if (need.name() != null && stated.contains(need.name())) {
                result.add(null);
                continue;
            }
            Answer answer = services.find(new Need(need.name(), types.complete(need.type()), need.all()), levels, root);
            if (answer.problem() != null) {
                error(at, who + " needs " + answer.problem(), answer.hint());
            } else {
                Map<Function, List<Escape>> builders = new LinkedHashMap<>();
                findBuilders(answer.plan(), builders);
                builders.forEach((p, places) -> places.add(new Escape(at, "'" + p.name() + "'", p.raises(), "")));
            }
            result.add(answer.plan());
            if (task != null && answer.plan() != null) {
                enter(at, answer.plan());
            }
        }
        return result;
    }

    /** Which 'provide' functions are called, and where their errors belong. What lives outside of a task is built before it starts. */
    private void findBuilders(Service service, Map<Function, List<Escape>> builders) {
        switch (service) {
            case Service.Given s -> { }
            case Service.Spread s -> { }
            case Service.Built s -> {
                Task before = null;
                for (Task t = task; t != null && s.level() < t.level(); t = t.outer()) {
                    before = t;
                }
                if (before == null) {
                    builders.putIfAbsent(s.provider(), escapes);
                    s.inputs().forEach(i -> findBuilders(i, builders));
                } else {
                    before.before().add(s);
                    for (Function provider : s.providers().toList()) {
                        builders.putIfAbsent(provider, before.escapes());
                    }
                }
            }
            case Service.Collected s -> s.elements().forEach(e -> findBuilders(e, builders));
        }
    }

    private Task enterTask(Expression callback, int lambda, List<Escape> outside) {
        List<Service> before = new ArrayList<>();
        facts.before.put(callback, before);
        return new Task(lambda, levels.size(), task, outside, before);
    }

    private void checkProvided(Position at, Type type) {
        Type provided = types.resolve(type);
        boolean collection = provided instanceof Named n && n.isRecord() && types.elementOf(n, at) != null;
        if (provided instanceof Type.Basic || provided instanceof Type.Function || collection) {
            error(at, "a value of type '" + types.complete(provided) + "' cannot be provided", "its type does not say what it means; put it into a record");
        }
    }

    /** Reports the errors that nobody has declared. */
    private void checkEscapes(Type declared, String where) {
        for (Escape escape : escapes) {
            facts.exits.add(new Facts.Exit(names, escape.at(), escape.cause(), escape.errors()));
            if (!types.errorsFit(escape.errors(), declared)) {
                List<Type> known = types.errors(declared);
                List<String> left = types.errors(escape.errors()).stream().filter(e -> !(e instanceof Type.Variable) && !known.contains(e)).map(Type::toString).toList();
                error(escape.at(), escape.cause() + " raises " + list(left) + ", which " + where + " does not declare",
                    (escape.uncaught().isEmpty() ? "handle it with 'catch'" : "'catch' has no arm for " + escape.uncaught() + "; add one") + ", or declare 'raises "
                        + String.join(" | ", left) + "'");
            }
        }
    }

    private void escape(Position at, String cause, Type errors) {
        escapes.add(new Escape(at, cause, errors, ""));
    }

    /** All type arguments must be known at the end of a function. */
    private void finish() {
        for (Type.Variable variable : open) {
            if (types.resolve(variable) instanceof Type.Variable) {
                if (errors.contains(variable)) {
                    variable.bound = Type.NONE;
                    continue;
                } else {
                    error(variable.at, "the type '" + variable.name + "' cannot be found", "state it, for example with a type for the variable");
                }
                variable.bound = Special.UNKNOWN;
            }
        }
        open.clear();
        errors.clear();
        Set<String> reported = new HashSet<>();
        for (Entering e : entering) {
            if (!types.isThreadSafe(e.type()) && reported.add(e.name())) {
                error(e.at(), "'" + e.name() + "' enters a 'task fn', but '" + types.complete(e.type()) + "' is not 'ThreadSafe'", types.whyNotThreadSafe(e.type()));
            }
        }
        entering.clear();
    }

    /** Remembers which services a task receives from outside, directly or for what is built inside of it. */
    private void enter(Position at, Service service) {
        switch (service) {
            case Service.Given s -> enter(at, s.level(), s.index());
            case Service.Spread s -> enter(at, s.level(), s.index());
            case Service.Built s -> {
                if (s.level() < task.level()) {
                    entering.add(new Entering(at, s.provider().name(), s.provider().result()));
                } else {
                    s.inputs().forEach(i -> enter(at, i));
                }
            }
            case Service.Collected s -> s.elements().forEach(e -> enter(at, e));
        }
    }

    private void enter(Position at, int level, int index) {
        if (level < task.level()) {
            Entry entry = levels.get(level).entries.get(index);
            entering.add(new Entering(at, entry.name() == null ? entry.type().toString() : entry.name(), entry.type()));
        }
    }

    private Type constant(ValueDeclaration declaration) {
        Type known = constants.get(declaration);
        if (known != null) {
            return known;
        }
        constants.put(declaration, Special.UNKNOWN);
        Binding binding = declaration.binding();
        Type type = binding.type().map(t -> require(binding.value(), types.convert(t, names, Map.of(), Types.Reporter.SILENT))).orElse(null);
        if (type == null) {
            type = types.complete(expression(binding.value(), null));
        } else {
            type = types.convert(binding.type().get(), names, Map.of(), Types.Reporter.SILENT);
        }
        constants.put(declaration, type);
        return type;
    }

    // Statements. Each method tells whether the statement can be completed, so that the next one is reached.

    private boolean block(Block block) {
        blocks.push(new HashMap<>());
        boolean completes = true;
        for (Statement statement : block.statements()) {
            if (!completes) {
                error(statement.at(), "this statement is never reached", "");
                completes = true;
            }
            completes = statement(statement);
        }
        blocks.pop();
        return completes;
    }

    private boolean statement(Statement statement) {
        switch (statement) {
            case Block s -> {
                return block(s);
            }
            case Binding s -> {
                Type type;
                if (s.type().isPresent()) {
                    type = written(s.type().get());
                    require(s.value(), type);
                } else {
                    type = value(s.value(), null);
                }
                declare(s.name(), type, s.mutable());
                return types.resolve(type) != Special.NEVER;
            }
            case Assignment s -> {
                Type place = expression(s.target(), null);
                checkChange(s.target());
                require(s.value(), place);
                return true;
            }
            case If s -> {
                require(s.condition(), Type.BOOL);
                boolean then = block(s.then());
                boolean otherwise = s.otherwise().map(this::statement).orElse(true);
                return then || otherwise;
            }
            case While s -> {
                require(s.condition(), Type.BOOL);
                boolean endless = s.condition() instanceof BooleanLiteral b && b.value();
                return loop(s.body()) || !endless;
            }
            case For s -> {
                Type items = throughRef(value(s.items(), null));
                List<Type> found = items == Special.UNKNOWN ? List.of(items, items) : types.itemOf(items, s.at());
                if (found == null) {
                    error(s.items().at(), "'for' cannot go through '" + types.complete(items) + "'", items == Type.STRING ? TEXT_HINT : "it needs a 'Forward' or an 'InputIterator'");
                    found = List.of(Special.UNKNOWN, Special.UNKNOWN);
                }
                Type item = found.getFirst();
                escape(s.items().at(), "this loop", found.getLast());
                blocks.push(new HashMap<>());
                declare(s.name(), item, false);
                loop(s.body());
                blocks.pop();
                return true;
            }
            case With s -> {
                blocks.push(new HashMap<>());
                Level level = new Level();
                levels.add(level);
                for (WithItem item : s.items()) {
                    switch (item) {
                        case Provision given -> {
                            Type type = value(given.value(), null);
                            given.name().ifPresent(name -> declare(name, type, false));
                            checkProvided(given.at(), type);
                            level.entries.add(new Entry(given.name().orElse(null), types.complete(type), false));
                        }
                        case Ast.Parameter required -> {
                            Type type = service(required.type().orElseThrow());
                            facts.services.put(required, supply(required.at(), "this block",
                                List.of(new Need(required.name(), type, required.type().get() instanceof AllType)), Set.of()));
                            declareService(required, type);
                        }
                    }
                }
                boolean completes = block(s.body());
                levels.removeLast();
                blocks.pop();
                return completes;
            }
            case Return s -> {
                returns(s);
                return false;
            }
            case Raise s -> {
                Type raised = types.resolve(value(s.error(), null));
                if (checkError(s.error().at(), raised)) {
                    escape(s.at(), "this statement", raised);
                }
                return false;
            }
            case Break s -> {
                leavesLoop = true;
                return false;
            }
            case Continue s -> {
                return false;
            }
            case ExpressionStatement s -> {
                return expressionStatement(s.expression());
            }
        }
    }

    /** Whether a 'break' leaves the loop. */
    private boolean loop(Block body) {
        boolean outer = leavesLoop;
        leavesLoop = false;
        block(body);
        boolean left = leavesLoop;
        leavesLoop = outer;
        return left;
    }

    private void returns(Return statement) {
        if (returned != null) {
            returned.add(new Found(statement.at(), statement.value().map(v -> value(v, null)).orElse(Special.NOTHING)));
        } else if (statement.value().isEmpty()) {
            if (types.resolve(result) != Special.NOTHING && types.resolve(result) != Special.UNKNOWN) {
                error(statement.at(), "'return' needs a value of type '" + types.complete(result) + "'", "");
            }
        } else if (types.resolve(result) == Special.NOTHING) {
            error(statement.value().get().at(), "this function returns nothing", "state the type of the result with '->'");
        } else {
            require(statement.value().get(), result);
        }
    }

    private boolean expressionStatement(Expression expression) {
        if (expression instanceof Match m) {
            return match(m, null, true) != Special.NEVER;
        }
        if (!(expression instanceof Call || expression instanceof Catch)) {
            value(expression, null);
            error(expression.at(), "this value is not used", expression instanceof Binary b && b.operator().equals("==") ? "an assignment is written with '='" : "");
            return true;
        }
        return types.resolve(expression(expression, null)) != Special.NEVER;
    }

    // Places

    private void checkChange(Expression place) {
        String reason = whyFixed(place);
        if (reason != null) {
            Name root = place.root().orElseThrow();
            error(place.at(), "'" + root.name() + "' cannot be changed", reason);
        }
    }

    /** Why a place cannot be changed, or null if it can. */
    private String whyFixed(Expression place) {
        return switch (place) {
            case Name e -> {
                Local local = find(e.name());
                yield local == null ? "only variables declared with 'var' can"
                    : local.lambda() < lambda ? "a lambda works with a copy; return the new value instead"
                    : local.mutable() ? null
                    : e.name().equals("self") ? "write 'var self' in the signature" : "declare it with 'var'";
            }
            case Member e -> behindRef(e.target()) ? null
                : types.resolve(typeOf(e.target())) instanceof Named n && n.isEnum() ? "the fields of an enum are fixed" : whyFixed(e.target());
            case Index e -> behindRef(e.target()) ? null : whyFixed(e.target());
            case Call e when e.target() instanceof Member m -> !places.contains(e) ? "'" + m.name() + "' returns a value, not a place"
                : behindRef(m.target()) ? null : whyFixed(m.target());
            default -> "";
        };
    }

    /** Calls that return a place. */
    private final Set<Expression> places = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    private Type typeOf(Expression expression) {
        return facts.types.getOrDefault(expression, Special.UNKNOWN);
    }

    private boolean behindRef(Expression expression) {
        Type type = types.resolve(typeOf(expression));
        return type == Special.UNKNOWN || types.isObject(type);
    }

    private static boolean isRef(Type type) {
        return type instanceof Named n && n.definition().isFromLibrary("skl", "Ref");
    }

    /** The dot goes through a reference to its content. */
    private Type throughRef(Type type) {
        Type resolved = types.resolve(type);
        return isRef(resolved) ? throughRef(((Named) resolved).arguments().getFirst()) : resolved;
    }

    // Expressions

    /** Checks an expression against the type that is expected here. */
    private Type require(Expression expression, Type expected) {
        Type type = expression(expression, expected);
        if (!types.fits(type, expected)) {
            mismatch(expression.at(), expected, type);
        }
        return type;
    }

    private void mismatch(Position at, Type expected, Type actual) {
        Type to = types.complete(expected);
        Type from = types.complete(actual);
        if (from == Special.NOTHING) {
            error(at, "this call returns nothing", "expected '" + to + "'");
            return;
        }
        if (from instanceof Type.Function f && !f.task()) {
            Type.Function forTask = new Type.Function(true, f.parameters(), f.using(), f.result(), f.raises());
            if (types.fits(forTask, expected)) {
                error(at, "expected a 'task fn', found '" + from + "'", "state the type '" + forTask + "' where the function comes from");
                return;
            }
        }
        String hint = "";
        if (from instanceof Named n && n.isEnum() && types.underlying(n.definition()) != null && types.fits(types.underlying(n.definition()), to)) {
            hint = "'.value' is the value below the enum";
        } else if (isRef(from) && types.fits(throughRef(from), to)) {
            hint = "'snapshot' returns the content";
        } else if (to instanceof Type.Basic && from instanceof Union u && u.members().stream().anyMatch(m -> m instanceof Named n && n.definition().isFromLibrary("skl", "None"))) {
            hint = "the value can be missing; use 'match' or 'or'";
        } else if (to == Type.DECIMAL && from == Type.INT) {
            hint = "a 'Decimal' is written with a point, as in '1.0'";
        } else if (to == Type.FLOAT && (from == Type.INT || from == Type.DECIMAL)) {
            hint = "a 'Float' is written with an exponent, as in '1.0e0'; 'to_float' converts a value";
        } else if (to == Type.DECIMAL && from == Type.FLOAT) {
            hint = "'to_decimal' converts a value";
        } else if (to == Type.CHAR && from == Type.STRING) {
            hint = "a character is written like 'a'";
        } else if (to == Type.BYTE && (from == Type.CHAR || from == Type.INT)) {
            hint = "a byte is written like b'a' or b'\\xFF'";
        } else if (to == Type.STRING && from instanceof Type.Basic) {
            hint = "write \"{value}\"";
        }
        if (to instanceof Named a && from instanceof Named b && a.definition() != b.definition() && a.definition().name().equals(b.definition().name())) {
            hint = "one is declared in '" + a.definition().names().file().name() + "', the other in '" + b.definition().names().file().name() + "'";
        }
        error(at, "expected '" + to + "', found '" + from + "'", hint);
    }

    /** An expression that must deliver a value. */
    private Type value(Expression expression, Type expected) {
        Type type = expression(expression, expected);
        if (types.resolve(type) == Special.NOTHING) {
            error(expression.at(), "this call returns nothing", "");
            return Special.UNKNOWN;
        }
        return type;
    }

    private Type expression(Expression expression, Type expected) {
        Type type = find(expression, expected == null ? null : types.resolve(expected));
        facts.types.put(expression, type);
        return type;
    }

    /** @param expected the type that is wanted here, or null; it helps to find types, but the caller compares */
    private Type find(Expression expression, Type expected) {
        return switch (expression) {
            case IntegerLiteral e -> Type.INT;
            case DecimalLiteral e -> Type.DECIMAL;
            case FloatLiteral e -> Type.FLOAT;
            case BooleanLiteral e -> Type.BOOL;
            case CharLiteral e -> Type.CHAR;
            case ByteLiteral e -> Type.BYTE;
            case StringLiteral e -> Type.STRING;
            case Interpolation e -> {
                for (Expression part : e.parts()) {
                    Type type = types.resolve(value(part, null));
                    if (type instanceof Type.Function) {
                        error(part.at(), "a function has no text", "");
                    }
                }
                yield Type.STRING;
            }
            case RecordLiteral e -> recordLiteral(e, expected);
            case ListLiteral e -> listLiteral(e, expected);
            case Name e -> name(e, expected);
            case TypeName e -> {
                Case found = caseOf(e.name(), null);
                if (found == null) {
                    error(e.at(), "'" + e.name() + "' is a type, not a value", "");
                }
                facts.cases.put(e, found);
                yield caseWithout(e.at(), found, e.arguments(), expected);
            }
            case Member e -> member(e, expected);
            case Changed e -> expression(e.place(), expected);
            case Index e -> index(e);
            case Call e -> call(e, expected);
            case Unary e -> unary(e);
            case Binary e -> binary(e);
            case Choice e -> {
                require(e.condition(), Type.BOOL);
                yield join(List.of(new Found(e.then().at(), value(e.then(), expected)), new Found(e.otherwise().at(), value(e.otherwise(), expected))), expected);
            }
            case Lambda e -> lambda(e, expected);
            case Match e -> match(e, expected, false);
            case Catch e -> caught(e, expected);
        };
    }

    /** The common type of several values, one of which arrives. The compiler does not invent a union. */
    private Type join(List<Found> values, Type expected) {
        Type common = Special.NEVER;
        for (Found value : values) {
            if (expected != null && types.fits(value.type(), expected)) {
                continue;
            }
            if (expected != null) {
                mismatch(value.at(), expected, value.type());
                return Special.UNKNOWN;
            }
            if (types.fits(value.type(), common) && types.resolve(common) != Special.NEVER) {
                continue;
            }
            if (!types.fits(common, value.type())) {
                error(value.at(), "this value is '" + types.complete(value.type()) + "', the one before '" + types.complete(common) + "'",
                    "state the type that is wanted, as in 'const value: Int | String = ...'");
                return Special.UNKNOWN;
            }
            common = value.type();
        }
        boolean arrives = values.stream().anyMatch(v -> types.resolve(v.type()) != Special.NEVER);
        return expected != null && arrives ? expected : common;
    }

    // Names

    private void declare(String name, Type type, boolean mutable) {
        if (!name.startsWith("_")) {
            blocks.element().put(name, new Local(type, mutable, lambda));
        }
    }

    private Local find(String name) {
        for (Map<String, Local> block : blocks) {
            if (block.containsKey(name)) {
                return block.get(name);
            }
        }
        return null;
    }

    private Type name(Name name, Type expected) {
        Local local = find(name.name());
        if (local != null) {
            if (task != null && local.lambda() < task.lambda()) {
                entering.add(new Entering(name.at(), name.name(), local.type()));
            }
            return local.type();
        }
        Symbol symbol = names.find(name.name());
        if (symbol == null) {
            return Special.UNKNOWN;
        }
        if (symbol.declaration() instanceof ValueDeclaration d) {
            return checkers.values().stream().filter(c -> c.names.file() == symbol.file()).findFirst().orElseThrow().constant(d);
        }
        if (symbol.declaration() instanceof FunctionDeclaration d) {
            Function function = types.function(d);
            if (function.parameters().stream().anyMatch(Argument::mutable)) {
                error(name.at(), "'" + name.name() + "' changes its arguments and cannot be passed on", "");
                return Special.UNKNOWN;
            }
            Map<Type.Parameter, Type> substitution = instantiate(function, name.at());
            facts.targets.put(name, new Facts.Target(function, substitution));
            // What it needs comes from here, except for what its caller supplies
            List<Type> supplied = expected instanceof Type.Function f ? f.using() : List.of();
            boolean forTask = expected instanceof Type.Function f && f.task();
            if (!function.using().isEmpty()) {
                Task outer = task;
                task = forTask ? enterTask(name, lambda, escapes) : outer;
                levels.add(callerOf(supplied));
                facts.services.put(name, supply(name.at(), "'" + name.name() + "'", Services.needs(function), Set.of()));
                levels.removeLast();
                task = outer;
            }
            return types.substitute(new Type.Function(forTask, function.parameters().stream().map(Argument::type).toList(),
                supplied, function.result(), function.raises()), substitution);
        }
        return Special.UNKNOWN;
    }

    /** The values that the caller of a callback supplies. */
    private static Level callerOf(List<Type> using) {
        Level level = new Level();
        using.forEach(t -> level.entries.add(new Entry(null, t, false)));
        return level;
    }

    private Map<Type.Parameter, Type> instantiate(Function function, Position at) {
        Map<Type.Parameter, Type> substitution = types.variables(function.typeParameters(), at);
        watch(substitution, function);
        return substitution;
    }

    /** Remembers the variables that must be found. */
    private void watch(Map<Type.Parameter, Type> substitution, Function function) {
        for (Type.Parameter parameter : function.typeParameters()) {
            if (substitution.get(parameter) instanceof Type.Variable variable) {
                open.add(variable);
                if (namesErrors(parameter, function)) {
                    errors.add(variable);
                }
            }
        }
    }

    /** Whether the parameter stands after a 'raises', of the function or of a callback. */
    private static boolean namesErrors(Type.Parameter parameter, Function function) {
        Set<Type> raised = new HashSet<>();
        collect(function.raises(), raised);
        function.parameters().stream().filter(p -> p.type() instanceof Type.Function).forEach(p -> collect(((Type.Function) p.type()).raises(), raised));
        return raised.contains(parameter);
    }

    private static void collect(Type type, Set<Type> used) {
        switch (type) {
            case Type.Parameter t -> used.add(t);
            case Named t -> t.arguments().forEach(a -> collect(a, used));
            case Union t -> t.members().forEach(m -> collect(m, used));
            case Type.Function t -> {
                t.parameters().forEach(p -> collect(p, used));
                collect(t.result(), used);
                collect(t.raises(), used);
            }
            case Type.Associated t -> collect(t.owner(), used);
            default -> { }
        }
    }

    // Records and variants

    private Case caseOf(String name, String owner) {
        if (owner == null) {
            Symbol variant = names.enumWith(name);
            Symbol symbol = variant != null ? variant : names.find(name);
            Definition definition = symbol == null ? null : types.definition(symbol.declaration());
            return definition == null ? null : new Case(definition, variant != null ? name : null);
        }
        Symbol symbol = names.find(owner);
        Definition definition = symbol == null ? null : types.definition(symbol.declaration());
        if (definition == null) {
            return null;
        }
        if (definition.syntax() instanceof EnumDeclaration) {
            return new Case(definition, name);
        }
        Symbol record = definition.names().find(name);
        return record == null || types.definition(record.declaration()) == null ? null : new Case(types.definition(record.declaration()), null);
    }

    /** The type of the new value. Expected types give the type arguments, as in {@code const none: Option<Int> = Some(1)}. */
    private Named created(Position at, Definition definition, List<Ast.Type> written, Type expected) {
        List<Type> arguments = new ArrayList<>();
        if (!written.isEmpty() && written.size() != definition.parameters.size()) {
            error(at, "'" + definition.name() + "' needs " + Types.count(definition.parameters.size(), "type argument"), "");
        }
        boolean given = written.size() == definition.parameters.size();
        for (int i = 0; i < definition.parameters.size(); i++) {
            Type.Variable variable = new Type.Variable(definition.parameters.get(i).toString(), at);
            open.add(variable);
            arguments.add(given ? written(written.get(i)) : variable);
            if (given) {
                variable.bound = arguments.get(i);
            }
        }
        Named type = new Named(definition, arguments);
        if (expected != null) {
            for (Type member : expected instanceof Union u ? List.copyOf(u.members()) : List.of(expected)) {
                if (types.resolve(member) instanceof Named n && n.definition() == definition) {
                    types.unify(type, n);
                }
            }
        }
        return type;
    }

    /** The fields that a new value still needs: all of a record, the free ones of a variant. */
    private List<Field> freeFields(Named type, String variant) {
        if (variant == null) {
            return types.fields(type);
        }
        Variant declared = ((EnumDeclaration) type.definition().syntax()).variants().stream().filter(v -> v.name().equals(variant)).findFirst().orElse(null);
        if (declared == null || !(types.underlying(type.definition()) instanceof Named n) || !n.isRecord()) {
            return List.of();
        }
        List<Field> fields = types.fields(n);
        return fields.subList(Math.min(declared.values().size(), fields.size()), fields.size());
    }

    /** A record or variant that is written as its name only. */
    private Type caseWithout(Position at, Case found, List<Ast.Type> arguments, Type expected) {
        if (found == null) {
            return Special.UNKNOWN;
        }
        if (!(found.definition().syntax() instanceof RecordDeclaration || found.variant() != null)) {
            error(at, "'" + found.name() + "' is a type, not a value", "");
            return Special.UNKNOWN;
        }
        Named type = created(at, found.definition(), arguments, expected);
        requireFields(at, found, freeFields(type, found.variant()), Set.of());
        return type;
    }

    private void requireFields(Position at, Case found, List<Field> fields, Set<String> given) {
        List<String> missing = fields.stream().filter(f -> !f.hasDefault() && !given.contains(f.name())).map(f -> "'" + f.name() + "'").toList();
        if (!missing.isEmpty()) {
            error(at, "'" + found.name() + "' needs " + String.join(" and ", missing),
                fields.size() == 1 && found.variant() == null ? "write '" + found.name() + "(...)'"
                    : "write '" + found.name() + " { " + fields.stream().filter(f -> !f.hasDefault()).map(f -> f.name() + ": ...").collect(Collectors.joining(", ")) + " }'");
        }
    }

    private Type recordLiteral(RecordLiteral literal, Type expected) {
        Case target;
        Named type;
        if (literal.type().isPresent()) {
            NamedType written = literal.type().get();
            target = written.member().isPresent() ? caseOf(written.member().get(), written.name()) : caseOf(written.name(), null);
            if (target == null) {
                literal.fields().forEach(f -> value(f.value(), null));
                return Special.UNKNOWN;
            }
            if (!(target.definition().syntax() instanceof RecordDeclaration || target.variant() != null)) {
                error(literal.at(), "'" + target.name() + "' is not a record", "");
                return Special.UNKNOWN;
            }
            type = created(literal.at(), target.definition(), written.arguments(), expected);
        } else {
            List<Named> records = expected == null ? List.of() : (expected instanceof Union u ? List.copyOf(u.members()) : List.of(expected)).stream()
                .map(types::resolve).filter(t -> t instanceof Named n && n.isRecord() && !types.fields(n).isEmpty()).map(t -> (Named) t).toList();
            if (records.size() != 1) {
                literal.fields().forEach(f -> value(f.value(), null));
                if (expected != Special.UNKNOWN) {
                    error(literal.at(), "the type of this record is not known", "write its name before the '{'");
                }
                return Special.UNKNOWN;
            }
            type = records.getFirst();
            target = new Case(type.definition(), null);
        }
        facts.cases.put(literal, target);
        List<Field> fields = freeFields(type, target.variant());
        Set<String> given = new HashSet<>();
        for (FieldValue value : literal.fields()) {
            Optional<Field> field = fields.stream().filter(f -> f.name().equals(value.name())).findFirst();
            given.add(value.name());
            if (field.isPresent()) {
                require(value.value(), field.get().type());
            } else {
                value(value.value(), null);
                boolean predefined = target.variant() != null && types.underlying(type.definition()) instanceof Named n
                    && types.fields(n).stream().anyMatch(f -> f.name().equals(value.name()));
                error(value.at(), predefined ? "'" + target.name() + "' predefines '" + value.name() + "'" : "'" + target.name() + "' has no field '" + value.name() + "'",
                    fields.isEmpty() ? "" : "its fields are " + list(fields.stream().map(Field::name).toList()));
            }
        }
        requireFields(literal.at(), target, fields, given);
        return type;
    }

    private static String list(List<String> names) {
        List<String> quoted = names.stream().map(n -> "'" + n + "'").toList();
        return quoted.size() < 2 ? String.join("", quoted)
            : String.join(", ", quoted.subList(0, quoted.size() - 1)) + " and " + quoted.getLast();
    }

    private Type listLiteral(ListLiteral literal, Type expected) {
        Type collection = null;
        Type element = null;
        for (Type member : expected == null ? List.<Type>of() : expected instanceof Union u ? List.copyOf(u.members()) : List.of(expected)) {
            Type candidate = types.resolve(member);
            if (element == null && candidate instanceof Named n && n.isRecord()) {
                element = types.elementOf(candidate, literal.at());
                collection = element == null ? null : candidate;
            }
        }
        Definition entry = types.library("skl.collections", "Entry");
        List<Found> values = new ArrayList<>();
        for (Item item : literal.items()) {
            if (item.key().isPresent()) {
                boolean known = isEntry(element);
                Type key = known ? ((Named) element).arguments().get(0) : null;
                Type value = known ? ((Named) element).arguments().get(1) : null;
                Type foundKey = known ? require(item.key().get(), key) : value(item.key().get(), null);
                Type foundValue = known ? require(item.value(), value) : value(item.value(), null);
                Type pair = known ? element : new Named(entry, List.of(foundKey, foundValue));
                values.add(new Found(item.at(), pair));
            } else {
                values.add(new Found(item.at(), element == null || isEntry(element) ? value(item.value(), null) : require(item.value(), element)));
            }
        }
        if (collection != null) {
            if (isEntry(element)) {
                literal.items().stream().filter(i -> i.key().isEmpty()).findFirst()
                    .ifPresent(i -> error(i.at(), "'" + types.complete(expected) + "' needs a key for every value", "write 'key: value'"));
            } else {
                literal.items().stream().filter(i -> i.key().isPresent()).findFirst()
                    .ifPresent(i -> error(i.at(), "'" + types.complete(expected) + "' has no keys", ""));
            }
            return collection;
        }
        if (expected == Special.UNKNOWN) {
            return expected;
        }
        if (literal.items().isEmpty()) {
            if (expected == null || expected instanceof Type.Variable) {
                error(literal.at(), "the type of this empty collection is not known", "state it, as in 'const names: Vector<String> = []'");
            } else {
                error(literal.at(), "expected '" + types.complete(expected) + "', found a collection", "");
            }
            return Special.UNKNOWN;
        }
        return new Named(types.library("skl.collections", "Vector"), List.of(join(values, null)));
    }

    private static boolean isEntry(Type type) {
        return type instanceof Named n && n.definition().isFromLibrary("skl.collections", "Entry");
    }

    // After a dot

    private Type member(Member member, Type expected) {
        if (member.target() instanceof TypeName t && Character.isUpperCase(member.name().charAt(0))) {
            Case found = caseOf(member.name(), t.name());
            facts.cases.put(member, found);
            return caseWithout(member.at(), found, t.arguments(), expected);
        }
        Type type = throughRef(value(member.target(), null));
        Type field = field(type, member.name(), member.at());
        if (field != null) {
            return field;
        }
        boolean function = types.method(type, member.name(), member.at()) != null;
        error(member.at(), "'" + types.complete(type) + "' has no field '" + member.name() + "'",
            function ? "it is a function; write '." + member.name() + "(...)'" : fieldsOf(type));
        return Special.UNKNOWN;
    }

    private String fieldsOf(Type type) {
        List<String> fields = type instanceof Named n && n.isRecord() && !isClosed(n) ? types.fields(n).stream().map(Field::name).toList() : List.of();
        return type instanceof Union ? "use 'match' to find out which of its types it is" : fields.isEmpty() ? "" : "its fields are " + list(fields);
    }

    private boolean isClosed(Named type) {
        return type.definition().syntax() instanceof RecordDeclaration r && r.opaque() && !type.definition().names().isSameModule(names);
    }

    /** The type of a field, {@code UNKNOWN} after a message, or null if there is none. */
    private Type field(Type type, String name, Position at) {
        if (type == Special.UNKNOWN) {
            return type;
        }
        if (type instanceof Type.Variable) {
            error(at, "the type of this value is not known yet", "state the type of the variable");
            return Special.UNKNOWN;
        }
        if (!(type instanceof Named named)) {
            return null;
        }
        if (named.isEnum()) {
            Type underlying = types.underlying(named.definition());
            return underlying instanceof Named n && n.isRecord() ? field(underlying, name, at)
                : underlying != null && name.equals("value") ? underlying : null;
        }
        Type found = types.fields(named).stream().filter(f -> f.name().equals(name)).map(Field::type).findFirst().orElse(null);
        if (found != null && isClosed(named)) {
            error(at, "'" + named.definition().name() + "' is opaque", "only its module '" + named.definition().names().moduleName() + "' can see its fields");
            return Special.UNKNOWN;
        }
        return found;
    }

    private Type index(Index index) {
        Type type = throughRef(value(index.target(), null));
        if (type == Special.UNKNOWN) {
            value(index.index(), null);
            return type;
        }
        Method method = types.method(type, "at", index.at());
        if (method == null || method.function().parameters().size() != 1) {
            value(index.index(), null);
            error(index.at(), "'" + types.complete(type) + "' has no elements to access with '[...]'", type == Type.STRING ? TEXT_HINT : "it would need a function 'at'");
            return Special.UNKNOWN;
        }
        facts.targets.put(index, new Facts.Target(method.function(), method.substitution()));
        Method place = types.method(type, "place", index.at());
        if (place != null) {
            facts.places.put(index, new Facts.Target(place.function(), place.substitution()));
        }
        require(index.index(), types.substitute(method.function().parameters().getFirst().type(), method.substitution()));
        return types.substitute(method.function().result(), method.substitution());
    }

    // Calls

    private Type call(Call call, Type expected) {
        return switch (call.target()) {
            case TypeName t -> construct(call, caseOf(t.name(), null), t.arguments(), expected);
            case Member m when m.target() instanceof TypeName t && Character.isUpperCase(m.name().charAt(0)) ->
                construct(call, caseOf(m.name(), t.name()), t.arguments(), expected);
            case Member m -> methodCall(call, m, expected);
            case Name n when find(n.name()) == null && names.find(n.name()) != null && names.find(n.name()).declaration() instanceof FunctionDeclaration d -> {
                Function function = types.function(d);
                Map<Type.Parameter, Type> substitution = types.variables(function.typeParameters(), call.at());
                yield invoke(call, function, substitution, expected);
            }
            default -> callValue(call, value(call.target(), null), expected);
        };
    }

    private Type unknown(Call call) {
        call.arguments().forEach(a -> {
            if (!(a instanceof Lambda)) {
                value(a, null);
            }
        });
        return Special.UNKNOWN;
    }

    /** {@code Some(1)}: a record with exactly one field. */
    private Type construct(Call call, Case target, List<Ast.Type> arguments, Type expected) {
        if (target == null) {
            return unknown(call);
        }
        if (target.variant() != null || !(target.definition().syntax() instanceof RecordDeclaration)) {
            unknown(call);
            error(call.at(), target.variant() != null ? "'" + target.name() + "' takes no value in parentheses" : "'" + target.name() + "' is not a record",
                target.variant() != null ? "write free fields as '" + target.name() + " { field: value }'" : "");
            return Special.UNKNOWN;
        }
        facts.cases.put(call, target);
        Named type = created(call.at(), target.definition(), arguments, expected);
        List<Field> fields = types.fields(type);
        if (fields.size() != 1) {
            unknown(call);
            error(call.at(), "'" + target.name() + "' has " + (fields.isEmpty() ? "no fields" : Types.count(fields.size(), "field")),
                fields.isEmpty() ? "write '" + target.name() + "'" : "name them: '" + target.name() + " { "
                    + fields.stream().map(f -> f.name() + ": ...").collect(Collectors.joining(", ")) + " }'");
        } else if (call.arguments().size() != 1) {
            unknown(call);
            error(call.at(), "'" + target.name() + "' needs exactly one value", "");
        } else {
            require(call.arguments().getFirst(), fields.getFirst().type());
        }
        return type;
    }

    private Type methodCall(Call call, Member member, Type expected) {
        if (member.target() instanceof TypeName t && scope.get(t.name()) instanceof Type.Parameter p) {
            Method function = types.method(p, member.name(), call.at());
            if (function == null || function.function().receiver() != null) {
                unknown(call);
                error(call.at(), "'" + t.name() + "' has no function '" + member.name() + "' without 'self'", "");
                return Special.UNKNOWN;
            }
            return invoke(call, function.function(), function.substitution(), expected);
        }
        if (member.target() instanceof TypeName t && !scope.containsKey(t.name())) {
            Type named = types.convert(new NamedType(t.at(), t.name(), t.arguments(), Optional.empty()), names, scope, Types.Reporter.SILENT);
            Method function = named == Special.UNKNOWN ? null : types.method(named, member.name(), call.at());
            if (function != null && function.function().receiver() == null) {
                return invoke(call, function.function(), function.substitution(), expected);
            }
        }
        Type written = value(member.target(), null);
        Type type = throughRef(written);
        if (type == Special.UNKNOWN) {
            return unknown(call);
        }
        if (type instanceof Type.Variable) {
            error(member.at(), "the type of this value is not known yet", "state the type of the variable");
            return unknown(call);
        }
        Method method = types.method(type, member.name(), call.at());
        if (method == null || method.function().receiver() == null) {
            Type field = field(type, member.name(), member.at());
            if (field != null) {
                return callValue(call, field, expected);
            }
            error(member.at(), "'" + types.complete(type) + "' has no function '" + member.name() + "'", type instanceof Union u ? missingIn(u, member.name()) : "");
            return unknown(call);
        }
        Function function = method.function();
        if (function.visibility() != Visibility.EXPORTED && function.names() != names || !function.names().isVisibleIn(names)) {
            error(member.at(), "'" + member.name() + "' is not visible here", function.visibility() != Visibility.EXPORTED ? "mark it 'pub' in '"
                + function.names().file().name() + "'" : "it belongs to '" + function.names().moduleName() + "'");
        }
        if (function == types.functions(types.library("skl", "Resource")).get("cleanup")) {
            error(member.at(), "only the end of a scope calls 'cleanup'", "write another function for what the program does itself");
        }
        List<Definition> traits = types.traitsWith(type, function);
        if (traits.size() > 1) {
            error(member.at(), "it is not clear which '" + member.name() + "' is meant", list(traits.stream().map(Definition::name).toList()) + " have such a function");
        }
        if (function.syntax().returnsPlace()) {
            places.add(call);
        }
        if (function.receiver().mutable()) {
            if (member.target().root().isPresent()) {
                if (!types.isObject(types.resolve(written))) {
                    checkChange(member.target());
                }
                for (Expression argument : call.arguments()) {
                    if (argument instanceof Changed c && Places.overlap(member.target(), c.place())) {
                        error(c.at(), "this call changes the same place twice", "pass different variables or fields");
                    }
                }
            } else if (!types.isObject(types.resolve(written))) {
                error(member.at(), "'" + member.name() + "' changes its object, but this value is not kept", "assign it to a 'var' first");
            }
        }
        return invoke(call, function, method.substitution(), expected);
    }

    private String missingIn(Union union, String name) {
        List<String> missing = union.members().stream().filter(m -> types.method(m, name, new Position(1, 1)) == null).map(m -> types.complete(m).toString()).toList();
        return missing.size() == union.members().size() ? "" : list(missing) + " has none; use 'match'";
    }

    /** Reports the first type argument that does not satisfy its bound, and tells whether all do. */
    private boolean checkBounds(Call call, Function function, Map<Type.Parameter, Type> substitution) {
        List<Type> missing = types.missingBound(List.copyOf(substitution.keySet()), substitution);
        if (missing != null) {
            Type bound = types.complete(missing.get(1));
            boolean found = substitution.values().stream().noneMatch(t -> types.resolve(t) instanceof Type.Variable);
            error(call.at(), "'" + types.complete(missing.get(0)) + "' does not implement '" + (found || !(bound instanceof Named n) ? bound : n.definition()) + "'",
                "'" + function.name() + "' requires it" + reason(types.resolve(missing.get(0)), bound));
            substitution.values().forEach(t -> types.unify(t, Special.UNKNOWN));
        }
        return missing == null;
    }

    private String reason(Type type, Type bound) {
        if (!(bound instanceof Named trait)) {
            return "";
        }
        if (trait.definition().isFromLibrary("skl.collections", "Hashable") && type instanceof Named n && n.isRecord() && types.isEquatable(n)) {
            return "; whoever defines '==' must implement 'Hashable' as well";
        }
        return trait.definition().isFromLibrary("skl.inspection", "UnionInfo") && type instanceof Union u && Types.repeatedName(u) != null
            ? "; two members are called '" + Types.repeatedName(u) + "', so nobody could tell them apart by their names" : "";
    }

    private Type invoke(Call call, Function function, Map<Type.Parameter, Type> substitution, Type expected) {
        facts.targets.put(call, new Facts.Target(function, substitution));
        watch(substitution, function);
        List<Type.Parameter> own = function.syntax().typeParameters().stream()
            .map(p -> function.typeParameters().stream().filter(t -> t.toString().equals(p.name())).findFirst().orElseThrow()).toList();
        if (!call.typeArguments().isEmpty()) {
            if (call.typeArguments().size() > own.size()) {
                error(call.at(), "'" + function.name() + "' has " + Types.count(own.size(), "type parameter"), "");
                substitution.values().forEach(t -> types.unify(t, Special.UNKNOWN));
            } else {
                for (int i = 0; i < call.typeArguments().size(); i++) {
                    types.unify(substitution.get(own.get(i)), written(call.typeArguments().get(i)));
                }
            }
        }
        List<Type> parameters = function.parameters().stream().map(p -> types.substitute(p.type(), substitution)).toList();
        Type result = types.substitute(function.result(), substitution);
        if (call.arguments().size() != parameters.size()) {
            unknown(call);
            error(call.at(), "'" + function.name() + "' needs " + Types.count(parameters.size(), "argument") + ", found " + call.arguments().size(),
                "'" + describe(function, Map.of()) + "'");
            substitution.values().forEach(t -> types.unify(t, Special.UNKNOWN));
            return Special.UNKNOWN;
        }
        if (expected != null && result != Special.NOTHING) {
            types.fits(result, expected);       // finds type arguments; the caller compares
        }
        // What is expected must not hide which errors the arguments raise
        Map<Type.Variable, Type> wanted = new HashMap<>();
        for (Type argument : substitution.values()) {
            if (argument instanceof Type.Variable v && errors.contains(v) && v.bound != null) {
                wanted.put(v, v.bound);
                v.bound = null;
            }
        }
        Set<Type.Variable> growing = new HashSet<>();
        substitution.values().forEach(t -> {
            if (t instanceof Type.Variable v && errors.contains(v)) {
                growing.add(v);
            }
        });
        types.grow(growing);
        // Lambdas come last, because the other arguments tell the types of their parameters, some of them through a bound such as 'R: Forward<T>'
        boolean fits = true;
        for (boolean lambdas : new boolean[] {false, true}) {
            if (lambdas && call.arguments().stream().anyMatch(a -> a instanceof Lambda)) {
                fits = checkBounds(call, function, substitution);
            }
            for (int i = 0; i < parameters.size(); i++) {
                Expression argument = call.arguments().get(i);
                if (argument instanceof Lambda != lambdas) {
                    continue;
                }
                Argument parameter = function.parameters().get(i);
                if (parameter.mutable()) {
                    changed(argument, parameter, parameters.get(i), function);
                } else if (argument instanceof Changed c) {
                    require(c.place(), parameters.get(i));
                    error(c.at(), "'" + function.name() + "' does not change '" + parameter.name() + "'", "omit 'var'");
                } else {
                    require(argument, parameters.get(i));
                }
            }
        }
        types.stopGrowing(growing);
        wanted.forEach((variable, type) -> {
            if (variable.bound == null || types.errorsFit(variable.bound, type)) {
                variable.bound = type;
            }
        });
        if (fits) {
            checkBounds(call, function, substitution);
        }
        for (Provision provision : call.using()) {
            Optional<Argument> service = function.using().stream().filter(a -> a.name().equals(provision.name().orElseThrow())).findFirst();
            if (service.isPresent()) {
                require(provision.value(), types.substitute(service.get().type(), substitution));
            } else {
                value(provision.value(), null);
                error(provision.at(), "'" + function.name() + "' has no '" + provision.name().orElseThrow() + "' in 'using'", "");
            }
        }
        if (!function.using().isEmpty()) {
            List<Need> needs = Services.needs(function).stream().map(n -> new Need(n.name(), types.substitute(n.type(), substitution), n.all())).toList();
            facts.services.put(call, supply(call.at(), "'" + function.name() + "'", needs, call.using().stream().map(p -> p.name().orElseThrow()).collect(Collectors.toSet())));
        }
        escape(call.at(), "'" + function.name() + "'", types.substitute(function.raises(), substitution));
        return result;
    }

    /** An argument that the function changes. */
    private void changed(Expression argument, Argument parameter, Type type, Function function) {
        if (!(argument instanceof Changed c)) {
            require(argument, type);
            error(argument.at(), "'" + function.name() + "' changes '" + parameter.name() + "'",
                argument.root().isPresent() ? "write 'var' before the argument" : "assign the value to a 'var' first");
            return;
        }
        Type place = expression(c.place(), type);
        if (isRef(types.resolve(place)) && !types.unify(place, type) && types.unify(throughRef(place), type)) {
            return;         // stands for the content of the object, which can be changed
        }
        if (!types.unify(place, type)) {
            mismatch(c.at(), type, place);
        }
        checkChange(c.place());
    }

    /** Calls a value whose type is a function. */
    private Type callValue(Call call, Type target, Type expected) {
        Type type = types.resolve(target);
        if (!(type instanceof Type.Function function)) {
            if (type != Special.UNKNOWN) {
                error(call.at(), "'" + types.complete(type) + "' is not a function", "");
            }
            return unknown(call);
        }
        if (call.arguments().size() != function.parameters().size()) {
            error(call.at(), "this function needs " + Types.count(function.parameters().size(), "argument") + ", found " + call.arguments().size(), "");
            return unknown(call);
        }
        for (int i = 0; i < call.arguments().size(); i++) {
            Expression argument = call.arguments().get(i);
            if (argument instanceof Changed c) {
                error(c.at(), "a function that is a value changes no arguments", "omit 'var'");
            }
            require(argument, function.parameters().get(i));
        }
        if (!function.using().isEmpty()) {
            facts.services.put(call, supply(call.at(), "this call", function.using().stream().map(t -> new Need(null, t, false)).toList(), Set.of()));
        }
        escape(call.at(), "this call", function.raises());
        return function.result();
    }

    private Type lambda(Lambda lambda, Type expected) {
        if (expected == Special.UNKNOWN) {
            return expected;
        }
        if (!(expected instanceof Type.Function function)) {
            error(lambda.at(), expected == null || expected instanceof Type.Variable ? "the types of this lambda are not known"
                : "expected '" + types.complete(expected) + "', found a lambda", "a lambda is passed to a function that states them");
            return Special.UNKNOWN;
        }
        if (function.parameters().size() != lambda.parameters().size()) {
            error(lambda.at(), "expected a lambda with " + Types.count(function.parameters().size(), "parameter") + ", found " + lambda.parameters().size(), "");
            return Special.UNKNOWN;
        }
        Type outerResult = result;
        List<Found> outerReturned = returned;
        boolean outerLoop = leavesLoop;
        List<Escape> outerEscapes = escapes;
        escapes = new ArrayList<>();
        this.lambda++;
        Task outerTask = task;
        task = function.task() ? enterTask(lambda, this.lambda, outerEscapes) : outerTask;
        if (!function.using().isEmpty()) {
            levels.add(callerOf(function.using()));
        }
        blocks.push(new HashMap<>());
        for (int i = 0; i < lambda.parameters().size(); i++) {
            declare(lambda.parameters().get(i), function.parameters().get(i), false);
        }
        Type wanted = types.resolve(function.result());
        Type delivered = wanted;
        if (lambda.body() instanceof ExpressionStatement s) {
            if (wanted == Special.NOTHING) {
                expression(s.expression(), null);
            } else {
                delivered = value(s.expression(), wanted);
                if (!types.fits(delivered, wanted)) {
                    mismatch(s.expression().at(), wanted, delivered);
                    delivered = Special.UNKNOWN;
                }
            }
        } else {
            returned = wanted instanceof Type.Variable ? new ArrayList<>() : null;
            result = wanted;
            boolean completes = lambda.body() instanceof Block b ? block(b) : statement(lambda.body());
            if (returned != null) {
                if (completes) {
                    returned.add(new Found(lambda.at(), Special.NOTHING));
                }
                delivered = join(returned, null);
                types.fits(delivered, wanted);
            } else if (completes && wanted != Special.NOTHING && wanted != Special.UNKNOWN) {
                error(lambda.at(), "this lambda can end without 'return'", "every path must return a value of type '" + types.complete(wanted) + "'");
            }
        }
        blocks.pop();
        this.lambda--;
        task = outerTask;
        if (!function.using().isEmpty()) {
            levels.removeLast();
        }
        checkEscapes(function.raises(), "this callback");
        escapes = outerEscapes;
        result = outerResult;
        returned = outerReturned;
        leavesLoop = outerLoop;
        return expected;
    }

    // Operators

    private Type unary(Unary unary) {
        if (unary.operator().equals("!")) {
            require(unary.operand(), Type.BOOL);
            return Type.BOOL;
        }
        Type type = types.resolve(value(unary.operand(), null));
        if (!isNumber(type) && type != Special.UNKNOWN) {
            error(unary.at(), "'-' needs a number, found '" + types.complete(type) + "'", "");
            return Special.UNKNOWN;
        }
        return type;
    }

    private Type binary(Binary binary) {
        String operator = binary.operator();
        switch (operator) {
            case "&&", "||" -> {
                require(binary.left(), Type.BOOL);
                require(binary.right(), Type.BOOL);
                return Type.BOOL;
            }
            case ".." -> {
                require(binary.left(), Type.INT);
                require(binary.right(), Type.INT);
                return new Named(types.library("skl.iteration", "Range"), List.of());
            }
            case "==", "!=" -> {
                equality(binary);
                return Type.BOOL;
            }
            default -> {
                boolean comparison = operator.startsWith("<") || operator.startsWith(">");
                Type left = types.resolve(value(binary.left(), null));
                Type right = types.resolve(value(binary.right(), null));
                if (left == Special.UNKNOWN || right == Special.UNKNOWN) {
                    return comparison ? Type.BOOL : left == Special.UNKNOWN ? right : left;
                }
                boolean numbers = left == right && isNumber(left) && (left == Type.INT || !operator.equals("%"));
                boolean ordered = comparison && left == right && (left == Type.CHAR || left == Type.BYTE);
                boolean same = types.fits(right, left) || types.fits(left, right);
                Named comparable = new Named(types.library("skl", "Comparable"), List.of());
                if (!numbers && !ordered && comparison && same && types.fits(left, comparable)) {
                    Method compare = types.method(left, "compare", binary.at());
                    facts.targets.put(binary, new Facts.Target(compare.function(), compare.substitution()));
                    return Type.BOOL;
                }
                if (!numbers && !ordered) {
                    boolean text = operator.equals("+") && (left == Type.STRING || right == Type.STRING);
                    error(binary.at(), "'" + operator + "' does not work with '" + types.complete(left) + "' and '" + types.complete(right) + "'",
                        text ? "join texts as in \"{first}{second}\"" : left != right && isNumber(left) && isNumber(right)
                            ? "both must be '" + left + "' or both '" + right + "'" : left == Type.CHAR ? "'code' returns the number of a character"
                            : left == Type.BYTE ? "'to_int' returns the number of a byte" : !comparison || !same ? ""
                            : left instanceof Type.Parameter || left instanceof Type.Associated ? "state the bound '" + left + ": Comparable'"
                            : "'" + types.complete(left) + "' does not implement 'Comparable'");
                    return comparison ? Type.BOOL : Special.UNKNOWN;
                }
                return comparison ? Type.BOOL : left;
            }
        }
    }

    private static boolean isNumber(Type type) {
        return type == Type.INT || type == Type.DECIMAL || type == Type.FLOAT;
    }

    private void equality(Binary binary) {
        Type left = value(binary.left(), null);
        Type right = value(binary.right(), left);
        if (!types.fits(right, left) && !types.fits(left, right)) {
            error(binary.at(), "'" + types.complete(left) + "' and '" + types.complete(right) + "' are never equal", "");
        } else if (!types.isEquatable(left)) {
            Type type = types.complete(left);
            error(binary.at(), "values of type '" + type + "' cannot be compared",
                type instanceof Type.Parameter || type instanceof Type.Associated ? "state the bound '" + type + ": Equatable'" : "they contain a function or a trait");
        }
    }

    // Patterns

    private Type match(Match match, Type expected, boolean statement) {
        Type subject = types.resolve(value(match.subject(), null));
        List<Shape> shapes = new ArrayList<>();
        List<Found> values = new ArrayList<>();
        boolean completes = false;
        for (Arm arm : match.arms()) {
            blocks.push(new HashMap<>());
            Shape shape = pattern(arm.pattern(), subject, shapes);
            shapes.add(shape);
            switch (arm.body()) {
                case ExpressionStatement s -> {
                    if (statement) {
                        completes |= types.resolve(expression(s.expression(), null)) != Special.NEVER;
                    } else {
                        values.add(new Found(s.expression().at(), value(s.expression(), expected)));
                    }
                }
                case Block b -> {
                    completes |= block(b);
                    if (!statement) {
                        error(b.at(), "a block has no value", "write an expression after '=>', or put the statements into a function");
                    }
                }
                default -> {
                    statement(arm.body());
                    values.add(new Found(arm.at(), Special.NEVER));
                }
            }
            blocks.pop();
        }
        List<String> missing = coverage.missing(subject, shapes);
        if (!missing.isEmpty()) {
            boolean others = missing.contains(Coverage.OTHERS);
            error(match.at(), "'match' does not cover " + (others ? "all values of '" + types.complete(subject) + "'" : list(missing)),
                others ? "add an arm with '_'" : missing.size() == 1 ? "add an arm for it" : "add an arm for each of them, or one with '_'");
        }
        return statement ? completes ? Special.NOTHING : Special.NEVER : join(values, expected);
    }

    /** Declares the names of a pattern and tells what it covers. */
    private Shape pattern(Pattern pattern, Type subject, List<Shape> before) {
        Type type = types.resolve(subject);
        Shape shape = switch (pattern) {
            case LiteralPattern p -> {
                Type literal = expression(p.literal(), null);
                if (!occurs(literal, type)) {
                    error(p.at(), "'" + types.complete(type) + "' has no value of type '" + types.complete(literal) + "'", "");
                }
                yield new Shape.Literal(switch (p.literal()) {
                    case BooleanLiteral l -> l.value();
                    case CharLiteral l -> l.value();
                    case ByteLiteral l -> l.value();
                    case IntegerLiteral l -> l.value();
                    case DecimalLiteral l -> l.value();
                    case FloatLiteral l -> l.value();
                    case StringLiteral l -> l.value();
                    default -> p.literal();
                });
            }
            case VariablePattern p when p.type().isPresent() -> {
                Type wanted = written(p.type().get());
                if (type instanceof Named n && n.isTrait()) {
                    error(p.at(), "a value of the trait '" + n.definition().name() + "' cannot be matched by its type", "any module can add a type; add a function to the trait");
                } else if (!occurs(wanted, type)) {
                    error(p.at(), "'" + types.complete(type) + "' is never a '" + types.complete(wanted) + "'", "");
                } else if (wanted instanceof Named n && membersOf(type, n.definition()).size() > 1) {
                    error(p.at(), "a pattern cannot tell the '" + n.definition().name() + "' types of '" + types.complete(type) + "' apart", "their type arguments differ, but not their names");
                }
                facts.patterns.put(p, wanted);
                declare(p.name(), wanted, false);
                yield new Shape.OfType(wanted);
            }
            case VariablePattern p -> {
                declare(p.name(), rest(type, before), false);
                yield new Shape.Everything();
            }
            case CasePattern p -> casePattern(p, type);
        };
        boolean open = shape instanceof Shape.Content c && c.content() != null && !(c.content() instanceof Shape.Everything);
        if (!open && !before.isEmpty() && isCovered(shape, type, before)) {
            error(pattern.at(), "this arm is never reached", "the arms before cover it");
        }
        return shape;
    }

    private Shape casePattern(CasePattern pattern, Type subject) {
        Case found = caseOf(pattern.name(), pattern.qualifier().orElse(null));
        if (found == null) {
            pattern.content().ifPresent(c -> pattern(c, Special.UNKNOWN, List.of()));
            return new Shape.Everything();
        }
        facts.cases.put(pattern, found);
        List<Type> members = membersOf(subject, found.definition());
        Type member = members.isEmpty() ? null : members.getFirst();
        if (member == null && subject != Special.UNKNOWN) {
            error(pattern.at(), "'" + types.complete(subject) + "' is never '" + found.name() + "'", "");
        }
        if (found.variant() != null) {
            pattern.content().ifPresent(c -> {
                error(c.at(), "a variant has no content", "read its fields through a name, as in 'error: " + found.definition().name() + " => error.field'");
                pattern(c, Special.UNKNOWN, List.of());
            });
            return new Shape.Variant(found.definition(), found.variant());
        }
        if (pattern.content().isEmpty()) {
            return new Shape.Content(found.definition(), null);
        }
        List<Field> fields = member == null ? List.of() : types.fields((Named) member);
        if (member != null && fields.size() != 1) {
            error(pattern.at(), "'" + found.name() + "' has " + (fields.isEmpty() ? "no fields" : Types.count(fields.size(), "field")),
                fields.isEmpty() ? "write '" + found.name() + "'" : "write 'value: " + found.name() + "' and read the fields from it");
        }
        Shape content = pattern(pattern.content().get(), fields.size() == 1
            ? types.union(members.stream().map(m -> types.fields((Named) m).getFirst().type()).toList(), null) : Special.UNKNOWN, List.of());
        return new Shape.Content(found.definition(), content instanceof Shape.Everything ? null : content);
    }

    /** What a type contains of a declared record or enum. There can be several, as in {@code Some<Int> | Some<String>}. */
    private List<Type> membersOf(Type subject, Definition definition) {
        return (subject instanceof Union u ? List.copyOf(u.members()) : List.of(subject)).stream().map(types::resolve)
            .filter(m -> m instanceof Named n && n.definition() == definition).toList();
    }

    /** Whether some values of the subject have the type. */
    private boolean occurs(Type wanted, Type subject) {
        int mark = types.mark();
        boolean occurs = types.fits(wanted, subject);
        if (!occurs) {
            types.undo(mark);
        }
        return occurs;
    }

    private boolean isCovered(Shape shape, Type subject, List<Shape> before) {
        return switch (shape) {
            case Shape.Everything s -> coverage.missing(subject, before).isEmpty();
            case Shape.OfType s -> coverage.missing(s.type(), before).isEmpty();
            case Shape.Variant s -> before.contains(s) || coverage.missing(new Named(s.owner(), List.of()), before).stream().noneMatch(m -> m.equals(s.name()));
            case Shape.Content s -> (subject instanceof Union u ? List.copyOf(u.members()) : List.of(subject)).stream().map(types::resolve)
                .filter(m -> m instanceof Named n && n.definition() == s.record()).anyMatch(m -> coverage.missing(m, before).isEmpty());
            case Shape.Literal s -> before.contains(s) || coverage.missing(subject, before).isEmpty();
        };
    }

    /** The type of a name that takes everything the arms before have left. */
    private Type rest(Type subject, List<Shape> before) {
        return subject instanceof Union u ? types.union(u.members().stream().filter(m -> !coverage.missing(m, before).isEmpty()).toList(),
            before.isEmpty() ? u.label() : null) : subject;
    }

    /** Errors without a matching arm go on to the caller. */
    private Type caught(Catch expression, Type expected) {
        List<Found> values = new ArrayList<>();
        List<Escape> outer = escapes;
        escapes = new ArrayList<>();
        Type success = expression(expression.expression(), expected);
        List<Escape> caught = escapes;
        escapes = outer;
        Type subject = types.union(caught.stream().flatMap(e -> types.errors(e.errors()).stream()).filter(e -> !(e instanceof Type.Variable)).toList(), null);
        if (subject.equals(Type.NONE) && types.resolve(success) != Special.UNKNOWN) {
            error(expression.at(), "nothing here can fail", "omit 'catch'");
            subject = Special.UNKNOWN;
        }
        List<Shape> shapes = new ArrayList<>();
        boolean nothing = types.resolve(success) == Special.NOTHING;
        values.add(new Found(expression.expression().at(), success));
        for (Arm arm : expression.arms()) {
            blocks.push(new HashMap<>());
            shapes.add(pattern(arm.pattern(), subject, shapes));
            if (arm.body() instanceof ExpressionStatement s) {
                Type value = expression(s.expression(), nothing ? null : expected != null ? expected : success);
                values.add(new Found(s.expression().at(), value));
            } else {
                statement(arm.body());
            }
            blocks.pop();
        }
        for (Escape escape : caught) {
            List<Type> left = types.errors(escape.errors()).stream().filter(e -> e == Special.UNKNOWN || !coverage.missing(e, shapes).isEmpty()).toList();
            List<String> uncaught = left.stream().filter(e -> e instanceof Named).flatMap(e -> coverage.missing(e, shapes).stream()).toList();
            escapes.add(new Escape(escape.at(), escape.cause(), types.union(left, null), uncaught.isEmpty() ? escape.uncaught() : list(uncaught)));
        }
        return nothing ? success : join(values, expected);
    }

    private void error(Position at, String message, String hint) {
        if (diagnostics.stream().noneMatch(d -> d.at().equals(at) && d.message().equals(message))) {
            diagnostics.add(new Diagnostic(at, message, hint));
        }
    }
}
