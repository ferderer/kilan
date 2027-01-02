package dev.kilan.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kilan.names.Program;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TestRunTest {

    private static final String PRICES = """
        pub fn price(item: String) -> Int { return base() + item.bytes().length() }
        fn base() -> Int { return lowest }
        const lowest = 2
        fn unused() { }
        """;

    private static final String ORDERS = """
        import skl { Ref, assert, print }
        import skl.collections { Vector }
        import prices { price }

        trait Repo { fn save(self, item: String) }
        record MemoryRepo { items: Ref<Vector<String>> }
        impl Repo for MemoryRepo { fn save(self, item: String) { self.items.add(item) } }
        record SqlRepo
        impl Repo for SqlRepo { fn save(self, item: String) { print(item) } }
        provide fn repo() -> Repo { return SqlRepo }
        fn order(item: String) using (repo: Repo) { repo.save(item) }

        test in_memory {
            const items: Ref<Vector<String>> = Ref([])
            with (MemoryRepo(items)) { order("tea") }
            assert(items.size() == 1)
        }
        test in_sql { order("tea") }
        test of_price { assert(price("tea") == 5) }
        """;

    @TempDir
    private Path directory;

    private static String check(String source) {
        return Program.check(Map.of("a.kl", source.replace(" | ", "\n"))).stream().map(Object::toString).collect(Collectors.joining("\n"));
    }

    private String run(Map<String, String> sources, TestRun.Options options) throws IOException {
        Program.Analysis program = Program.analyse(sources);
        assertEquals(List.of(), program.findings());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GreenTests known = GreenTests.in(directory);
        int status = new TestRun(program, "compiler", known, new PrintStream(bytes, true, StandardCharsets.UTF_8)).run(options);
        known.save();
        return bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n") + "exit " + status;
    }

    private String test(Map<String, String> sources) throws IOException {
        return run(sources, new TestRun.Options(false, true, "", false));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "test a { }~ ``",
        "fn test(verify: Int) -> Int { return verify } | test a { test(1) }~ ``",
        "test a { } | verify a { }~ a.kl:2:1: this module already has a test 'a'",
        "test a { } | fn a() { } | test b { a() }~ ``",
        "test a { } | test b { a() }~ a.kl:2:10: unknown name 'a'",
        "pub test a { }~ a.kl:1:5: a test cannot be 'pub' (nothing can call it)",
        "test a \"does it\" { }~ a.kl:1:8: expected '{' after the name of the test, found a string (a test has only a name and a body)",
        "enum E { X } | fn f() raises E { raise X } | test a { f() }~ ``",
        "test a { const x: Int = true }~ a.kl:1:25: expected 'Int', found 'Bool'",
        "test a { return 1 }~ a.kl:1:17: this function returns nothing (state the type of the result with '->')",
    })
    void checksTests(String source, String expected) {
        assertEquals(expected, check(source));
    }

    /** Only foreign functions lead outside, unless they are 'pure'. The compiler finds the way to them. */
    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "greet()~ 'greet' -> 'config' -> 'system' -> 'System' for 'OperatingSystem' -> 'environment_variable'",
        "tick()~ 'tick' -> 'clock' -> 'Clock' for 'RealClock' -> 'read_clock'",
        "read_clock()~ 'read_clock'",
        "const f = read_clock | f()~ 'read_clock'",
        "with (system: System) { system.env(\"A\") }~ 'system' -> 'System' for 'OperatingSystem' -> 'environment_variable'",
        "twice(1)~ ``",
        "with (NoSystem) { greet() }~ ``",
        "with (memory_files()) { load() }~ ``",
        "load()~ 'load' -> 'files' -> 'Files' for 'ComputerFiles' -> 'create_beside'",
        "with (Config(None)) { greet() }~ ``",
        "with (FixedClock(3)) { tick() }~ ``",
        "const is_first = Moment < Moment~ 'Comparable' for 'Moment' -> 'read_clock'",
    })
    void findsTheWayOutside(String body, String way) {
        String declarations = """
            import skl { Comparable, Option, Ordering, System, print }
            import skl.files { Files, memory_files }
            record Moment
            impl Comparable for Moment { fn compare(self, other: Self) -> Ordering { return read_clock().compare(0) } }
            fn load() using (files: Files) { files.info("a".to_path()) catch _ => None }
            record Config { user: Option<String> }
            provide fn config() -> Config using (system: System) { return Config(system.env("USER")) }
            fn greet() using (config: Config) { print("{config}") }
            record NoSystem
            impl System for NoSystem { fn env(self, name: String) -> Option<String> { return Some(name) } }
            trait Clock { fn now(self) -> Int }
            record RealClock
            record FixedClock { time: Int }
            impl Clock for RealClock { fn now(self) -> Int { return read_clock() } }
            impl Clock for FixedClock { fn now(self) -> Int { return self.time } }
            provide fn clock() -> Clock { return RealClock }
            fn tick() -> Int using (clock: Clock) { return clock.now() + twice(1) }
            foreign fn read_clock() -> Int
            pure foreign fn twice(n: Int) -> Int
            """;
        String block = " a {\n" + body.replace(" | ", "\n") + "\n}";
        String expected = way.isEmpty() ? "" : "a.kl:20:1: 'a' reaches the outside world: " + way + " (give a replacement with 'with', or write 'verify' instead of 'test')";
        assertEquals(expected, findings(declarations + "test" + block));
        assertEquals("", findings(declarations + "verify" + block));
    }

    private static String findings(String source) {
        return Program.check(Map.of("a.kl", source, "module.toml", "foreign = true")).stream().map(Object::toString).collect(Collectors.joining("\n"));
    }

    @Test
    void showsWhyATestIsRed() throws IOException {
        String source = """
            import skl { Resource, assert, print }
            enum Failure { Gone }
            record File { name: String }
            impl Resource for File { fn cleanup(self) { print("closed {self.name}") } }
            test values { assert("a" == "b") }
            test condition { assert(1 == 1 && false) }
            test error { raise Gone }
            test files { with (File("a")) { with (File("b")) { assert(1 > 2) } } }
            test last { print("not shown") }
            """;
        assertEquals("""
            red: values (a.kl:5:1)
                defect: assertion failed: "a" == "b"
                    at a.kl:5:15
            red: condition (a.kl:6:1)
                defect: assertion failed
                    at a.kl:6:18
            red: error (a.kl:7:1)
                error: Gone
            red: files (a.kl:8:1)
                defect: assertion failed: 1 > 2
                    at a.kl:8:52
                | closed b
                | closed a
            root directory: 4 red, 1 green
            exit 1""", test(Map.of("a.kl", source)));
    }

    /** Each change starts from the state in which all tests were green. */
    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "base() -> Int { return lowest~ base() -> Int { // changed only here|    return lowest~ 3 green and unchanged",
        "base() -> Int { return lowest~ base() -> Int { return 1 + lowest - 1~ 1 green, 2 green and unchanged",
        "const lowest = 2~ const lowest: Int = 2~ 1 green, 2 green and unchanged",
        "fn unused() { }~ fn unused() { base() }~ 3 green and unchanged",
        "print(item)~ print(\"{item}!\")~ 1 green, 2 green and unchanged",
        "self.items.add(item)~ self.items.add(\"{item}!\")~ 1 green, 2 green and unchanged",
        "repo.save(item)~ repo.save(\"{item}!\")~ 2 green, 1 green and unchanged",
        "== 5) }~ < 6) }~ 1 green, 2 green and unchanged",
        // The same functions, but another one supplies the service
        "provide fn repo() -> Repo { return SqlRepo }~ default provide fn repo() -> Repo { return SqlRepo }|provide fn other() -> Repo { return SqlRepo }~ "
            + "1 green, 2 green and unchanged",
    })
    void runsWhatAChangeCanReach(String before, String after, String expected) throws IOException {
        Map<String, String> sources = new TreeMap<>(Map.of("orders/orders.kl", ORDERS, "prices/prices.kl", PRICES));
        assertEquals("orders: 3 green\nno test reaches 1 function (list with --unreached)\nexit 0", test(sources));
        sources.replaceAll((name, text) -> text.replace(before, after.replace("|", "\n")));
        assertEquals("orders: " + expected, test(sources).lines().findFirst().orElseThrow());
        assertEquals("orders: 3 green and unchanged", test(sources).lines().findFirst().orElseThrow());
    }

    @Test
    void remembersOldStatesButNotRedOnes() throws IOException {
        Map<String, String> green = Map.of("a.kl", "import skl { assert }\nfn one() -> Int { return 1 }\ntest a { assert(one() == 1) }");
        Map<String, String> red = Map.of("a.kl", green.get("a.kl").replace("return 1", "return 2"));
        assertEquals("root directory: 1 green\nexit 0", test(green));
        for (int i = 0; i < 2; i++) {
            assertEquals("root directory: 1 red\nexit 1", test(red).lines().skip(3).collect(Collectors.joining("\n")));
        }
        assertEquals("root directory: 1 green and unchanged\nexit 0", test(green));
    }

    @Test
    void choosesByModuleOrName() throws IOException {
        String two = "test one { }\ntest two { }\nverify three { }\nfn open() { }\n";
        Map<String, String> sources = Map.of("a/x.kl", two, "a/b/y.kl", two, "ab/z.kl", two);
        assertEquals("a: 2 green\na.b: 2 green\ntotal: 4 green\nno test reaches 3 functions (list with --unreached)\nexit 0",
            run(sources, new TestRun.Options(false, true, "a", false)));
        assertEquals("a.b: 1 green\na/b/y.kl:4:1: no test reaches 'open'\na/x.kl:4:1: no test reaches 'open'\nab/z.kl:4:1: no test reaches 'open'\nexit 0",
            run(sources, new TestRun.Options(false, false, "a.b.two", true)));
        assertEquals("a: 1 green\na.b: 1 green\nab: 1 green\ntotal: 3 green\nno test reaches 3 functions (list with --unreached)\nexit 0",
            run(sources, new TestRun.Options(true, false, "", false)));
        assertEquals("there is no 'test' in 'c'\nexit 2", run(sources, new TestRun.Options(false, true, "c", false)));
    }
}
