package dev.kilan.names;

import dev.kilan.syntax.Ast;
import dev.kilan.syntax.Ast.*;
import dev.kilan.syntax.Diagnostic;
import dev.kilan.syntax.Position;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Checks every name of one file: whether it exists, is visible, is unambiguous and may be used in this place.
 * What depends on types, such as the fields and functions after a dot, is left to the type checker.
 */
final class Resolver {

    private static final Set<String> BASIC_TYPES = Set.of("Bool", "Int", "Decimal", "Float", "Char", "Byte", "String");

    private final SourceFile file;
    private final Module module;
    private final Map<String, Module> modules;
    private final List<Diagnostic> diagnostics;

    /** Types and traits, functions and constants under the names that are valid in this file. */
    private final Map<String, List<Symbol>> symbols = new LinkedHashMap<>();
    /** The enums in scope for each variant. */
    private final Map<String, Set<String>> variants = new HashMap<>();

    private final Scope scope = new Scope();
    private final Set<String> typeParameters = new HashSet<>();
    private boolean hasSelfType = false;
    /** The 'pub' declaration whose signature is being checked, or null inside of bodies and values. */
    private Declaration exposed;
    /** Whether the results of the current function must be places. */
    private boolean returnsPlace = false;

    Resolver(SourceFile file, Module module, Map<String, Module> modules, List<Diagnostic> diagnostics) {
        this.file = file;
        this.module = module;
        this.modules = modules;
        this.diagnostics = diagnostics;
    }

    /** What the names of the file stand for. Complete after {@link #run()}. */
    Names names() {
        return new Names(file, module, symbols, variants);
    }

    void run() {
        siblings(file).forEach(this::bringExported);
        declareOwn();
        file.syntax().imports().forEach(this::resolveImport);
        file.syntax().declarations().forEach(this::declaration);
    }

    // The names of the file

    /** The other files of the same directory. Their 'pub' declarations need no import. */
    private List<SourceFile> siblings(SourceFile source) {
        return modules.get(Module.name(source.directory())).files().stream().filter(f -> f != source).toList();
    }

    private void bringExported(SourceFile source) {
        for (Declaration declaration : source.syntax().declarations()) {
            String name = nameOf(declaration);
            if (visibility(declaration) == Visibility.EXPORTED && find(source, name) == declaration && declared(name) == null) {
                bring(source, declaration);
            }
        }
    }

    /** What the name stands for if it was declared or imported itself. */
    private Symbol declared(String name) {
        return symbols.getOrDefault(name, List.of()).stream().filter(s -> s.origin() == null).findFirst().orElse(null);
    }

    private void declareOwn() {
        Set<String> receivers = new HashSet<>();
        for (Declaration declaration : file.syntax().declarations()) {
            String name = nameOf(declaration);
            if (name == null) {
                continue;
            }
            if (declaration instanceof FunctionDeclaration f && receiver(f.signature()).isPresent()) {
                Optional<Type> type = receiver(f.signature()).get().type();
                if (type.isEmpty()) {
                    error(f.at(), "'self' needs a type here", "write 'self: Order'");
                } else if (type.get() instanceof NamedType t && !receivers.add(t.name() + "." + name)) {
                    error(f.at(), "'" + t.name() + "' already has a function '" + name + "'", "");
                } else if (type.get() instanceof NamedType t) {
                    checkReceiver(f, t);
                    siblings(file).stream().filter(s -> hasFunction(s, name, t.name())).findFirst().ifPresent(s ->
                        error(f.at(), "'" + t.name() + "' already has a function '" + name + "'", "see '" + s.name() + "'"));
                }
                continue;
            }
            if (BASIC_TYPES.contains(name)) {
                error(declaration.at(), "'" + name + "' is built in and cannot be declared again", "");
                continue;
            }
            Symbol known = declared(name);
            if (known != null) {
                String where = known.file() == file ? "" : " in '" + known.file().name() + "'";
                error(declaration.at(), "'" + name + "' is already declared" + where, "");
                continue;
            }
            bring(file, declaration);
        }
    }

    /** A function with 'self' belongs to one type and stands in its module, so that it is found after a dot. */
    private void checkReceiver(FunctionDeclaration function, NamedType type) {
        String name = function.signature().name();
        String hint = "write a function without 'self'";
        if (function.signature().typeParameters().stream().anyMatch(p -> p.name().equals(type.name()))) {
            error(function.at(), "'self' cannot be of the type parameter '" + type.name() + "'", hint);
            return;
        }
        Symbol symbol = lookup(file, type.name());
        if (symbol != null && !symbol.file().directory().equals(module.path())) {
            error(function.at(), "'" + name + "' must be in the module '" + Module.name(symbol.file().directory()) + "' of '" + type.name() + "'", hint);
        } else if (symbol == null && BASIC_TYPES.contains(type.name()) && !Program.isLibrary(module)) {
            error(function.at(), "'" + name + "' cannot be added to the built-in type '" + type.name() + "'", hint);
        }
    }

