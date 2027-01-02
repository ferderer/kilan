package dev.kilan.run;

import dev.kilan.names.Names;
import dev.kilan.names.Symbol;
import dev.kilan.syntax.Ast;
import dev.kilan.syntax.Ast.*;
import dev.kilan.syntax.Position;
import dev.kilan.types.Definition;
import dev.kilan.types.Facts;
import dev.kilan.types.Facts.Case;
import dev.kilan.types.Facts.Target;
import dev.kilan.types.Function;
import dev.kilan.types.Function.Argument;
import dev.kilan.types.Service;
import dev.kilan.types.Type;
import dev.kilan.types.Type.Named;
import dev.kilan.types.TypeChecker;
import dev.kilan.types.Types;
import dev.kilan.types.Types.Impl;
import java.io.PrintStream;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Runs a checked program directly on its syntax tree.
 *
 * <p>Which function a call means depends on types, for example in {@code C.from_items(items)}. Every running function therefore knows its
 * type arguments, and together with the findings of the type checker they give the exact type of every expression.
 *
 * <p>An interpreter belongs to one thread. The types are common to all and are their own lock, because every question to them can leave something
 * behind for the next one.
 */
public final class Interpreter {

    /** How a statement ends. */
    private enum Exit { NORMAL, BREAK, CONTINUE, RETURN }

    /** An exit in the middle of an expression, as in {@code match x { None => return 1 }}. */
    private static final class Leave extends RuntimeException {

        final Exit exit;

        Leave(Exit exit) {
            super(null, null, false, false);
            this.exit = exit;
        }
    }

    /** A function with its body and its type arguments. */
    private record Code(Function function, Optional<Block> body, Environment environment) {}

    /** @param self the type for which a function of a trait is wanted, if it is one */
    private record Resolved(Function function, Environment environment, Definition trait) {}

    private static final class Frame {

        final Names names;
        /** Changes when a 'with' block introduces a service whose type is known only by its trait. */
        Environment environment;
        /** What the function has received and what the 'with' blocks around the current statement give. */
        List<Scope> scopes = List.of();
        final boolean returnsPlace;
        final Map<String, Place> variables = new HashMap<>();
        Object result;

        Frame(Names names, Environment environment, boolean returnsPlace) {
            this.names = names;
            this.environment = environment;
            this.returnsPlace = returnsPlace;
        }
    }

    /** The values of a 'using' or 'with' and the services that belong to it. */
    private static final class Scope {

        final List<Object> values;
        final Map<Function, List<Instance>> services;
        /** What must be closed at the end, in the order of creation. */
        final List<Value.Record> resources;

        Scope(List<Object> values) {
            this(values, new IdentityHashMap<>(), new ArrayList<>());
        }

        private Scope(List<Object> values, Map<Function, List<Instance>> services, List<Value.Record> resources) {
            this.values = values;
            this.services = services;
            this.resources = resources;
        }

        /** The same scope for a callback, which also sees what its caller supplies. */
        Scope with(List<Object> values) {
            return new Scope(values, services, resources);
        }
    }

    /** @param inputs what the service was built from */
    private record Instance(List<Object> inputs, Object value) {}

    /** What the caller of a callback supplies, and the scope that owns it. */
    record Supplied(List<Object> values, Scope owner) {

        static final Supplied NOTHING = new Supplied(List.of(), new Scope(List.of()));
    }

    private static final String COLLECTIONS = "skl.collections";
    private static final String INSPECTION = "skl.inspection";
    private static final String ITERATION = "skl.iteration";
    /** What a thread needs for the deepest recursion. The system reserves it, but uses only what is needed. */
    public static final long STACK = 512L * 1024 * 1024;
    private static final int DEEPEST = 20_000;
    private static final String FAILED = "assertion failed";
    private static final Set<String> COMPARISONS = Set.of("==", "!=", "<", "<=", ">", ">=");
    private static final Environment EMPTY = new Environment(Map.of());

    /** What the interpreters of all threads have in common. */
    private static final class Program {

        volatile PrintStream output;
        final List<String> arguments;
        final OpenFiles files = new OpenFiles();
        /** The names of the 'provide' functions behind the elements of a collection of services. */
        final Map<Object, List<String>> serviceNames = Collections.synchronizedMap(new IdentityHashMap<>());

        /** Whether tasks run one after another, so that the result is the same in every run. */
        boolean sequential = false;
        /** Those whose task has ended. They know the types of many expressions already. */
        final Queue<Interpreter> idle = new ConcurrentLinkedQueue<>();

        Program(PrintStream output, List<String> arguments) {
            this.output = output;
            this.arguments = arguments;
        }
    }

    private final Program program;
    private final Types types;
    private final Facts facts;
    private final Map<Function, Definition> traits = new IdentityHashMap<>();
    private final Map<Map<Type.Parameter, Type>, Environment> environments = new HashMap<>();
    private final Map<Expression, Map<Environment, Resolved>> calls = new IdentityHashMap<>();
    private final Map<Ast, Map<Environment, Type>> exact = new IdentityHashMap<>();
    private final Map<Function, Map<Environment, Code>> implementations = new IdentityHashMap<>();
    private final Map<ValueDeclaration, Object> constants = new IdentityHashMap<>();
    private final Map<Lambda, Set<String>> captured = new IdentityHashMap<>();
    /** The innermost scope, to which new resources belong. */
    private Scope active = new Scope(List.of());
    private int depth = 0;
    private final long seed;
    /** Whether a defect ends only a part of the program, so that resources must be closed. */
    private boolean confined = false;
    /** The task that this thread runs, or null. */
    private Group.Task task;
    /** How many calls of 'cleanup' are running. Cancellation does not interrupt them. */
    private int cleaning = 0;

    /** @param arguments what the user has given the program */
    public Interpreter(TypeChecker.Result result, PrintStream output, List<String> arguments) {
        this.program = new Program(output, arguments);
        this.types = result.types();
        this.facts = result.facts();
        this.seed = new SecureRandom().nextLong();
        types.traits().forEach(t -> types.functions(t).values().forEach(f -> traits.put(f, t)));
    }

    /** For another thread of the same program. */
    private Interpreter(Interpreter other) {
        this.program = other.program;
        this.types = other.types;
        this.facts = other.facts;
        this.seed = other.seed;
        this.traits.putAll(other.traits);
    }

    /** Runs a test. The next one can follow even after a defect. */
    public void test(TestDeclaration test, PrintStream output) {
        program.output = output;
        program.sequential = !test.outside();
        confined = true;
        run(facts.function(test.function()), test.function());
    }

    /** Runs a function without parameters. */
    public void run(FunctionDeclaration main) {
        run(types.function(main), main);
    }

    private void run(Function function, FunctionDeclaration main) {
        Scope application = new Scope(new ArrayList<>());
        List<Scope> scopes = List.of(application);
        try {
            inside(application, () -> {
                List<Object> services = facts.services(function.syntax()).stream().map(s -> supply(s, scopes)).toList();
                application.values.addAll(services);
                return call(new Code(function, main.body(), EMPTY), null, new Object[0], services, application);
            });
        } catch (Raised e) {
            throw new Raised(e.error(), text(e.error()));
        }
    }

    // Types

    private Environment environment(Map<Type.Parameter, Type> arguments) {
        return arguments.isEmpty() ? EMPTY : environments.computeIfAbsent(arguments, Environment::new);
    }

    /** The type without parameters and variables. */
    private Type exact(Type type, Environment environment) {
        synchronized (types) {
            return types.complete(types.substitute(types.complete(type), environment.arguments));
        }
    }

    private Type exact(Expression expression, Frame frame) {
        return exact.computeIfAbsent(expression, e -> new IdentityHashMap<>())
            .computeIfAbsent(frame.environment, e -> exact(facts.type(expression), e));
    }

    private Resolved resolve(Expression at, Target target, Environment environment) {
        return calls.computeIfAbsent(at, e -> new IdentityHashMap<>()).computeIfAbsent(environment, e -> {
            Map<Type.Parameter, Type> arguments = new HashMap<>();
            target.arguments().forEach((parameter, type) -> arguments.put(parameter, exact(type, e)));
            return new Resolved(target.function(), environment(arguments), traits.get(target.function()));
        });
    }

    private static Type typeOf(Object value) {
        return switch (value) {
            case Long v -> Type.INT;
            case BigDecimal v -> Type.DECIMAL;
            case Double v -> Type.FLOAT;
            case Boolean v -> Type.BOOL;
            case Integer v -> Type.CHAR;
            case Byte v -> Type.BYTE;
            case String v -> Type.STRING;
            case Value.Record v -> v.type;
            case Value.Variant v -> v.type;
            case Value.Reference v -> v.type;
            case Value.Buffer v -> v.type;
            case Value.Handle v -> v.type;
            default -> throw new IllegalStateException("no type for " + value);
        };
    }

    /** The member of a union to which a value belongs. */
    private Type memberOf(Type.Union union, Object value) {
        Type type = typeOf(value);
        if (union.members().contains(type)) {
            return type;
        }
        for (Type member : union.members()) {
            if (fits(type, member)) {
                return member;
            }
        }
        throw new IllegalStateException(type + " is not in " + union);
    }

    private boolean fits(Type type, Type wanted) {
        synchronized (types) {
            int mark = types.mark();
            boolean fits = types.fits(type, wanted);
            types.undo(mark);
            return fits;
        }
    }

