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
        return Program.check(sources, false).stream().map(Object::toString).collect(Collectors.joining("\n"));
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
        assertEquals(List.of(), Program.check(example()));
    }

    @Test
    void acceptsTheStandardLibrary() {
        assertEquals(List.of(), Program.check(Map.of()));
        assertEquals("skl/a.kl:1:1: the directory 'skl/' belongs to the standard library", check(Map.of("skl/a.kl", "record A")));
    }

    @Test
    void reservesOwnTextsForOpaqueRecords() {
        String impl = "import skl { ToText }\nimpl ToText for Mail { fn to_text(self) -> String { return self.text } }\n";
        assertEquals("", check(Map.of("a.kl", impl + "pub opaque record Mail { text: String }")));
        assertEquals("a.kl:2:1: only an opaque record can define its own text (all other types show their content)",
            check(Map.of("a.kl", impl + "record Mail { text: String }")));
    }

    /** Only keys that are known without running the program can be compared. */
    @Test
    void reportsRepeatedKeys() {
        String head = "import skl.collections { Map }\nenum Day { Monday, Friday }\nfn f() -> Int { return 1 }\n";
        assertEquals("a.kl:4:37: the key \"a\" occurs twice\na.kl:5:34: the key -1 occurs twice\na.kl:6:38: the key 'Monday' occurs twice",
            check(Map.of("a.kl", head + "const a: Map<String, Int> = [\"a\": 1,\"a\": 2]\nconst b: Map<Int, Int> = [-1: 1, -1: 2]\nconst c: Map<Day, Int> = [Monday: 1, Monday: 2, Friday: 3]")));
        assertEquals("", check(Map.of("a.kl", head + "fn g() { const a: Map<Int, Int> = [f(): 1, f(): 2, 1: 3, 2: 3] }")));
    }

    @Test
    void reservesOnlyTheBuiltInTypes() {
        assertEquals("", check(Map.of("a.kl", "record Vector\nrecord Entry\nenum Option { Some, None }")));
        assertEquals("a.kl:1:1: 'Int' is built in and cannot be declared again", check(Map.of("a.kl", "record Int")));
        assertEquals("a.kl:1:17: unknown type 'Vector' (add 'import skl.collections { Vector }')\n"
            + "a.kl:2:11: unknown variant or record 'None' (add 'import skl { Option }')",
            check(Map.of("a.kl", "record A { all: Vector<Int> }\nconst b = None")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "claims/a.kl~ import policy.common { PolicyDraft }~ 1:24: 'PolicyDraft' is not visible here (it is visible only in 'policy/')",
        "claims/a.kl~ import policy.creation { create_policy }~ 1:26: 'create_policy' is not visible here (it is visible only in 'policy/')",
        "claims/a.kl~ import policy { PolicyService }~ 1:17: 'PolicyService' is not visible outside of 'policy/service.kl' (mark it 'pub' there)",
        "claims/a.kl~ import policy { policies }~ 1:17: 'policies' is a 'provide' function (only the compiler calls it; require its type with 'using')",
        "claims/a.kl~ import policy.service { Policies }~ 1:1: there is no module 'policy.service' ('policy/service.kl' is a file; import its directory 'policy')",
        "claims/a.kl~ import main { run }~ 1:1: there is no module 'main' ('main.kl' is in the root directory, which cannot be imported)",
        "claims/a.kl~ import claims { Claims }~ 1:1: a module cannot import itself (files of the same directory see each other's 'pub' declarations)",
        "claims/a.kl~ import common { NotFound }~ 1:17: 'common' does not declare 'NotFound' (it is a variant; import 'HttpStatus')",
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

    /** Packages of others can use the same name. Only then, an import can give one of them another one. */
    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "import a { Paid, open } | import b { Paid as OtherPaid, open as open_other }~ ``",
        "import a { Paid as FirstPaid } | import b { Paid as OtherPaid }~ ``",
        "import b { Paid as OtherPaid } | record Paid~ ``",
        "import b { Kind as OtherKind } | enum Kind { Small } | const a = OtherKind.Small~ ``",
        "import b { Kind as OtherKind } | enum Kind { Large } | const a: OtherKind = Small~ ``",
        "import a { Paid } | import b { Paid }~ 2:12: 'Paid' is already declared or imported (give one of them another name, as in 'Paid as OtherPaid')",
        "import a { open } | import b { open }~ 2:12: 'open' is already declared or imported (give one of them another name, as in 'open as other_open')",
        "import b { Paid as OtherPaid }~ 1:12: the name 'Paid' is free here, so it needs no other one (write 'Paid')",
        "import a { Paid } | import b { Paid as Paid }~ 2:12: 'Paid' is already declared or imported (give one of them another name, as in 'Paid as OtherPaid')",
        "import a { Paid } | import b { Paid as Other } | record Other~ 2:12: 'Other' is already declared or imported (choose another name)",
        "import a { Paid } | import b { Paid as Int }~ 2:12: 'Int' is built in and cannot be another name for 'Paid'",
        "import a { Paid } | import b { Paid as other }~ 2:20: expected a type or variant name, found 'other' (it starts with an uppercase letter)",
        "import a { Nothing as Other }~ 1:12: 'a' does not declare 'Nothing'",
        "import a { Paid, Paid }~ 1:18: 'Paid' is already declared or imported",
    })
    void givesImportsAnotherName(String source, String expected) {
        assertEquals(expected.isEmpty() ? "" : "main.kl:" + expected, check(Map.of("main.kl", source.replace(" | ", "\n"),
            "a/a.kl", "pub record Paid { amount: Int }\npub fn open() -> Int { return 1 }",
            "b/b.kl", "pub record Paid { note: String }\npub enum Kind { Small }\npub fn open() -> Int { return 2 }")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "a = 2~ 6:5: 'a' cannot be changed (declare it with 'var')",
        "p.x = 2~",
        "p.all[missing] = 2~ 6:11: unknown name 'missing'",
        "missing[0] = 2~ 6:5: unknown name 'missing'",
        "b = 2~",
        "limit = 2~ 6:5: 'limit' cannot be changed (only variables declared with 'var' can)",
        "const a = 2~ 6:5: 'a' is already declared here (choose another name)",
        "each(x => { b = x })~ 6:17: a lambda cannot change 'b' (it works with a copy; return the new value instead)",
        "c = 2~ 6:5: unknown variable 'c'",
        "print(self)~ 6:11: this function has no 'self'",
        "area(p)~ 6:5: 'area' is a function with 'self' (call it as 'value.area(...)')",
        "p.area()~",
        "fallback()~ 6:5: 'fallback' is a 'provide' function (only the compiler calls it; require its type with 'using')",
        "service()~ 6:5: 'service' is a 'provide' function (only the compiler calls it; require its type with 'using')",
        "const d = Ok~ 6:15: 'Ok' is ambiguous (write 'Result.Ok' or 'Status.Ok')",
        "const d = Status.Ok~",
        "const d = Status.Bad~ 6:15: 'Status' has no 'Bad'",
        "const d: Failed = Failed~ 6:14: 'Failed' is a variant, not a type (the type is 'Status')",
        "match p { t: T => print(t) }~ 6:18: a pattern cannot test for the type parameter 'T'",
        "for i in 0..3 { print(i) }~ ",
        "print(i)~ 6:11: unknown name 'i'",
        "match o { Some(v) => print(v) }~ 6:11: unknown name 'o'",
        "const d: Self = p~ 6:14: 'Self' exists only in a trait or impl",
    })
    void explainsMistakesInFunctions(String statement, String expected) {
        String source = """
            import skl { Option, Result, print }
            fn test<T>(p: Point) {
                const a = 1
                var b = 1
                const _unused = [a, b, limit]
                %s
            }
            fn each(f: fn(Int)) { f(1) }
            fn area(self: Point) -> Int { return self.x }
            provide fn service() -> Point { return Point(1) }
            default provide fn fallback() -> Point { return Point(1) }
            record Point { x: Int }
            enum Status { Ok, Failed }
            const limit = 1
            """.formatted(statement);
        assertEquals(expected == null ? "" : "a.kl:" + expected, check(Map.of("a.kl", source)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "record A | record A~ 2:1: 'A' is already declared",
        "record Map~",
        "record A { x: Int, x: Int }~ 1:20: the field 'x' is declared twice",
        "enum A { B, B }~ 1:13: the variant 'B' is declared twice",
        "const a = f() | fn f() -> Int { return 1 }~ 1:11: this value is not constant (a module and the predefined fields of an enum are not computed at run time)",
        "enum A: Int { B(1 + limit) } | const limit = 2~",
        "record A | fn f(self: A) {} | fn f(self: A) {}~ 3:1: 'A' already has a function 'f'",
        "record A | record B | fn f(self: A) {} | fn f(self: B) {}~",
        "fn f(self) {}~ 1:1: 'self' needs a type here (write 'self: Order')",
        "import skl.iteration { Bidirectional } | record A | impl Bidirectional<Int> for A { | fn before(self, position: Position) -> Position { return position } | }~",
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
        "public = false~ a/k.kl:1:14: 'C' is not visible here (it is visible only in 'x/')",
        "``~ a/k.kl:1:14: 'C' is not visible here (it is visible only in 'x/')",
        "public = true | pubic = true~ x/y/module.toml:2:1: unknown setting 'pubic'",
        "public = true | public = true~ x/y/module.toml:2:1: 'public' is set twice",
    })
    void opensAModule(String settings, String expected) {
        assertEquals(expected == null ? "" : expected, check(Map.of(
            "x/y/c.kl", "pub record C", "x/y/module.toml", settings.replace(" | ", "\n"), "a/k.kl", "import x.y { C }")));
    }

    @Test
    void opensOnlyTheDirectoryItself() {
        assertEquals("a/k.kl:1:16: 'D' is not visible here (it is visible only in 'x/y/')", check(Map.of(
            "x/y/c.kl", "pub record C", "x/y/module.toml", "public = true", "x/y/z/d.kl", "pub record D", "a/k.kl", "import x.y.z { D }")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "pub record A { b: B }~ x/y/a.kl:3:19: 'B' is less visible than 'A' ('A' is visible in 'x/', 'B' only in the file 'x/y/a.kl')",
        "pub record A { d: Vector<D> }~ x/y/a.kl:3:26: 'D' is less visible than 'A' ('A' is visible in 'x/', 'D' only in 'x/y/')",
        "pub record A { c: C }~",
        "record A { b: B, d: D }~",
        "pub type A = B|C~ x/y/a.kl:3:14: 'B' is less visible than 'A' ('A' is visible in 'x/', 'B' only in the file 'x/y/a.kl')",
        "pub fn a(c: C) raises E {}~ x/y/a.kl:3:23: 'E' is less visible than 'a' ('a' is visible in 'x/', 'E' only in the file 'x/y/a.kl')",
        "pub fn a() { const _b: B = B(1) }~",
        "pub trait A { | fn a(self) -> B | }~ x/y/a.kl:4:15: 'B' is less visible than 'A' ('A' is visible in 'x/', 'B' only in the file 'x/y/a.kl')",
        "provide fn a() -> B { return B(1) }~",
        "pub fn a() using (b: all B) {}~ x/y/a.kl:3:26: 'B' is less visible than 'a' ('a' is visible in 'x/', 'B' only in the file 'x/y/a.kl')",
    })
    void requiresVisibleTypesInVisibleDeclarations(String declaration, String expected) {
        String source = "import x.y.z { D }\nimport skl.collections { Vector }\n" + declaration.replace(" | ", "\n") + "\nrecord B { value: Int }\nenum E { F }";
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
            policy/inner/b.kl:1:1: the package 'dev.shop.policy' cannot import 'common' ('common' belongs to no package)
            policy/p.kl:1:1: the package 'dev.shop.policy' cannot import 'common' ('common' belongs to no package)
            policy/p.kl:2:24: 'Money' is less visible than 'Policy' ('Policy' is visible everywhere, 'Money' only in the whole application)""",
            check(Map.of("common/m.kl", "pub record Money", "policy/module.toml", settings,
                "policy/p.kl", "import common { Money }\npub record Policy { m: Money }",
                "policy/inner/b.kl", "import common { Money }\nrecord B { m: Money }")));
    }

    @Test
    void acceptsCircularImports() {
        assertEquals("", check(Map.of(
            "customer/a.kl", "import order { OrderId, is_open }\npub record CustomerId { value: Int }\n"
                + "pub record Customer { id: CustomerId, last: OrderId }\npub fn is_busy(c: Customer) -> Bool { return is_open(c.last) }",
            "order/b.kl", "import customer { CustomerId }\npub record OrderId { value: Int }\n"
                + "pub record Order { id: OrderId, customer: CustomerId }\npub fn is_open(id: OrderId) -> Bool { return id.value > 0 }")));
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
        assertEquals("audit/log.kl:1:23: 'Policies' is not visible here (it is visible only in 'sales/')", check(sources));
    }

    @Test
    void exportsModulesOfAPackage() {
        String settings = "[package]\nname = \"dev.shop.lib\"\nversion = \"1.0.0\"\nexport = [\n    \"lists\", # comment\n    \"text.format\",\n]\n";
        Map<String, String> sources = new TreeMap<>(Map.of(
            "lib/module.toml", settings, "lib/lists/a.kl", "import lib.shared.tools { Tool }\npub record List\nrecord B { tool: Tool }",
            "lib/lists/internal/b.kl", "pub record Node", "lib/text/format/c.kl", "pub record Format",
            "lib/shared/tools/d.kl", "pub record Tool", "lib/shared/tools/module.toml", "public = true",
            "app/a.kl", "import lib.lists { List }\nimport lib.text.format { Format }\nrecord A { list: List, format: Format }"));
        assertEquals("", check(sources));
        sources.put("app/a.kl", "import lib.shared.tools { Tool }\nimport lib.lists.internal { Node }");
        assertEquals("app/a.kl:1:27: 'Tool' is not visible here (it is visible only in the package 'dev.shop.lib')\n"
            + "app/a.kl:2:29: 'Node' is not visible here (it is visible only in 'lib/lists/')", check(sources));
        sources.put("lib/lists/a.kl", "import lib.shared.tools { Tool }\npub record List { tool: Tool }");
        sources.remove("app/a.kl");
        assertEquals("lib/lists/a.kl:2:25: 'Tool' is less visible than 'List' ('List' is visible everywhere, 'Tool' only in the package 'dev.shop.lib')",
            check(sources));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "[\"a\"]~",
        "[]~",
        "[\"b\"]~ the package has no module 'b'",
        "[\"a\", \"a\"]~ 'a' is exported twice",
        "[\"a.Name\"]~ 'a.Name' is not the name of a module (only whole modules can be exported)",
        "\"a\"~ 'export' is a list such as [\"collections\", \"iteration\"]",
        "[\"p\"]~ the package has no module 'p' (it belongs to the package 'dev.p')",
    })
    void checksExports(String list, String expected) {
        assertEquals(expected == null ? "" : "module.toml:4:1: " + expected, check(Map.of(
            "module.toml", "[package]\nname = \"dev.shop\"\nversion = \"1.0\"\nexport = " + list, "a/a.kl", "record A",
            "p/p.kl", "record P", "p/module.toml", "[package]\nname = \"dev.p\"\nversion = \"1.0\"")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "const a = Email(\"x\")~ 2:11: 'Email' is opaque (only its module 'mail' can create it or see its fields)",
        "const a = Email { text: \"x\" }~ 2:11: 'Email' is opaque (only its module 'mail' can create it or see its fields)",
        "fn f(e: Email) { match e { Email(text) => print(text) } }~ 2:28: 'Email' is opaque (only its module 'mail' can create it or see its fields)",
        "fn f(e: Email | Int) { match e { Email => print(\"a\") } }~",
        "pub record Customer { email: Email }~",
        "const a = parse~",
    })
    void protectsOpaqueRecords(String declaration, String expected) {
        assertEquals(expected == null ? "" : "a.kl:" + expected.replace("2:", "3:"), check(Map.of(
            "mail/email.kl", "import mail.raw { Raw }\npub opaque record Email { text: String, raw: Raw = Raw(1) }\npub fn parse() -> Email { return Email { text: \"x\" } }",
            "mail/other.kl", "fn same(email: Email) -> Email { return Email { text: email.text } }",
            "mail/raw/raw.kl", "pub record Raw { value: Int }",
            "a.kl", "import mail { Email, parse }\nimport skl { print }\n" + declaration)));
    }

    @Test
    void allowsForeignFunctionsOnlyWhereDeclared() {
        String source = "pub foreign fn now() -> Int";
        String settings = "[package]\nname = \"dev.clock\"\nversion = \"1.0\"";
        assertEquals("a.kl:1:5: foreign functions are not allowed here (set 'foreign = true' in the module.toml of the root directory)",
            check(Map.of("a.kl", source)));
        assertEquals("", check(Map.of("a.kl", source, "module.toml", "foreign = true")));
        assertEquals("clock/a.kl:1:5: foreign functions are not allowed here (set 'foreign = true' in the module.toml of the package)",
            check(Map.of("clock/a.kl", source, "clock/module.toml", settings, "module.toml", "foreign = true")));
        assertEquals("", check(Map.of("clock/a.kl", source, "clock/module.toml", "foreign = true\n" + settings)));
        assertEquals("b/module.toml:1:1: 'foreign' belongs to a package or the root directory",
            check(Map.of("b/b.kl", "record B", "b/module.toml", "foreign = true")));
        assertEquals("a.kl:1:23: a foreign function has no body", check(Map.of("a.kl", "foreign fn a() -> Int { return 1 }", "module.toml", "foreign = true")));
        assertEquals("a.kl:1:1: only a 'pub' record can be opaque (without 'pub' it is visible only in this file anyway)",
            check(Map.of("a.kl", "opaque record A")));
    }

    @Test
    void knowsTheNamesOfWith() {
        String source = "import skl { print }\npub trait Writer {}\nfn f(w: Writer) {\n    with (a = w, b: Writer) {\n        print(\"{a}{b}\")\n    }\n";
        assertEquals("", check(Map.of("a.kl", source + "}")));
        assertEquals("a.kl:7:11: unknown name 'b'", check(Map.of("a.kl", source + "    print(b)\n}")));
        assertEquals("a.kl:1:21: unknown type 'Missing'", check(Map.of("a.kl", "fn fff() { with (a: Missing) {} }")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f(var self: A, i: Int) -> var Int { return self.all[i] }~",
        "fn f(var self: A) -> var Int { return self.first().rest[0] }~",
        "fn f(var self: A) { self = A([]) }~",
        "fn f(self: A) { self = A([]) }~ 3:17: 'self' cannot be changed (write 'var self' in the signature)",
        "fn f(self: A) -> var Int { return self.all[0] }~ 3:1: only a function with 'var self' can return a place (without 'var' after '->' the result is a value)",
        "fn f(var self: A) -> var Int { return 1 }~ 3:32: the result must be a place that starts at 'self' (such as 'return self.items[position]')",
        "fn f(var self: A, b: B) -> var Int { return b.all[0] }~ 3:38: the result must be a place that starts at 'self' (such as 'return self.items[position]')",
        "impl Value for A {}~ 3:1: 'Value' cannot be implemented (every type without 'Ref' and without a resource satisfies it)",
        "impl Equatable for A { | fn equals(self, other: Self) -> Bool { return true } | }~ 3:1: only an opaque record can define its own '==' (all other types are compared by their content)",
        "impl Equatable for B { | fn equals(self, other: Self) -> Bool { return true } | }~",
        "impl Hashable for A { | fn hash(self) -> HashCode { return hash_of(1) } | }~ 3:1: only an opaque record can define its own hash code (all other types are compared by their content)",
        "impl Hashable for B { | fn hash(self) -> HashCode { return hash_of(1) } | }~",
        "impl Resource for A { | fn cleanup(self) {} | }~",
        "fn f(a: Ref<A>) { a.all[0] = snapshot(a).all[1] }~",
        "const a = Ref(1)~ 3:11: this value is not constant (a module and the predefined fields of an enum are not computed at run time)",
        "record C { a: Ref<Int> = Ref(1) }~ 3:26: this value is not constant (a module and the predefined fields of an enum are not computed at run time)",
    })
    void checksChanges(String declaration, String expected) {
        assertEquals(expected == null ? "" : "a.kl:" + expected, check(Map.of("a.kl",
            "import skl { Equatable, Ref, Resource, Value, snapshot }\nimport skl.collections { HashCode, Hashable, hash_of }\n" + declaration.replace(" | ", "\n")
                + "\nrecord A { all: B }\npub opaque record B { all: Int }")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "swap(var a, var b)~",
        "swap(var a.x, var a.y)~",
        "swap(var a[0].x, var a[1].y)~",
        "swap(var a, b)~",
        "swap(var a, var a)~ 3:40: this call changes the same place twice (pass different variables or fields)",
        "swap(var a, var a.x)~ 3:40: this call changes the same place twice (pass different variables or fields)",
        "swap(var a[0], var a[1])~ 3:43: this call changes the same place twice (pass different variables or fields)",
        "swap(var a.first(), var a.x)~ 3:48: this call changes the same place twice (pass different variables or fields)",
        "swap(var a, var c)~ 3:40: unknown name 'c'",
    })
    void checksChangedArguments(String call, String expected) {
        assertEquals(expected == null ? "" : "a.kl:" + expected, check(Map.of("a.kl",
            "import skl.algorithms { swap }\nrecord A\nfn f(var a: A, b: A) { " + call + " }")));
    }

    @Test
    void keepsFunctionsWithSelfInTheModuleOfTheirType() {
        Map<String, String> sources = new TreeMap<>(Map.of("shop/a.kl", "pub record A", "shop/b.kl", "fn f(self: A) {}"));
        assertEquals("", check(sources));
        sources.put("b.kl", "import shop { A }\nfn f(self: A) {}\nfn g(self: Int) {}\nfn h<T>(self: T) {}");
        assertEquals("b.kl:2:1: 'f' must be in the module 'shop' of 'A' (write a function without 'self')\n"
            + "b.kl:3:1: 'g' cannot be added to the built-in type 'Int' (write a function without 'self')\n"
            + "b.kl:4:1: 'self' cannot be of the type parameter 'T' (write a function without 'self')", check(sources));
    }
}