    /** Whether another file declares a function with 'self' for the type that this file knows under the given name. */
    private boolean hasFunction(SourceFile other, String function, String type) {
        Symbol here = lookup(file, type);
        Symbol there = lookup(other, type);
        return here != null && there != null && here.declaration() == there.declaration()
            && other.syntax().declarations().stream().anyMatch(d -> d instanceof FunctionDeclaration f
                && f.signature().name().equals(function)
                && receiver(f.signature()).flatMap(Parameter::type).filter(t -> t instanceof NamedType n && n.name().equals(type)).isPresent());
    }

    private void resolveImport(Import statement) {
        String name = Module.name(statement.module());
        Module source = modules.get(name);
        if (source == null) {
            error(statement.at(), "there is no module '" + name + "'", missingModule(statement));
            return;
        }
        if (source == module) {
            error(statement.at(), "a module cannot import itself", "files of the same directory see each other's 'pub' declarations");
            return;
        }
        checkDependency(statement, source);
        for (ImportedName item : statement.names()) {
            String imported = item.name();
            Position at = item.at();
            Symbol symbol = find(source, imported);
            if (symbol == null) {
                String owner = source.files().stream().map(f -> enumWith(f, imported)).filter(e -> e != null).findFirst().orElse(null);
                error(at, "'" + name + "' does not declare '" + imported + "'",
                    owner != null ? "it is a variant; import '" + owner + "'"
                        : source.files().stream().anyMatch(f -> hasReceiver(f, imported)) ? "a function with 'self' needs no import, it belongs to its type"
                        : suggestion(imported));
            } else if (visibility(symbol.declaration()).isProvided()) {
                error(at, "'" + imported + "' is a 'provide' function", "only the compiler calls it; require its type with 'using'");
            } else if (visibility(symbol.declaration()) == Visibility.PRIVATE) {
                error(at, "'" + imported + "' is not visible outside of '" + symbol.file().name() + "'", "mark it 'pub' there");
            } else if (!source.isVisibleIn(module)) {
                error(at, "'" + imported + "' is not visible here", "it is visible only " + source.describeReach());
            } else if (item.alias().isPresent() && BASIC_TYPES.contains(item.known())) {
                error(at, "'" + item.known() + "' is built in and cannot be another name for '" + imported + "'", "");
            } else if (declared(item.known()) != null) {
                error(at, "'" + item.known() + "' is already declared or imported", clash(item, symbol));
            } else if (item.alias().isPresent() && isFree(item, symbol)) {
                error(at, "the name '" + imported + "' is free here, so it needs no other one", "write '" + imported + "'");
            } else {
                bring(symbol.file(), symbol.declaration(), item.known());
            }
        }
    }

    private String clash(ImportedName item, Symbol symbol) {
        if (declared(item.known()).declaration() == symbol.declaration()) {
            return "";
        }
        return !item.known().equals(item.name()) ? "choose another name" : "give one of them another name, as in '" + item.name() + " as "
            + (Character.isUpperCase(item.name().charAt(0)) ? "Other" : "other_") + item.name() + "'";
    }

    /** Whether nothing else has the name of the declaration in this file, so that an alias would only hide where it comes from. */
    private boolean isFree(ImportedName item, Symbol symbol) {
        return declared(item.name()) == null && file.syntax().imports().stream()
            .noneMatch(i -> i.names().stream().anyMatch(n -> n != item && n.name().equals(item.name()) && !isSame(i, n, symbol)));
    }

    private boolean isSame(Import statement, ImportedName item, Symbol symbol) {
        Module source = modules.get(Module.name(statement.module()));
        Symbol other = source == null ? null : find(source, item.name());
        return other != null && other.declaration() == symbol.declaration();
    }

    /** A package can be taken out of the application, so it imports only from itself and from the packages it depends on. */
    private void checkDependency(Import statement, Module source) {
        Package owner = module.owner();
        if (owner.name() == null || Module.isIn(source.path(), owner.path()) || Program.isLibrary(source)) {
            return;
        }
        String dependency = source.owner().name();
        if (dependency == null || !owner.dependencies().containsKey(dependency)) {
            error(statement.at(), "the package '" + owner.name() + "' cannot import '" + source.name() + "'",
                dependency == null ? "'" + source.name() + "' belongs to no package" : "add '" + dependency + "' to its dependencies");
        }
    }

    private String missingModule(Import statement) {
        String path = String.join("/", statement.module()) + ".kl";
        Module parent = modules.get(Module.name(statement.module().subList(0, statement.module().size() - 1)));
        if (parent == null || parent.files().stream().noneMatch(f -> f.name().equals(path))) {
            return "";
        }
        return parent.path().isEmpty() ? "'" + path + "' is in the root directory, which cannot be imported"
            : "'" + path + "' is a file; import its directory '" + parent.name() + "'";
    }

    /** Adds a declaration under its name, together with the variants of an enum or the records of a union. */
    private void bring(SourceFile source, Declaration declaration) {
        bring(source, declaration, nameOf(declaration));
    }

