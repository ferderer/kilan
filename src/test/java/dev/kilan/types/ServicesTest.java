package dev.kilan.types;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kilan.names.Program;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ServicesTest {

    private static final String DECLARATIONS = """
        enum AuthError { Denied }
        trait Database { }
        record Sql
        impl Database for Sql { }
        record Request
        record User
        trait Repo { }
        record SqlRepo
        impl Repo for SqlRepo { }
        record Tx
        record Writer
        record Router { n: Int }
        record Route
        provide fn user() -> User using (request: Request) raises AuthError { raise Denied }
        provide fn repo() -> Repo using (db: Database, user: User) { return SqlRepo }
        provide fn db() -> Database { return Sql }
        provide fn writer() -> Writer using (tx: Tx, repo: Repo) { return Writer }
        fn need() using (repo: Repo) { }
        fn write() using (writer: Writer) { }
        fn route() using (router: Router) { }
        fn routes() using (routes: all Route) { }
        fn call(action: fn()) { action() }
        """;

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f() { need() }~ 'need' needs 'Repo', which is not available here "
            + "(declare 'using (repo: Repo)', or give the 'Request' that it is built from with 'with')",
        "fn f() using (repo: Repo) { need() }~ ``",
        "fn main() { need() }~ 'need' needs 'repo', which needs 'user', which needs 'Request', which nothing provides "
            + "(write a 'provide' function for it, or give a value with 'with')",
        "fn main() { with (Request) { need() } }~ 'user' raises 'AuthError', which 'main' does not declare (handle it with 'catch', or declare 'raises AuthError')",
        "fn main() raises AuthError { with (Request) { need() } }~ ``",
        "fn main() { with (Request) { need() catch _ => { } } }~ ``",
        "fn main() { with (SqlRepo) { need() } }~ ``",
        "fn f() using (repo: Repo) { with (User) { need() } }~ 'need' needs 'repo', which needs 'Database', which is not available here "
            + "(declare 'using (db: Database)')",
        "fn f() using (repo: Repo, db: Database) { with (User) { need() } }~ ``",
        "fn f() using (repo: Repo) { with (writer: Writer) { } }~ this block needs 'Writer', which is not available here "
            + "(declare 'using (writer: Writer)', or give the 'Tx' and 'Request' that it is built from with 'with')",
        "fn f() using (repo: Repo) { with (Tx, writer: Writer) { write() } }~ ``",
        "fn f() using (a: Database, b: Database) { g() } | fn g() using (db: Database) { }~ 'g' needs 'Database', and 'a' and 'b' fit "
            + "(give the parameter the name of one of them, or state the value in the call with 'using (db = ...)')",
        "fn f() using (db: Database, b: Database) { g() | g() using (db = b) } | fn g() using (db: Database) { }~ ``",
        "provide fn a() -> Router using (b: Route) { return Router(1) } | provide fn b() -> Route using (a: Router) { return Route } | fn main() { route() }~ "
            + "'route' needs 'a', which needs 'b', which needs itself: a -> b -> a (break the circle)",
        "default provide fn a() -> Router { return Router(1) } | default provide fn b() -> Router { return Router(2) } | fn main() { route() }~ "
            + "'route' needs 'Router', and 'a' and 'b' fit (give the parameter the name of one of them, or state the value in the call with 'using (router = ...)')",
        "default provide fn a() -> Router { return Router(1) } | provide fn b() -> Router { return Router(2) } | fn main() { route() }~ ``",
        "default provide fn a() -> Router { return Router(1) } | default provide fn b() -> Router { return Router(2) } | "
            + "provide fn c() -> Router using (a: Router) { return a } | fn main() { route() }~ ``",
        "fn main() { routes() }~ ``",
        "fn f() { routes() }~ 'routes' needs 'all Route', which is not available here (declare 'using (routes: all Route)')",
        "provide fn a() -> Route using (request: Request) { return Route } | fn main() { routes() }~ "
            + "'routes' needs 'a', which needs 'Request', which nothing provides (write a 'provide' function for it, or give a value with 'with')",
        "fn f() { with (limit = 3) { } }~ a value of type 'Int' cannot be provided (its type does not say what it means; put it into a record)",
        "fn f() { call(need) }~ 'need' needs 'Repo', which is not available here "
            + "(declare 'using (repo: Repo)', or give the 'Request' that it is built from with 'with')",
        "fn f() using (repo: Repo) { call(need) }~ ``",
        "record Handler { run: fn() using (User) } | fn f() -> Handler using (db: Database) { return Handler(need) }~ ``",
        "record Handler { run: fn() using (User) } | fn f(h: Handler) { h.run() }~ this call needs 'User', which is not available here "
            + "(declare 'using (service: User)', or give the 'Request' that it is built from with 'with')",
    })
    void decidesWhereServicesComeFrom(String source, String message) {
        assertEquals(message, Program.check(Map.of("a.kl", DECLARATIONS + source.replace(" | ", "\n"))).stream()
            .map(p -> p.diagnostic().message() + " (" + p.diagnostic().hint() + ")").collect(Collectors.joining("; ")));
    }
}
