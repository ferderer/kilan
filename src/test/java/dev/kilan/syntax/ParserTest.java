package dev.kilan.syntax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kilan.syntax.Ast.*;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ParserTest {

    private static String errors(String source) {
        return Parser.parse(source).diagnostics().stream().map(Diagnostic::toString).collect(Collectors.joining("\n"));
    }

    private static Declaration declaration(String source) {
        assertEquals("", errors(source));
        return Parser.parse(source).file().declarations().getFirst();
    }

    private static List<Statement> statements(String source) {
        return ((FunctionDeclaration) declaration("fn test() {\n" + source + "\n}")).body().orElseThrow().statements();
    }

    private static Expression expression(String source) {
        return ((Binding) statements("const x = " + source).getFirst()).value();
    }

    /** Shows the grouping of an expression. */
    private static String show(Expression expression) {
        return switch (expression) {
            case IntegerLiteral e -> "" + e.value();
            case Name e -> e.name();
            case TypeName e -> e.name();
            case Changed e -> "var " + show(e.place());
            case Index e -> show(e.target()) + "[" + show(e.index()) + "]";
            case Member e -> show(e.target()) + "." + e.name();
            case Unary e -> "(" + e.operator() + show(e.operand()) + ")";
            case Binary e -> "(" + show(e.left()) + " " + e.operator() + " " + show(e.right()) + ")";
            case Choice e -> "(" + show(e.condition()) + " ? " + show(e.then()) + " : " + show(e.otherwise()) + ")";
            case Call e -> show(e.target()) + (e.typeArguments().isEmpty() ? "" : "<" + e.typeArguments().size() + ">")
                + e.arguments().stream().map(ParserTest::show).collect(Collectors.joining(", ", "(", ")"));
            default -> expression.getClass().getSimpleName();
        };
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "a + b * c;             (a + (b * c))",
        "a - b - c;             ((a - b) - c)",
        "a || b && c == d;      (a || (b && (c == d)))",
        "0..n + 1;              (0 .. (n + 1))",
        "-a.b * !c;             ((-a.b) * (!c))",
        "(a < b) == (c < d);    ((a < b) == (c < d))",
        "a < b ? c : d + 1;     ((a < b) ? c : (d + 1))",
        "a ? (b ? c : d) : e;   (a ? (b ? c : d) : e)",
        "read<Customer>(a).b;   read<1>(a).b",
        "a < B && c > (d);      ((a < B) && (c > d))",
        "f(x => x, (a, b) => a); 'f(Lambda, Lambda)'",
    })
    void groupsExpressions(String source, String expected) {
        assertEquals(expected, show(expression(source)));
    }

    @Test
    void omitsTheTypeOfNestedRecordLiterals() {
        var order = assertInstanceOf(RecordLiteral.class, expression("Order { customer: { id: 7 }, lines: [{ product: \"A\" }] }"));
        assertEquals("Order", order.type().orElseThrow().name());
        assertEquals(Optional.empty(), assertInstanceOf(RecordLiteral.class, order.fields().get(0).value()).type());
        var lines = assertInstanceOf(ListLiteral.class, order.fields().get(1).value());
        assertInstanceOf(RecordLiteral.class, lines.items().getFirst().value());
    }

    @Test
    void startsTheBlockAfterATypeNameInAHead() {
        var simple = assertInstanceOf(If.class, statements("if status == Draft { f() }").getFirst());
        assertEquals("(status == Draft)", show(simple.condition()));
        assertEquals(1, simple.then().statements().size());
        var literal = assertInstanceOf(If.class, statements("if point == (Point { x: 1 }) { f() }").getFirst());
        assertInstanceOf(RecordLiteral.class, ((Binary) literal.condition()).right());
    }

    @Test
    void turnsTheShortCatchIntoOneArm() {
        var caught = assertInstanceOf(Catch.class, expression("parse(read(path)) catch error => raise convert(error)"));
        assertEquals("parse(read(path))", show(caught.expression()));
        assertInstanceOf(VariablePattern.class, caught.arms().getFirst().pattern());
        assertInstanceOf(Raise.class, caught.arms().getFirst().body());
    }

    @Test
    void readsErrorsOfFunctionsAndCallbacks() {
        var function = (FunctionDeclaration) declaration("""
            pub fn load<T, E>(read: fn() -> T raises DatabaseError | E, fallback: fn() -> T) -> T
                raises LoadError | E {
                return read()
            }
            """);
        Signature signature = function.signature();
        assertEquals(2, assertInstanceOf(UnionType.class, signature.raises().orElseThrow()).members().size());
        var read = (FunctionType) signature.parameters().get(0).type().orElseThrow();
        assertEquals("T", ((NamedType) read.result().orElseThrow()).name());
        assertEquals(2, assertInstanceOf(UnionType.class, read.raises().orElseThrow()).members().size());
        assertEquals(Optional.empty(), ((FunctionType) signature.parameters().get(1).type().orElseThrow()).raises());
    }

    @Test
    void readsUnionsWhereverATypeStands() {
        var function = (FunctionDeclaration) declaration("fn f(value: Int | String) -> Result<Int, IoError | ParseError> { }");
        assertInstanceOf(UnionType.class, function.signature().parameters().getFirst().type().orElseThrow());
        assertInstanceOf(UnionType.class, ((NamedType) function.signature().result().orElseThrow()).arguments().get(1));
        var none = (Binding) statements("const x: InputIterator<Int, none> = y").getFirst();
        assertEquals(List.of(), ((UnionType) ((NamedType) none.type().orElseThrow()).arguments().get(1)).members());
        var match = assertInstanceOf(Match.class, expression("match a {\n b: Int => b\n Some(c: String) => c\n}"));
        assertTrue(((VariablePattern) match.arms().getFirst().pattern()).type().isPresent());
    }

    @Test
    void readsEnumsWithAndWithoutUnderlyingType() {
        var status = (EnumDeclaration) declaration("enum HttpStatus: Int { Ok(200), NotFound(404) }");
        assertEquals("Int", ((NamedType) status.underlying().orElseThrow()).name());
        assertEquals("404", show(status.variants().get(1).values().getFirst()));
        var plain = (EnumDeclaration) declaration("enum Status {\n    Draft,\n    Active,\n}");
        assertEquals(Optional.empty(), plain.underlying());
        var raised = assertInstanceOf(Raise.class, statements("raise PaymentError.LimitExceeded { context: [\"limit\": 1] }").getFirst());
        assertEquals(Optional.of("LimitExceeded"), assertInstanceOf(RecordLiteral.class, raised.error()).type().orElseThrow().member());
    }

    @Test
    void readsNamedUnionsOfRecords() {
        assertEquals(List.of(), ((RecordDeclaration) declaration("record None")).fields());
        var option = (TypeDeclaration) declaration("pub type Option<T> = Some<T> | None");
        assertEquals(2, assertInstanceOf(UnionType.class, option.type()).members().size());
        var match = assertInstanceOf(Match.class, expression("match a {\n Some(Some(b)) => b\n Result.Ok(c: Int) => c\n None => 0\n}"));
        var outer = assertInstanceOf(CasePattern.class, match.arms().get(0).pattern());
        assertInstanceOf(CasePattern.class, outer.content().orElseThrow());
        assertEquals(Optional.of("Result"), ((CasePattern) match.arms().get(1).pattern()).qualifier());
        assertEquals(Optional.empty(), ((CasePattern) match.arms().get(2).pattern()).content());
    }

    @Test
    void readsUsingInSignaturesTypesAndCalls() {
        var function = (FunctionDeclaration) declaration("""
            provide fn policies(handler: fn(Request) -> Response using (User))
                -> Policies
                using (db: Database, tx: DbTx) raises DatabaseError {
                return build(1) using (db = target)
            }
            """);
        assertEquals(Visibility.PROVIDED, function.visibility());
        assertEquals(List.of("db", "tx"), function.signature().using().stream().map(Parameter::name).toList());
        assertTrue(function.signature().result().isPresent() && function.signature().raises().isPresent());
        assertEquals(1, ((FunctionType) function.signature().parameters().getFirst().type().orElseThrow()).using().size());
        var call = assertInstanceOf(Call.class, ((Return) function.body().orElseThrow().statements().getFirst()).value().orElseThrow());
        assertEquals(Optional.of("db"), call.using().getFirst().name());
    }

    @Test
    void readsDefaultsAndCollectedServices() {
        var router = (FunctionDeclaration) declaration("default provide fn router() -> Router using (routes: all Route, log: Log) { return a }");
        assertEquals(Visibility.PROVIDED_BY_DEFAULT, router.visibility());
        assertInstanceOf(AllType.class, router.signature().using().getFirst().type().orElseThrow());
        assertInstanceOf(NamedType.class, router.signature().using().getLast().type().orElseThrow());
        var with = assertInstanceOf(With.class, statements("with (routes: all Route, router = Fast(routes)) { serve() }").getFirst());
        assertInstanceOf(AllType.class, ((Parameter) with.items().getFirst()).type().orElseThrow());
        assertEquals("", errors("fn all(default: Int) -> Int {\n const all = default\n return all\n}"));
    }

    @Test
    void readsProvidedValues() {
        var with = assertInstanceOf(With.class, statements("with (db = open(), InMemoryRepo {}, writer: Writer) { serve() }").getFirst());
        assertEquals(Optional.of("db"), ((Provision) with.items().getFirst()).name());
        assertEquals("writer", ((Parameter) with.items().get(2)).name());
        assertInstanceOf(RecordLiteral.class, ((Provision) with.items().get(1)).value());
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '`', value = {
        "pub provide fn a() -> B { }; 1:5: 'provide' and 'pub' cannot be combined (only the compiler calls these functions)",
        "pub default provide fn a() -> B { }; 1:13: 'provide' and 'pub' cannot be combined (only the compiler calls these functions)",
        "provide default fn a() -> B { }; 1:9: 'default' stands before 'provide' (write 'default provide fn')",
        "default fn a() -> B { };     1:9: expected 'provide' after 'default', found 'fn' (only a 'provide' function can be a default)",
        "fn a(b: all B) { };          1:9: 'all' is possible only for services (write 'using (routes: all Route)', or 'Vector<Route>' for a given collection)",
        "fn a() using (b: B) -> C { }; 1:21: the result must come before 'using' (write '-> Policy using (db: Database)')",
        "fn a(b: fn() using (B) -> C) { }; 1:24: the result must come before 'using' (write '-> Policy using (db: Database)')",
        "fn a(mut b: B) { };          1:6: 'mut' does not exist in Kilan (write 'var' before a parameter that the function changes)",
        "fn a() using (var b: B) { }; 1:15: a service cannot be 'var' (it keeps its state behind a 'Ref')",
        "fn a() { b(var 1) };         1:16: only variables, their fields and elements can be changed",
        "fn a() { 1 + b = 2 };        1:10: only variables, their fields and elements can be changed",
        "fn a() { b[1, 2] = 2 };      1:13: expected ']', found ','",
        "var count = 0;               1:1: a module has no variables (use 'const', or pass the value to the functions that need it)",
        "provide const a = 1;         1:9: expected 'fn', found 'const'",
        "enum A<T> { B(T) };          1:7: an enum has no type parameters (for cases with different data use 'type A = B | C' with records)",
    })
    void explainsMistakesInDeclarations(String source, String expected) {
        assertEquals(expected, errors(source));
    }

    @Test
    void readsInterpolationsAndEscapes() {
        var text = assertInstanceOf(Interpolation.class, expression("\"a\\n{b}\\{c}\""));
        assertEquals(List.of("a\n", "b", "{c}"), text.parts().stream().map(p -> p instanceof StringLiteral s ? s.value() : show(p)).toList());
        assertEquals("", ((StringLiteral) expression("\"\"")).value());
    }

    @Test
    void readsAssignmentsWithAnOperator() {
        Assignment assignment = (Assignment) statements("a.b *= c + 1").getFirst();
        assertEquals("a.b", show(assignment.target()));
        assertEquals("(a.b * (c + 1))", show(assignment.value()));
        assertEquals(1, statements("a +=\n    1").size());
        assertEquals("(a - (-1))", show(expression("a--1")));
    }

    /** 'task' is a name everywhere else. */
    @Test
    void readsFunctionTypesForTasks() {
        var file = Parser.parse("record Route { handle: task fn(Int) -> Int, task: fn() }\nfn f(task: Int) -> Int { return task }");
        assertEquals(List.of(), file.diagnostics());
        var fields = ((Ast.RecordDeclaration) file.file().declarations().getFirst()).fields();
        assertEquals(List.of(true, false), fields.stream().map(f -> ((Ast.FunctionType) f.type()).task()).toList());
    }

    @Test
    void readsPureForeignFunctions() {
        assertEquals("", errors("pub pure foreign fn f(n: Int) -> Int\nforeign fn g()\nfn pure() { }"));
        assertEquals("1:6: only a foreign function states 'pure' (the compiler finds it out for all others)", errors("pure fn f() { }"));
    }

    @Test
    void readsAssignmentsToFields() {
        assertEquals("self.address.city", show(((Assignment) statements("self.address.city = name").getFirst()).target()));
        assertEquals("order.lines[(i + 1)].quantity", show(((Assignment) statements("order.lines[i + 1].quantity = 3").getFirst()).target()));
    }

    @Test
    void readsFunctionsThatChangeSomething() {
        FunctionDeclaration place = (FunctionDeclaration) Parser.parse("fn place(var self: List, i: Int) -> var Int { return self.items[i] }").file().declarations().getFirst();
        assertTrue(place.signature().returnsPlace());
        assertTrue(place.signature().parameters().getFirst().mutable());
        assertEquals("copy(source, var self.lines[0])", show(expression("copy(source, var self.lines[0])")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', quoteCharacter = '`', value = {
        "let x = 1;                2:1: 'let' does not exist in Kilan (use 'const' or 'var')",
        "const x = a < b < c;      2:17: '<' and '<' cannot be chained (join comparisons with '&&')",
        "const x = a < (b) < c;    2:19: '<' and '<' cannot be chained (join comparisons with '&&')",
        "const x = a ? b ? c : d : e; 2:17: a nested '? :' needs parentheses (or use 'match')",
        "const x = if a { b };     2:11: 'if' has no value (use 'a ? b : c' or 'match')",
        "save({ id: 1 });          2:6: a record literal needs its type here (write 'Customer { ... }')",
        "if a = b { };             2:6: an assignment is not a condition (use '==' to compare)",
        "a++;                      2:2: there is no '++' (write '+= 1')",
        "a--;                      2:2: there is no '--' (write '-= 1')",
        "f() = 1;                  2:1: only variables, their fields and elements can be changed",
        "const a = 1 const b = 2;  2:13: expected a new line, found 'const'",
        "try { f() };              2:1: 'try' does not exist in Kilan (put the statements into a function and use 'catch' on its call)",
        "const a = 99999999999999999999; 2:11: the number is too large for 'Int'",
        "const a = 1.2345678901234567890123456789012345; 2:11: a 'Decimal' has at most 34 digits",
        "const a = 1E3;            2:11: the exponent of a number is written with a small 'e' (write '1e3')",
        "const a = 1e309;          2:11: the number is too large for a 'Float'",
        "const a = 0.1e-400;       2:11: the number is too small for a 'Float'",
        "const a: int = 1;         2:10: expected a type, found 'int' (type names start with an uppercase letter)",
        "match a { Add(b, c) => d };  2:16: only the value of a record with one field can stand in parentheses (match with 'name: Type' and read the fields)",
        "enum;                    2:1: expected an expression, found 'enum'",
        "const a = \"\\q\";        2:12: unknown escape '\\q' (allowed are \\n \\t \\r \\u{...} \\\" \\\\ \\{ \\})",
    })
    void explainsMistakes(String statement, String expected) {
        assertEquals(expected, errors("fn f() {\n" + statement + "\n}"));
    }

    @Test
    void reportsSeveralErrorsInOneRun() {
        String source = """
            record A { x: Int y: Int }

            fn f() {
                const a = )
                if ok {
                    let b = 2
                    g(1 2)
                }
                return a
            }

            struct B {}

            fn h() -> Int { return 1 }
            """;
        assertEquals("""
            1:19: expected ',' or '}', found 'y'
            4:15: expected an expression, found ')'
            6:9: 'let' does not exist in Kilan (use 'const' or 'var')
            7:13: expected ',' or ')', found '2'
            12:1: 'struct' does not exist in Kilan (use 'record')""", errors(source));
        List<Declaration> declarations = Parser.parse(source).file().declarations();
        assertEquals(2, declarations.size());
        assertEquals(2, ((FunctionDeclaration) declarations.getFirst()).body().orElseThrow().statements().size());
    }

    @Test
    void readsOtherNamesInImports() {
        List<ImportedName> names = Parser.parse("import a.b { Paid as OtherPaid, as, open as as, close }").file().imports().getFirst().names();
        assertEquals(List.of("OtherPaid", "as", "as", "close"), names.stream().map(ImportedName::known).toList());
        assertEquals(List.of("Paid", "as", "open", "close"), names.stream().map(ImportedName::name).toList());
    }

    /** '<' starts type arguments only if they end before a bracket or a dot. */
    @Test
    void comparesVariants() {
        assertEquals("", errors("const a = Small < Large\nconst b = Small < limit\nconst c = Page<Int> { items: [] }\nconst d = Page<Map<Int, task fn()>>(1)\n"
            + "const e = Page<Int>.size()\nfn f() { if Small < Large { } }"));
    }

    @Test
    void reportsImportsAfterDeclarations() {
        assertEquals("2:1: imports must come before all declarations", errors("const a = 1\nimport b { c }"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "}", "fn", "fn f() {", "fn f() { if a {", "record A {", "const a = \"{", "const a = f<", "const a = (", "pub", "match", "}}}\n)", "const a = [1,"})
    void survivesIncompleteSource(String source) {
        assertTrue(source.isEmpty() == errors(source).isEmpty());
    }
}