    /** @param known what the declaration is called in this file */
    private void bring(SourceFile source, Declaration declaration, String known) {
        add(known, new Symbol(source, declaration, null));
        if (declaration instanceof EnumDeclaration e) {
            e.variants().forEach(v -> variants.computeIfAbsent(v.name(), k -> new TreeSet<>()).add(known));
        } else if (declaration instanceof TypeDeclaration t) {
            for (String member : members(t)) {
                Symbol symbol = lookup(source, member);
                if (symbol != null && symbol.declaration() instanceof RecordDeclaration && symbol.file() != file
                    && symbol.file().directory().equals(source.directory())) {
                    add(member, new Symbol(symbol.file(), symbol.declaration(), t.name()));
                }
            }
        }
    }

    private void add(String name, Symbol symbol) {
        if (name == null) {
            return;
        }
        List<Symbol> known = symbols.computeIfAbsent(name, k -> new ArrayList<>());
        if (known.stream().noneMatch(s -> s.declaration() == symbol.declaration())) {
            known.add(symbol);
        } else if (symbol.origin() == null) {
            known.replaceAll(s -> s.declaration() == symbol.declaration() ? symbol : s);
        }
    }

    // Declarations

    private void declaration(Declaration declaration) {
        exposed = visibility(declaration) == Visibility.EXPORTED ? declaration : null;
        switch (declaration) {
            case RecordDeclaration d -> withTypeParameters(d.typeParameters(), () -> {
                if (d.opaque()) {
                    exposed = null;
                }
                unique(d.fields(), Field::name, "field");
                for (Field field : d.fields()) {
                    type(field.type());
                    field.defaultValue().ifPresent(this::constant);
                }
            });
            case EnumDeclaration d -> {
                unique(d.variants(), Variant::name, "variant");
                d.underlying().ifPresent(this::type);
                d.variants().forEach(v -> v.values().forEach(this::constant));
            }
            case TypeDeclaration d -> withTypeParameters(d.typeParameters(), () -> type(d.type()));
            case TraitDeclaration d -> withTypeParameters(d.typeParameters(), () -> {
                d.bases().forEach(this::type);
                Set<String> associated = associatedTypes(file, d, new HashSet<>());
                inType(associated, () -> {
                    for (TraitItem item : d.items()) {
                        switch (item) {
                            case AssociatedType a -> a.bounds().forEach(this::type);
                            case Signature s -> function(s, null);
                            case TraitFunction f -> function(f.signature(), f.body());
                        }
                    }
                });
            });
            case ImplDeclaration d -> withTypeParameters(d.typeParameters(), () -> {
                type(d.trait());
                type(d.target());
                checkAutomatic(d);
                Set<String> associated = new HashSet<>();
                if (d.trait() instanceof NamedType t) {
                    symbols.getOrDefault(t.name(), List.of()).stream()
                        .filter(s -> s.declaration() instanceof TraitDeclaration)
                        .forEach(s -> associated.addAll(associatedTypes(s.file(), (TraitDeclaration) s.declaration(), new HashSet<>())));
                }
                inType(associated, () -> {
                    for (ImplItem item : d.items()) {
                        switch (item) {
                            case TypeDefinition t -> type(t.type());
                            case FunctionDeclaration f -> function(f.signature(), f.body().orElseThrow());
                        }
                    }
                });
            });
            case FunctionDeclaration d -> {
                if (d.body().isEmpty() && !module.owner().foreign()) {
                    error(d.at(), "foreign functions are not allowed here", "set 'foreign = true' in the module.toml of "
                        + (module.owner().name() == null ? "the root directory" : "the package"));
                }
                function(d.signature(), d.body().orElse(null));
            }
            case TestDeclaration d -> {
                Stream<TestDeclaration> before = tests(file).takeWhile(t -> t != d);
                Stream<TestDeclaration> elsewhere = siblings(file).stream().filter(f -> f.name().compareTo(file.name()) < 0).flatMap(Resolver::tests);
                if (Stream.concat(before, elsewhere).anyMatch(t -> t.name().equals(d.name()))) {
                    error(d.at(), "this module already has a test '" + d.name() + "'", "");
                }
                function(d.function().signature(), d.function().body().orElseThrow());
            }
            case ValueDeclaration d -> {
                d.binding().type().ifPresent(this::type);
                constant(d.binding().value());
            }
        }
    }

    /** Whether the name stands here for this declaration of the library, which the compiler treats in a special way. */
    private boolean isLibraryName(String name, String declaration, String... module) {
        Symbol symbol = lookup(file, name);
        return symbol != null && symbol.file().directory().equals(List.of(module)) && declaration.equals(nameOf(symbol.declaration()));
    }

