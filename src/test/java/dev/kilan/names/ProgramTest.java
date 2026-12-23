package dev.kilan.names;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProgramTest {

    private static String check(Map<String, String> sources) {
        return Program.check(sources).stream().map(Object::toString).collect(Collectors.joining("\n"));
    }

    private static Map<String, String> example() throws IOException {
        Path root = Path.of("example");
        Map<String, String> sources = new TreeMap<>();
        try (var files = Files.walk(root)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".kl")).toList()) {
                sources.put(root.relativize(file).toString().replace('\\', '/'), Files.readString(file));
            }
        }
        return sources;
    }

    @Test
    void acceptsTheExample() throws IOException {
        assertEquals("", check(example()));
    }

    @Test
    void acceptsTheStandardLibrary() throws IOException {
        String prelude = Files.readString(Path.of("src/main/resources/dev/kilan/names/prelude.kl"));
        List<Program.Finding> findings = Program.check(Map.of("prelude.kl", prelude));
        assertEquals(List.of(), findings.stream().filter(f -> !f.diagnostic().message().contains("standard library")).toList());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "claims/a.kl~ import policy.common.domain { PolicyDraft }~ 1:1: 'PolicyDraft' is not visible here ('pub' in 'policy.common.domain' reaches only the directory 'policy/')",
        "claims/a.kl~ import policy.creation.creation { create_policy }~ 1:1: 'create_policy' is not visible here ('pub' in 'policy.creation.creation' reaches only the directory 'policy/')",
        "claims/a.kl~ import policy.service { PolicyService }~ 1:1: 'PolicyService' is private in 'policy.service' (mark it 'pub' there)",
        "claims/a.kl~ import policy.service { policies }~ 1:1: 'policies' is a 'provide' function (only the compiler calls it; require its type with 'using')",
        "claims/a.kl~ import policy { Policies }~ 1:1: there is no module 'policy' ('policy' is a directory; name the file, as in 'policy.events')",
        "claims/a.kl~ import common.error { NotFound }~ 1:1: 'common.error' does not declare 'NotFound' (it is a variant; import 'HttpStatus')",
        "claims/a.kl~ record A { price: Money }~ 1:19: unknown type 'Money' (add 'import common.domain { Money }')",
        "claims/a.kl~ record A { draft: PolicyDraft }~ 1:19: unknown type 'PolicyDraft' (it exists in 'policy.common.domain' but is not visible here)",
        "policy/a.kl~ const a = Draft~ 1:11: unknown variant or record 'Draft' (add 'import policy.common.domain { PolicyStatus }')",
    })
    void explainsWhatIsNotVisible(String file, String source, String expected) throws IOException {
        Map<String, String> sources = example();
        sources.put(file, source);
        assertEquals(file + ":" + expected, check(sources));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "a = 2~ 5:5: 'a' cannot be changed (declare it with 'var', or a parameter with 'mut')",
        "p.x = 2~ 5:5: 'p' cannot be changed (declare it with 'var', or a parameter with 'mut')",
        "b = 2~",
        "limit = 2~ 5:5: 'limit' cannot be changed (only variables declared with 'var' can)",
        "const a = 2~ 5:5: 'a' is already declared here (choose another name)",
        "each(x => { b = x })~ 5:17: a lambda cannot change 'b' (it works with a copy; return the new value instead)",
        "c = 2~ 5:5: unknown variable 'c'",
        "print(self)~ 5:11: this function has no 'self'",
        "area(p)~ 5:5: 'area' is a function with 'self' (call it as 'value.area(...)')",
        "p.area()~",
        "service()~ 5:5: 'service' is a 'provide' function (only the compiler calls it; require its type with 'using')",
        "const d = Ok~ 5:15: 'Ok' is ambiguous (write 'Result.Ok' or 'Status.Ok')",
        "const d = Status.Ok~",
        "const d = Status.Bad~ 5:15: 'Status' has no 'Bad'",
        "const d: Failed = Failed~ 5:14: 'Failed' is a variant, not a type (the type is 'Status')",
        "match p { t: T => print(t) }~ 5:18: a pattern cannot test for the type parameter 'T'",
        "for i in 0..3 { print(i) }~ ",
        "print(i)~ 5:11: unknown name 'i'",
        "match o { Some(v) => print(v) }~ 5:11: unknown name 'o'",
        "const d: Self = p~ 5:14: 'Self' exists only in a trait or impl",
    })
    void explainsMistakesInFunctions(String statement, String expected) {
        String source = """
            fn test<T>(p: Point) {
                const a = 1
                var b = 1
                const _unused = [a, b, limit]
                %s
            }
            fn each(f: fn(Int)) { f(1) }
            fn area(self: Point) -> Int { return self.x }
            provide fn service() -> Point { return Point(1) }
            record Point { x: Int }
            enum Status { Ok, Failed }
            const limit = 1
            """.formatted(statement);
        assertEquals(expected == null ? "" : "a.kl:" + expected, check(Map.of("a.kl", source)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "record A | record A~ 2:1: 'A' is already declared",
        "record Map~ 1:1: 'Map' is already declared by the standard library",
        "record A { x: Int, x: Int }~ 1:20: the field 'x' is declared twice",
        "enum A { B, B }~ 1:13: the variant 'B' is declared twice",
        "const a = f() | fn f() -> Int { return 1 }~ 1:11: this value is not constant (a module and the predefined fields of an enum are not computed at run time)",
        "enum A: Int { B(1 + limit) } | const limit = 2~",
        "record A | fn f(self: A) {} | fn f(self: A) {}~ 3:1: 'A' already has a function 'f'",
        "record A | record B | fn f(self: A) {} | fn f(self: B) {}~",
        "fn f(self) {}~ 1:1: 'self' needs a type here (write 'self: Order')",
        "record A | impl Bidirectional<Int> for A { | fn before(self, position: Position) -> Position { return position } | }~",
    })
    void explainsMistakesInDeclarations(String source, String expected) {
        assertEquals(expected == null ? "" : "a.kl:" + expected, check(Map.of("a.kl", source.replace(" | ", "\n"))));
    }

    @Test
    void bringsTheRecordsOfAUnionAlong() {
        String shapes = "pub type Shape = Circle | Square\nrecord Circle { radius: Int }\nrecord Square { side: Int }\n";
        String use = """
            import shapes { Shape }

            fn size(shape: Shape) -> Int {
                return match shape {
                    Circle(radius) => radius * 2
                    square: Square => square.side
                }
            }
            """;
        assertEquals("", check(Map.of("shapes.kl", shapes, "main.kl", use)));
    }

    @Test
    void makesTheRootVisibleEverywhere() {
        assertEquals("", check(Map.of("a.kl", "pub record A", "b/c/d.kl", "import a { A }\nrecord D { a: A }")));
        assertEquals("a.kl:1:1: 'D' is not visible here ('pub' in 'b.c.d' reaches only the directory 'b/')",
            check(Map.of("a.kl", "import b.c.d { D }", "b/c/d.kl", "pub record D")));
    }
}
