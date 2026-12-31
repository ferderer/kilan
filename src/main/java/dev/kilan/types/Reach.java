package dev.kilan.types;

import dev.kilan.names.Names;
import dev.kilan.names.Symbol;
import dev.kilan.syntax.Ast;
import dev.kilan.syntax.Ast.*;
import dev.kilan.syntax.Position;
import dev.kilan.types.Facts.Case;
import dev.kilan.types.Facts.Target;
import dev.kilan.types.Types.Impl;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finds every declaration that can influence a test, and whether the outside world can.
 *
 * <p>Two hashes answer two questions. The one of a declaration says whether it was changed itself; comments, layout and its place in the file do not
 * count. The one of a test covers all declarations within its reach: as long as it stays the same, so does the result.
 *
 * <p>The reach is rather too large than too small: an 'impl' belongs to it as soon as its type does.
 */
public final class Reach {

    /** @param references the declarations that it names, directly or through what the compiler has chosen */
    private record Content(String hash, List<Reference> references) {}

    /** @param because the function that needs the declaration as a service, or null. It is itself an earlier reference */
    private record Reference(Declaration declaration, Declaration because) {}

    /** What the compiler and foreign functions create without a name in the program, such as the range in {@code 0..10}. */
    private static final Map<String, List<String>> CREATED = Map.of("skl", List.of("Some", "None"), "skl.iteration", List.of("Range", "Steps"),
        "skl.collections", List.of("Vector", "Entry", "HashCode"), "skl.memory", List.of("Buffer"), "skl.inspection", List.of("Field", "Member", "Variant", "FieldValue"));

    private final Types types;
    private final Facts facts;
    private final Map<Declaration, Names> files = new IdentityHashMap<>();
    private final Map<Signature, Declaration> owners = new IdentityHashMap<>();
    private final Map<Declaration, Content> contents = new IdentityHashMap<>();
    /** What every test reaches. */
    private Map<Declaration, Declaration> always;

    public Reach(List<Names> files, TypeChecker.Result program) {
        types = program.types();
        facts = program.facts();
        for (Names names : files) {
            for (Declaration declaration : names.file().syntax().declarations()) {
                this.files.put(declaration, names);
                switch (declaration) {
                    case FunctionDeclaration d -> owners.put(d.signature(), d);
                    case ImplDeclaration d -> d.items().forEach(i -> {
                        if (i instanceof FunctionDeclaration f) {
                            owners.put(f.signature(), d);
                        }
                    });
                    case TraitDeclaration d -> d.items().forEach(i -> {
                        switch (i) {
                            case Signature s -> owners.put(s, d);
                            case TraitFunction f -> owners.put(f.signature(), d);
                            case AssociatedType a -> { }
                        }
                    });
                    default -> { }
                }
            }
        }
    }

    /** What a declaration names itself, without the services that the compiler has chosen for it. */
    public List<Declaration> usedBy(Declaration declaration) {
        return content(declaration).references().stream().filter(r -> r.because() == null).map(Reference::declaration).toList();
    }

    public Set<Declaration> of(TestDeclaration test) {
        return origins(test).keySet();
    }

    /** Everything within reach, each with the declaration through which it was found first. */
    private Map<Declaration, Declaration> origins(TestDeclaration test) {
        if (always == null) {
            always = extend(new IdentityHashMap<>(), CREATED.entrySet().stream()
                .flatMap(e -> e.getValue().stream().map(name -> types.library(e.getKey(), name).syntax())).toList());
        }
        return extend(new IdentityHashMap<>(always), List.of(test));
    }

    /** @param roots their own origins */
    private Map<Declaration, Declaration> extend(Map<Declaration, Declaration> origins, List<Declaration> roots) {
        roots.forEach(r -> origins.put(r, r));
        Deque<Declaration> open = new ArrayDeque<>(roots);
        while (!open.isEmpty()) {
            Declaration next = open.remove();
            for (Reference found : content(next).references()) {
                if (origins.putIfAbsent(found.declaration(), found.because() != null ? found.because() : next) == null) {
                    open.add(found.declaration());
                }
            }
            if (open.isEmpty()) {
                for (Impl impl : types.impls()) {
                    if (!origins.containsKey(impl.syntax()) && concerns(impl.target(), origins)) {
                        origins.put(impl.syntax(), impl.target() instanceof Type.Named n ? n.definition().syntax() : impl.syntax());
                        open.add(impl.syntax());
                    }
                }
            }
        }
        return origins;
    }