    /** Some traits of the library are satisfied automatically. */
    private void checkAutomatic(ImplDeclaration d) {
        if (!(d.trait() instanceof NamedType trait)) {
            return;
        }
        Symbol symbol = lookup(file, trait.name());
        if (symbol != null && symbol.file().directory().equals(List.of("skl", "inspection"))) {
            error(d.at(), "'" + trait.name() + "' cannot be implemented", "the compiler describes the types");
        } else if (isLibraryName(trait.name(), "Value", "skl")) {
            error(d.at(), "'Value' cannot be implemented", "every type without 'Ref' and without a resource satisfies it");
            return;
        } else if (isLibraryName(trait.name(), "ThreadSafe", "skl") && !module.owner().foreign()) {
            error(d.at(), "'ThreadSafe' cannot be promised here",
                "the compiler finds it out by itself; only for a resource or an opaque record, a package with 'foreign = true' in its module.toml can promise it");
        }
        String own = isLibraryName(trait.name(), "Equatable", "skl") ? "'=='" : isLibraryName(trait.name(), "ToText", "skl") ? "text"
            : isLibraryName(trait.name(), "Hashable", "skl", "collections") ? "hash code" : null;
        if (own != null) {
            Symbol target = d.target() instanceof NamedType t ? lookup(file, t.name()) : null;
            if (target != null && !(target.declaration() instanceof RecordDeclaration r && r.opaque())) {
                error(d.at(), "only an opaque record can define its own " + own,
                    own.equals("text") ? "all other types show their content" : "all other types are compared by their content");
            }
        }
    }

    private void function(Signature signature, Block body) {
        withTypeParameters(signature.typeParameters(), () -> {
            scope.open();
            for (Parameter parameter : signature.parameters()) {
                parameter.type().ifPresent(this::type);
                declare(parameter.at(), parameter.name(), parameter.mutable());
            }
            for (Parameter parameter : signature.using()) {
                parameter.type().ifPresent(this::type);
                declare(parameter.at(), parameter.name(), parameter.mutable());
            }
            signature.result().ifPresent(this::type);
            signature.raises().ifPresent(this::type);
            if (signature.returnsPlace() && !receiver(signature).map(Parameter::mutable).orElse(false)) {
                error(signature.at(), "only a function with 'var self' can return a place", "without 'var' after '->' the result is a value");
            }
            if (body != null) {
                exposed = null;
                returnsPlace = signature.returnsPlace();
                block(body);
                returnsPlace = false;
            }
            scope.close();
        });
    }

    private void withTypeParameters(List<TypeParameter> parameters, Runnable content) {
        List<String> added = new ArrayList<>();
        for (TypeParameter parameter : parameters) {
            if (typeParameters.add(parameter.name())) {
                added.add(parameter.name());
            } else {
                error(parameter.at(), "'" + parameter.name() + "' is already declared", "");
            }
        }
        parameters.forEach(p -> p.bounds().forEach(this::type));
        content.run();
        added.forEach(typeParameters::remove);
    }

    /** The inside of a trait or impl, where Self and the associated types are known. */
    private void inType(Set<String> associated, Runnable content) {
        Set<String> added = new HashSet<>(associated);
        added.removeIf(name -> !typeParameters.add(name));
        hasSelfType = true;
        content.run();
        hasSelfType = false;
        typeParameters.removeAll(added);
    }

    private Set<String> associatedTypes(SourceFile source, TraitDeclaration trait, Set<TraitDeclaration> seen) {
        Set<String> result = new HashSet<>();
        if (!seen.add(trait)) {
            return result;
        }
        trait.items().stream().filter(i -> i instanceof AssociatedType).forEach(i -> result.add(((AssociatedType) i).name()));
        for (Type base : trait.bases()) {
            if (base instanceof NamedType t) {
                Symbol symbol = lookup(source, t.name());
                if (symbol != null && symbol.declaration() instanceof TraitDeclaration b) {
                    result.addAll(associatedTypes(symbol.file(), b, seen));
                }
            }
        }
        return result;
    }

    private <T extends Ast> void unique(List<T> items, java.util.function.Function<T, String> name, String kind) {
        Set<String> seen = new HashSet<>();
        for (T item : items) {
            if (!seen.add(name.apply(item))) {
                error(item.at(), "the " + kind + " '" + name.apply(item) + "' is declared twice", "");
            }
        }
    }

    // Types

    private void type(Type type) {
        switch (type) {
            case NamedType t -> {
                t.arguments().forEach(this::type);
                if (typeParameters.contains(t.name()) || BASIC_TYPES.contains(t.name())) {
                    return;
                }
                if (t.name().equals("Self")) {
                    if (!hasSelfType) {
                        error(t.at(), "'Self' exists only in a trait or impl", "");
                    }
                    return;
                }
                List<Symbol> found = symbols.getOrDefault(t.name(), List.of());
                if (t.member().isPresent()) {
                    found.stream().findFirst().ifPresentOrElse(s -> qualified(t.at(), s, t.member().get()), () -> unknown(t.at(), t.name(), "type"));
                } else if (found.isEmpty()) {
                    if (variants.containsKey(t.name())) {
                        error(t.at(), "'" + t.name() + "' is a variant, not a type", "the type is '" + variants.get(t.name()).iterator().next() + "'");
                    } else {
                        unknown(t.at(), t.name(), "type");
                    }
                } else if (found.size() > 1) {
                    ambiguous(t.at(), t.name(), found, Set.of());
                } else {
                    checkReach(t.at(), t.name(), found.getFirst());
                }
            }
            case FunctionType t -> {
                t.parameters().forEach(this::type);
                t.using().forEach(this::type);
                t.result().ifPresent(this::type);
                t.raises().ifPresent(this::type);
            }
            case UnionType t -> t.members().forEach(this::type);
            case AllType t -> type(t.service());
        }
    }

