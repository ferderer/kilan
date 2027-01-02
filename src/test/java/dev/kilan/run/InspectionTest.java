package dev.kilan.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the compiler tells programs about their types. */
class InspectionTest {

    private static final String DECLARATIONS = """
        import skl { Option, Ref, Resource, print }
        import skl.collections { Vector }
        import skl.inspection { EnumInfo, Field, RecordInfo, TypeInfo, UnionInfo }
        import money { Money }
        import points { Point as OtherPoint }
        record Point { x: Int, y: Int = 7 }
        record Empty
        record Wish { amount: Option<Int> = None }
        record Page<T> { items: Vector<T> }
        record File { path: String }
        impl Resource for File { fn cleanup(self) { } }
        enum Color { Red, Green }
        enum Code: Int { Fine(200), Missing(404) }
        record Info { status: Int, path: String, retry: Bool = true }
        enum Failure: Info { NotFound(404), Broken(500) }
        type Shape = Point | Empty
        type Turned = Empty | Point
        fn names<T: RecordInfo<F>, F: Named>() -> Vector<String> { return T.fields().iterator().map(f => f.name_of()).collect() }
        fn enumeration<T: EnumInfo<F>, F>(value: T) -> Int { return T.variants().size() }
        fn is_record<T: RecordInfo<F>, F>(value: T) -> Bool { return true }
        fn is_union<T: UnionInfo<M>, M>(value: T) -> Int { return T.members().size() }
        trait Named { fn name_of(self) -> String }
        impl<T, V> Named for Field<T, V> { fn name_of(self) -> String { return self.name() } }
        """;

    private static Program.Analysis analyse(String source) {
        return Program.analyse(Map.of("main.kl", DECLARATIONS + source.replace(" | ", "\n"), "points/points.kl", "pub record Point { z: Int }", "money/money.kl",
            "import skl.inspection { RecordInfo }\npub opaque record Money { cents: Int }\npub fn money(cents: Int) -> Money { return Money(cents) }\n"
                + "fn is_record<T: RecordInfo<F>, F>(value: T) -> Bool { return true }\nfn inside(value: Money) -> Bool { return is_record(value) }"));
    }

    private static String run(String statements) {
        Program.Analysis program = analyse("fn main() {\n" + statements + "\n}");
        assertEquals(List.of(), program.findings());
        FunctionDeclaration main = program.files().stream().filter(n -> n.file().name().equals("main.kl")).flatMap(n -> n.file().syntax().declarations().stream())
            .filter(d -> d instanceof FunctionDeclaration f && f.signature().name().equals("main")).map(d -> (FunctionDeclaration) d).findFirst().orElseThrow();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new Interpreter(program.types(), new PrintStream(output, true, StandardCharsets.UTF_8), List.of()).run(main);
        return output.toString(StandardCharsets.UTF_8).strip().replaceAll("\\R", "/");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "print(Point.type_name()) | print(Page<Shape>.type_name()) | print(Shape.type_name()) | print(Turned.type_name())~ Point/Page<Empty | Point>/Empty | Point/Empty | Point",
        "for name in names<Point, Field<Point, Int>>() { print(name) }~ x/y",
        "print(\"{Empty.fields().size()} {Color.fields().size()} {Code.fields()} {Failure.fields().size()}\")~ 0 0 [value] 3",
        "print(\"{Color.variants()} {Missing.variant().name()} {enumeration(Red)}\")~ [Red, Green] Missing 2",
        "for v in Code.variants() { print(\"{v.value()}\") }~ Some(Fine(200))/Some(Missing(404))",
        "for v in Failure.variants() { print(\"{v.value()}\") }~ None/None",
        "const shape: Shape = Point { x: 1 } | const p = Point { x: 1 } | print(\"{is_union(shape)} {is_record(p)} {is_record(Some(1))}\")~ 2 true true",
        "for m in Shape.members() { print(\"{m}\") }~ Empty/Point",
        "for f in Point.fields() { print(\"{f.name()} {f.default()}\") }~ x None/y Some(7)",
        "for f in Point.fields() { if f.name() == \"x\" { print(\"{Point.create([f.value(1)])}\") } }~ Point { x: 1, y: 7 }",
        "print(\"{Point.create(Point.fields().iterator().map(f => f.value(3)).collect())} {Empty.create([])}\")~ Point { x: 3, y: 3 } Empty",
        "print(\"{Red.variant().create([])}\")~ Red",
        "for f in Failure.free_fields() { print(\"{f.name()}\") } | print(\"{Code.free_fields().size()} {Color.free_fields().size()}\")~ path/retry/0 0",
        "for f in Code.fields() { print(\"{f.get(Missing)} {f.default()}\") }~ 404 None",
        "print(\"{Wish.fields().iterator().map(f => f.default()).collect<Vector<Option<Option<Int>>>>()}\")~ [Some(None)]",
    })
    void describesTypes(String statements, String expected) {
        assertEquals(expected, run(statements.replace(") | ", ")\n").replace("} | ", "}\n").replace(") } | ", ") }\n")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "print(\"{Point.create([])}\")~ no value for the field 'x' of 'Point'",
        "for f in Point.fields() { print(\"{Point.create([f.value(1), f.value(2)])}\") }~ two values for the field 'x' of 'Point'",
        "for f in Code.fields() { print(\"{Fine.variant().create([f.value(1)])}\") }~ the variant 'Fine' predefines the field 'value'",
    })
    void stopsAtIncompleteObjects(String statements, String message) {
        assertEquals(message, assertThrows(Defect.class, () -> run(statements.replace(" | ", "\n"))).getMessage());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f(m: Money) -> Bool { return is_record(m) }~ 'Money' does not implement 'RecordInfo' ('is_record' requires it)",
        "fn f(m: File) -> Bool { return is_record(m) }~ 'File' does not implement 'RecordInfo' ('is_record' requires it)",
        "fn f(m: Ref<Point>) -> Bool { return is_record<Ref<Point>, none>(m) }~ 'Ref<Point>' does not implement 'RecordInfo<none>' ('is_record' requires it)",
        "fn f(m: Color) -> Bool { return is_record(m) }~ 'Color' does not implement 'RecordInfo' ('is_record' requires it)",
        "fn f(m: Failure) -> Bool { return is_record(m) }~ 'Failure' does not implement 'RecordInfo' ('is_record' requires it)",
        "fn f() -> String { return Money.type_name() }~ ``",
        "fn f(m: Point|OtherPoint) -> Int { return is_union(m) }~ 'Point | Point' does not implement 'UnionInfo'"
            + " ('is_union' requires it; two members are called 'Point', so nobody could tell them apart by their names)",
        "fn f(m: Page<Point>|Page<Empty>) -> Int { return is_union(m) }~ ``",
        "fn f(m: Point|OtherPoint) -> Int { return match m { first: Point => first.x | OtherPoint(z) => z } }~ ``",
        "impl TypeInfo for Point { fn type_name() -> String { return \"\" } }~ 'TypeInfo' cannot be implemented (the compiler describes the types)",
        "fn variant(self: Color) -> Int { return 1 } | fn f() -> Int { return Red.variant() }~ ``",
        "trait Kind { fn variant(self) -> Int } | impl Kind for Color { fn variant(self) -> Int { return 1 } } | fn f() -> Int { return Red.variant() }~ ``",
    })
    void hidesWhatIsNotOpen(String source, String message) {
        assertEquals(message, analyse(source).findings().stream().map(f -> f.toString().replaceFirst("^[a-z/]+\\.kl:\\d+:\\d+: ", "")).collect(Collectors.joining("; ")));
    }
}
