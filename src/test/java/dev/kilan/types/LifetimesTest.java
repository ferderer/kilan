package dev.kilan.types;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kilan.names.Program;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LifetimesTest {

    private static final String DECLARATIONS = """
        import skl { Option, Ref, Resource, Value }
        import skl.collections { Vector }
        import skl.iteration { InputIterator }
        record File { path: String }
        impl Resource for File { fn cleanup(self) { } }
        fn open_file(path: String) -> File { return File(path) }
        fn title(file: File) -> String { return file.path }
        record Lines { file: File }
        impl InputIterator<String, none> for Lines { fn next(var self) -> Option<String> { return None } }
        fn read(file: File) -> Lines { return Lines(file) }
        record Registry { files: Ref<Vector<File>> }
        fn add(self: Registry, file: File) { self.files.add(file) }
        fn same(action: fn() -> String) -> fn() -> String { return action }
        fn touch<T>(value: T, file: File) -> T { return value }
        trait Event { }
        trait SafeEvent: Value { }
        trait Store { fn put(self, file: File) }
        record Shelf { files: Ref<Vector<File>> }
        """;

    private static String check(String source) {
        return Program.analyse(Map.of("main.kl", DECLARATIONS + source.replace(" | ", "\n"))).findings().stream()
            .map(f -> f.toString().replaceFirst("^main\\.kl:\\d+:\\d+: ", "")).collect(Collectors.joining("; "));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "fn f() -> Lines { const file = open_file(\"a\") | return Lines(file) }",
        "fn f() -> String { with (file = open_file(\"a\")) { return title(file) } }",
        "fn f() -> Vector<String> { with (file = open_file(\"a\")) { return read(file).map(l => l).collect() } }",
        "fn f(outer: File) -> File { with (file = open_file(\"a\")) { return outer } }",
        "fn f() { with (file = open_file(\"a\")) { var all: Vector<File> = [] | all.add(file) } }",
        "fn f() { with (a = open_file(\"a\")) { with (b = open_file(\"b\")) { var keep = b | keep = a | title(keep) } } }",
        "fn f<T: SafeEvent>(event: T) -> T { with (file = open_file(\"a\")) { return touch(event, file) } }",
        "record Click { x: Int } | impl SafeEvent for Click { }",
    })
    void allows(String source) {
        assertEquals("", check(source));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "fn f() -> Lines { with (file = open_file(\"a\")) { return read(file) } }",
        "fn f() -> fn() -> String { with (file = open_file(\"a\")) { return same(() => title(file)) } }",
        "fn f() -> Option<File> { with (file = open_file(\"a\")) { var keep: Option<File> = None | keep = Some(file) | return keep } }",
        "fn f<T: Event>(event: T) -> T { with (file = open_file(\"a\")) { return touch(event, file) } }",
        "fn f() -> File { with (file = open_file(\"a\")) { return open_file(\"b\") } }",
    })
    void staysInItsBlock(String source) {
        String message = check(source);
        assertEquals("this value can contain a resource that is closed before the value is returned (the 'with' block in line 19 with 'file' closes it; "
            + "return what was read from it, or open it outside of the block)", message);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f() { var all: Vector<File> = [] | with (file = open_file(\"a\")) { all.add(file) } }~ 'all' lives longer than a resource in this value "
            + "(the 'with' block in line 20 with 'file' closes it)",
        "fn f(all: Registry) { with (file = open_file(\"a\")) { all.add(file) } }~ 'all' can live longer than a resource in this value "
            + "(the 'with' block in line 19 with 'file' closes it)",
        "fn f() { with (a = open_file(\"a\")) { var keep = a | with (open_file(\"b\")) { keep = open_file(\"c\") } | title(keep) } }~ "
            + "'keep' lives longer than a resource in this value (the 'with' block in line 20 with 'File' closes it)",
        "impl Store for Shelf { fn put(self, file: File) { self.files.add(file) } }~ the object behind 'self' can live longer than a resource in this value "
            + "(whoever calls the trait cannot see that it is kept; let its type build on 'Value')",
        "impl SafeEvent for Lines { }~ 'Lines' does not implement 'Value' ('SafeEvent' builds on it)",
        "fn f(file: File) { file.cleanup() }~ only the end of a scope calls 'cleanup' (write another function for what the program does itself)",
    })
    void rejects(String source, String message) {
        assertEquals(message, check(source));
    }

    /** What the library returns for a file is known only by its trait. */
    @Test
    void bindsTheLinesOfAFileToItsBlock() {
        String source = """
            import skl { Path }
            import skl.files { Files, IoError, TextError, lines }
            fn count(path: Path) -> Int using (files: Files) raises IoError | TextError {
                with (input = files.read(path)) { return lines(input).count() }
            }
            fn next(path: Path) using (files: Files) raises IoError | TextError {
                var kept = lines(files.read(path))
                with (input = files.read(path)) { kept = lines(input) }
                kept.next()
            }
            """;
        assertEquals("[main.kl:8:39: 'kept' lives longer than a resource in this value (the 'with' block in line 8 with 'input' closes it)]",
            Program.analyse(Map.of("main.kl", source)).findings().toString());
    }
}