    /** Whoever sees a declaration must also see the types it names. */
    private void checkReach(Position at, String name, Symbol type) {
        if (exposed == null) {
            return;
        }
        Module owner = modules.get(Module.name(type.file().directory()));
        boolean exported = visibility(type.declaration()) == Visibility.EXPORTED;
        if (!exported || !owner.reachesAsFarAs(module)) {
            error(at, "'" + name + "' is less visible than '" + nameOf(exposed) + "'",
                "'" + nameOf(exposed) + "' is visible " + module.describeReach() + ", '" + name + "' only "
                    + (exported ? owner.describeReach() : "in the file '" + type.file().name() + "'"));
        }
    }

    /** An uppercase name in an expression or pattern: a variant or a record. */
    private void caseName(Position at, String name) {
        List<Symbol> types = symbols.getOrDefault(name, List.of());
        Set<String> enums = variants.getOrDefault(name, Set.of());
        if (types.size() + enums.size() > 1) {
            ambiguous(at, name, types, enums);
        } else if (types.isEmpty() && enums.isEmpty()) {
            unknown(at, name, "variant or record");
        }
    }

    private void qualified(Position at, Symbol owner, String name) {
        boolean known = switch (owner.declaration()) {
            case EnumDeclaration e -> e.variants().stream().anyMatch(v -> v.name().equals(name));
            case TypeDeclaration t -> members(t).contains(name);
            default -> true;
        };
        if (!known) {
            error(at, "'" + nameOf(owner.declaration()) + "' has no '" + name + "'", "");
        }
    }

    /** Two keys that are written alike would lose an entry. */
    private void checkKeys(ListLiteral list) {
        Set<String> seen = new HashSet<>();
        for (Item item : list.items()) {
            String key = item.key().map(Resolver::textOfKey).orElse(null);
            if (key != null && !seen.add(key)) {
                error(item.key().orElseThrow().at(), "the key " + key + " occurs twice", "");
            }
        }
    }

    /** The text of a key that always has the same value, or null. */
    private static String textOfKey(Expression key) {
        return switch (key) {
            case StringLiteral e -> "\"" + e.value() + "\"";
            case IntegerLiteral e -> String.valueOf(e.value());
            case DecimalLiteral e -> e.value().toPlainString();
            case FloatLiteral e -> String.valueOf(e.value());
            case BooleanLiteral e -> String.valueOf(e.value());
            case CharLiteral e -> "Char '" + Character.toString(e.value()) + "'";
            case ByteLiteral e -> "Byte " + Byte.toUnsignedInt(e.value());
            case Unary e -> textOfKey(e.operand()) == null ? null : e.operator() + textOfKey(e.operand());
            case Name e -> "'" + e.name() + "'";
            case TypeName e -> "'" + e.name() + "'";
            case Member e when textOfKey(e.target()) != null -> textOfKey(e.target()).replace("'", "").transform(t -> "'" + t + "." + e.name() + "'");
            default -> null;
        };
    }

    /** Outside of its module, an opaque record can neither be created nor taken apart. */
    private void checkOpaque(Position at, Optional<String> union, String name) {
        List<Symbol> found = symbols.getOrDefault(union.orElse(name), List.of());
        if (found.size() != 1) {
            return;
        }
        Symbol symbol = union.isPresent() ? lookup(found.getFirst().file(), name) : found.getFirst();
        if (symbol != null && symbol.declaration() instanceof RecordDeclaration d && d.opaque() && !symbol.file().directory().equals(module.path())) {
            error(at, "'" + name + "' is opaque", "only its module '" + Module.name(symbol.file().directory()) + "' can create it or see its fields");
        }
    }

    private void ambiguous(Position at, String name, List<Symbol> types, Set<String> enums) {
        List<String> forms = new ArrayList<>();
        for (Symbol symbol : types) {
            String union = symbol.origin() != null ? symbol.origin() : unionWith(symbol.file(), name);
            if (union != null) {
                forms.add("'" + union + "." + name + "'");
            }
        }
        enums.forEach(e -> forms.add("'" + e + "." + name + "'"));
        error(at, "'" + name + "' is ambiguous", "write " + String.join(" or ", forms));
    }

    // Statements

    private void block(Block block) {
        scope.open();
        block.statements().forEach(this::statement);
        scope.close();
    }