    // Functions

    /** Calls a function, which can belong to a trait. */
    private Object call(Resolved target, Object self, Object[] arguments) {
        return call(target, self, arguments, List.of());
    }

    private Object call(Resolved target, Object self, Object[] arguments, List<Object> services) {
        if (target.trait() == null) {
            return call(new Code(target.function(), body(target.function()), target.environment()), self, arguments, services, null);
        }
        if (target.trait().isFromLibrary("skl", "Equatable")) {
            return equal(self, arguments[0]);
        }
        if (target.trait().isFromLibrary(COLLECTIONS, "Hashable")) {
            return new Value.Record(new Named(types.library(COLLECTIONS, "HashCode"), List.of()), new Object[] {hash(self)});
        }
        if (Types.isDescription(target.trait())) {
            return describe(target.function().name(), target.environment().get(target.trait().self()), self, arguments);
        }
        return callTrait(target.trait(), target.function(), target.environment(), self, arguments, services);
    }

    private Optional<Block> body(Function function) {
        return bodies.computeIfAbsent(function, f -> f.names().file().syntax().declarations().stream()
            .filter(d -> d instanceof FunctionDeclaration g && g.signature() == f.syntax()).findFirst().flatMap(d -> ((FunctionDeclaration) d).body()));
    }

    private final Map<Function, Optional<Block>> bodies = new IdentityHashMap<>();

    private Object callTrait(Definition trait, Function function, Environment environment, Object self, Object[] arguments) {
        return callTrait(trait, function, environment, self, arguments, List.of());
    }

    private Object callTrait(Definition trait, Function function, Environment environment, Object self, Object[] arguments, List<Object> services) {
        Code known = implementations.computeIfAbsent(function, f -> new IdentityHashMap<>()).get(environment);
        if (known == null) {
            synchronized (types) {
                known = implementation(trait, function, environment);
            }
            if (known != null) {
                implementations.get(function).put(environment, known);
            }
        }
        if (known != null) {
            return call(known, self, arguments, services, null);
        }
        Object value = self instanceof Place p ? p.read() : self;
        Type type = environment.get(trait.self());
        if (type instanceof Type.Union union) {
            return callTrait(trait, function, with(environment, trait.self(), memberOf(union, value)), self, arguments, services);
        }
        if (value instanceof Value.Variant variant && variant.content != null) {
            return callTrait(trait, function, with(environment, trait.self(), typeOf(variant.content)), variant.content, arguments, services);
        }
        throw new Defect("'" + trait.name() + "' cannot be used with '" + type + "' yet");
    }

    private Environment with(Environment environment, Type.Parameter parameter, Type type) {
        Map<Type.Parameter, Type> arguments = new HashMap<>(environment.arguments);
        arguments.put(parameter, type);
        return environment(arguments);
    }

    /** The body for a function of a trait, or null if it depends on the value. */
    private Code implementation(Definition trait, Function function, Environment environment) {
        TraitFunction inTrait = Types.body(trait, function.name());
        Code fallback = inTrait == null ? null : new Code(function, Optional.of(inTrait.body()), environment);
        if (inTrait != null && !inTrait.replaceable()) {
            return fallback;
        }
        Type self = environment.get(trait.self());
        Named wanted = new Named(trait, trait.parameters().stream().map(environment::get).toList());
        for (Impl impl : types.impls()) {
            if (impl.trait().definition() != trait) {
                continue;
            }
            int mark = types.mark();
            Map<Type.Parameter, Type> found = types.variables(impl.parameters(), impl.syntax().at());
            if (types.unify(types.substitute(impl.target(), found), self) && types.missingBound(impl.parameters(), found) == null
                && types.unify(types.substitute(impl.trait(), found), wanted)) {
                Map<Type.Parameter, Type> arguments = new HashMap<>();
                found.forEach((parameter, type) -> arguments.put(parameter, types.complete(type)));
                types.undo(mark);
                for (ImplItem item : impl.syntax().items()) {
                    if (item instanceof FunctionDeclaration f && f.signature().name().equals(function.name())) {
                        Function own = facts.function(f);
                        for (int i = 0; i < function.typeParameters().size(); i++) {
                            arguments.put(own.typeParameters().get(impl.parameters().size() + i), environment.get(function.typeParameters().get(i)));
                        }
                        return new Code(own, f.body(), environment(arguments));
                    }
                }
                return fallback;
            }
            types.undo(mark);
        }
        return null;
    }

    /** @param own the scope of the function if it exists already, or null */
    private Object call(Code code, Object self, Object[] arguments, List<Object> services, Scope own) {
        Function function = code.function();
        if (code.body().isEmpty()) {
            return callForeign(code, self, arguments);
        }
        Frame frame = new Frame(function.names(), code.environment(), function.syntax().returnsPlace());
        if (function.receiver() != null) {
            frame.variables.put("self", self instanceof Place p ? p : new Place.Variable(self, false));
        }
        for (int i = 0; i < arguments.length; i++) {
            Argument parameter = function.parameters().get(i);
            frame.variables.put(parameter.name(), parameter.mutable() ? (Place) arguments[i] : new Place.Variable(arguments[i], false));
        }
        for (int i = 0; i < services.size(); i++) {
            receive(function.syntax().using().get(i), services.get(i), frame);
        }
        frame.scopes = List.of(own != null ? own : new Scope(services));
        if (++depth > DEEPEST) {
            throw new Defect("more than " + DEEPEST + " nested calls");
        }
        try {
            execute(code.body().get(), frame);
        } catch (Leave e) {
            // A 'return' in an expression; the result is already in the frame
        } finally {
            depth--;
        }
        return frame.result;
    }

    // Services

    private void receive(Ast.Parameter service, Object value, Frame frame) {
        frame.variables.put(service.name(), new Place.Variable(value, false));
        Type.Parameter anonymous = facts.anonymous(service);
        if (anonymous != null) {
            Type type = typeOf(value);
            frame.environment = with(frame.environment, anonymous, service.type().orElseThrow() instanceof AllType ? ((Named) type).arguments().getFirst() : type);
        }
    }

    private Object supply(Service service, List<Scope> scopes) {
        return switch (service) {
            case Service.Given s -> scopes.get(s.level()).values.get(s.index());
            case Service.Spread s -> without(scopes.get(s.level()).values.get(s.index()), s.hidden());
            case Service.Built s -> {
                List<Object> inputs = s.inputs().stream().map(i -> supply(i, scopes)).toList();
                // Tasks read what was built before them, while the one that has started them can build more
                Map<Function, List<Instance>> services = scopes.get(s.level()).services;
                synchronized (services) {
                    for (Instance instance : services.getOrDefault(s.provider(), List.of())) {
                        if (sameObjects(instance.inputs(), inputs)) {
                            yield instance.value();
                        }
                    }
                }
                // What the function creates belongs to the scope of the service
                Scope outer = active;
                active = scopes.get(s.level());
                Object value;
                try {
                    value = Value.share(call(new Code(s.provider(), body(s.provider()), EMPTY), null, new Object[0], inputs, null));
                } finally {
                    active = outer;
                }
                synchronized (services) {
                    services.computeIfAbsent(s.provider(), p -> new ArrayList<>()).add(new Instance(inputs, value));
                }
                yield value;
            }
            case Service.Collected s -> {
                List<Object> elements = new ArrayList<>();
                List<String> names = new ArrayList<>();
                for (Service element : s.elements()) {
                    Object value = supply(element, scopes);
                    if (element instanceof Service.Spread) {
                        Value.Buffer all = (Value.Buffer) ((Value.Record) value).fields[0];
                        for (int i = 0; i < all.length; i++) {
                            elements.add(all.items[i]);
                            names.add(program.serviceNames.getOrDefault(value, List.of()).get(i));
                        }
                    } else {
                        elements.add(value);
                        names.add(element instanceof Service.Built b ? b.provider().name() : "");
                    }
                }
                yield collection(s.element(), elements, names);
            }
        };
    }

    private Object collection(Type element, List<Object> elements, List<String> names) {
        Type exact = element instanceof Named n && n.definition().syntax() instanceof TraitDeclaration
            ? types.union(elements.stream().map(Interpreter::typeOf).toList(), null) : element;
        Object result = vector(exact, elements.stream().map(Value::share).toArray());
        program.serviceNames.put(result, names);
        return result;
    }

