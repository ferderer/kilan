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
            for (Path file : files.filter(f -> f.toString().endsWith(".kl") || f.endsWith("module.toml")).toList()) {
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
        "claims/a.kl~ import policy.common { PolicyDraft }~ 1:1: 'PolicyDraft' is not visible here (it is visible only in 'policy/')",
        "claims/a.kl~ import policy.creation { create_policy }~ 1:1: 'create_policy' is not visible here (it is visible only in 'policy/')",
        "claims/a.kl~ import policy { PolicyService }~ 1:1: 'PolicyService' is not visible outside of 'policy/service.kl' (mark it 'pub' there)",
        "claims/a.kl~ import policy { policies }~ 1:1: 'policies' is a 'provide' function (only the compiler calls it; require its type with 'using')",
        "claims/a.kl~ import policy.service { Policies }~ 1:1: there is no module 'policy.service' ('policy/service.kl' is a file; import its directory 'policy')",
        "claims/a.kl~ import main { run }~ 1:1: there is no module 'main' ('main.kl' is in the root directory, which cannot be imported)",
        "claims/a.kl~ import claims { Claims }~ 1:1: a module cannot import itself (files of the same directory see each other's 'pub' declarations)",
        "claims/a.kl~ import common { NotFound }~ 1:1: 'common' does not declare 'NotFound' (it is a variant; import 'HttpStatus')",
        "claims/a.kl~ record A { price: Money }~ 1:19: unknown type 'Money' (add 'import common { Money }')",
        "claims/a.kl~ record A { draft: PolicyDraft }~ 1:19: unknown type 'PolicyDraft' (it exists in 'policy.common' but is not visible here)",
        "claims/a.kl~ record A { service: ClaimService }~ 1:21: unknown type 'ClaimService' (mark it 'pub' in 'claims/service.kl')",
        "claims/a.kl~ record A { claims: Claims }~",
        "claims/a.kl~ record Claims~ 1:1: 'Claims' is already declared in 'claims/service.kl'",
        "claims/a.kl~ record ClaimService~",
        "policy/a.kl~ const a = Draft~ 1:11: unknown variant or record 'Draft' (add 'import policy.common { PolicyStatus }')",
    })
    void explainsWhatIsNotVisible(String file, String source, String expected) throws IOException {
        Map<String, String> sources = example();
        sources.put(file, source);
        assertEquals(expected == null ? "" : file + ":" + expected, check(sources));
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
        String shapes = "pub type Shape = Circle | Square\npub record Circle { radius: Int }\npub record Square { side: Int }\n";
        String use = """
            import shapes { Shape }

            fn size(shape: Shape) -> Int {
                return match shape {
                    Circle(radius) => radius * 2
                    square: Square => square.side
                }
            }
            """;
        assertEquals("", check(Map.of("shapes/shapes.kl", shapes, "main.kl", use)));
    }

    @Test
    void sharesExportedNamesWithinADirectory() {
        assertEquals("", check(Map.of("a.kl", "pub record A\nfn f(self: A) {}", "b.kl", "record B { a: A }\nfn g(self: A) {}")));
        assertEquals("a.kl:2:1: 'A' already has a function 'f' (see 'b.kl')\nb.kl:1:1: 'A' already has a function 'f' (see 'a.kl')",
            check(Map.of("a.kl", "pub record A\nfn f(self: A) {}", "b.kl", "fn f(self: A) {}")));
        assertEquals("", check(Map.of("a.kl", "record A\nfn f(self: A) {}", "b.kl", "record A\nfn f(self: A) {}")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "public = true~",
        "# shared with everyone | public = true # really~",
        "public = false~ a/k.kl:1:1: 'C' is not visible here (it is visible only in 'x/')",
        "``~ a/k.kl:1:1: 'C' is not visible here (it is visible only in 'x/')",
        "public = true | pubic = true~ x/y/module.toml:2:1: unknown setting 'pubic'",
        "public = true | public = true~ x/y/module.toml:2:1: 'public' is set twice",
    })
    void opensAModule(String settings, String expected) {
        assertEquals(expected == null ? "" : expected, check(Map.of(
            "x/y/c.kl", "pub record C", "x/y/module.toml", settings.replace(" | ", "\n"), "a/k.kl", "import x.y { C }")));
    }

    @Test
    void opensOnlyTheDirectoryItself() {
        assertEquals("a/k.kl:1:1: 'D' is not visible here (it is visible only in 'x/y/')", check(Map.of(
            "x/y/c.kl", "pub record C", "x/y/module.toml", "public = true", "x/y/z/d.kl", "pub record D", "a/k.kl", "import x.y.z { D }")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "pub record A { b: B }~ x/y/a.kl:2:19: 'B' is less visible than 'A' ('A' is visible in 'x/', 'B' only in the file 'x/y/a.kl')",
        "pub record A { d: Vector<D> }~ x/y/a.kl:2:26: 'D' is less visible than 'A' ('A' is visible in 'x/', 'D' only in 'x/y/')",
        "pub record A { c: C }~",
        "record A { b: B, d: D }~",
        "pub type A = B|None~ x/y/a.kl:2:14: 'B' is less visible than 'A' ('A' is visible in 'x/', 'B' only in the file 'x/y/a.kl')",
        "pub fn a(c: C) raises E {}~ x/y/a.kl:2:23: 'E' is less visible than 'a' ('a' is visible in 'x/', 'E' only in the file 'x/y/a.kl')",
        "pub fn a() { const _b: B = B(1) }~",
        "pub trait A { | fn a(self) -> B | }~ x/y/a.kl:3:15: 'B' is less visible than 'A' ('A' is visible in 'x/', 'B' only in the file 'x/y/a.kl')",
        "provide fn a() -> B { return B(1) }~",
    })
    void requiresVisibleTypesInVisibleDeclarations(String declaration, String expected) {
        String source = "import x.y.z { D }\n" + declaration.replace(" | ", "\n") + "\nrecord B { value: Int }\nenum E { F }";
        assertEquals(expected == null ? "" : expected, check(Map.of(
            "x/y/a.kl", source, "x/y/c.kl", "pub record C", "x/y/z/d.kl", "pub record D")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "[package] | name = \"dev.shop.policy\" | version = \"1.0.0\" | [dependencies] | \"dev.shop.money\" = \"2.0\"~",
        "[package] | name = \"dev.shop.policy\" | version = \"1.0.0\"~ policy/a.kl:1:1: the package 'dev.shop.policy' cannot import 'money' (add 'dev.shop.money' to its dependencies)",
        "[package] | name = \"dev.shop.policy\"~ policy/module.toml:1:1: a package needs a version",
        "public = true | [package] | name = \"dev.shop.policy\" | version = \"1.0.0\"~ policy/module.toml:2:1: a package is always public (remove 'public')",
        "[dependencies] | \"dev.shop.money\" = \"2.0\"~ policy/module.toml:1:1: only packages and the root directory have dependencies",
        "[package] | name = policy | version = \"1.0.0\"~ policy/module.toml:2:1: a package needs a name such as \"dev.example.policy\"",
        "[package] | name = \"dev.shop.policy\" | version = \"new\"~ policy/module.toml:3:1: expected a version such as \"1.2.0\"",
        "[packet]~ policy/module.toml:1:1: unknown table 'packet'",
        "public true~ policy/module.toml:1:1: expected a table such as '[package]' or a setting such as 'public = true'",
    })
    void readsPackages(String settings, String expected) {
        Map<String, String> sources = Map.of(
            "money/money.kl", "pub record Money",
            "money/module.toml", "[package]\nname = \"dev.shop.money\"\nversion = \"2.0.1\"",
            "policy/a.kl", "import money { Money }\nimport policy.inner { Inner }\npub record Policy { price: Money }\nrecord Hidden { inner: Inner }",
            "policy/inner/b.kl", "pub record Inner",
            "policy/module.toml", settings.replace(" | ", "\n"));
        String found = check(sources);
        assertEquals(expected == null ? "" : expected, found.lines().filter(l -> expected == null || !expected.contains("module.toml") || l.contains("module.toml"))
            .collect(Collectors.joining("\n")));
    }

    @Test
    void keepsPackagesSelfContained() {
        String settings = "[package]\nname = \"dev.shop.policy\"\nversion = \"1.0.0\"";
        assertEquals("""
            policy/inner/b.kl:1:1: the package 'dev.shop.policy' cannot import 'common' ('common' is not a package)
            policy/p.kl:1:1: the package 'dev.shop.policy' cannot import 'common' ('common' is not a package)
            policy/p.kl:2:24: 'Money' is less visible than 'Policy' ('Policy' is visible everywhere, 'Money' only in the whole application)""",
            check(Map.of("common/m.kl", "pub record Money", "policy/module.toml", settings,
                "policy/p.kl", "import common { Money }\npub record Policy { m: Money }",
                "policy/inner/b.kl", "import common { Money }\nrecord B { m: Money }")));
    }

    @Test
    void separatesTheReachOfEventsAndServices() {
        Map<String, String> sources = new TreeMap<>(Map.of(
            "sales/policy/service.kl", "pub trait Policies {}",
            "sales/policy/events/events.kl", "pub record PolicyCreated { id: Int }",
            "sales/policy/events/module.toml", "public = true",
            "sales/policy/creation/creation.kl", "import sales.policy.events { PolicyCreated }\npub fn create() -> PolicyCreated { return PolicyCreated(1) }",
            "audit/log.kl", "import sales.policy.events { PolicyCreated }\nrecord LogEntry { event: PolicyCreated }"));
        assertEquals("", check(sources));
        sources.put("audit/log.kl", "import sales.policy { Policies }");
        assertEquals("audit/log.kl:1:1: 'Policies' is not visible here (it is visible only in 'sales/')", check(sources));
    }
}