    private void statement(Statement statement) {
        switch (statement) {
            case Block s -> block(s);
            case Binding s -> {
                s.type().ifPresent(this::type);
                expression(s.value());
                declare(s.at(), s.name(), s.mutable());
            }
            case Assignment s -> {
                expression(s.value());
                assignment(s);
            }
            case If s -> {
                expression(s.condition());
                block(s.then());
                s.otherwise().ifPresent(this::statement);
            }
            case While s -> {
                expression(s.condition());
                block(s.body());
            }
            case For s -> {
                expression(s.items());
                scope.open();
                declare(s.at(), s.name(), false);
                block(s.body());
                scope.close();
            }
            case With s -> {
                scope.open();
                for (WithItem item : s.items()) {
                    switch (item) {
                        case Provision given -> {
                            expression(given.value());
                            given.name().ifPresent(name -> declare(given.at(), name, false));
                        }
                        case Parameter required -> {
                            type(required.type().orElseThrow());
                            declare(required.at(), required.name(), false);
                        }
                    }
                }
                block(s.body());
                scope.close();
            }
            case Return s -> {
                s.value().ifPresent(this::expression);
                if (returnsPlace && s.value().flatMap(Expression::root).filter(root -> root.name().equals("self")).isEmpty()) {
                    error(s.at(), "the result must be a place that starts at 'self'", "such as 'return self.items[position]'");
                }
            }
            case Raise s -> expression(s.error());
            case Break s -> { }
            case Continue s -> { }
            case ExpressionStatement s -> expression(s.expression());
        }
    }

    private void assignment(Assignment assignment) {
        if (!(assignment.target() instanceof Name variable)) {
            expression(assignment.target());        // whether the place can be changed depends on types: it can behind a Ref
            return;
        }
        String name = variable.name();
        Scope.Local local = scope.find(name);
        if (local == null) {
            if (symbols.containsKey(name)) {
                error(assignment.at(), "'" + name + "' cannot be changed", "only variables declared with 'var' can");
            } else {
                unknown(assignment.at(), name, "variable");
            }
        } else if (!local.mutable()) {
            error(assignment.at(), "'" + name + "' cannot be changed", name.equals("self") ? "write 'var self' in the signature" : "declare it with 'var'");
        } else if (local.lambda() < scope.lambda) {
            error(assignment.at(), "a lambda cannot change '" + name + "'", "it works with a copy; return the new value instead");
        }
    }

    private void declare(Position at, String name, boolean mutable) {
        if (name.startsWith("_")) {
            return;
        }
        if (scope.find(name) != null) {
            error(at, "'" + name + "' is already declared here", "choose another name");
        }
        scope.add(name, mutable);
    }

    // Expressions

    private void expression(Expression expression) {
        switch (expression) {
            case IntegerLiteral e -> { }
            case DecimalLiteral e -> { }
            case FloatLiteral e -> { }
            case BooleanLiteral e -> { }
            case CharLiteral e -> { }
            case ByteLiteral e -> { }
            case StringLiteral e -> { }
            case Interpolation e -> e.parts().forEach(this::expression);
            case RecordLiteral e -> {
                e.type().ifPresent(t -> {
                    if (t.member().isPresent()) {
                        type(t);
                    } else {
                        t.arguments().forEach(this::type);
                        caseName(t.at(), t.name());
                    }
                    checkOpaque(t.at(), t.member().isPresent() ? Optional.of(t.name()) : Optional.empty(), t.member().orElse(t.name()));
                });
                unique(e.fields(), FieldValue::name, "field");
                e.fields().forEach(f -> expression(f.value()));
            }
            case ListLiteral e -> {
                e.items().forEach(i -> {
                    i.key().ifPresent(this::expression);
                    expression(i.value());
                });
                checkKeys(e);
            }
            case Name e -> name(e);
            case TypeName e -> {
                e.arguments().forEach(this::type);
                caseName(e.at(), e.name());
                checkOpaque(e.at(), Optional.empty(), e.name());
            }
            case Member e -> {
                // 'Red' in 'Red.name()' is a value, 'Color' in 'Color.variants()' a type
                if (e.target() instanceof TypeName t && (symbols.containsKey(t.name()) || typeParameters.contains(t.name()) || !variants.containsKey(t.name()))) {
                    boolean variant = Character.isUpperCase(e.name().charAt(0));
                    type(new NamedType(t.at(), t.name(), t.arguments(), variant ? Optional.of(e.name()) : Optional.empty()));
                    if (variant) {
                        checkOpaque(t.at(), Optional.of(t.name()), e.name());
                    }
                } else {
                    expression(e.target());
                }
            }
            case Changed e -> expression(e.place());        // whether it can be changed depends on types, as in an assignment
            case Index e -> {
                expression(e.target());
                expression(e.index());
            }
            case Call e -> {
                expression(e.target());
                e.typeArguments().forEach(this::type);
                e.arguments().forEach(this::expression);
                checkOverlap(e.arguments().stream().filter(a -> a instanceof Changed).map(a -> ((Changed) a).place()).toList());
                e.using().forEach(p -> expression(p.value()));
            }
            case Unary e -> expression(e.operand());
            case Binary e -> {
                expression(e.left());
                expression(e.right());
            }
            case Choice e -> {
                expression(e.condition());
                expression(e.then());
                expression(e.otherwise());
            }
            case Lambda e -> {
                scope.open();
                scope.lambda++;
                boolean outer = returnsPlace;
                returnsPlace = false;
                e.parameters().forEach(p -> declare(e.at(), p, false));
                statement(e.body());
                returnsPlace = outer;
                scope.lambda--;
                scope.close();
            }
            case Match e -> {
                expression(e.subject());
                e.arms().forEach(this::arm);
            }
            case Catch e -> {
                expression(e.expression());
                e.arms().forEach(this::arm);
            }
        }
    }

