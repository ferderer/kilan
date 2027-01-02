package dev.kilan.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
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

    private static String run(Map<String, String> sources, String... arguments) {
        Program.Analysis program = Program.analyse(sources);
        assertEquals(List.of(), program.findings());
        FunctionDeclaration main = program.files().stream().filter(n -> n.file().name().equals("main.kl")).flatMap(n -> n.file().syntax().declarations().stream())
            .filter(d -> d instanceof FunctionDeclaration f && f.signature().name().equals("main")).map(d -> (FunctionDeclaration) d).findFirst().orElseThrow();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new Interpreter(program.types(), new PrintStream(output, true, StandardCharsets.UTF_8), List.of(arguments)).run(main);
        return output.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @ParameterizedTest
    @ValueSource(strings = {"values", "copies", "services", "collections", "callbacks", "resources", "json", "characters", "positions", "texts", "maps", "algorithms", "ordered", "guard", "concurrent", "numbers", "splitting", "files", "pieces", "time", "csv", "comparisons", "views"})
    void runs(String name) throws Exception {
        Path directory = Path.of("src/test/resources/run");
        String source = Files.readString(directory.resolve(name + ".kl"));
        // With a large stack, as in 'Main'
        FutureTask<String> output = new FutureTask<>(() -> run(source));
        new Thread(null, output, "kilan", 1L << 30).start();
        assertEquals(Files.readString(directory.resolve(name + ".txt")), output.get());
    }

    /** The files in memory, which tests use, must behave like those on a disk. */
    @Test
    void behavesAlikeInMemoryAndOnTheDisk(@TempDir Path directory) throws Exception {
        String output = run(Map.of("main.kl", Files.readString(Path.of("src/test/resources/run/files.kl"))), directory.toString());
        String[] parts = output.split("on the disk\n");
        assertEquals(parts[0].substring(parts[0].indexOf("4 new")), parts[1]);
    }

    /** Otherwise, a long run fills the memory. */
    @Test
    void keepsNothingOfTheTypesThatItFindsOut() {
        Program.Analysis program = Program.analyse(Map.of("main.kl", IMPORTS + "fn main() { for n in 0..100 { const items = [n] } }"));
        assertEquals(List.of(), program.findings());
        int before = program.types().types().mark();
        FunctionDeclaration main = (FunctionDeclaration) program.files().stream().filter(n -> n.file().name().equals("main.kl")).findFirst().orElseThrow()
            .file().syntax().declarations().getLast();
        new Interpreter(program.types(), System.out, List.of()).run(main);
        assertEquals(before, program.types().types().mark());
    }

    private static final String WRITE = """
        import skl { Result, System, capture, print }
        import skl.files { Files }
        enum Stop { Now }
        fn main() using (system: System, files: Files) {
            const path = system.arguments()[0].to_path()
            print_result(() => files.write(path, output => {
                output.write("new".bytes())
                if system.arguments().size() > 1 { raise Now }
            }))
        }
        """;

    @Test
    void writesThroughALinkAndKeepsThePermissions(@TempDir Path directory) throws IOException {
        Path file = Files.writeString(directory.resolve("file"), "old");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        Path link = Files.createSymbolicLink(directory.resolve("link"), file);
        assertEquals("fine\n", run(Map.of("main.kl", WRITE + PRINT_RESULT), link.toString()));
        assertEquals("new", Files.readString(file));
        assertTrue(Files.isSymbolicLink(link));
        assertEquals("rw-r-----", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
    }

    @Test
    void leavesNothingBehindAfterAnError(@TempDir Path directory) throws IOException {
        Path file = Files.writeString(directory.resolve("file"), "old");
        assertEquals("Now\n", run(Map.of("main.kl", WRITE + PRINT_RESULT), file.toString(), "fail"));
        assertEquals("old", Files.readString(file));
        try (Stream<Path> entries = Files.list(directory)) {
            assertEquals(List.of(file), entries.toList());
        }
    }

    @Test
    void doesNotTakeThePlaceOfADevice() {
        String output = run(Map.of("main.kl", WRITE + PRINT_RESULT), "/dev/null");
        assertEquals("Other { path: /dev/null, message: this is no ordinary file }\n", output);
        assertFalse(Files.isRegularFile(Path.of("/dev/null")));
    }

    @Test
    void readsAndWritesInSeveralTasks(@TempDir Path directory) {
        assertEquals("40 true\n0\n40 true\n0\n", run(Map.of("main.kl", """
        import skl { Path, System, print }
        import skl.collections { Vector }
        import skl.concurrent { parallel_each, parallel_map }
        import skl.files { Files, IoError, TextError, memory_files }
        fn work(folder: Path) using (files: Files) raises IoError | TextError {
            files.create_directory(folder)
            parallel_each((0..40).iterator(), 8, i => files.write_text("{folder}/{i}".to_path(), "text {i}"))
            const texts = parallel_map(files.list(folder).iterator(), 8, path => files.read_text(path))
            print("{texts.size()} {texts.iterator().all(t => t.starts_with("text "))}")
            parallel_each(files.list(folder).iterator(), 8, path => files.remove(path))
            print("{files.list(folder).size()}")
        }
        fn memory() using (files: Files) raises IoError | TextError { work("m".to_path()) }
        fn main() using (system: System) raises IoError | TextError {
            with (memory_files()) { memory() }
            work(system.arguments()[0].to_path())
        }
            """), directory.toString()));
    }

    /** One task writes without an end until the other fails. */
    @Test
    void leavesNothingBehindAfterCancellation(@TempDir Path directory) throws IOException {
        Path file = Files.writeString(directory.resolve("file"), "old");
        String output = run(Map.of("main.kl", """
            import skl { Path, Result, System, capture, print }
            import skl.concurrent { both }
            import skl.files { Files, IoError }
            enum Stop { Now }
            fn main() using (system: System, files: Files) {
                const path = system.arguments()[0].to_path()
                const result = capture(() => {
                    both(() => endless(path), () => wait_and_fail(path))
                    return true
                })
                print("{result}")
            }
            fn endless(path: Path) -> Bool using (files: Files) raises IoError {
                files.write(path, output => { while true { output.write("new".bytes()) } })
                return true
            }
            fn wait_and_fail(path: Path) -> Bool using (files: Files) raises IoError | Stop {
                // Until the other one has begun
                while files.list(path.parent().or(path)).size() < 2 { }
                raise Now
            }
            """), file.toString());
        assertEquals("Err(Now)\n", output);
        assertEquals("old", Files.readString(file));
        try (Stream<Path> entries = Files.list(directory)) {
            assertEquals(List.of(file), entries.toList());
        }
    }

    /** The bytes are still in a buffer when the action ends. */
    @Test
    @EnabledOnOs(OS.LINUX)
    void reportsAFullDiskAtTheEnd() {
        String output = run(Map.of("main.kl", WRITE.replace("files.write(path", "files.append(path") + PRINT_RESULT), "/dev/full");
        assertEquals("StorageFull { path: /dev/full, message: No space left on device }\n", output);
    }

    private static final String PRINT_RESULT = """
        fn print_result<E>(action: fn() raises E) {
            const result = capture(() => {
                action()
                return true
            })
            print(match result {
                Ok(_) => "fine"
                Err(error) => "{error}"
            })
        }
        """;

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
        "const x = \"abc\".bytes().slice(0, 2) | print(\"{x[2]}\")~ assertion failed: 2 < 2",
        "const x = \"abc\".bytes().slice(1, 3) | print(\"{x[-1]}\")~ assertion failed: 0 <= -1",
        "const x = \"abc\".bytes().slice(0, 2) | print(\"{x.slice(1, 3).length()}\")~ assertion failed: 3 <= 2",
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
