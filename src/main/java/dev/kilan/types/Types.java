package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.names.Symbol;
import dev.kilan.syntax.Ast;
import dev.kilan.syntax.Ast.AssociatedType;
import dev.kilan.syntax.Ast.Declaration;
import dev.kilan.syntax.Ast.EnumDeclaration;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import dev.kilan.syntax.Ast.FunctionType;
import dev.kilan.syntax.Ast.ImplDeclaration;
import dev.kilan.syntax.Ast.AllType;
import dev.kilan.syntax.Ast.NamedType;
import dev.kilan.syntax.Ast.RecordDeclaration;
import dev.kilan.syntax.Ast.Signature;
import dev.kilan.syntax.Ast.TraitDeclaration;
import dev.kilan.syntax.Ast.TraitFunction;
import dev.kilan.syntax.Ast.TypeDeclaration;
import dev.kilan.syntax.Ast.TypeDefinition;
import dev.kilan.syntax.Ast.TypeParameter;
import dev.kilan.syntax.Ast.UnionType;
import dev.kilan.syntax.Ast.Visibility;
import dev.kilan.syntax.Position;
import dev.kilan.types.Function.Argument;
import dev.kilan.types.Type.Associated;
import dev.kilan.types.Type.Named;
import dev.kilan.types.Type.Parameter;
import dev.kilan.types.Type.Special;
import dev.kilan.types.Type.Union;
import dev.kilan.types.Type.Variable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * All declared types of a program and the questions about them: which type is meant, which one fits where,
 * and what stands after a dot. Finds type arguments by binding {@link Variable}s, which {@link #undo} can take back.
 */
public final class Types {

    public interface Reporter {

        Reporter SILENT = (at, message, hint) -> { };

        void error(Position at, String message, String hint);
    }

    public record Field(String name, Type type, boolean hasDefault) {}

    /** @param associated the types that the impl defines for the trait */
    public record Impl(Names names, ImplDeclaration syntax, List<Parameter> parameters, Named trait, Type target, Map<String, Type> scope,
        Map<String, Type> associated) {}

    /** What a variable was bound to before. */
    private record Step(Variable variable, Type before) {}

    /** A function found after a dot. The substitution contains the type arguments known so far. */
    record Method(Function function, Map<Parameter, Type> substitution) {}

    private static final Map<String, Type> BASIC = Map.of("Bool", Type.BOOL, "Int", Type.INT, "Decimal", Type.DECIMAL, "Float", Type.FLOAT, "Char", Type.CHAR, "Byte", Type.BYTE, "String", Type.STRING);
    private static final int DEEPEST = 50;

    private final Map<Declaration, Definition> definitions = new IdentityHashMap<>();
    private final Map<Declaration, Function> functions = new IdentityHashMap<>();
    private final Map<String, List<Function>> methods = new HashMap<>();
    private final Map<Definition, Map<String, Function>> traitFunctions = new HashMap<>();
    private final Map<Definition, List<Field>> fields = new HashMap<>();
    private final Map<Definition, Type> aliases = new HashMap<>();
    private final Set<Definition> expanding = new HashSet<>();
    private final List<Impl> impls = new ArrayList<>();
    private final List<Step> bound = new ArrayList<>();
    /** Sets of errors that further arguments of the same call can still extend. */
    private final Set<Variable> growing = new HashSet<>();
    private final List<Names> files;
    /** The file that is being checked, or null if nothing is hidden. */
    private Names viewer;
    private int depth = 0;

    Types(List<Names> files) {
        this.files = files;
        for (Names names : files) {
            for (Declaration declaration : names.file().syntax().declarations()) {
                switch (declaration) {
                    case RecordDeclaration d -> define(d.name(), names, d, d.typeParameters());
                    case EnumDeclaration d -> define(d.name(), names, d, List.of());
                    case TypeDeclaration d -> define(d.name(), names, d, d.typeParameters());
                    case TraitDeclaration d -> define(d.name(), names, d, d.typeParameters());
                    default -> { }
                }
            }
        }
        definitions.values().forEach(d -> addBounds(d.parameters, typeParameters(d.syntax()), d.names(), scope(d)));
        for (Names names : files) {
            for (Declaration declaration : names.file().syntax().declarations()) {
                if (declaration instanceof FunctionDeclaration d) {
                    Function function = function(names, d.signature(), d.visibility(), Map.of(), List.of());
                    functions.put(d, function);
                    if (function.receiver() != null) {
                        methods.computeIfAbsent(function.name(), n -> new ArrayList<>()).add(function);
                    }
                } else if (declaration instanceof ImplDeclaration d) {
                    impl(names, d).ifPresent(impls::add);
                }
            }
        }
    }

    private void define(String name, Names names, Declaration declaration, List<TypeParameter> parameters) {
        Definition definition = new Definition(name, names, declaration);
        definition.parameters = parameters.stream().map(p -> new Parameter(p.name())).toList();
        if (declaration instanceof TraitDeclaration) {
            definition.self.bounds = List.of(new Named(definition, List.copyOf(definition.parameters)));
        }
        definitions.put(declaration, definition);
    }

    private static List<TypeParameter> typeParameters(Declaration declaration) {
        return switch (declaration) {
            case RecordDeclaration d -> d.typeParameters();
            case TypeDeclaration d -> d.typeParameters();
            case TraitDeclaration d -> d.typeParameters();
            default -> List.of();
        };
    }

    private void addBounds(List<Parameter> parameters, List<TypeParameter> syntax, Names names, Map<String, Type> scope) {
        for (int i = 0; i < parameters.size(); i++) {
            parameters.get(i).bounds = syntax.get(i).bounds().stream().map(b -> convert(b, names, scope, Reporter.SILENT)).toList();
        }
    }

    private Optional<Impl> impl(Names names, ImplDeclaration syntax) {
        Map<String, Type> scope = new HashMap<>();
        List<Parameter> parameters = declareParameters(syntax.typeParameters(), names, scope);
        Type target = convert(syntax.target(), names, scope, Reporter.SILENT);
        if (!(convert(syntax.trait(), names, scope, Reporter.SILENT) instanceof Named trait) || !trait.isTrait() || target == Special.UNKNOWN) {
            return Optional.empty();
        }
        scope.put("Self", target);
        associatedNames(trait).forEach(name -> scope.put(name, new Associated(target, name)));
        Map<String, Type> associated = new HashMap<>();
        for (Ast.ImplItem item : syntax.items()) {
            if (item instanceof TypeDefinition t) {
                Map<String, Type> outer = new HashMap<>(scope);
                outer.remove(t.name());
                associated.put(t.name(), convert(t.type(), names, outer, Reporter.SILENT));
            }
        }
        return Optional.of(new Impl(names, syntax, parameters, trait, target, scope, associated));
    }

    // Declarations

    Definition definition(Declaration declaration) {
        return definitions.get(declaration);
    }

    /** The type that a record declares, with the same argument for each of its parameters. */
    public Type typeOf(RecordDeclaration record, Type argument) {
        Definition definition = definition(record);
        return new Named(definition, definition.parameters().stream().map(p -> argument).toList());
    }

    /** A declaration of the library that the language itself uses. */
    public Definition library(String module, String name) {
        return definitions.values().stream().filter(d -> d.isFromLibrary(module, name)).findFirst().orElseThrow();
    }

    /** The names that are valid where a constant is declared. */
    public Names namesOf(Declaration constant) {
        return files.stream().filter(n -> n.file().syntax().declarations().stream().anyMatch(d -> d == constant)).findFirst().orElseThrow();
    }

    /** All traits of the program and the library. */
    public List<Definition> traits() {
        return definitions.values().stream().filter(d -> d.syntax() instanceof TraitDeclaration).toList();
    }

    List<Function> functions() {
        return List.copyOf(functions.values());
    }

    public Function function(FunctionDeclaration declaration) {
        return functions.get(declaration);
    }

    public List<Impl> impls() {
        return impls;
    }

    Impl implOf(ImplDeclaration syntax) {
        return impls.stream().filter(i -> i.syntax() == syntax).findFirst().orElse(null);
    }

    Function function(Names names, Signature signature, Visibility visibility, Map<String, Type> outer, List<Parameter> outerParameters) {
        Map<String, Type> scope = new HashMap<>(outer);
        List<Parameter> parameters = new ArrayList<>(outerParameters);
        parameters.addAll(declareParameters(signature.typeParameters(), names, scope));
        List<Argument> arguments = new ArrayList<>();
        Argument receiver = null;
        for (Ast.Parameter parameter : signature.parameters()) {
            Type type = parameter.type().map(t -> convert(t, names, scope, Reporter.SILENT)).orElseGet(() -> scope.getOrDefault("Self", Special.UNKNOWN));
            Argument argument = new Argument(parameter.name(), type, parameter.mutable());
            if (parameter.name().equals("self")) {
                receiver = argument;
            } else {
                arguments.add(argument);
            }
        }
        List<Argument> using = signature.using().stream()
            .map(p -> new Argument(p.name(), convert(p.type().orElseThrow(), names, scope, Reporter.SILENT), false)).toList();
        Type result = signature.result().map(t -> convert(t, names, scope, Reporter.SILENT)).orElse(Special.NOTHING);
        Type raises = signature.raises().map(t -> convert(t, names, scope, Reporter.SILENT)).orElse(Type.NONE);
        return new Function(names, signature, visibility, scope, parameters, receiver, arguments, using, result, raises);
    }

    private List<Parameter> declareParameters(List<TypeParameter> syntax, Names names, Map<String, Type> scope) {
        List<Parameter> parameters = syntax.stream().map(p -> new Parameter(p.name())).toList();
        for (int i = 0; i < parameters.size(); i++) {
            scope.put(syntax.get(i).name(), parameters.get(i));
        }
        addBounds(parameters, syntax, names, scope);
        return parameters;
    }

    /** The type names that are valid inside of a declared type. */
    Map<String, Type> scope(Definition definition) {
        Map<String, Type> scope = new HashMap<>();
        List<TypeParameter> syntax = typeParameters(definition.syntax());
        for (int i = 0; i < syntax.size(); i++) {
            scope.put(syntax.get(i).name(), definition.parameters.get(i));
        }
        if (definition.syntax() instanceof TraitDeclaration) {
            scope.put("Self", definition.self);
            associatedNames(new Named(definition, List.copyOf(definition.parameters)))
                .forEach(name -> scope.put(name, new Associated(definition.self, name)));
        }
        return scope;
    }

    /** The associated types of a trait and of those it builds on. Works on names, since it is needed to convert the first types. */
    private Set<String> associatedNames(Named trait) {
        Set<String> result = new LinkedHashSet<>();
        collectAssociated(trait.definition(), result, new HashSet<>());
        return result;
    }

    private void collectAssociated(Definition trait, Set<String> result, Set<Definition> seen) {
        if (!(trait.syntax() instanceof TraitDeclaration syntax) || !seen.add(trait)) {
            return;
        }
        syntax.items().stream().filter(i -> i instanceof AssociatedType).forEach(i -> result.add(((AssociatedType) i).name()));
        for (Ast.Type base : syntax.bases()) {
            Symbol symbol = base instanceof NamedType t ? trait.names().find(t.name()) : null;
            if (symbol != null && definitions.get(symbol.declaration()) != null) {
                collectAssociated(definitions.get(symbol.declaration()), result, seen);
            }
        }
    }

    public synchronized List<Field> fields(Named record) {
        if (!(record.definition().syntax() instanceof RecordDeclaration syntax)) {
            return List.of();
        }
        List<Field> declared = fields.get(record.definition());
        if (declared == null) {
            Map<String, Type> scope = scope(record.definition());
            declared = syntax.fields().stream().map(f ->
                new Field(f.name(), convert(f.type(), record.definition().names(), scope, Reporter.SILENT), f.defaultValue().isPresent())).toList();
            fields.put(record.definition(), declared);
        }
        Map<Parameter, Type> substitution = arguments(record);
        return declared.stream().map(f -> new Field(f.name(), substitute(f.type(), substitution), f.hasDefault())).toList();
    }

    /** The type below an enum, or null if its values consist of their names only. */
    public synchronized Type underlying(Definition definition) {
        return ((EnumDeclaration) definition.syntax()).underlying().map(t -> convert(t, definition.names(), Map.of(), Reporter.SILENT)).orElse(null);
    }

    public static Map<Parameter, Type> arguments(Named type) {
        Map<Parameter, Type> result = new HashMap<>();
        for (int i = 0; i < Math.min(type.arguments().size(), type.definition().parameters.size()); i++) {
            result.put(type.definition().parameters.get(i), type.arguments().get(i));
        }
        return result;
    }

    /** The functions that a trait declares itself, without those of its bases. */
    public synchronized Map<String, Function> functions(Definition trait) {
        Map<String, Function> result = traitFunctions.get(trait);
        if (result == null) {
            result = new LinkedHashMap<>();
            for (Ast.TraitItem item : ((TraitDeclaration) trait.syntax()).items()) {
                Signature signature = item instanceof Signature s ? s : item instanceof TraitFunction f ? f.signature() : null;
                if (signature != null) {
                    result.put(signature.name(), function(trait.names(), signature, Visibility.EXPORTED, scope(trait), List.of()));
                }
            }
            traitFunctions.put(trait, result);
        }
        return result;
    }

    /** A trait together with all traits it builds on. */
    List<Named> closure(Named trait) {
        List<Named> result = new ArrayList<>();
        collect(trait, result);
        return result;
    }

    private void collect(Named trait, List<Named> result) {
        if (!trait.isTrait() || result.stream().anyMatch(t -> t.definition() == trait.definition())) {
            return;
        }
        result.add(trait);
        Map<String, Type> scope = scope(trait.definition());
        for (Ast.Type base : ((TraitDeclaration) trait.definition().syntax()).bases()) {
            if (substitute(convert(base, trait.definition().names(), scope, Reporter.SILENT), arguments(trait)) instanceof Named t) {
                collect(t, result);
            }
        }
    }

    // From syntax to types

    Type convert(Ast.Type syntax, Names names, Map<String, Type> scope, Reporter reporter) {
        return switch (syntax) {
            case UnionType t -> union(t.members().stream().map(m -> convert(m, names, scope, reporter)).toList(), null);
            case FunctionType t -> new Type.Function(t.task(),
                t.parameters().stream().map(p -> convert(p, names, scope, reporter)).toList(),
                t.using().stream().map(p -> convert(p, names, scope, reporter)).toList(),
                t.result().map(r -> convert(r, names, scope, reporter)).orElse(Special.NOTHING),
                t.raises().map(r -> convert(r, names, scope, reporter)).orElse(Type.NONE));
            case NamedType t -> convertNamed(t, names, scope, reporter);
            case AllType t -> new Named(library("skl.collections", "Vector"), List.of(convert(t.service(), names, scope, reporter)));
        };
    }

    private Type convertNamed(NamedType syntax, Names names, Map<String, Type> scope, Reporter reporter) {
        List<Type> arguments = syntax.arguments().stream().map(a -> convert(a, names, scope, reporter)).toList();
        Type known = scope.containsKey(syntax.name()) ? scope.get(syntax.name()) : BASIC.get(syntax.name());
        if (known != null) {
            if (!arguments.isEmpty()) {
                reporter.error(syntax.at(), "'" + syntax.name() + "' has no type arguments", "");
            }
            return syntax.member().isPresent() ? new Associated(known, syntax.member().get()) : known;
        }
        Symbol symbol = names.find(syntax.name());
        Definition definition = symbol == null ? null : definitions.get(symbol.declaration());
        if (definition == null) {
            return Special.UNKNOWN;
        }
        int expected = definition.parameters.size();
        if (arguments.size() != expected) {
            reporter.error(syntax.at(), expected == 0 ? "'" + syntax.name() + "' has no type arguments"
                : "'" + syntax.name() + "' needs " + count(expected, "type argument"), expected == 0 ? "" : "such as '" + example(definition) + "'");
            return Special.UNKNOWN;
        }
        Type type = definition.syntax() instanceof TypeDeclaration ? alias(definition, arguments) : new Named(definition, arguments);
        if (syntax.member().isEmpty()) {
            return type;
        }
        if (type instanceof Union union) {
            return union.members().stream().filter(m -> m instanceof Named n && n.definition().name().equals(syntax.member().get()))
                .findFirst().orElse(Special.UNKNOWN);
        }
        reporter.error(syntax.at(), "'" + syntax.name() + "." + syntax.member().get() + "' is a variant, not a type", "the type is '" + syntax.name() + "'");
        return Special.UNKNOWN;
    }

    private static String example(Definition definition) {
        List<String> examples = List.of("Int", "String", "Bool");
        List<String> arguments = new ArrayList<>();
        for (int i = 0; i < definition.parameters.size(); i++) {
            arguments.add(examples.get(i % examples.size()));
        }
        return definition.name() + "<" + String.join(", ", arguments) + ">";
    }

    static String count(int number, String thing) {
        return number + " " + thing + (number == 1 ? "" : "s");
    }

    private Type alias(Definition definition, List<Type> arguments) {
        Type body = aliases.get(definition);
        if (body == null) {
            if (!expanding.add(definition)) {
                return Special.UNKNOWN;
            }
            body = convert(((TypeDeclaration) definition.syntax()).type(), definition.names(), scope(definition), Reporter.SILENT);
            expanding.remove(definition);
            aliases.put(definition, body);
        }
        Named written = new Named(definition, arguments);
        Type type = substitute(body, arguments(written));
        return type instanceof Union union ? new Union(union.members(), written) : type;
    }

    /** Whether a named union contains itself other than through a field. */
    boolean isEndless(Definition alias) {
        return reaches(alias, alias, new HashSet<>());
    }

    private boolean reaches(Definition from, Definition to, Set<Definition> seen) {
        if (!(from.syntax() instanceof TypeDeclaration syntax) || !seen.add(from)) {
            return false;
        }
        List<Ast.Type> members = syntax.type() instanceof UnionType u ? u.members() : List.of(syntax.type());
        return members.stream().filter(m -> m instanceof NamedType).map(m -> from.names().find(((NamedType) m).name()))
            .filter(s -> s != null && definitions.containsKey(s.declaration())).map(s -> definitions.get(s.declaration()))
            .anyMatch(d -> d == to || reaches(d, to, seen));
    }

    /** The smallest type that contains all these. */
    public synchronized Type union(List<Type> types, Named label) {
        Set<Type> members = new LinkedHashSet<>();
        for (Type type : types) {
            Type member = resolve(type);
            if (member == Special.UNKNOWN) {
                return Special.UNKNOWN;
            }
            if (member instanceof Union union) {
                members.addAll(union.members());
            } else if (member != Special.NEVER) {
                members.add(member);
            }
        }
        return members.size() == 1 ? members.iterator().next() : members.isEmpty() ? Type.NONE : new Union(members, label);
    }

    public Type substitute(Type type, Map<Parameter, Type> substitution) {
        if (substitution.isEmpty()) {
            return type;
        }
        return switch (type) {
            case Parameter t -> substitution.getOrDefault(t, t);
            case Named t -> t.arguments().isEmpty() ? t : new Named(t.definition(), t.arguments().stream().map(a -> substitute(a, substitution)).toList());
            case Union t -> {
                List<Type> members = t.members().stream().map(m -> substitute(m, substitution)).toList();
                yield members.equals(List.copyOf(t.members())) ? t : union(members, t.label() == null ? null : (Named) substitute(t.label(), substitution));
            }
            case Type.Function t -> new Type.Function(t.task(), t.parameters().stream().map(p -> substitute(p, substitution)).toList(),
                t.using().stream().map(p -> substitute(p, substitution)).toList(), substitute(t.result(), substitution), substitute(t.raises(), substitution));
            case Associated t -> new Associated(substitute(t.owner(), substitution), t.name());
            case Variable t -> t.bound == null ? t : substitute(t.bound, substitution);
            default -> type;
        };
    }

    // Finding type arguments

    public int mark() {
        return bound.size();
    }

    /** Takes back everything found since the mark. */
    public void undo(int mark) {
        while (bound.size() > mark) {
            Step step = bound.removeLast();
            step.variable().bound = step.before();
        }
    }

    private boolean bind(Variable variable, Type type) {
        if (type == variable) {
            return true;
        }
        if (contains(type, variable)) {
            return false;
        }
        bound.add(new Step(variable, variable.bound));
        variable.bound = type;
        return true;
    }

    private boolean contains(Type type, Variable variable) {
        return switch (resolve(type)) {
            case Variable t -> t == variable;
            case Named t -> t.arguments().stream().anyMatch(a -> contains(a, variable));
            case Union t -> t.members().stream().anyMatch(m -> contains(m, variable));
            case Type.Function t -> t.parameters().stream().anyMatch(p -> contains(p, variable)) || contains(t.result(), variable);
            case Associated t -> contains(t.owner(), variable);
            default -> false;
        };
    }

    /** Follows variables and associated types on the outside. */
    public Type resolve(Type type) {
        if (type instanceof Variable variable) {
            return variable.bound == null ? variable : resolve(variable.bound);
        }
        if (type instanceof Associated associated) {
            return associated(associated);
        }
        if (type instanceof Union union && union.members().stream().anyMatch(m -> m instanceof Variable v && v.bound != null)) {
            return union(List.copyOf(union.members()), union.label());
        }
        return type;
    }

    private Type associated(Associated type) {
        Type owner = resolve(type.owner());
        if (owner == Special.UNKNOWN || depth > DEEPEST) {
            return Special.UNKNOWN;
        }
        if (owner instanceof Parameter || owner instanceof Variable || owner instanceof Associated || owner instanceof Named n && n.isTrait()) {
            return new Associated(owner, type.name());
        }
        depth++;
        try {
            for (Impl impl : impls) {
                if (!impl.associated().containsKey(type.name())) {
                    continue;
                }
                Map<Parameter, Type> substitution = variables(impl.parameters(), impl.syntax().at());
                if (unify(substitute(impl.target(), substitution), owner)) {
                    return resolve(substitute(impl.associated().get(type.name()), substitution));
                }
            }
        } finally {
            depth--;
        }
        return Special.UNKNOWN;
    }

    /** Follows variables everywhere, for messages and results. */
    public synchronized Type complete(Type type) {
        return switch (resolve(type)) {
            case Named t -> new Named(t.definition(), t.arguments().stream().map(this::complete).toList());
            case Union t -> {
                yield union(t.members().stream().map(this::complete).toList(), t.label() == null ? null : (Named) complete(t.label()));
            }
            case Type.Function t -> new Type.Function(t.task(), t.parameters().stream().map(this::complete).toList(),
                t.using().stream().map(this::complete).toList(), complete(t.result()), complete(t.raises()));
            case Associated t -> new Associated(complete(t.owner()), t.name());
            case Type t -> t;
        };
    }

    public Map<Parameter, Type> variables(List<Parameter> parameters, Position at) {
        Map<Parameter, Type> result = new LinkedHashMap<>();
        parameters.forEach(p -> result.put(p, new Variable(p.toString(), at)));
        return result;
    }

    /** Whether both types are the same. */
    public boolean unify(Type first, Type second) {
        int mark = mark();
        boolean same = same(resolve(first), resolve(second));
        if (!same) {
            undo(mark);
        }
        return same;
    }

    private boolean same(Type a, Type b) {
        if (a == b) {
            return true;
        }
        if (a instanceof Variable v) {
            return bind(v, b);
        }
        if (b instanceof Variable v) {
            return bind(v, a);
        }
        if (a == Special.UNKNOWN || b == Special.UNKNOWN) {
            return true;
        }
        return switch (a) {
            case Named x -> b instanceof Named y && x.definition() == y.definition() && allSame(x.arguments(), y.arguments());
            case Union x -> b instanceof Union y && x.members().size() == y.members().size()
                && x.members().stream().allMatch(m -> y.members().stream().anyMatch(n -> unify(m, n)));
            case Type.Function x -> b instanceof Type.Function y && x.task() == y.task() && allSame(x.parameters(), y.parameters()) && unify(x.result(), y.result())
                && unify(x.raises(), y.raises());
            case Associated x -> b instanceof Associated y && x.name().equals(y.name()) && unify(x.owner(), y.owner());
            default -> a.equals(b);
        };
    }

    private boolean allSame(List<Type> first, List<Type> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int i = 0; i < first.size(); i++) {
            if (!unify(first.get(i), second.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** Whether both types are the same, without finding type arguments. */
    boolean unifyOnce(Type first, Type second) {
        int mark = mark();
        boolean same = unify(first, second);
        undo(mark);
        return same;
    }

    /** Whether a value of the first type can stand where the second is expected. */
    public boolean fits(Type from, Type to) {
        int mark = mark();
        boolean fits = isPart(resolve(from), resolve(to));
        if (!fits) {
            undo(mark);
        }
        return fits;
    }

    private boolean isPart(Type from, Type to) {
        if (from == to || from == Special.NEVER) {
            return true;
        }
        if (from == Special.UNKNOWN || to == Special.UNKNOWN) {
            return same(from, to);
        }
        if (from == Special.NOTHING || to == Special.NOTHING) {
            return false;
        }
        if (to instanceof Variable || from instanceof Variable) {
            return same(from, to);
        }
        if (from instanceof Union && to instanceof Named trait && trait.isTrait()) {
            return satisfies(from, trait);
        }
        if (from instanceof Union union) {
            return unify(from, to) || union.members().stream().allMatch(m -> fits(m, to));
        }
        if (to instanceof Union union) {
            return union.members().stream().filter(m -> !(resolve(m) instanceof Variable)).anyMatch(m -> unify(from, m))
                || union.members().stream().filter(m -> resolve(m) instanceof Variable).anyMatch(m -> unify(from, m))
                || union.members().stream().anyMatch(m -> isWrapper(from, resolve(m)) && fits(from, m));
        }
        if (isWrapper(from, to)) {
            return fits(((Named) from).arguments().getFirst(), ((Named) to).arguments().getFirst());
        }
        if (to instanceof Named trait && trait.isTrait()) {
            return satisfies(from, trait);
        }
        if (from instanceof Type.Function f && to instanceof Type.Function t) {
            if (f.parameters().size() != t.parameters().size() || t.task() && !f.task()) {
                return false;
            }
            // A function without 'using' can ignore what the caller supplies
            if (!f.using().isEmpty() && !allSame(f.using(), t.using())) {
                return false;
            }
            for (int i = 0; i < f.parameters().size(); i++) {
                if (!fits(t.parameters().get(i), f.parameters().get(i))) {
                    return false;
                }
            }
            return fits(f.result(), t.result()) && errorsFit(f.raises(), t.raises());
        }
        return same(from, to);
    }

    /** The records of 'Option' and 'Result' are the only ones that fit if their content does. All other types need the same arguments. */
    private static boolean isWrapper(Type from, Type to) {
        return from instanceof Named f && to instanceof Named t && f.definition() == t.definition()
            && List.of("Some", "Ok", "Err").stream().anyMatch(n -> f.definition().isFromLibrary("skl", n));
    }

    // Errors

    /** Lets a call collect the errors of several arguments in one type parameter. */
    void grow(Set<Variable> variables) {
        growing.addAll(variables);
    }

    void stopGrowing(Set<Variable> variables) {
        growing.removeAll(variables);
    }

    /** The single errors of a set. Contains variables that are not known yet. */
    public List<Type> errors(Type raised) {
        Type type = resolve(raised);
        return type instanceof Union union ? union.members().stream().flatMap(m -> resolve(m) == m ? java.util.stream.Stream.of(m) : errors(m).stream()).toList() : List.of(type);
    }

    /** Whether all errors of the first set can be raised where the second is declared. What is left over goes into the type parameter of the second. */
    boolean errorsFit(Type from, Type to) {
        Set<Variable> open = new LinkedHashSet<>();
        findOpen(to, open);
        List<Type> declared = errors(to);
        List<Type> left = errors(from).stream().filter(e -> !(e instanceof Variable) && !declared.contains(e)).distinct().toList();
        if (left.contains(Special.UNKNOWN) || declared.contains(Special.UNKNOWN)) {
            return true;
        }
        if (open.isEmpty()) {
            return left.isEmpty();
        }
        Variable variable = open.iterator().next();
        List<Type> all = new ArrayList<>(variable.bound == null ? List.of() : errors(variable.bound));
        all.addAll(left);
        return bind(variable, union(all, null));
    }

    private void findOpen(Type type, Set<Variable> open) {
        if (type instanceof Variable variable) {
            if (variable.bound == null || growing.contains(variable)) {
                open.add(variable);
            } else {
                findOpen(variable.bound, open);
            }
        } else if (type instanceof Union union) {
            union.members().forEach(m -> findOpen(m, open));
        }
    }

    // Traits

    private boolean satisfies(Type type, Named trait) {
        if (isEquality(trait.definition())) {
            return followsFromContent(type, trait);
        }
        if (trait.definition().isFromLibrary("skl", "Value")) {
            if (isValue(type, new HashSet<>())) {
                return true;
            }
        }
        if (trait.definition().isFromLibrary("skl", "ThreadSafe")) {
            return isThreadSafe(type);
        }
        for (Named bound : bounds(type)) {
            if (bound.definition() == trait.definition() && unify(bound, trait)) {
                return true;
            }
        }
        if (type instanceof Parameter || type instanceof Associated || type instanceof Named n && n.isTrait()) {
            return false;
        }
        if (isDescription(trait.definition())) {
            Named description = describe(type, trait.definition());
            return description != null && unify(description, trait);
        }
        if (isImplemented(type, trait)) {
            return true;
        }
        if (type instanceof Named n && n.isEnum()) {
            Type underlying = underlying(n.definition());
            return underlying != null && closure(trait).stream().allMatch(t -> functions(t.definition()).values().stream().allMatch(Types::worksOnEnums))
                && fits(underlying, trait);
        }
        return type instanceof Union union
            && closure(trait).stream().allMatch(t -> functions(t.definition()).values().stream().noneMatch(f -> !isFixed(t.definition(), f.name()) && !worksOnUnions(f)))
            && closure(trait).stream().noneMatch(t -> ((TraitDeclaration) t.definition().syntax()).items().stream().anyMatch(i -> i instanceof AssociatedType))
            && union.members().stream().allMatch(m -> fits(m, trait));
    }

    /** Whether an 'impl' of the program or the library fits. */
    private boolean isImplemented(Type type, Named trait) {
        for (Impl impl : impls) {
            if (impl.trait().definition() != trait.definition()) {
                continue;
            }
            int mark = mark();
            Map<Parameter, Type> substitution = variables(impl.parameters(), impl.syntax().at());
            // The bounds come first, because they can determine errors such as 'E | F' in the trait
            if (unify(substitute(impl.target(), substitution), type) && missingBound(impl.parameters(), substitution) == null
                && unify(substitute(impl.trait(), substitution), trait)
                && missingBound(impl.parameters(), substitution) == null) {
                return true;
            }
            undo(mark);
        }
        return false;
    }

    /** An enum has the functions of its underlying type, unless they change the value or need another one of the same type. */
    private static boolean worksOnEnums(Function function) {
        return function.receiver() != null && !function.receiver().mutable() && !function.syntax().returnsPlace()
            && function.syntax().parameters().stream().noneMatch(p -> p.type().filter(Types::namesSelf).isPresent())
            && function.syntax().result().filter(Types::namesSelf).isEmpty();
    }

    /** The body that the trait contains for the function, or null. */
    public static TraitFunction body(Definition trait, String function) {
        return ((TraitDeclaration) trait.syntax()).items().stream().filter(i -> i instanceof TraitFunction f && f.signature().name().equals(function))
            .map(i -> (TraitFunction) i).findFirst().orElse(null);
    }

    public static boolean isFixed(Definition trait, String function) {
        return body(trait, function) != null && !body(trait, function).replaceable();
    }

    /** Each member of a union can answer for itself. */
    private static boolean worksOnUnions(Function function) {
        return function.receiver() != null && function.syntax().parameters().stream().noneMatch(p -> p.type().filter(Types::namesSelf).isPresent())
            && function.syntax().result().filter(r -> !(r instanceof NamedType t && t.name().equals("Self")) && namesSelf(r)).isEmpty();
    }

    private static boolean namesSelf(Ast.Type type) {
        return switch (type) {
            case NamedType t -> t.name().equals("Self") || t.arguments().stream().anyMatch(Types::namesSelf);
            case UnionType t -> t.members().stream().anyMatch(Types::namesSelf);
            case AllType t -> namesSelf(t.service());
            case FunctionType t -> t.parameters().stream().anyMatch(Types::namesSelf) || t.result().filter(Types::namesSelf).isPresent();
        };
    }

    /** The first bound that a type argument does not satisfy, as 'Order' and 'Comparable', or null. */
    public List<Type> missingBound(List<Parameter> parameters, Map<Parameter, Type> substitution) {
        // Twice, because a bound can determine the argument of an earlier parameter.
        for (int round = 0; round < 2; round++) {
            for (Parameter parameter : parameters) {
                for (Type bound : parameter.bounds) {
                    Type argument = substitution.get(parameter);
                    if (!(resolve(argument) instanceof Variable) && !fits(argument, substitute(bound, substitution))) {
                        return List.of(argument, substitute(bound, substitution));
                    }
                }
            }
        }
        return null;
    }

    /** The traits that a type satisfies by its declaration as a parameter, an associated type or a trait. */
    private List<Named> bounds(Type type) {
        List<Named> result = new ArrayList<>();
        switch (type) {
            case Parameter t -> t.bounds.stream().filter(b -> b instanceof Named).forEach(b -> result.addAll(closure((Named) b)));
            case Named t when t.isTrait() -> result.addAll(closure(t));
            case Associated t -> {
                for (Named trait : bounds(resolve(t.owner()))) {
                    for (Ast.TraitItem item : ((TraitDeclaration) trait.definition().syntax()).items()) {
                        if (item instanceof AssociatedType a && a.name().equals(t.name())) {
                            for (Ast.Type bound : a.bounds()) {
                                if (substitute(convert(bound, trait.definition().names(), scope(trait.definition()), Reporter.SILENT), arguments(trait)) instanceof Named n) {
                                    result.addAll(closure(n));
                                }
                            }
                        }
                    }
                }
            }
            default -> { }
        }
        return result;
    }

    /** The type of a service inside of the function that requires it: some type that satisfies the trait. */
    Type anonymous(Type service, String name) {
        if (service instanceof Named n && n.isTrait()) {
            Parameter result = new Parameter(name + ": " + n);
            result.bounds = List.of(n);
            return result;
        }
        return service instanceof Named n && n.arguments().size() == 1 && n.arguments().getFirst() instanceof Named t && t.isTrait()
            ? new Named(n.definition(), List.of(anonymous(t, name))) : service;
    }

    boolean isEquatable(Type type) {
        return followsFromContent(type, new Named(library("skl", "Equatable"), List.of()));
    }

    /** Whether the compiler adds the trait to every type whose content allows it. */
    static boolean isEquality(Definition trait) {
        return trait.isFromLibrary("skl", "Equatable") || trait.isFromLibrary("skl.collections", "Hashable");
    }

    /** What is being examined. A type that contains itself has the trait if nothing else speaks against it. */
    private final Set<List<Object>> examined = new HashSet<>();

    /** @param trait 'Equatable' or 'Hashable' */
    private boolean followsFromContent(Type open, Named trait) {
        Type type = resolve(open);
        return switch (type) {
            case Type.Function t -> false;
            case Union t -> t.members().stream().allMatch(m -> followsFromContent(m, trait));
            case Named t when t.isRecord() -> {
                List<Object> question = List.of(trait.definition(), complete(t));
                if (t.definition().isFromLibrary("skl", "Ref") || isResource(t.definition()) || !examined.add(question)) {
                    yield true;
                }
                try {
                    // Whoever defines when its values are equal must define the hash code, too
                    yield definesEquality(t.definition()) ? isImplemented(t, trait)
                        : (t.definition().isFromLibrary("skl.memory", "Buffer") ? t.arguments().stream() : fields(t).stream().map(Field::type))
                            .allMatch(f -> followsFromContent(f, trait));
                } finally {
                    examined.remove(question);
                }
            }
            case Named t when t.isEnum() -> underlying(t.definition()) == null || followsFromContent(underlying(t.definition()), trait);
            case Named t -> bounds(t).stream().anyMatch(b -> b.definition() == trait.definition());
            case Parameter t -> bounds(t).stream().anyMatch(b -> b.definition() == trait.definition());
            case Associated t -> bounds(t).stream().anyMatch(b -> b.definition() == trait.definition());
            default -> true;
        };
    }

    boolean definesEquality(Definition record) {
        return impls.stream().anyMatch(i -> i.trait().definition().isFromLibrary("skl", "Equatable") && i.target() instanceof Named n && n.definition() == record);
    }

    // Descriptions of types

    private static final String INSPECTION = "skl.inspection";

    /** Whether the compiler implements the trait by describing the structure of a type. */
    public static boolean isDescription(Definition trait) {
        return trait.syntax() instanceof TraitDeclaration && trait.names().moduleName().equals(INSPECTION);
    }

    /** From now on, opaque records of other modules hide their fields. */
    void viewFrom(Names file) {
        viewer = file;
    }

    /** The trait with the arguments that describe the type, such as {@code RecordInfo<Field<Address, Int>>}, or null if it does not apply. */
    private Named describe(Type type, Definition trait) {
        return switch (trait.name()) {
            case "TypeInfo" -> type instanceof Special ? null : new Named(trait, List.of());
            case "RecordInfo" -> type instanceof Named n && n.isRecord() && isOpen(n) ? new Named(trait, List.of(union(fieldsOf(n), null))) : null;
            case "EnumInfo" -> type instanceof Named n && n.isEnum() && isOpen(underlying(n.definition())) ? new Named(trait, List.of(union(fieldsOf(n), null))) : null;
            case "UnionInfo" -> type instanceof Union u && !u.members().isEmpty() && repeatedName(u) == null ? new Named(trait, List.of(union(membersOf(u), null))) : null;
            default -> throw new IllegalStateException(trait.name());
        };
    }

    /** A name that several members of the union have, because they come from different modules, or null. */
    static String repeatedName(Union union) {
        Set<String> names = new HashSet<>();
        return union.members().stream().map(Types::nameOf).filter(n -> !names.add(n)).findFirst().orElse(null);
    }

    /** Whether values can be taken apart and created here. An object with an identity is more than its content. */
    private boolean isOpen(Type type) {
        return !(type instanceof Named n && n.definition().syntax() instanceof RecordDeclaration r)
            || !isObject(n) && (!r.opaque() || viewer == null || n.definition().names().isSameModule(viewer));
    }

    /** The descriptions of the fields of a record, or of those of the type below an enum, in their order. */
    public synchronized List<Type> fieldsOf(Named type) {
        Type content = type.isEnum() ? underlying(type.definition()) : type;
        List<Type> values = content == null ? List.of() : content instanceof Named n && n.isRecord() ? fields(n).stream().map(Field::type).toList() : List.of(content);
        return values.stream().<Type>map(v -> new Named(library(INSPECTION, "Field"), List.of(type, v))).toList();
    }

    /** The descriptions of the members of a union. The order depends only on the type, not on how it was written. */
    public synchronized List<Type> membersOf(Union type) {
        return sorted(type).stream().<Type>map(m -> new Named(library(INSPECTION, "Member"), List.of(type, m))).toList();
    }

    private static List<Type> sorted(Union type) {
        return type.members().stream().sorted(java.util.Comparator.comparing(Types::nameOf)
            .thenComparing(m -> m instanceof Named n ? n.definition().names().moduleName() : "")).toList();
    }

    /** The text of a type for programs. Two ways to write the same type have the same text. */
    public static String nameOf(Type type) {
        return switch (type) {
            case Named t -> t.definition().name() + (t.arguments().isEmpty() ? "" : "<" + namesOf(t.arguments()) + ">");
            case Union t -> t.members().isEmpty() ? "none" : String.join(" | ", sorted(t).stream().map(Types::nameOf).toList());
            case Type.Function t -> (t.task() ? "task fn(" : "fn(") + namesOf(t.parameters()) + ")" + (t.result() == Special.NOTHING ? "" : " -> " + nameOf(t.result()))
                + (t.using().isEmpty() ? "" : " using (" + namesOf(t.using()) + ")") + (t.raises().equals(Type.NONE) ? "" : " raises " + nameOf(t.raises()));
            default -> type.toString();
        };
    }

    private static String namesOf(List<Type> types) {
        return String.join(", ", types.stream().map(Types::nameOf).toList());
    }

    // Resources

    boolean hasResources() {
        return impls.stream().anyMatch(i -> i.trait().definition().isFromLibrary("skl", "Resource"));
    }

    public boolean isResource(Definition definition) {
        return impls.stream().anyMatch(i -> i.trait().definition().isFromLibrary("skl", "Resource") && i.target() instanceof Named n && n.definition() == definition);
    }

    /** Whether the type contains neither a reference nor a resource, so that its values are independent of everything else. */
    boolean isValue(Type type) {
        return isValue(type, new HashSet<>());
    }

    private boolean isValue(Type type, Set<Type> seen) {
        return switch (resolve(type)) {
            case Type.Function t -> false;
            case Union t -> t.members().stream().allMatch(m -> isValue(m, seen));
            case Named t when t.isRecord() -> !t.definition().isFromLibrary("skl", "Ref") && !isResource(t.definition()) && parts(t, seen).allMatch(p -> isValue(p, seen));
            case Named t when t.isEnum() -> underlying(t.definition()) == null || isValue(underlying(t.definition()), seen);
            case Type t when t instanceof Type.Basic || t == Special.UNKNOWN -> true;
            case Type t -> isBoundTo(t, "Value");
        };
    }

    /** Whether several tasks can use the value at once. */
    boolean isThreadSafe(Type type) {
        return unsafePart(type, new HashSet<>()) == null;
    }

    /** The first part of the type that only one task can use, or null. */
    private Type unsafePart(Type open, Set<Type> seen) {
        Type type = resolve(open);
        return switch (type) {
            case Type.Function t -> t.task() ? null : t;
            case Union t -> firstUnsafe(t.members().stream(), seen);
            case Named t when t.definition().isFromLibrary("skl", "Ref") -> t;
            case Named t when t.isRecord() && isImplemented(t, new Named(library("skl", "ThreadSafe"), List.of())) -> null;
            // Everyone who has access to a resource can change it, whatever its fields are
            case Named t when t.isRecord() && isResource(t.definition()) -> t;
            case Named t when t.isRecord() -> firstUnsafe(parts(t, seen), seen);
            case Named t when t.isEnum() -> underlying(t.definition()) == null ? null : unsafePart(underlying(t.definition()), seen);
            case Type t when t instanceof Type.Basic || t instanceof Special -> null;
            case Type t -> isBoundTo(t, "ThreadSafe") || isBoundTo(t, "Value") ? null : t;
        };
    }

    private Type firstUnsafe(java.util.stream.Stream<Type> parts, Set<Type> seen) {
        return parts.map(p -> unsafePart(p, seen)).filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    /** Why the type is not 'ThreadSafe', for messages. */
    String whyNotThreadSafe(Type open) {
        Type type = complete(open);
        Type part = unsafePart(type, new HashSet<>());
        if (part != type) {
            String field = !(type instanceof Named n && n.definition().syntax() instanceof RecordDeclaration r && !r.opaque()) ? "it"
                : fields(n).stream().filter(f -> !isThreadSafe(f.type())).map(f -> "its field '" + f.name() + "'").findFirst().orElse("it");
            return field + " contains '" + complete(part) + "'";
        }
        return switch (part) {
            case Type.Function t -> "only a 'task fn' is 'ThreadSafe'";
            case Named t when t.isRecord() && !t.definition().isFromLibrary("skl", "Ref") -> "a resource is 'ThreadSafe' only if its package promises it with an 'impl'";
            case Named t when t.isRecord() -> "everyone who knows a 'Ref' can change its content";
            case Named t -> "let the trait build on it: 'trait " + t + ": ThreadSafe'";
            default -> "state it as a bound: ': ThreadSafe'";
        };
    }

    private boolean isBoundTo(Type type, String trait) {
        return bounds(type).stream().anyMatch(b -> b.definition().isFromLibrary("skl", trait));
    }

    /** The types of the fields, or none if the type is being examined already. */
    private java.util.stream.Stream<Type> parts(Named record, Set<Type> seen) {
        if (!seen.add(complete(record))) {
            return java.util.stream.Stream.of();
        }
        return record.definition().isFromLibrary("skl.memory", "Buffer") ? record.arguments().stream() : fields(record).stream().map(Field::type);
    }

    /** Whether a value of the type can contain access to a resource. Behind a trait or a function there can be one. */
    boolean canHoldResource(Type type) {
        return canHold(type, new HashSet<>());
    }

    private boolean canHold(Type type, Set<Type> seen) {
        return switch (resolve(type)) {
            case Type.Function t -> true;
            case Union t -> t.members().stream().anyMatch(m -> canHold(m, seen));
            case Named t when t.isRecord() -> isResource(t.definition()) || parts(t, seen).anyMatch(p -> canHold(p, seen));
            case Named t when t.isEnum() -> underlying(t.definition()) != null && canHold(underlying(t.definition()), seen);
            case Type t when t instanceof Type.Basic || t instanceof Special -> false;
            case Type t -> !isBoundTo(t, "Value");
        };
    }

    /** Something with an identity, whose content can change without its variable. */
    boolean isObject(Type type) {
        return resolve(type) instanceof Named n && (n.definition().isFromLibrary("skl", "Ref") || isResource(n.definition()));
    }

    /** Whether the way to a place leads through an object that others can know. */
    boolean behindObject(Ast.Expression place, Facts facts) {
        Ast.Expression target = switch (place) {
            case Ast.Member e -> e.target();
            case Ast.Index e -> e.target();
            case Ast.Call e when e.target() instanceof Ast.Member m -> m.target();
            default -> null;
        };
        return target != null && (facts.type(target) != null && isObject(facts.type(target)) || behindObject(target, facts));
    }

    /** Whether values of the type are iterators, which allow only one pass. */
    boolean isIterator(Type type) {
        return switch (resolve(type)) {
            case Union t -> t.members().stream().anyMatch(this::isIterator);
            case Named t when !t.isTrait() -> impls.stream().anyMatch(i -> i.trait().definition().isFromLibrary("skl.iteration", "InputIterator")
                && i.target() instanceof Named n && n.definition() == t.definition());
            case Type t -> bounds(t).stream().anyMatch(b -> b.definition().isFromLibrary("skl.iteration", "InputIterator"));
        };
    }

    /** Whether the type shows an object in which others can store access to a resource. */
    boolean showsObject(Type type) {
        return showsObject(type, new HashSet<>());
    }

    private boolean showsObject(Type type, Set<Type> seen) {
        return switch (resolve(type)) {
            case Union t -> t.members().stream().anyMatch(m -> showsObject(m, seen));
            case Named t when t.definition().isFromLibrary("skl", "Ref") -> canHoldResource(t.arguments().getFirst());
            case Named t when t.isRecord() -> parts(t, seen).anyMatch(p -> showsObject(p, seen));
            default -> false;
        };
    }

    // After a dot

    /** The function that a value of the type offers under the name, or null. */
    Method method(Type receiver, String name, Position at) {
        Method declared = declared(receiver, name, at);
        Type type = resolve(receiver);
        if (declared != null || type instanceof Parameter || type instanceof Associated || type instanceof Variable) {
            return declared;
        }
        for (Definition trait : traits()) {
            if (isDescription(trait) && functions(trait).containsKey(name)) {
                Named description = describe(type, trait);
                if (description != null) {
                    return ofTrait(description, name, type, at);
                }
            }
        }
        return null;
    }

    /** What the program declares goes before the descriptions of the compiler. */
    private Method declared(Type receiver, String name, Position at) {
        Type type = resolve(receiver);
        for (Function function : methods.getOrDefault(name, List.of())) {
            int mark = mark();
            Map<Parameter, Type> substitution = variables(function.typeParameters(), at);
            if (fits(type, substitute(function.receiver().type(), substitution))) {
                return new Method(function, substitution);
            }
            undo(mark);
        }
        for (Named bound : bounds(type)) {
            if (functions(bound.definition()).containsKey(name)) {
                return ofTrait(bound, name, type, at);
            }
        }
        for (Impl impl : impls) {
            if (!functions(impl.trait().definition()).containsKey(name)) {
                continue;
            }
            int mark = mark();
            Map<Parameter, Type> substitution = variables(impl.parameters(), at);
            if (unify(substitute(impl.target(), substitution), type) && missingBound(impl.parameters(), substitution) == null) {
                Method method = ofTrait((Named) substitute(impl.trait(), substitution), name, type, at);
                // Those of the 'impl' come along, because only the arguments of the call tell the ones that stand nowhere but in the trait
                Map<Parameter, Type> all = new LinkedHashMap<>(substitution);
                all.putAll(method.substitution());
                return new Method(method.function(), all);
            }
            undo(mark);
        }
        if (type instanceof Named n && n.isEnum() && underlying(n.definition()) != null) {
            Method method = declared(underlying(n.definition()), name, at);
            return method != null && worksOnEnums(method.function()) ? method : null;
        }
        if (type instanceof Union) {
            for (Definition trait : definitions.values()) {
                if (trait.syntax() instanceof TraitDeclaration && !isDescription(trait) && functions(trait).containsKey(name)) {
                    int mark = mark();
                    Named wanted = new Named(trait, List.copyOf(variables(trait.parameters, at).values()));
                    if (fits(type, wanted)) {
                        return ofTrait(wanted, name, type, at);
                    }
                    undo(mark);
                }
            }
        }
        if (type instanceof Union union && !union.members().isEmpty()) {
            Method first = null;
            for (Type member : union.members()) {
                Method method = declared(member, name, at);
                if (method == null || first != null && method.function() != first.function()) {
                    return null;
                }
                first = first == null ? method : first;
            }
            return first;
        }
        return null;
    }

    /** The traits that offer the function to a value of the type. More than one leaves open which is meant. */
    List<Definition> traitsWith(Type receiver, Function function) {
        List<Definition> offering = definitions.values().stream()
            .filter(d -> d.syntax() instanceof TraitDeclaration && functions(d).containsKey(function.name()))
            .filter(d -> receiver instanceof Parameter || !isDescription(d) || functions(d).get(function.name()) == function).toList();
        if (offering.stream().noneMatch(d -> functions(d).get(function.name()) == function)) {
            return List.of();
        }
        return offering.stream().filter(d -> {
            int mark = mark();
            boolean fits = fits(resolve(receiver), new Named(d, List.copyOf(variables(d.parameters, function.syntax().at()).values())));
            undo(mark);
            return fits;
        }).sorted(java.util.Comparator.comparing(Definition::name)).toList();
    }

    private Method ofTrait(Named trait, String name, Type self, Position at) {
        Function function = functions(trait.definition()).get(name);
        Map<Parameter, Type> substitution = new LinkedHashMap<>(arguments(trait));
        substitution.put(trait.definition().self, self);
        substitution.putAll(variables(function.typeParameters(), at));
        return new Method(function, substitution);
    }

    /** What a 'for' loop over the type yields and the errors that it can raise, or null. */
    List<Type> itemOf(Type type, Position at) {
        for (String trait : List.of("Forward", "InputIterator")) {
            Definition definition = library("skl.iteration", trait);
            Map<Parameter, Type> substitution = variables(definition.parameters, at);
            Named wanted = new Named(definition, List.copyOf(substitution.values()));
            if (fits(type, wanted)) {
                return List.of(resolve(wanted.arguments().getFirst()), trait.equals("Forward") ? Type.NONE : wanted.arguments().getLast());
            }
        }
        return null;
    }

    /** What stands between '[' and ']' for a collection of this type, or null. */
    Type elementOf(Type type, Position at) {
        Definition definition = library("skl.collections", "FromItems");
        Named wanted = new Named(definition, List.of(new Variable("T", at)));
        return fits(type, wanted) ? resolve(wanted.arguments().getFirst()) : null;
    }
}