    /** Two places that one call changes must not overlap. */
    private void checkOverlap(List<Expression> places) {
        for (int i = 1; i < places.size(); i++) {
            for (int j = 0; j < i; j++) {
                if (Places.overlap(places.get(i), places.get(j))) {
                    error(places.get(i).at(), "this call changes the same place twice", "pass different variables or fields");
                    return;
                }
            }
        }
    }

    private void name(Name name) {
        if (scope.find(name.name()) != null) {
            return;
        }
        if (name.name().equals("self")) {
            error(name.at(), "this function has no 'self'", "");
            return;
        }
        List<Symbol> found = symbols.getOrDefault(name.name(), List.of());
        if (!found.isEmpty()) {
            if (visibility(found.getFirst().declaration()).isProvided()) {
                error(name.at(), "'" + name.name() + "' is a 'provide' function", "only the compiler calls it; require its type with 'using'");
            }
        } else if (hasReceiver(file, name.name()) || siblings(file).stream().anyMatch(f -> hasReceiver(f, name.name()))) {
            error(name.at(), "'" + name.name() + "' is a function with 'self'", "call it as 'value." + name.name() + "(...)'");
        } else {
            unknown(name.at(), name.name(), "name");
        }
    }

    private void arm(Arm arm) {
        scope.open();
        pattern(arm.pattern());
        statement(arm.body());
        scope.close();
    }

    private void pattern(Pattern pattern) {
        switch (pattern) {
            case LiteralPattern p -> { }
            case VariablePattern p -> {
                p.type().ifPresent(t -> {
                    type(t);
                    if (t instanceof NamedType n && typeParameters.contains(n.name()) && n.member().isEmpty()) {
                        error(t.at(), "a pattern cannot test for the type parameter '" + n.name() + "'", "");
                    }
                });
                declare(p.at(), p.name(), false);
            }
            case CasePattern p -> {
                if (p.qualifier().isPresent()) {
                    type(new NamedType(p.at(), p.qualifier().get(), List.of(), Optional.of(p.name())));
                } else {
                    caseName(p.at(), p.name());
                }
                p.content().ifPresent(content -> {
                    checkOpaque(p.at(), p.qualifier(), p.name());
                    pattern(content);
                });
            }
        }
    }

    /** Values outside of functions: no calls, except to create a record with one field. */
    private void constant(Expression expression) {
        Declaration outer = exposed;
        exposed = null;
        expression(expression);
        exposed = outer;
        Position at = notConstant(expression);
        if (at != null) {
            error(at, "this value is not constant", "a module and the predefined fields of an enum are not computed at run time");
        }
    }

    private Position notConstant(Expression expression) {
        return switch (expression) {
            case IntegerLiteral e -> null;
            case DecimalLiteral e -> null;
            case FloatLiteral e -> null;
            case BooleanLiteral e -> null;
            case CharLiteral e -> null;
            case ByteLiteral e -> null;
            case StringLiteral e -> null;
            case Name e -> null;
            case TypeName e -> isLibraryName(e.name(), "Ref", "skl") ? e.at() : null;
            case Interpolation e -> first(e.parts());
            case RecordLiteral e when e.type().filter(t -> isLibraryName(t.name(), "Ref", "skl")).isPresent() -> e.at();
            case RecordLiteral e -> first(e.fields().stream().map(FieldValue::value).toList());
            case ListLiteral e -> {
                List<Expression> values = new ArrayList<>();
                e.items().forEach(i -> {
                    i.key().ifPresent(values::add);
                    values.add(i.value());
                });
                yield first(values);
            }
            case Index e -> e.at();
            case Member e -> notConstant(e.target());
            case Call e -> e.target() instanceof TypeName t && !isLibraryName(t.name(), "Ref", "skl") ? first(e.arguments()) : e.at();
            case Unary e -> notConstant(e.operand());
            case Binary e -> first(List.of(e.left(), e.right()));
            case Choice e -> first(List.of(e.condition(), e.then(), e.otherwise()));
            default -> expression.at();
        };
    }

    private Position first(List<Expression> expressions) {
        return expressions.stream().map(this::notConstant).filter(p -> p != null).findFirst().orElse(null);
    }

    // Searching

    private static String nameOf(Declaration declaration) {
        return switch (declaration) {
            case RecordDeclaration d -> d.name();
            case EnumDeclaration d -> d.name();
            case TypeDeclaration d -> d.name();
            case TraitDeclaration d -> d.name();
            case FunctionDeclaration d -> d.signature().name();
            case ValueDeclaration d -> d.binding().name();
            case ImplDeclaration d -> null;
            case TestDeclaration d -> null;
        };
    }

