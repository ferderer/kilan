package dev.kilan.types;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kilan.names.Program;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What may enter a 'task fn'. */
class TasksTest {

    private static final String DECLARATIONS = """
        import skl { Ref, Resource, ThreadSafe, Value, guard }
        import skl.collections { Vector }
        record File { path: String }
        impl Resource for File { fn cleanup(self) { } }
        fn open_file() -> File { return File("a") }
        fn count(calls: Ref<Int>) -> Int { return 1 }
        trait Client: ThreadSafe { fn ask(self) -> Int }
        trait Loose { fn ask(self) -> Int }
        fn ask_client() -> Int using (client: Client) { return client.ask() }
        fn ask_loose() -> Int using (loose: Loose) { return loose.ask() }
        record Route { handle: task fn(Int) -> Int }
        record User { calls: Ref<Int> }
        record Request
        record Session
        provide fn user() -> User { return User(Ref(0)) }
        provide fn session() -> Session using (request: Request, user: User) { return Session }
        fn use_user() -> Int using (user: User) { return 1 }
        fn use_session() -> Int using (session: Session) { return 1 }
        """;

    private static String check(String source, String settings) {
        return Program.analyse(Map.of("main.kl", DECLARATIONS + source.replace(" | ", "\n"), "module.toml", settings)).findings().stream()
            .map(f -> f.toString().replaceFirst("^main\\.kl:\\d+:\\d+: ", "")).collect(Collectors.joining("; "));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "fn f(items: Vector<Int>) { guard(() => items.size()) }",
        "fn f(action: task fn() -> Int) { guard(action) | guard(() => action()) }",
        "fn f(action: task fn() -> Int) -> fn() -> Int { return action }",
        "fn f<T: Value>(value: T) { guard(() => value) }",
        "fn f<T: ThreadSafe>(value: T) { guard(() => value) }",
        "fn f() using (client: Client) { guard(() => ask_client() + client.ask()) | guard(ask_client) }",
        "fn f() { guard(() => { const calls = Ref(0) | return count(calls) }) }",
        "fn f() { guard(() => Ref(0)) }",
        "fn f() { guard(() => open_file().path) }",
        "fn f<T>(action: task fn() -> T) -> T { with (open_file()) { return action() } }",
        "record Wrapper<C> { inner: C } | impl<C: Client> Client for Wrapper<C> { fn ask(self) -> Int { return self.inner.ask() } }",
    })
    void allows(String source) {
        assertEquals("", check(source, ""));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f() { const calls = Ref(0) | guard(() => count(calls)) }~ 'calls' enters a 'task fn', but 'Ref<Int>' is not 'ThreadSafe' "
            + "(everyone who knows a 'Ref' can change its content)",
        "fn f() { const calls = Ref(0) | guard(() => [1].iterator().map(x => x + count(calls)).fold(0, (a, b) => a + b)) }~ "
            + "'calls' enters a 'task fn', but 'Ref<Int>' is not 'ThreadSafe' (everyone who knows a 'Ref' can change its content)",
        "fn f(user: User) -> Route { return Route(n => n + count(user.calls)) }~ 'user' enters a 'task fn', but 'User' is not 'ThreadSafe' "
            + "(its field 'calls' contains 'Ref<Int>')",
        "fn f(file: File) { guard(() => file.path) }~ 'file' enters a 'task fn', but 'File' is not 'ThreadSafe' "
            + "(a resource is 'ThreadSafe' only if its package promises it with an 'impl')",
        "fn f<T>(value: T) { guard(() => value) }~ 'value' enters a 'task fn', but 'T' is not 'ThreadSafe' (state it as a bound: ': ThreadSafe')",
        "fn f(action: fn() -> Int) { guard(() => action()) }~ 'action' enters a 'task fn', but 'fn() -> Int' is not 'ThreadSafe' (only a 'task fn' is 'ThreadSafe')",
        "fn f(action: fn() -> Int) { guard(action) }~ expected a 'task fn', found 'fn() -> Int' (state the type 'task fn() -> Int' where the function comes from)",
        "fn f() using (loose: Loose) { guard(() => ask_loose()) }~ 'loose' enters a 'task fn', but 'Loose' is not 'ThreadSafe' "
            + "(let the trait build on it: 'trait Loose: ThreadSafe')",
        "fn f() using (loose: Loose) { guard(ask_loose) }~ 'loose' enters a 'task fn', but 'Loose' is not 'ThreadSafe' "
            + "(let the trait build on it: 'trait Loose: ThreadSafe')",
        "fn main() { guard(() => use_user()) }~ 'user' enters a 'task fn', but 'User' is not 'ThreadSafe' (its field 'calls' contains 'Ref<Int>')",
        "fn f() using (user: User) { guard(() => { with (Request) { return use_session() } }) }~ 'user' enters a 'task fn', but 'User' is not 'ThreadSafe' "
            + "(its field 'calls' contains 'Ref<Int>')",
        "impl Client for User { fn ask(self) -> Int { return 1 } }~ 'User' does not implement 'ThreadSafe' "
            + "('Client' builds on it; its field 'calls' contains 'Ref<Int>')",
        "fn f() { guard(open_file) }~ 'open_file' returns a resource of its own, which is closed at the end of the task (return what was read from it)",
        "fn f() { guard(() => open_file()) }~ this value can contain a resource that is closed before the value is returned "
            + "(the end of the callback in line 19 closes it; return what was read from it, or open it outside of the block)",
        "impl ThreadSafe for File { }~ 'ThreadSafe' cannot be promised here (the compiler finds it out by itself; "
            + "only for a resource or an opaque record, a package with 'foreign = true' in its module.toml can promise it)",
    })
    void rejects(String source, String message) {
        assertEquals(message, check(source, ""));
    }

    /** A service that lives longer than the task is built before it, so its error belongs to the place where the task is created. */
    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn main() { guard(() => use_pool()) }~ 'pool' raises 'Failure', which 'main' does not declare (handle it with 'catch', or declare 'raises Failure')",
        "fn main() { guard(() => use_pool()) catch _ => { return } }~ ``",
        "fn main() raises Failure { guard(use_pool) }~ ``",
    })
    void buildsServicesBeforeTheTask(String source, String message) {
        assertEquals(message, check("""
            enum Failure { Broken }
            record Pool
            provide fn pool() -> Pool raises Failure { raise Broken }
            fn use_pool() -> Int using (pool: Pool) { return 1 }
            """ + source, ""));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "impl ThreadSafe for File { } | fn f(file: File) { guard(() => file.path) }~ ``",
        "pub opaque record Cache { calls: Ref<Int> } | impl ThreadSafe for Cache { } | fn f(cache: Cache) { guard(() => count(cache.calls)) }~ ``",
        "impl ThreadSafe for User { }~ 'ThreadSafe' can be promised only for a resource or an opaque record (the compiler finds it out for all other types)",
    })
    void letsForeignPackagesPromise(String source, String message) {
        assertEquals(message, check(source, "foreign = true"));
    }
}