    /** The functions that lead from the test to a foreign one that is not 'pure', or null. The run of the tests catches what 'print' writes. */
    List<String> wayOutside(TestDeclaration test) {
        Map<Declaration, Declaration> origins = origins(test);
        List<String> shortest = null;
        for (Declaration declaration : origins.keySet()) {
            if (declaration instanceof FunctionDeclaration f && f.body().isEmpty() && !f.pure()
                && !(f.signature().name().equals("print") && files.get(f).moduleName().equals("skl"))) {
                LinkedList<String> way = new LinkedList<>();
                for (Declaration step = declaration; step != null; step = origins.get(step) == step ? null : origins.get(step)) {
                    if (step instanceof FunctionDeclaration s) {
                        way.addFirst("'" + s.signature().name() + "'");
                    } else if (step instanceof ImplDeclaration i && i.trait() instanceof NamedType trait && i.target() instanceof NamedType type) {
                        way.addFirst("'" + trait.name() + "' for '" + type.name() + "'");
                    }
                }
                if (shortest == null || way.size() < shortest.size() || way.size() == shortest.size() && way.toString().compareTo(shortest.toString()) < 0) {
                    shortest = way;
                }
            }
        }
        return shortest;
    }

    /** @param compiler changes with everything that belongs to the compiler, including the standard library */
    public String hash(TestDeclaration test, String compiler) {
        return hash(compiler + of(test).stream().filter(d -> !isLibrary(files.get(d)))
            .map(d -> files.get(d).moduleName() + ":" + content(d).hash()).sorted().collect(Collectors.joining("\n", "\n", "")));
    }

    public static boolean isLibrary(Names names) {
        return names.moduleName().equals("skl") || names.moduleName().startsWith("skl.");
    }

    /** Whether there can be a value of the type. */
    private static boolean concerns(Type target, Map<Declaration, Declaration> origins) {
        return switch (target) {
            case Type.Named n -> origins.containsKey(n.definition().syntax());
            case Type.Union u -> u.members().stream().anyMatch(m -> concerns(m, origins));
            default -> true;
        };
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);        // every Java platform has it
        }
    }

    private Content content(Declaration declaration) {
        Content known = contents.get(declaration);
        if (known == null) {
            Description description = new Description(files.get(declaration));
            description.add(declaration);
            known = new Content(hash(description.text.toString()), description.references);
            contents.put(declaration, known);
        }
        return known;
    }

    /** The syntax of a declaration without positions, together with what its names stand for. */
    private final class Description {

        final StringBuilder text = new StringBuilder();
        final List<Reference> references = new ArrayList<>();
        private final Set<Declaration> known = Collections.newSetFromMap(new IdentityHashMap<>());
        private Declaration because;
        private final Names names;

        Description(Names names) {
            this.names = names;
        }

        void add(Object part) {
            switch (part) {
                case Position p -> { }
                case Collection<?> all -> {
                    text.append('[');
                    all.forEach(this::add);
                    text.append(']');
                }
                case Optional<?> content -> {
                    text.append('?');
                    content.ifPresent(this::add);
                }
                case Ast node -> {
                    text.append(node.getClass().getSimpleName()).append('(');
                    for (RecordComponent component : node.getClass().getRecordComponents()) {
                        try {
                            add(component.getAccessor().invoke(node));
                        } catch (ReflectiveOperationException e) {
                            throw new IllegalStateException(e);
                        }
                    }
                    meaning(node);
                    text.append(')');
                }
                default -> {
                    String value = part.toString();
                    text.append(value.length()).append(':').append(value);
                }
            }
        }

        private void meaning(Ast node) {
            if (node instanceof Expression e) {
                function(facts.target(e));
            }
            if (node instanceof Index i) {
                function(facts.place(i));
            }
            Case found = facts.caseOf(node);
            if (found != null) {
                refer(found.definition().syntax(), found.name());
            }
            because = node instanceof Expression e && facts.target(e) != null ? owners.get(facts.target(e).function().syntax()) : null;
            facts.services(node).forEach(this::service);
            because = null;
            switch (node) {
                case Name n when names.find(n.name()) != null && names.find(n.name()).declaration() instanceof ValueDeclaration -> named(n.name());
                case TypeName n -> named(n.name());
                case NamedType n -> named(n.name());
                default -> { }
            }
        }

        private void named(String name) {
            Symbol symbol = names.find(name);
            if (symbol != null) {
                refer(symbol.declaration(), name);
            }
        }

        private void function(Target target) {
            if (target != null) {
                function(target.function());
            }
        }

        private void function(Function function) {
            refer(owners.get(function.syntax()), function.name());
        }

        /** @param service null where a call states the value itself */
        private void service(Service service) {
            switch (service) {
                case null -> text.append("stated;");
                case Service.Given s -> text.append("given ").append(s.level()).append(' ').append(s.index()).append(';');
                case Service.Spread s -> text.append("spread ").append(s.level()).append(' ').append(s.index()).append(' ').append(s.hidden()).append(';');
                case Service.Built s -> {
                    text.append("built ").append(s.level());
                    function(s.provider());
                    Declaration outer = because;
                    because = owners.get(s.provider().syntax());
                    s.inputs().forEach(this::service);
                    because = outer;
                }
                case Service.Collected s -> {
                    text.append("all ").append(s.level()).append(' ').append(s.elements().size());
                    s.elements().forEach(this::service);
                }
            }
        }

        private void refer(Declaration declaration, String name) {
            if (known.add(declaration)) {
                references.add(new Reference(declaration, because));
            }
            text.append("->").append(files.get(declaration).moduleName()).append('.').append(name).append(';');
        }
    }
}