    private static Visibility visibility(Declaration declaration) {
        boolean exported = switch (declaration) {
            case RecordDeclaration d -> d.exported();
            case EnumDeclaration d -> d.exported();
            case TypeDeclaration d -> d.exported();
            case TraitDeclaration d -> d.exported();
            case ValueDeclaration d -> d.exported();
            case FunctionDeclaration d -> d.visibility() == Visibility.EXPORTED;
            case ImplDeclaration d -> false;
            case TestDeclaration d -> false;
        };
        return declaration instanceof FunctionDeclaration f ? f.visibility() : exported ? Visibility.EXPORTED : Visibility.PRIVATE;
    }

    private static Stream<TestDeclaration> tests(SourceFile file) {
        return file.syntax().declarations().stream().filter(d -> d instanceof TestDeclaration).map(d -> (TestDeclaration) d);
    }

    private static Optional<Parameter> receiver(Signature signature) {
        return signature.parameters().stream().filter(p -> p.name().equals("self")).findFirst();
    }

    /** A declaration that can be named on its own, so not a function with 'self'. */
    private static Declaration find(SourceFile file, String name) {
        return file.syntax().declarations().stream()
            .filter(d -> name.equals(nameOf(d)) && !(d instanceof FunctionDeclaration f && receiver(f.signature()).isPresent()))
            .findFirst().orElse(null);
    }

    /** A declaration of the module, preferably an exported one. */
    private static Symbol find(Module module, String name) {
        Symbol result = null;
        for (SourceFile file : module.files()) {
            Declaration declaration = find(file, name);
            if (declaration != null && (result == null || visibility(declaration) == Visibility.EXPORTED)) {
                result = new Symbol(file, declaration, null);
            }
        }
        return result;
    }

    private static boolean hasReceiver(SourceFile file, String name) {
        return file.syntax().declarations().stream()
            .anyMatch(d -> d instanceof FunctionDeclaration f && f.signature().name().equals(name) && receiver(f.signature()).isPresent());
    }

    private static String enumWith(SourceFile file, String variant) {
        return file.syntax().declarations().stream()
            .filter(d -> d instanceof EnumDeclaration e && e.variants().stream().anyMatch(v -> v.name().equals(variant)))
            .map(Resolver::nameOf).findFirst().orElse(null);
    }

    private static String unionWith(SourceFile file, String member) {
        return file.syntax().declarations().stream()
            .filter(d -> d instanceof TypeDeclaration t && members(t).contains(member))
            .map(Resolver::nameOf).findFirst().orElse(null);
    }

    private static List<String> members(TypeDeclaration declaration) {
        List<Type> types = declaration.type() instanceof UnionType u ? u.members() : List.of(declaration.type());
        return types.stream().filter(t -> t instanceof NamedType).map(t -> ((NamedType) t).name()).toList();
    }

    /** What a name means in a file. */
    private Symbol lookup(SourceFile source, String name) {
        Declaration own = find(source, name);
        if (own != null) {
            return new Symbol(source, own, null);
        }
        for (SourceFile sibling : siblings(source)) {
            Declaration declaration = find(sibling, name);
            if (declaration != null && visibility(declaration) == Visibility.EXPORTED) {
                return new Symbol(sibling, declaration, null);
            }
        }
        for (Import statement : source.syntax().imports()) {
            Module target = modules.get(Module.name(statement.module()));
            for (ImportedName item : statement.names()) {
                if (target != null && item.known().equals(name) && find(target, item.name()) != null) {
                    return find(target, item.name());
                }
            }
        }
        return null;
    }

    // Messages

    private void unknown(Position at, String name, String kind) {
        error(at, "unknown " + kind + " '" + name + "'", suggestion(name));
    }

    /** The import that would make the name known, or the reason why there is none. */
    private String suggestion(String name) {
        String hidden = "";
        for (Module other : modules.values()) {
            for (SourceFile source : other.files()) {
                String declared = source == file ? null : unionWith(source, name) != null ? unionWith(source, name) : find(source, name) != null ? name : enumWith(source, name);
                Declaration declaration = declared == null ? null : find(source, declared);
                if (declaration == null || visibility(declaration).isProvided()) {
                    continue;
                }
                if (visibility(declaration) == Visibility.PRIVATE) {
                    hidden = "mark it 'pub' in '" + source.name() + "'";
                } else if (other.path().isEmpty()) {
                    hidden = "it exists in the root directory, which cannot be imported";
                } else if (other.isVisibleIn(module)) {
                    return "add 'import " + other.name() + " { " + declared + " }'";
                } else {
                    hidden = "it exists in '" + other.name() + "' but is not visible here";
                }
            }
        }
        return hidden;
    }

    private void error(Position at, String message, String hint) {
        if (diagnostics.stream().noneMatch(d -> d.at().equals(at) && d.message().equals(message))) {
            diagnostics.add(new Diagnostic(at, message, hint));
        }
    }
}