    private Object without(Object collection, List<String> hidden) {
        if (hidden.isEmpty()) {
            return collection;
        }
        Value.Record all = (Value.Record) collection;
        Value.Buffer buffer = (Value.Buffer) all.fields[0];
        List<Object> elements = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < buffer.length; i++) {
            String name = program.serviceNames.getOrDefault(collection, List.of()).get(i);
            if (!hidden.contains(name)) {
                elements.add(buffer.items[i]);
                names.add(name);
            }
        }
        return collection(all.type.arguments().getFirst(), elements, names);
    }

    private static boolean sameObjects(List<Object> first, List<Object> second) {
        for (int i = 0; i < first.size(); i++) {
            if (first.get(i) != second.get(i)) {
                return false;
            }
        }
        return true;
    }

    private Exit with(With with, Frame frame) {
        List<Scope> outerScopes = frame.scopes;
        Environment outerEnvironment = frame.environment;
        Scope scope = new Scope(new ArrayList<>());
        frame.scopes = new ArrayList<>(outerScopes);
        frame.scopes.add(scope);
        try {
            return inside(scope, () -> {
                for (WithItem item : with.items()) {
                    switch (item) {
                        case Provision given -> {
                            Object value = Value.share(kept(given.value(), frame));
                            given.name().ifPresent(name -> frame.variables.put(name, new Place.Variable(value, false)));
                            scope.values.add(value);
                        }
                        case Ast.Parameter required -> receive(required, supply(facts.services(required).getFirst(), frame.scopes), frame);
                    }
                }
                return execute(with.body(), frame);
            });
        } finally {
            frame.scopes = outerScopes;
            frame.environment = outerEnvironment;
        }
    }

    /** Runs something in a scope and closes its resources afterwards, the last one first. A defect that stops the program leaves them open. */
    private <T> T inside(Scope scope, Supplier<T> content) {
        Scope outer = active;
        active = scope;
        T result;
        try {
            result = content.get();
        } catch (Raised | Leave | Cancelled e) {
            active = outer;
            close(scope);
            throw e;
        } catch (Defect e) {
            active = outer;
            closeAfterDefect(scope);
            throw e;
        }
        active = outer;
        close(scope);
        return result;
    }

    // Tasks

    private void endIfCancelled() {
        if (task != null && task.cancelled && cleaning == 0) {
            throw new Cancelled();
        }
    }

    /** Waits for something that other threads change under the lock. This is where a cancelled task ends. */
    private void await(Object lock, BooleanSupplier condition) {
        await(lock, condition, () -> 0);
    }

    private void sleep(long nanoseconds) {
        long start = System.nanoTime();
        // Rounded up, because 0 would mean to wait without an end
        await(new Object(), () -> System.nanoTime() - start >= nanoseconds, () -> Math.max(0, nanoseconds - (System.nanoTime() - start)) / 1_000_000 + 1);
    }

    /** @param milliseconds how long to wait at most before looking again, or 0 */
    private void await(Object lock, BooleanSupplier condition, LongSupplier milliseconds) {
        synchronized (lock) {
            while (true) {
                endIfCancelled();
                if (condition.getAsBoolean()) {
                    return;
                }
                try {
                    lock.wait(milliseconds.getAsLong());
                } catch (InterruptedException e) {
                    // The task was cancelled, which the next round notices
                }
            }
        }
    }

    private Object start(Group group, Named type, Value.Function action) {
        Group.Task started = group.add();
        if (started.ended) {
            return new Value.Handle(type, started);
        }
        if (program.sequential) {
            perform(started, action);
        } else {
            Interpreter idle = program.idle.poll();
            Interpreter interpreter = idle == null ? new Interpreter(this) : idle;
            Thread thread = new Thread(null, () -> {
                interpreter.perform(started, action);
                program.idle.add(interpreter);
            }, "task", STACK);
            thread.setDaemon(true);
            try {
                group.runIn(thread, started);
            } catch (OutOfMemoryError e) {
                group.end(started, null, new Defect("the system cannot start another thread"));
            }
        }
        return new Value.Handle(type, started);
    }

    /** Whatever goes wrong is kept for the one who waits for the task. Until then the program continues, so that a defect must close resources, too. */
    private void perform(Group.Task started, Value.Function action) {
        Group.Task outer = task;
        boolean outerConfined = confined;
        task = started;
        confined = true;
        Object result = null;
        Throwable failure = null;
        try {
            result = Value.share(inside(new Scope(List.of()), () -> action.body.call(this, new Object[0], Supplied.NOTHING)));
        } catch (Throwable e) {
            failure = e;
        }
        task = outer;
        confined = outerConfined;
        started.group.end(started, result, failure);
    }

    private Object resultOf(Group.Task other) {
        await(other.group, () -> other.group.isDecided(other));
        synchronized (other.group) {
            switch (other.group.failureOf(other)) {
                case null -> { return other.result; }
                case RuntimeException e -> throw e;
                case Throwable e -> throw new IllegalStateException(e);
            }
        }
    }

    /** The lock of a 'Shared'. */
    private static final class Lock {

        Interpreter owner;
    }

    private Object update(Value.Record shared, Value.Function change) {
        Value.Reference content = (Value.Reference) shared.fields[0];
        Lock lock = (Lock) ((Value.Handle) shared.fields[1]).content;
        await(lock, () -> {
            if (lock.owner == this) {
                throw new Defect("this 'Shared' is updated while its own update is running");
            }
            if (lock.owner == null) {
                lock.owner = this;
                return true;
            }
            return false;
        });
        try {
            Object result = Value.share(change.body.call(this, new Object[] {content.content}, Supplied.NOTHING));
            content.content = result;
            return result;
        } finally {
            synchronized (lock) {
                lock.owner = null;
                lock.notifyAll();
            }
        }
    }

    /** @param success the type of the value for an action that ends without a defect */
    private Object guard(Named success, Value.Function action) {
        boolean outer = confined;
        confined = true;
        try {
            return new Value.Record(success, new Object[] {Value.share(inside(new Scope(List.of()), () -> action.body.call(this, new Object[0], Supplied.NOTHING)))});
        } catch (Defect e) {
            Object trace = vector(Type.STRING, e.trace().toArray());
            Object defect = new Value.Record(new Named(types.library("skl", "Defect"), List.of()), new Object[] {e.getMessage(), trace});
            return new Value.Record(new Named(types.library("skl", "Err"), List.of(typeOf(defect))), new Object[] {defect});
        } finally {
            confined = outer;
        }
    }

    /** Only the first defect counts, the others can be a consequence of it. */
    private void closeAfterDefect(Scope scope) {
        while (confined && !scope.resources.isEmpty()) {
            try {
                cleanUp(scope);
            } catch (Defect e) {
                // Every resource is taken out before its cleanup, so this ends
            }
        }
    }

    private void close(Scope scope) {
        try {
            cleanUp(scope);
        } catch (Defect e) {
            closeAfterDefect(scope);
            throw e;
        }
    }

    private void cleanUp(Scope scope) {
        Definition trait = types.library("skl", "Resource");
        Function cleanup = types.functions(trait).get("cleanup");
        while (!scope.resources.isEmpty()) {
            Value.Record resource = scope.resources.removeLast();
            cleaning++;
            try {
                callTrait(trait, cleanup, environment(Map.of(trait.self(), resource.type)), resource, new Object[0]);
            } finally {
                cleaning--;
            }
        }
    }

    /** What a callback receives from its caller. The scope that owns these values contains what is built from them. */
    private Supplied supplied(List<Service> services, List<Scope> scopes) {
        int owner = services.stream().mapToInt(s -> switch (s) {
            case Service.Given g -> g.level();
            case Service.Spread g -> g.level();
            case Service.Built g -> g.level();
            case Service.Collected g -> g.level();
        }).max().orElse(0);
        return new Supplied(services.stream().map(s -> supply(s, scopes)).toList(), scopes.isEmpty() ? null : scopes.get(owner));
    }

    private static List<Scope> with(List<Scope> scopes, Supplied supplied) {
        if (supplied.values().isEmpty()) {
            return scopes;
        }
        List<Scope> result = new ArrayList<>(scopes);
        result.add(supplied.owner().with(supplied.values()));
        return result;
    }

    private Object wholeNumber(BigDecimal number) {
        try {
            return some(Type.INT, number.longValueExact());
        } catch (ArithmeticException e) {
            return none();
        }
    }

    private Value.Buffer buffer(byte[] bytes) {
        Object[] items = new Object[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            items[i] = bytes[i];
        }
        return new Value.Buffer(new Named(types.library("skl.memory", "Buffer"), List.of(Type.BYTE)), items, items.length);
    }

    private static byte[] bytes(Value.Buffer buffer) {
        byte[] bytes = new byte[buffer.length];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (Byte) buffer.items[i];
        }
        return bytes;
    }

    private Object callFiles(String function, Object[] arguments) {
        OpenFiles files = program.files;
        endIfCancelled();
        try {
            return switch (function) {
                case "open_reading" -> files.openReading((String) arguments[0]);
                case "open_writing" -> files.openWriting((String) arguments[0], (String) arguments[1]);
                case "read_piece" -> buffer(files.read((Long) arguments[0]));
                case "write_piece" -> {
                    files.write((Long) arguments[0], bytes((Value.Buffer) arguments[1]), program.output);
                    yield null;
                }
                case "finish" -> {
                    files.finish((Long) arguments[0]);
                    yield null;
                }
                case "close" -> {
                    files.close((Long) arguments[0]);
                    yield null;
                }
                case "target_of" -> OpenFiles.target((String) arguments[0]);
                case "create_beside" -> OpenFiles.createBeside((String) arguments[0]);
                case "rename" -> {
                    OpenFiles.rename((String) arguments[0], (String) arguments[1]);
                    yield null;
                }
                case "names_in" -> vector(Type.STRING, OpenFiles.names((String) arguments[0]).toArray());
                case "info_of" -> {
                    BasicFileAttributes found = OpenFiles.attributes((String) arguments[0]);
                    Named info = new Named(types.library("skl.files", "FileInfo"), List.of());
                    yield found == null ? none() : some(info, new Value.Record(info, new Object[] {found.isDirectory() ? 0L : found.size(), found.isDirectory()}));
                }
                case "create_directories" -> {
                    OpenFiles.createDirectories((String) arguments[0]);
                    yield null;
                }
                default -> {
                    OpenFiles.remove((String) arguments[0]);
                    yield null;
                }
            };
        } catch (OpenFiles.Failure e) {
            Object path = new Value.Record(new Named(types.library("skl", "Path"), List.of()), new Object[] {e.path});
            Object failure = new Value.Record(new Named(types.library("skl.files", "IoFailure"), List.of()), new Object[] {path, e.getMessage()});
            throw new Raised(new Value.Variant(new Named(types.library("skl.files", "IoError"), List.of()), e.kind, failure));
        }
    }

    /** The functions that Kilan cannot express. */
    private Object callForeign(Code code, Object self, Object[] arguments) {
        Function function = code.function();
        String name = function.names().moduleName() + "." + function.name();
        return switch (name) {
            case "skl.print" -> {
                program.output.println(arguments[0]);
                yield null;
            }
            case "skl.assert" -> {
                if (!(Boolean) arguments[0]) {
                    throw new Defect(FAILED);
                }
                yield null;
            }
            case "skl.guard" -> guard(ok(exact(function.result(), code.environment())), (Value.Function) arguments[0]);
            case "skl.concurrent.group" -> new Value.Handle((Named) exact(function.result(), code.environment()), new Group((Long) arguments[0], (Boolean) arguments[1]));
            case "skl.concurrent.has_room" -> {
                Group group = (Group) ((Value.Handle) self).content;
                await(group, () -> group.hasRoom() || group.hasFailed());
                synchronized (group) {
                    yield !group.hasFailed();
                }
            }
            case "skl.concurrent.start" -> start((Group) ((Value.Handle) self).content, (Named) exact(function.result(), code.environment()), (Value.Function) arguments[0]);
            case "skl.concurrent.stop" -> {
                Group group = (Group) ((Value.Handle) self).content;
                group.cancel();
                await(group, group::isEmpty);
                yield null;
            }
            case "skl.concurrent.has_ended" -> {
                Group.Task other = (Group.Task) ((Value.Handle) self).content;
                synchronized (other.group) {
                    yield other.ended;
                }
            }
            case "skl.concurrent.result" -> resultOf((Group.Task) ((Value.Handle) self).content);
            case "skl.concurrent.lock" -> new Value.Handle((Named) function.result(), new Lock());
            case "skl.concurrent.update" -> update((Value.Record) self, (Value.Function) arguments[0]);
            case "skl.environment_variable" -> {
                String value = System.getenv((String) arguments[0]);
                yield value == null ? none() : some(value);
            }
            case "skl.time.nanoseconds_since_1970" -> ChronoUnit.NANOS.between(Instant.EPOCH, Instant.now());
            case "skl.time.nanoseconds_of_uptime" -> System.nanoTime();
            case "skl.time.sleep_nanoseconds" -> {
                sleep((Long) arguments[0]);
                yield null;
            }
            case "skl.program_arguments" -> vector(Type.STRING, program.arguments.toArray());
            case "skl.files.open_reading", "skl.files.open_writing", "skl.files.read_piece", "skl.files.write_piece", "skl.files.finish", "skl.files.close",
                "skl.files.target_of", "skl.files.create_beside", "skl.files.rename", "skl.files.names_in", "skl.files.info_of",
                "skl.files.create_directories", "skl.files.remove_entry" -> callFiles(function.name(), arguments);
            case "skl.replace" -> {
                Value.Reference reference = open(arguments[0]);
                reference.content = Value.share(arguments[1]);
                yield null;
            }
            case "skl.memory.buffer" -> {
                long capacity = (Long) arguments[0];
                if (capacity < 0 || capacity > Integer.MAX_VALUE - 8) {
                    throw new Defect("a buffer cannot have the capacity " + capacity);
                }
                yield new Value.Buffer((Named) exact(function.result(), code.environment()), new Object[(int) capacity], 0);
            }
            case "skl.memory.capacity" -> (long) ((Value.Buffer) self).items.length;
            case "skl.memory.length" -> (long) ((Value.Buffer) self).length;
            case "skl.memory.slice" -> {
                Value.Buffer buffer = (Value.Buffer) self;
                long first = (Long) arguments[0];
                long last = (Long) arguments[1];
                if (first < 0 || first > last || last > buffer.length) {
                    throw new Defect("a buffer with " + buffer.length + " elements has no part from " + first + " to " + last);
                }
                Object[] items = Arrays.copyOfRange(buffer.items, (int) first, (int) last);
                Arrays.stream(items).forEach(Value::share);
                yield new Value.Buffer(buffer.type, items, items.length);
            }
            case "skl.memory.at" -> {
                Value.Buffer buffer = (Value.Buffer) self;
                yield Value.share(buffer.items[buffer.check((Long) arguments[0])]);
            }
            case "skl.memory.place" -> {
                Place place = (Place) self;
                yield new Place.Element(place, ((Value.Buffer) place.read()).check((Long) arguments[0]));
            }
            case "skl.memory.push" -> {
                Value.Buffer buffer = (Value.Buffer) ((Place) self).own();
                if (buffer.length == buffer.items.length) {
                    throw new Defect("the buffer is full");
                }
                buffer.items[buffer.length++] = Value.share(arguments[0]);
                yield null;
            }
            case "skl.memory.pop" -> {
                Value.Buffer buffer = (Value.Buffer) ((Place) self).own();
                if (buffer.length == 0) {
                    throw new Defect("the buffer is empty");
                }
                Object last = buffer.items[--buffer.length];
                buffer.items[buffer.length] = null;
                yield last;
            }
            case "skl.bytes" -> buffer(((String) self).getBytes(StandardCharsets.UTF_8));
            case "skl.to_decimal" -> {
                BigDecimal number = self instanceof Double value ? Numbers.toDecimal(value) : Numbers.parse((String) self);
                yield number == null ? none() : self instanceof Double ? number : some(Type.DECIMAL, number);
            }
            case "skl.to_float" -> {
                double number = ((BigDecimal) self).doubleValue();
                yield Double.isInfinite(number) ? none() : some(Type.FLOAT, number);
            }
            case "skl.to_int" -> self instanceof BigDecimal number ? wholeNumber(number) : (long) Byte.toUnsignedInt((Byte) self);
            case "skl.round" -> Numbers.round((BigDecimal) self, (Long) arguments[0], ((Value.Variant) arguments[1]).name);
            case "skl.with_places" -> Numbers.text((BigDecimal) self, (Long) arguments[0]);
            case "skl.square_root" -> Numbers.finite(Math.sqrt((Double) self), "a negative number has no square root");
            case "skl.inspection.get" -> {
                Type value = code.environment().get(function.typeParameters().get(1));
                String field = (String) ((Value.Record) self).fields[0];
                if (((Value.Record) self).type.definition().name().equals("Field")) {
                    yield Value.share(fieldOf(arguments[0], field));
                }
                Type.Union union = (Type.Union) code.environment().get(function.typeParameters().get(0));
                yield memberOf(union, arguments[0]).equals(value) ? some(value, Value.share(arguments[0])) : none();
            }
            case "skl.inspection.wrap" -> arguments[0];
            case "skl.inspection.default" -> {
                Value.Record field = (Value.Record) self;
                Object value = defaultOf((Named) field.type.arguments().getFirst(), (String) field.fields[0]);
                yield value == null ? none() : some(field.type.arguments().getLast(), Value.share(value));
            }
            case "skl.inspection.value" -> {
                Value.Record description = (Value.Record) self;
                Named type = (Named) description.type.arguments().getFirst();
                if (description.type.definition().name().equals("Field")) {
                    yield new Value.Record(new Named(types.library(INSPECTION, "FieldValue"), List.of(type)), new Object[] {description.fields[0], Value.share(arguments[0])});
                }
                yield predefined(type) == fieldNames(type).size() ? some(type, create(type, (String) description.fields[0], List.of())) : none();
            }
            case "skl.inspection.create" -> {
                Value.Record variant = (Value.Record) self;
                yield create((Named) variant.type.arguments().getFirst(), (String) variant.fields[0], elements(arguments[0]));
            }
            case "skl.memory.to_string" -> fromUtf8((Value.Buffer) self);
            case "skl.collections.text_of" -> {
                Value.Buffer chars = (Value.Buffer) arguments[0];
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < chars.length; i++) {
                    text.appendCodePoint((Integer) chars.items[i]);
                }
                yield text.toString();
            }
            case "skl.code" -> (long) (Integer) self;
            case "skl.to_char" -> {
                long number = (Long) self;
                yield number < 0 || number > Character.MAX_CODE_POINT || number >= Character.MIN_SURROGATE && number <= Character.MAX_SURROGATE
                    ? none() : some(Type.CHAR, (int) number);
            }
            case "skl.to_byte" -> (Long) self < 0 || (Long) self > 255 ? none() : some(Type.BYTE, (byte) (long) (Long) self);
            case "skl.last_index" -> (long) ((String) arguments[0]).length();
            case "skl.char_at" -> characterAt((String) arguments[0], (Long) arguments[1]);
            case "skl.index_after" -> (Long) arguments[1] + Character.charCount(characterAt((String) arguments[0], (Long) arguments[1]));
            case "skl.index_before" -> {
                int index = boundary((String) arguments[0], (Long) arguments[1]);
                if (index == 0) {
                    throw new Defect("there is no character before the first one");
                }
                yield (long) ((String) arguments[0]).offsetByCodePoints(index, -1);
            }
            case "skl.part" -> {
                String text = (String) arguments[0];
                int first = boundary(text, (Long) arguments[1]);
                int last = boundary(text, (Long) arguments[2]);
                if (first > last) {
                    throw new Defect("the part of the text ends before it begins");
                }
                yield text.substring(first, last);
            }
            default -> throw new Defect("the foreign function '" + function.name() + "' has no implementation");
        };
    }

    // Descriptions of types

    /** What the compiler implements for every type. */
    private Object describe(String function, Type type, Object self, Object[] arguments) {
        return switch (function) {
            case "type_name" -> Types.nameOf(type);
            case "fields" -> descriptions(types.fieldsOf((Named) type), fieldNames((Named) type), 0);
            case "free_fields" -> descriptions(types.fieldsOf((Named) type), fieldNames((Named) type), predefined((Named) type));
            case "members" -> {
                List<Type> members = types.membersOf((Type.Union) type);
                yield descriptions(members, members.stream().map(m -> Types.nameOf(((Named) m).arguments().getLast())).toList(), 0);
            }
            case "variants" -> {
                List<Variant> variants = ((EnumDeclaration) ((Named) type).definition().syntax()).variants();
                yield vector(variantType(type), variants.stream().map(v -> description(variantType(type), v.name())).toArray());
            }
            case "variant" -> description(variantType(type), ((Value.Variant) self).name);
            case "create" -> create((Named) type, null, elements(arguments[0]));
            default -> throw new IllegalStateException(function);
        };
    }

    private Object descriptions(List<Type> all, List<String> names, int first) {
        Object[] items = new Object[all.size() - first];
        for (int i = 0; i < items.length; i++) {
            items[i] = description((Named) all.get(first + i), names.get(first + i));
        }
        return vector(types.union(all, null), items);
    }

    private static Object description(Named type, String name) {
        return Value.share(new Value.Record(type, new Object[] {name}));
    }

    private Named variantType(Type type) {
        return new Named(types.library(INSPECTION, "Variant"), List.of(type));
    }

    private static boolean isRecord(Named type) {
        return type.definition().syntax() instanceof RecordDeclaration;
    }

    /** The type that has the fields: the record itself, or what is below the enum, which can be null. */
    private Type contentType(Named type) {
        return isRecord(type) ? type : types.underlying(type.definition());
    }

    /** For an enum the field belongs to the underlying type. */
    private Object fieldOf(Object object, String name) {
        Object content = object instanceof Value.Variant v ? v.content : object;
        return contentType((Named) typeOf(object)) instanceof Named n && isRecord(n) ? ((Value.Record) content).fields[Value.indexOf(n.definition(), name)] : content;
    }

    private List<String> fieldNames(Named type) {
        Type content = contentType(type);
        return content == null ? List.of() : content instanceof Named n && isRecord(n) ? types.fields(n).stream().map(Types.Field::name).toList() : List.of("value");
    }

    /** How many fields the variants of an enum predefine. It is the same number for all. */
    private static int predefined(Named type) {
        return type.definition().syntax() instanceof EnumDeclaration e && !e.variants().isEmpty() ? e.variants().getFirst().values().size() : 0;
    }

    /** The default value of a field, or null. A predefined field has none. */
    private Object defaultOf(Named type, String field) {
        if (!(contentType(type) instanceof Named n && isRecord(n)) || fieldNames(type).indexOf(field) < predefined(type)) {
            return null;
        }
        Ast.Field declared = ((RecordDeclaration) n.definition().syntax()).fields().get(Value.indexOf(n.definition(), field));
        return declared.defaultValue().map(v -> evaluate(v, new Frame(n.definition().names(), environment(Types.arguments(n)), false))).orElse(null);
    }

    private static List<Object> elements(Object vector) {
        Value.Buffer items = (Value.Buffer) ((Value.Record) vector).fields[0];
        return Arrays.asList(items.items).subList(0, items.length);
    }

    /** @param variant null for a record */
    private Object create(Named type, String variant, List<Object> values) {
        List<String> names = fieldNames(type);
        Object[] fields = new Object[names.size()];
        if (variant != null) {
            List<Object> first = predefined(type.definition(), variant);
            for (int i = 0; i < first.size(); i++) {
                fields[i] = first.get(i);
            }
        }
        for (Object element : values) {
            Value.Record value = (Value.Record) element;
            int index = names.indexOf((String) value.fields[0]);
            if (fields[index] != null) {
                throw new Defect(index < predefined(type) ? "the variant '" + variant + "' predefines the field '" + value.fields[0] + "'"
                    : "two values for the field '" + value.fields[0] + "' of '" + type + "'");
            }
            fields[index] = Value.share(value.fields[1]);
        }
        for (int i = 0; i < fields.length; i++) {
            if (fields[i] == null) {
                fields[i] = defaultOf(type, names.get(i));
            }
            if (fields[i] == null) {
                throw new Defect("no value for the field '" + names.get(i) + "' of '" + type + "'");
            }
        }
        if (variant == null) {
            return record(type, fields);
        }
        return new Value.Variant(type, variant, fields.length == 0 ? null : contentType(type) instanceof Named n && isRecord(n) ? new Value.Record(n, fields) : fields[0]);
    }

    private static int characterAt(String text, long position) {
        int index = boundary(text, position);
        if (index == text.length()) {
            throw new Defect("there is no character at the end of the text");
        }
        return text.codePointAt(index);
    }

    /** Checks a position, which can come from another text. */
    private static int boundary(String text, long position) {
        if (position < 0 || position > text.length()
            || position > 0 && position < text.length() && Character.isSurrogatePair(text.charAt((int) position - 1), text.charAt((int) position))) {
            throw new Defect("the position does not belong to this text");
        }
        return (int) position;
    }

    private Object fromUtf8(Value.Buffer buffer) {
        byte[] bytes = new byte[buffer.length];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (Byte) buffer.items[i];
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return some(text);
        } catch (CharacterCodingException e) {
            return none();
        }
    }

    private Object some(String text) {
        return some(Type.STRING, text);
    }

    private Object some(Type type, Object value) {
        return new Value.Record(new Named(types.library("skl", "Some"), List.of(type)), new Object[] {value});
    }

    private static Named ok(Type result) {
        return ((Type.Union) result).members().stream().map(m -> (Named) m).filter(m -> m.definition().name().equals("Ok")).findFirst().orElseThrow();
    }

    private Object none() {
        return new Value.Record(new Named(types.library("skl", "None"), List.of()), new Object[0]);
    }

    /** Calls a function of a trait of the library, such as 'iterator'. */
    private Object callLibrary(Definition trait, String name, Type self, Object receiver) {
        Map<Type.Parameter, Type> arguments = argumentsOf(trait, self);
        Function function = types.functions(trait).get(name);
        return callTrait(trait, function, environment(arguments), receiver, new Object[0]);
    }

    /** What stands for the parameters of a trait that the type satisfies, or null if it does not. */
    private Map<Type.Parameter, Type> argumentsOf(Definition trait, Type self) {
        synchronized (types) {
            int mark = types.mark();
            Map<Type.Parameter, Type> variables = types.variables(trait.parameters(), new Position(1, 1));
            boolean fits = types.fits(self, new Named(trait, trait.parameters().stream().map(variables::get).toList()));
            Map<Type.Parameter, Type> arguments = new HashMap<>();
            variables.forEach((parameter, type) -> arguments.put(parameter, types.complete(type)));
            types.undo(mark);
            arguments.put(trait.self(), self);
            return fits ? arguments : null;
        }
    }

    // Statements

    private Exit execute(Block block, Frame frame) {
        for (Statement statement : block.statements()) {
            Exit exit = execute(statement, frame);
            if (exit != Exit.NORMAL) {
                return exit;
            }
        }
        return Exit.NORMAL;
    }

    private Exit execute(Statement statement, Frame frame) {
        try {
            return step(statement, frame);
        } catch (Defect e) {
            e.passes(frame, frame.names.file().name() + ":" + statement.at());
            throw e;
        }
    }

    private Exit step(Statement statement, Frame frame) {
        switch (statement) {
            case Block s -> {
                return execute(s, frame);
            }
            case Binding s -> frame.variables.put(s.name(), new Place.Variable(kept(s.value(), frame), true));
            case Assignment s -> {
                if (s.combined()) {
                    Binary change = (Binary) s.value();
                    Object right = evaluate(change.right(), frame);
                    Place place = place(s.target(), frame);
                    place.write(calculate(change.operator(), place.read(), right));
                } else {
                    Object value = kept(s.value(), frame);
                    place(s.target(), frame).write(value);
                }
            }
            case If s -> {
                if ((Boolean) evaluate(s.condition(), frame)) {
                    return execute(s.then(), frame);
                }
                return s.otherwise().isPresent() ? execute(s.otherwise().get(), frame) : Exit.NORMAL;
            }
            case While s -> {
                while ((Boolean) evaluate(s.condition(), frame)) {
                    Exit exit = body(s.body(), frame);
                    if (exit == Exit.RETURN) {
                        return exit;
                    }
                    if (exit == Exit.BREAK) {
                        break;
                    }
                }
            }
            case For s -> {
                return loop(s, frame);
            }
            case With s -> {
                return with(s, frame);
            }
            case Return s -> {
                if (s.value().isPresent()) {
                    frame.result = frame.returnsPlace ? place(s.value().get(), frame) : returned(s.value().get(), frame);
                }
                return Exit.RETURN;
            }
            case Raise s -> throw new Raised(kept(s.error(), frame));
            case Break s -> {
                return Exit.BREAK;
            }
            case Continue s -> {
                return Exit.CONTINUE;
            }
            case ExpressionStatement s -> {
                if (s.expression() instanceof Match m) {
                    return match(m, frame);
                }
                evaluate(s.expression(), frame);
            }
        }
        return Exit.NORMAL;
    }

    private Exit body(Block block, Frame frame) {
        try {
            return execute(block, frame);
        } catch (Leave e) {
            return e.exit;
        }
    }

    private Exit loop(For loop, Frame frame) {
        Definition forward = types.library(ITERATION, "Forward");
        Definition input = types.library(ITERATION, "InputIterator");
        Type type = exact(loop.items(), frame);
        Object items = read(loop.items(), frame);
        if (isReference(type)) {
            type = ((Named) type).arguments().getFirst();
            items = Value.share(open(items).content);
        }
        Object source = items;
        if (argumentsOf(forward, type) != null) {
            source = callLibrary(forward, "iterator", type, items);
            type = typeOf(source);
        }
        Place iterator = new Place.Variable(isFresh(loop.items(), frame) || source != items ? source : Value.share(source), true);
        Function next = types.functions(input).get("next");
        Environment environment = environment(argumentsOf(input, type));
        while (true) {
            Value.Record item = (Value.Record) callTrait(input, next, environment, iterator, new Object[0]);
            if (item.fields.length == 0) {
                return Exit.NORMAL;
            }
            frame.variables.put(loop.name(), new Place.Variable(Value.share(item.fields[0]), false));
            Exit exit = body(loop.body(), frame);
            if (exit == Exit.RETURN) {
                return exit;
            }
            if (exit == Exit.BREAK) {
                return Exit.NORMAL;
            }
        }
    }

    // Places

    private Place place(Expression expression, Frame frame) {
        return switch (expression) {
            case Name e -> frame.variables.get(e.name());
            case Member e -> new Place.Field(target(e.target(), frame), fieldIndex(e, frame));
            case Index e -> {
                Place object = target(e.target(), frame);
                Object index = evaluate(e.index(), frame);
                yield (Place) call(resolve(e, facts.place(e), frame), object, new Object[] {index});
            }
            case Call e -> (Place) invoke(e, facts.target(e), frame);
            default -> new Place.Variable(evaluate(expression, frame), true);
        };
    }

    private final Map<Index, Map<Environment, Resolved>> placeCalls = new IdentityHashMap<>();

    private Resolved resolve(Index at, Target target, Frame frame) {
        return placeCalls.computeIfAbsent(at, e -> new IdentityHashMap<>()).computeIfAbsent(frame.environment, e -> {
            Map<Type.Parameter, Type> arguments = new HashMap<>();
            target.arguments().forEach((parameter, type) -> arguments.put(parameter, exact(type, e)));
            return new Resolved(target.function(), environment(arguments), traits.get(target.function()));
        });
    }

    private int fieldIndex(Member member, Frame frame) {
        Type type = exact(member.target(), frame);
        return Value.indexOf(((Named) (isReference(type) ? ((Named) type).arguments().getFirst() : type)).definition(), member.name());
    }

    /** What stands before a dot or an index. The way leads through a reference to its content. */
    private Place target(Expression expression, Frame frame) {
        if (showsReference(expression)) {
            return new Place.Content(open(evaluate(expression, frame)));
        }
        return place(expression, frame);
    }

    /** Whether a dot after the expression leads to the content. A type parameter that stands for a 'Ref' does not: its functions belong to the reference. */
    private boolean showsReference(Expression expression) {
        return references.computeIfAbsent(expression, e -> isReference(types.complete(facts.type(e))));
    }

    private final Map<Expression, Boolean> references = new IdentityHashMap<>();

    private static boolean isReference(Type type) {
        return type instanceof Named n && n.definition().isFromLibrary("skl", "Ref");
    }

    private static Value.Reference open(Object value) {
        Value.Reference reference = (Value.Reference) value;
        if (reference.busy) {
            throw new Defect("this object is used while a function is changing it");
        }
        return reference;
    }

    // Expressions

    /** Whether no variable, field or element holds the value. */
    private boolean isFresh(Expression expression, Frame frame) {
        return switch (expression) {
            case Name e -> frame.variables.get(e.name()) == null;
            case Member e -> facts.caseOf(e) != null;
            case Index e -> false;
            case Choice e -> isFresh(e.then(), frame) && isFresh(e.otherwise(), frame);
            case Match e -> false;
            case Catch e -> false;
            default -> true;
        };
    }

    /** A value that a variable, a field or an element will hold. */
    private Object kept(Expression expression, Frame frame) {
        Object value = evaluate(expression, frame);
        return isFresh(expression, frame) ? value : Value.share(value);
    }

    /** The variables of a function end with it, so their values need no mark. */
    private Object returned(Expression expression, Frame frame) {
        return expression instanceof Name n && frame.variables.get(n.name()) instanceof Place.Variable v && v.owned ? v.read() : kept(expression, frame);
    }

    /** A value that is only read, unless something could change it before. */
    private Object read(Expression expression, Frame frame) {
        Object value = evaluate(expression, frame);
        return passesReference(expression, frame) ? Value.share(value) : value;
    }

    private boolean passesReference(Expression expression, Frame frame) {
        return switch (expression) {
            case Member e when facts.caseOf(e) == null -> isReference(exact(e.target(), frame)) || passesReference(e.target(), frame);
            case Index e -> isReference(exact(e.target(), frame)) || passesReference(e.target(), frame);
            case Name e -> frame.variables.get(e.name()) != null && frame.variables.get(e.name()).reference() != null;
            default -> false;
        };
    }

    private Object evaluate(Expression expression, Frame frame) {
        return switch (expression) {
            case IntegerLiteral e -> e.value();
            case DecimalLiteral e -> e.value();
            case FloatLiteral e -> e.value();
            case BooleanLiteral e -> e.value();
            case CharLiteral e -> e.value();
            case ByteLiteral e -> e.value();
            case StringLiteral e -> e.value();
            case Interpolation e -> {
                StringBuilder text = new StringBuilder();
                e.parts().forEach(p -> text.append(text(evaluate(p, frame))));
                yield text.toString();
            }
            case Name e -> name(e, frame);
            case TypeName e -> create(e, facts.caseOf(e), List.of(), frame);
            case Member e -> member(e, frame);
            case RecordLiteral e -> create(e, facts.caseOf(e), e.fields(), frame);
            case ListLiteral e -> list(e, frame);
            case Changed e -> place(e.place(), frame);
            case Index e -> {
                Object object = through(e.target(), read(e.target(), frame));
                yield call(resolve(e, facts.target(e), frame.environment), object, new Object[] {evaluate(e.index(), frame)});
            }
            case Call e -> call(e, frame);
            case Unary e -> unary(e, frame);
            case Binary e -> binary(e, frame);
            case Choice e -> evaluate((Boolean) evaluate(e.condition(), frame) ? e.then() : e.otherwise(), frame);
            case Lambda e -> lambda(e, frame);
            case Match e -> {
                Object subject = Value.share(evaluate(e.subject(), frame));
                yield arm(e.arms().stream().filter(a -> matches(a.pattern(), subject, frame)).findFirst().orElseThrow(), frame);
            }
            case Catch e -> {
                try {
                    yield evaluate(e.expression(), frame);
                } catch (Raised raised) {
                    Arm arm = e.arms().stream().filter(a -> matches(a.pattern(), raised.error(), frame)).findFirst().orElseThrow(() -> raised);
                    yield arm(arm, frame);
                }
            }
        };
    }

    private Object name(Name name, Frame frame) {
        Place variable = frame.variables.get(name.name());
        if (variable != null) {
            return variable.read();
        }
        Symbol symbol = frame.names.find(name.name());
        if (symbol.declaration() instanceof ValueDeclaration d) {
            if (!constants.containsKey(d)) {
                Names names = types.namesOf(d);
                constants.put(d, Value.share(evaluate(d.binding().value(), new Frame(names, EMPTY, false))));
            }
            return Value.share(constants.get(d));
        }
        Resolved function = resolve(name, facts.target(name), frame.environment);
        List<Service> services = facts.services(name);
        List<Scope> scopes = frame.scopes;
        facts.before(name).forEach(s -> supply(s, scopes));
        return new Value.Function((interpreter, arguments, supplied) -> {
            List<Scope> all = services.isEmpty() ? scopes : with(scopes, supplied);
            return interpreter.call(function, null, arguments, services.stream().map(s -> interpreter.supply(s, all)).toList());
        });
    }

    private Object through(Expression expression, Object value) {
        return showsReference(expression) ? open(value).content : value;
    }

    private Object member(Member member, Frame frame) {
        Case found = facts.caseOf(member);
        if (found != null) {
            return create(member, found, List.of(), frame);
        }
        Object object = through(member.target(), evaluate(member.target(), frame));
        if (object instanceof Value.Variant variant) {
            if (!(variant.content instanceof Value.Record record)) {
                return variant.content;
            }
            object = record;
        }
        Value.Record record = (Value.Record) object;
        return record.fields[Value.indexOf(record.type.definition(), member.name())];
    }

    /** Creates a record or a variant. Fields that are missing have a default value. */
    private Object create(Expression at, Case target, List<FieldValue> given, Frame frame) {
        Named type = (Named) memberFor(exact(at, frame), target.definition());
        if (target.variant() == null) {
            return record(type, fields(type, List.of(), given, frame));
        }
        Type underlying = types.underlying(type.definition());
        if (underlying == null) {
            return new Value.Variant(type, target.variant(), null);
        }
        List<Object> first = predefined(type.definition(), target.variant());
        if (underlying instanceof Named n && n.definition().syntax() instanceof RecordDeclaration) {
            return new Value.Variant(type, target.variant(), new Value.Record(n, fields(n, first, given, frame)));
        }
        return new Value.Variant(type, target.variant(), first.getFirst());
    }

    private static Variant variant(Definition definition, String name) {
        return ((EnumDeclaration) definition.syntax()).variants().stream().filter(v -> v.name().equals(name)).findFirst().orElseThrow();
    }

    /** The values that a variant gives for the first fields. */
    private List<Object> predefined(Definition definition, String variant) {
        Frame outside = new Frame(definition.names(), EMPTY, false);
        return variant(definition, variant).values().stream().map(e -> evaluate(e, outside)).toList();
    }

    private Value.Record record(Named type, Object[] fields) {
        boolean resource = resources.computeIfAbsent(type.definition(), types::isResource);
        Value.Record record = new Value.Record(type, fields, resource);
        if (resource) {
            active.resources.add(record);
        }
        return record;
    }

    private final Map<Definition, Boolean> resources = new IdentityHashMap<>();

    private static Type memberFor(Type type, Definition definition) {
        return type instanceof Type.Union u ? u.members().stream().filter(m -> m instanceof Named n && n.definition() == definition).findFirst().orElseThrow() : type;
    }

    private Object[] fields(Named type, List<Object> first, List<FieldValue> given, Frame frame) {
        List<Ast.Field> declared = ((RecordDeclaration) type.definition().syntax()).fields();
        Object[] fields = new Object[declared.size()];
        for (int i = 0; i < first.size(); i++) {
            fields[i] = first.get(i);
        }
        for (FieldValue value : given) {
            fields[Value.indexOf(type.definition(), value.name())] = kept(value.value(), frame);
        }
        for (int i = first.size(); i < fields.length; i++) {
            if (fields[i] == null) {
                Frame outside = new Frame(type.definition().names(), environment(Types.arguments(type)), false);
                fields[i] = evaluate(declared.get(i).defaultValue().orElseThrow(), outside);
            }
        }
        return fields;
    }

    private Object list(ListLiteral list, Frame frame) {
        Named type = (Named) exact(list, frame);
        Definition trait = types.library(COLLECTIONS, "FromItems");
        Map<Type.Parameter, Type> arguments = argumentsOf(trait, type);
        Type element = arguments.get(trait.parameters().getFirst());
        Object[] items = new Object[list.items().size()];
        for (int i = 0; i < items.length; i++) {
            Item item = list.items().get(i);
            Object value = kept(item.value(), frame);
            items[i] = item.key().isEmpty() ? value : new Value.Record((Named) element, new Object[] {kept(item.key().get(), frame), value});
        }
        Value.Record all = vector(element, items);
        Named vectorType = all.type;
        if (type.definition() == vectorType.definition()) {
            return all;
        }
        Object iterator = callLibrary(types.library(ITERATION, "Forward"), "iterator", vectorType, all);
        Function function = types.functions(trait).get("from_items");
        arguments.put(function.typeParameters().get(0), Type.NONE);
        arguments.put(function.typeParameters().get(1), typeOf(iterator));
        return callTrait(trait, function, environment(arguments), null, new Object[] {iterator});
    }

    private Value.Record vector(Type element, Object[] items) {
        return new Value.Record(new Named(types.library(COLLECTIONS, "Vector"), List.of(element)),
            new Object[] {new Value.Buffer(new Named(types.library("skl.memory", "Buffer"), List.of(element)), items, items.length)});
    }

    private Object lambda(Lambda lambda, Frame frame) {
        Map<String, Object> copies = new HashMap<>();
        for (String name : captured.computeIfAbsent(lambda, l -> {
            Set<String> names = new HashSet<>();
            collectNames(l.body(), names);
            return names;
        })) {
            Place variable = frame.variables.get(name);
            if (variable != null) {
                copies.put(name, Value.share(variable.read()));
            }
        }
        List<Scope> scopes = frame.scopes;
        facts.before(lambda).forEach(s -> supply(s, scopes));
        Environment environment = frame.environment;
        return new Value.Function((interpreter, arguments, supplied) -> {
            Frame inner = new Frame(frame.names, environment, false);
            inner.scopes = with(scopes, supplied);
            copies.forEach((name, value) -> inner.variables.put(name, new Place.Variable(value, false)));
            for (int i = 0; i < arguments.length; i++) {
                inner.variables.put(lambda.parameters().get(i), new Place.Variable(arguments[i], false));
            }
            if (lambda.body() instanceof ExpressionStatement s) {
                return interpreter.kept(s.expression(), inner);
            }
            try {
                interpreter.execute(lambda.body(), inner);
            } catch (Leave e) {
                // A 'return' in an expression; the result is already in the frame
            }
            return inner.result;
        });
    }

    private static void collectNames(Object syntax, Set<String> names) {
        switch (syntax) {
            case Name n -> names.add(n.name());
            case Collection<?> all -> all.forEach(s -> collectNames(s, names));
            case Optional<?> content -> content.ifPresent(s -> collectNames(s, names));
            case Ast node -> {
                for (RecordComponent part : node.getClass().getRecordComponents()) {
                    try {
                        collectNames(part.getAccessor().invoke(node), names);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
            default -> { }
        }
    }

    // Calls

    private Object call(Call call, Frame frame) {
        Target target = facts.target(call);
        if (target != null) {
            Object result = invoke(call, target, frame);
            return target.function().syntax().returnsPlace() ? Value.share(((Place) result).read()) : result;
        }
        Case created = facts.caseOf(call);
        if (created != null) {
            Named type = (Named) memberFor(exact(call, frame), created.definition());
            Object content = kept(call.arguments().getFirst(), frame);
            return isReference(type) ? new Value.Reference(type, content) : record(type, new Object[] {content});
        }
        Value.Function function = (Value.Function) evaluate(call.target(), frame);
        return function.body.call(this, arguments(call, frame, false, null), supplied(facts.services(call), frame.scopes));
    }

    /** Calls a declared function. The result is a place if the function returns one. */
    private Object invoke(Call call, Target target, Frame frame) {
        Function function = target.function();
        if (function.name().equals("assert") && function.names().moduleName().equals("skl") && call.arguments().getFirst() instanceof Binary b
            && COMPARISONS.contains(b.operator())) {
            return compared(b, frame);
        }
        Argument receiver = function.receiver();
        boolean changes = receiver != null && receiver.mutable() || function.parameters().stream().anyMatch(Argument::mutable);
        Object self = null;
        if (receiver != null) {
            Expression object = ((Member) call.target()).target();
            self = receiver.mutable() ? target(object, frame) : through(object, evaluate(object, frame));
            if (!receiver.mutable() && (changes || isReference(exact(object, frame)) || passesReference(object, frame) || !call.arguments().stream().allMatch(Interpreter::isSimple))) {
                Value.share(self);
            }
        }
        Resolved resolved = resolve(call, target, frame.environment);
        Object[] arguments = arguments(call, frame, changes, resolved);
        List<Object> services = new ArrayList<>();
        for (int i = 0; i < function.using().size(); i++) {
            String name = function.using().get(i).name();
            Optional<Provision> stated = call.using().stream().filter(p -> p.name().orElseThrow().equals(name)).findFirst();
            services.add(stated.isPresent() ? Value.share(evaluate(stated.get().value(), frame)) : supply(facts.services(call).get(i), frame.scopes));
        }
        List<Value.Reference> busy = new ArrayList<>();
        if (self instanceof Place p && p.reference() != null) {
            busy.add(p.reference());
        }
        for (Object argument : arguments) {
            if (argument instanceof Place p && p.reference() != null) {
                busy.add(p.reference());
            }
        }
        if (busy.isEmpty()) {
            return call(resolved, self, arguments, services);
        }
        boolean[] before = new boolean[busy.size()];
        for (int i = 0; i < before.length; i++) {
            before[i] = busy.get(i).busy;
            busy.get(i).busy = true;
        }
        try {
            return call(resolved, self, arguments, services);
        } finally {
            for (int i = before.length - 1; i >= 0; i--) {
                busy.get(i).busy = before[i];
            }
        }
    }

    /** An 'assert' with a comparison shows both sides if it fails. */
    private Object compared(Binary condition, Frame frame) {
        Object left = Value.share(evaluate(condition.left(), frame));
        Object right = evaluate(condition.right(), frame);
        if (!compare(condition, left, right, frame)) {
            throw new Defect(FAILED + ": " + quoted(left) + " " + condition.operator() + " " + quoted(right));
        }
        return null;
    }

    private String quoted(Object value) {
        return switch (value) {
            case String s -> "\"" + s + "\"";
            case Integer c -> "'" + text(c) + "'";
            default -> text(value);
        };
    }

    /** @param changes whether the call changes a place, so that the other arguments must keep their content */
    private Object[] arguments(Call call, Frame frame, boolean changes, Resolved target) {
        List<Expression> expressions = call.arguments();
        Object[] arguments = new Object[expressions.size()];
        for (int i = 0; i < arguments.length; i++) {
            Expression expression = expressions.get(i);
            if (expression instanceof Changed c) {
                // A 'Ref<T>' stands for its content where a 'T' is changed
                boolean content = isReference(exact(c.place(), frame)) && !isReference(exact(target.function().parameters().get(i).type(), target.environment()));
                arguments[i] = content ? target(c.place(), frame) : place(c.place(), frame);
                continue;
            }
            arguments[i] = read(expression, frame);
            if (!isFresh(expression, frame) && (changes || !expressions.subList(i + 1, arguments.length).stream().allMatch(Interpreter::isSimple))) {
                Value.share(arguments[i]);
            }
        }
        return arguments;
    }

    /** Whether the expression cannot change anything. */
    private static boolean isSimple(Expression expression) {
        return switch (expression) {
            case Call e -> false;
            case Interpolation e -> e.parts().stream().allMatch(Interpreter::isSimple);
            case Member e -> isSimple(e.target());
            case Index e -> isSimple(e.target()) && isSimple(e.index());
            case Unary e -> isSimple(e.operand());
            case Binary e -> isSimple(e.left()) && isSimple(e.right());
            case Name e -> true;
            case TypeName e -> true;
            case IntegerLiteral e -> true;
            case DecimalLiteral e -> true;
            case FloatLiteral e -> true;
            case BooleanLiteral e -> true;
            case CharLiteral e -> true;
            case ByteLiteral e -> true;
            case StringLiteral e -> true;
            case Lambda e -> true;
            default -> false;
        };
    }

    // Operators

    private Object unary(Unary unary, Frame frame) {
        Object value = evaluate(unary.operand(), frame);
        try {
            return switch (value) {
                case Boolean b -> !b;
                case Long n -> Math.negateExact(n);
                case Double x -> -x;
                default -> ((BigDecimal) value).negate();
            };
        } catch (ArithmeticException e) {
            throw new Defect("the result is too large for an 'Int'");
        }
    }

    private Object binary(Binary binary, Frame frame) {
        Object left = evaluate(binary.left(), frame);
        switch (binary.operator()) {
            case "&&" -> {
                return (Boolean) left && (Boolean) evaluate(binary.right(), frame);
            }
            case "||" -> {
                return (Boolean) left || (Boolean) evaluate(binary.right(), frame);
            }
            default -> { }
        }
        if (!isSimple(binary.right())) {
            Value.share(left);
        }
        Object right = evaluate(binary.right(), frame);
        if (COMPARISONS.contains(binary.operator())) {
            return compare(binary, left, right, frame);
        }
        return switch (binary.operator()) {
            case ".." -> new Value.Record(new Named(types.library(ITERATION, "Range"), List.of()), new Object[] {left, right});
            default -> calculate(binary.operator(), left, right);
        };
    }

    private boolean compare(Binary binary, Object left, Object right, Frame frame) {
        return switch (binary.operator()) {
            case "==" -> equal(left, right);
            case "!=" -> !equal(left, right);
            case "<" -> order(binary, left, right, frame) < 0;
            case "<=" -> order(binary, left, right, frame) <= 0;
            case ">" -> order(binary, left, right, frame) > 0;
            default -> order(binary, left, right, frame) >= 0;
        };
    }

    /** Negative if the left value comes first. Every type except numbers, characters and bytes has its own 'compare'. */
    private int order(Binary binary, Object left, Object right, Frame frame) {
        Target compare = facts.target(binary);
        if (compare == null) {
            return compare(left, right);
        }
        Value.Variant order = (Value.Variant) call(resolve(binary, compare, frame.environment), Value.share(left), new Object[] {Value.share(right)});
        return switch (order.name) {
            case "Less" -> -1;
            case "Equal" -> 0;
            default -> 1;
        };
    }

    private static int compare(Object left, Object right) {
        if (left instanceof Integer a) {
            return Integer.compare(a, (Integer) right);
        }
        if (left instanceof Byte a) {
            return Byte.compareUnsigned(a, (Byte) right);
        }
        return switch (left) {
            case Long a -> Long.compare(a, (Long) right);
            case Double a -> (double) a == (Double) right ? 0 : Double.compare(a, (Double) right);
            default -> ((BigDecimal) left).compareTo((BigDecimal) right);
        };
    }

    private static Object calculate(String operator, Object left, Object right) {
        return switch (left) {
            case Long a -> calculate(operator, (long) a, (long) (Long) right);
            case Double a -> Numbers.calculate(operator, a, (Double) right);
            default -> Numbers.calculate(operator, (BigDecimal) left, (BigDecimal) right);
        };
    }

    private static Object calculate(String operator, long left, long right) {
        if ((operator.equals("/") || operator.equals("%")) && right == 0) {
            throw new Defect("division by zero");
        }
        try {
            return switch (operator) {
                case "+" -> Math.addExact(left, right);
                case "-" -> Math.subtractExact(left, right);
                case "*" -> Math.multiplyExact(left, right);
                case "/" -> Math.divideExact(left, right);
                default -> left % right;
            };
        } catch (ArithmeticException e) {
            throw new Defect("the result is too large for an 'Int'");
        }
    }

    /** Opaque records can define when they are equal. */
    private boolean equal(Object left, Object right) {
        return Value.same(left, right, this::equalByImpl);
    }

    private Boolean equalByImpl(Value.Record left, Value.Record right) {
        if (left.type.definition() != right.type.definition() || !implementsItself(left.type.definition(), "Equatable")) {
            return null;
        }
        Definition trait = types.library("skl", "Equatable");
        Function function = types.functions(trait).get("equals");
        return (Boolean) callTrait(trait, function, environment(Map.of(trait.self(), left.type)), left, new Object[] {right});
    }

    /** Never negative, so that a remainder is an index. */
    private long hash(Object value) {
        return Value.hash(value, seed, this::hashByImpl) & Long.MAX_VALUE;
    }

    private Long hashByImpl(Value.Record value) {
        if (!implementsItself(value.type.definition(), "Hashable")) {
            return null;
        }
        Definition trait = types.library(COLLECTIONS, "Hashable");
        return (Long) ((Value.Record) callTrait(trait, types.functions(trait).get("hash"), environment(Map.of(trait.self(), value.type)), value, new Object[0])).fields[0];
    }

    private String text(Object value) {
        return Value.text(value, this::textByImpl);
    }

    private String textByImpl(Value.Record value) {
        if (!implementsItself(value.type.definition(), "ToText")) {
            return null;
        }
        Definition trait = types.library("skl", "ToText");
        return (String) callTrait(trait, types.functions(trait).get("to_text"), environment(Map.of(trait.self(), value.type)), value, new Object[0]);
    }

    private final Map<Definition, Set<String>> ownTraits = new IdentityHashMap<>();

    /** Whether an opaque record defines its '==', its hash code or its text. */
    private boolean implementsItself(Definition definition, String trait) {
        return ownTraits.computeIfAbsent(definition, d -> Stream.of("Equatable", "Hashable", "ToText").filter(name -> types.impls().stream()
            .anyMatch(i -> i.trait().definition().isFromLibrary(name.equals("Hashable") ? COLLECTIONS : "skl", name) && i.target() instanceof Named n && n.definition() == d)).collect(Collectors.toSet()))
            .contains(trait);
    }

    // Patterns

    private Exit match(Match match, Frame frame) {
        Object subject = Value.share(evaluate(match.subject(), frame));
        for (Arm arm : match.arms()) {
            if (matches(arm.pattern(), subject, frame)) {
                return execute(arm.body(), frame);
            }
        }
        throw new IllegalStateException("no arm for " + subject);
    }

    private Object arm(Arm arm, Frame frame) {
        if (arm.body() instanceof ExpressionStatement s) {
            return evaluate(s.expression(), frame);
        }
        Exit exit = execute(arm.body(), frame);
        if (exit != Exit.NORMAL) {
            throw new Leave(exit);
        }
        return null;
    }

    private boolean matches(Pattern pattern, Object value, Frame frame) {
        return switch (pattern) {
            case LiteralPattern p -> Value.same(evaluate(p.literal(), frame), value, (a, b) -> null);
            case VariablePattern p -> {
                if (p.type().isPresent() && !belongs(value, exact(facts.type(p), frame.environment))) {
                    yield false;
                }
                frame.variables.put(p.name(), new Place.Variable(Value.share(value), false));
                yield true;
            }
            case CasePattern p -> {
                Case wanted = facts.caseOf(p);
                yield switch (value) {
                    case Value.Variant v -> v.type.definition() == wanted.definition() && v.name.equals(wanted.variant());
                    case Value.Reference v -> wanted.definition() == v.type.definition() && (p.content().isEmpty() || matches(p.content().get(), open(v).content, frame));
                    case Value.Record v -> wanted.definition() == v.type.definition() && (p.content().isEmpty() || matches(p.content().get(), v.fields[0], frame));
                    default -> false;
                };
            }
        };
    }

    private static boolean belongs(Object value, Type type) {
        return switch (type) {
            case Type.Union u -> u.members().stream().anyMatch(m -> belongs(value, m));
            case Named n -> value instanceof Value && !(value instanceof Value.Function) && ((Named) typeOf(value)).definition() == n.definition();
            case Type.Function f -> value instanceof Value.Function;
            default -> !(value instanceof Value) && typeOf(value) == type;
        };
    }
}
