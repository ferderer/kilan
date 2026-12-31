package dev.kilan.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class InterpreterTest {

    private static final String IMPORTS = """
        import skl { Equatable, Option, Ref, print }
        import skl.collections { Vector }
        import skl.memory { buffer }
        import skl.time { date, parse_instant, seconds }
        record City { name: String, roads: Vector<Int> = [] }
        enum Failure { Gone }
        fn merge(var self: City, other: Ref<City>) { for road in other.roads { self.roads.add(road) } }
        fn endless(n: Int) -> Int { return 1 + endless(n) }
        fn first(items: Vector<Int>) -> Int { for item in items { if item > 1 { return item } }
            return 0 }
        fn pick(value: Option<Int>) -> Int { const found = match value { Some(n) => n
            None => return -1 }
            return found }
        """;

    private static String run(String source) {
        return run(Map.of("main.kl", source));
    }

    private static String run(Map<String, String> sources) {
        Program.Analysis program = Program.analyse(sources);
        assertEquals(List.of(), program.findings());
        FunctionDeclaration main = program.files().stream().filter(n -> n.file().name().equals("main.kl")).flatMap(n -> n.file().syntax().declarations().stream())
            .filter(d -> d instanceof FunctionDeclaration f && f.signature().name().equals("main")).map(d -> (FunctionDeclaration) d).findFirst().orElseThrow();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new Interpreter(program.types(), new PrintStream(output, true, StandardCharsets.UTF_8)).run(main);
        return output.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @ParameterizedTest
    @ValueSource(strings = {"values", "copies", "services", "collections", "callbacks", "resources", "json", "characters", "positions", "texts", "maps", "algorithms", "ordered", "guard", "concurrent", "numbers", "splitting", "time"})
    void runs(String name) throws Exception {
        Path directory = Path.of("src/test/resources/run");
        String source = Files.readString(directory.resolve(name + ".kl"));
        // With a large stack, as in 'Main'
        FutureTask<String> output = new FutureTask<>(() -> run(source));
        new Thread(null, output, "kilan", 1L << 30).start();
        assertEquals(Files.readString(directory.resolve(name + ".txt")), output.get());
    }

    /** Reads and writes records, enums and unions through what the compiler knows about them. */
    @Test
    void readsAndWritesJson() throws IOException {
        Path directory = Path.of("src/test/resources/json");
        assertEquals(Files.readString(directory.resolve("main.txt")), run(Files.readString(directory.resolve("main.kl"))));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "print(\"{7 / 2} {-7 / 2} {-7 % 3} {1 - 2 * 3}\")~ 3 -3 -1 -5",
        "print(\"{0.1 + 0.2 == 0.3} {1.0 == 1.00}\")~ true true",
        "print(\"{first([1, 2, 3])} {pick(Some(4))} {pick(None)}\")~ 2 4 -1",
        "print(\"{\"ä\".bytes()} {\"ä\".bytes().to_string()}\")~ [195, 164] Some(ä)",
        "var a = [1] | const b = a | a.add(2) | print(\"{a.size()} {b.size()} {a == b} {b == [1]}\")~ 2 1 false true",
        "const nested: Option<Option<Int>> = Some(None) | const none: Option<Option<Int>> = None | print(\"{nested == none}\")~ false",
    })
    void calculates(String statements, String expected) {
        assertEquals(expected + "\n", run(IMPORTS + "fn main() {\n" + statements.replace(" | ", "\n") + "\n}"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "const x = [1] | print(\"{x[1]}\")~ index 1 is outside of a buffer with 1 elements",
        "print(\"{1 / 0}\")~ division by zero",
        "print(\"{\"abc\".split(\"\").count()}\")~ assertion failed: \"\" != \"\"",
        "print(\"{9223372036854775807 + 1}\")~ the result is too large for an 'Int'",
        "print(\"{1.0 / 0.0}\")~ division by zero",
        "print(\"{0e0 / 0e0}\")~ division by zero",
        "print(\"{1e308 * 10e0}\")~ the result is too large for a 'Float'",
        "print(\"{(-1e0).square_root()}\")~ a negative number has no square root",
        "const x = \"1e6144\".to_decimal().or(0.0) | print(\"{x * 10.0}\")~ the result is too large for a 'Decimal'",
        "print(\"{(-9223372036854775807 - 1).abs()}\")~ the result is too large for an 'Int'",
        "print(1.5.with_places(10_000))~ a 'Decimal' has at most 6176 places",
        "const last = date(9999, 12, 31) | print(\"{last.map(day => day.plus_days(1))}\")~ assertion failed: 3652059 <= 3652058",
        "const last = date(9999, 12, 31) | print(\"{last.map(day => day.plus_months(1))}\")~ assertion failed: 10000 <= 9999",
        "const first = parse_instant(\"0001-01-01T00:00:00Z\") | print(\"{first.map(instant => instant.minus(seconds(1)))}\")~ assertion failed: -1 >= 0",
        "var b = buffer<Int>(0) | b.push(1) | print(\"{b.length()}\")~ the buffer is full",
        "const wien = Ref(City { name: \"Wien\", roads: [1] }) | wien.merge(wien)~ this object is used while a function is changing it",
        "print(\"{endless(1)}\")~ more than 20000 nested calls",
    })
    void stopsAtDefects(String statements, String message) throws InterruptedException {
        String[] found = {null};
        Thread thread = new Thread(null, () -> found[0] =
            assertThrows(Defect.class, () -> run(IMPORTS + "fn main() {\n" + statements.replace(" | ", "\n") + "\n}")).getMessage(), "test", 512L * 1024 * 1024);
        thread.start();
        thread.join();
        assertEquals(message, found[0]);
    }

    @Test
    void endsWithAnError() {
        assertEquals("Gone", assertThrows(Raised.class, () -> run(IMPORTS + "fn main() raises Failure { raise Gone }")).getMessage());
    }

    @Test
    void letsOpaqueRecordsDefineEquality() {
        assertEquals("true false\n", run(IMPORTS + """
            pub opaque record Name { text: String, note: Int }
            impl Equatable for Name { fn equals(self, other: Self) -> Bool { return self.text == other.text } }
            fn main() {
                const a = Name { text: "a", note: 1 }
                const same = Name { text: "a", note: 2 }
                const other = Name { text: "b", note: 1 }
                print("{Some(a) == Some(same)} {a == other}")
            }
            """));
    }

    /** The right side comes first, then the place, and only once. */
    @Test
    void changesAPlaceWithAnOperator() {
        assertEquals("3 0.75\n[10, 25] 1\n4\n", run(IMPORTS + """
            record Counter { n: Int, share: Decimal }
            fn next(counter: Ref<Counter>) -> Int { counter.n += 1
                return counter.n }
            fn main() {
                var a = 10
                a += 2
                a -= 1
                a *= 3 + 1
                a /= 5
                a %= 5
                const counter = Ref(Counter { n: 0, share: 0.5 })
                counter.share *= 1.5
                print("{a} {counter.share}")
                var items = [10, 20]
                items[next(counter)] += 5
                print("{items} {counter.n}")
                counter.n += next(counter)
                print("{counter.n}")
            }
            """));
    }
}
