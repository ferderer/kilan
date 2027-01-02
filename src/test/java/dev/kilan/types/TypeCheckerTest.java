package dev.kilan.types;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kilan.names.Program;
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

class TypeCheckerTest {

    private static final String IMPORTS = """
        import skl { Comparable, Equatable, Option, Ordering, Ref, Result, capture, print, snapshot }
        import skl.algorithms { find, find_if, reverse, sort, sort_by, swap }
        import skl.collections { HashCode, Hashable, Map, Set, Vector, hash_of }
        """;

    private static final String DECLARATIONS = """

        record Customer { id: Int, name: String, is_active: Bool = true }
        record Circle { radius: Int }
        record Square { side: Int }
        record Point
        type Shape = Circle | Square
        enum Status { Draft, Sent, Cancelled }
        enum Code: Int { Fine(200), Missing(404) }
        record Info { code: Code, text: String, id: Int = 0 }
        enum Failure: Info { NotFound(Missing), Broken(Fine) }
        """;

    private static String check(String source) {
        long offset = IMPORTS.lines().count();
        return Program.check(Map.of("a.kl", IMPORTS + source.replace(" | ", "\n") + DECLARATIONS)).stream()
            .map(p -> (p.diagnostic().at().line() - offset) + ":" + p.diagnostic().at().column() + ": " + p.diagnostic().message()
                + (p.diagnostic().hint().isEmpty() ? "" : " (" + p.diagnostic().hint() + ")"))
            .collect(Collectors.joining(" | "));
    }

    private static String inFunction(String statements) {
        return check("fn f(n: Int, s: String, o: Option<Int>, c: Customer, r: Ref<Customer>, shape: Shape, status: Status, code: Code) { | "
            + statements + " | }").replaceAll("(?<=^|\\| )\\d+:\\d+: ", "");
    }

    @Test
    void acceptsAProgram() throws IOException {
        assertEquals(List.of(), Program.check(Map.of("a.kl", Files.readString(Path.of("src/test/resources/types.kl")))));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "const x: Option<Int> = Some(1)",
        "const x: Option<Option<Int>> = Some(None) | print(\"{x == None}\")",
        "const x: Map<String, Vector<Int>> = [\"a\": [1, 2], \"b\": []]",
        "const x = Some([1, 2]).or([]) | print(\"{x[0]}\")",
        "r.name = \"B\"",
        "var items = [c] | items[0].name = \"B\" | print(items[0].name)",
        "var a = [r] | a.add(Ref(c)) | a[0].name = \"B\"",
        "var p = c | swap(var p.id, var r.id)",
        "const x = capture(() => n + 1) | match x { Ok(v) => print(\"{v}\") | Err(_) => {} }",
        "const x: Failure = NotFound { text: s } | print(x.text)",
        "const x: Option<Shape> = Some(Circle(1))",
        "const x: Vector<Shape> = [Circle(1), Square(2)]",
        "print(\"{code.value + 1}\")",
        "for i in 1..n { print(\"{i}\") }",
        "const x: Int|String = n > 1 ? n : s",
        "const x = Point | print(\"{x == Point}\")",
    })
    void accepts(String statements) {
        assertEquals("", inFunction(statements));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "const x: Int = s~ expected 'Int', found 'String'",
        "const x: Int = o~ expected 'Int', found 'Option<Int>' (the value can be missing; use 'match' or 'or')",
        "const x: Int = code~ expected 'Int', found 'Code' ('.value' is the value below the enum)",
        "const x: Vector<Circle> = [] | const y: Vector<Shape> = x~ expected 'Vector<Shape>', found 'Vector<Circle>'",
        "const x: Customer = r~ expected 'Customer', found 'Ref<Customer>' ('snapshot' returns the content)",
        "const x: Decimal = 1~ expected 'Decimal', found 'Int' (a 'Decimal' is written with a point, as in '1.0')",
        "print(n)~ expected 'String', found 'Int' (write \"{value}\")",
        "const x = n + 1.0~ '+' does not work with 'Int' and 'Decimal' (both must be 'Int' or both 'Decimal')",
        "const x = 1.5 + 1.5e0~ '+' does not work with 'Decimal' and 'Float' (both must be 'Decimal' or both 'Float')",
        "const x = 1.5 == 1.5e0~ 'Decimal' and 'Float' are never equal",
        "const x = 1.5e0 % 1e0~ '%' does not work with 'Float' and 'Float'",
        "const x: Float = 1.5~ expected 'Float', found 'Decimal' (a 'Float' is written with an exponent, as in '1.0e0'; 'to_float' converts a value)",
        "const x: Decimal = 1.5e0~ expected 'Decimal', found 'Float' ('to_decimal' converts a value)",
        "match 1.5 { | 1.0 => { } | 1.00 => { } | _ => { } | }~ this arm is never reached (the arms before cover it)",
        "const x = s < \"b\" && s >= s~ ``",
        "const x = Point < Point~ '<' does not work with 'Point' and 'Point' ('Point' does not implement 'Comparable')",
        "const x = Draft < Sent~ '<' does not work with 'Status' and 'Status' ('Status' does not implement 'Comparable')",
        "const x = s < n~ '<' does not work with 'String' and 'Int'",
        "const x = s + s~ '+' does not work with 'String' and 'String' (join texts as in \"{first}{second}\")",
        "const x = n == s~ 'Int' and 'String' are never equal",
        "const x = !n~ expected 'Bool', found 'Int'",
        "if n { }~ expected 'Bool', found 'Int'",
        "const x = n > 1 ? n : s~ this value is 'String', the one before 'Int' (state the type that is wanted, as in 'const value: Int | String = ...')",
        "const x = []~ the type of this empty collection is not known (state it, as in 'const names: Vector<String> = []')",
        "const x = Ref([])~ the type of this empty collection is not known (state it, as in 'const names: Vector<String> = []')",
        "const x: Map<Int, Int> = [1]~ 'Map<Int, Int>' needs a key for every value (write 'key: value')",
        "for i in n { }~ 'for' cannot go through 'Int' (it needs a 'Forward' or an 'InputIterator')",
        "n == 1~ this value is not used (an assignment is written with '=')",
        "const x = print(s)~ this call returns nothing",
        "n.foo()~ 'Int' has no function 'foo'",
        "const x = c.size~ 'Customer' has no field 'size' (its fields are 'id', 'name' and 'is_active')",
        "const x = shape.radius~ 'Shape' has no field 'radius' (use 'match' to find out which of its types it is)",
        "const x = Customer.name~ 'Customer' needs 'id' and 'name' (write 'Customer { id: ..., name: ... }')",
        "const x = Int.name~ 'Int' is a type, not a value",
        "return n~ this function returns nothing (state the type of the result with '->')",
        "while true { } | print(s)~ this statement is never reached",
        "raise n~ 'Int' is not an enum (errors are values of enums)",
    })
    void findsWrongTypes(String statements, String message) {
        assertEquals(message, inFunction(statements));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "const x = Customer { id: 1 }~ 'Customer' needs 'name' (write 'Customer { id: ..., name: ... }')",
        "const x = Customer { id: 1, name: s, age: 3 }~ 'Customer' has no field 'age' (its fields are 'id', 'name' and 'is_active')",
        "const x = Customer(1)~ 'Customer' has 3 fields (name them: 'Customer { id: ..., name: ..., is_active: ... }')",
        "const x = Circle(s)~ expected 'Int', found 'String'",
        "const x = NotFound~ 'NotFound' needs 'text' (write 'NotFound { text: ... }')",
        "const x = NotFound { code: Fine, text: s }~ 'NotFound' predefines 'code' (its fields are 'text' and 'id')",
        "c.name = s~ 'c' cannot be changed (declare it with 'var')",
        "var x: Failure = NotFound { text: s } | x.text = s~ 'x' cannot be changed (the fields of an enum are fixed)",
        "var x = 1 | capture(() => { x = 2 })~ a lambda cannot change 'x' (it works with a copy; return the new value instead)",
        "var x = [1] | reverse(x)~ 'reverse' changes 'items' (write 'var' before the argument)",
        "reverse([1])~ 'reverse' changes 'items' (assign the value to a 'var' first)",
        "var x = [1] | const y = find(var x, 1)~ 'find' does not change 'items' (omit 'var')",
        "const x = [1] | reverse(var x)~ 'x' cannot be changed (declare it with 'var')",
        "const x = [1] | x.add(2)~ 'x' cannot be changed (declare it with 'var')",
        "[1].add(2)~ 'add' changes its object, but this value is not kept (assign it to a 'var' first)",
        "var x: Set<Int> = [1] | reverse(var x)~ 'Set<Int>' does not implement 'Bidirectional' ('reverse' requires it)",
        "const x = find([1])~ 'find' needs 2 arguments, found 1 ('fn find(items: R, target: T) -> Option<R.Position>')",
    })
    void checksRecordsAndCalls(String statements, String message) {
        assertEquals(message, inFunction(statements));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "match status { Draft => print(s) | Sent => print(s) }~ 'match' does not cover 'Cancelled' (add an arm for it)",
        "match shape { Circle(radius) => print(\"{radius}\") }~ 'match' does not cover 'Square' (add an arm for it)",
        "match n { 1 => print(s) }~ 'match' does not cover all values of 'Int' (add an arm with '_')",
        "match o { Some(1) => print(s) | None => print(s) }~ 'match' does not cover 'Some(_)' (add an arm for it)",
        "match n > 1 { true => print(s) }~ 'match' does not cover 'false' (add an arm for it)",
        "match o { Some(_) => print(s) | None => print(s) | _ => print(s) }~ this arm is never reached (the arms before cover it)",
        "match shape { Circle(_) => print(s) | other => print(\"{other.side}\") }~ ``",
        "match shape { Circle(_) => print(s) | other: Square => print(\"{other.side}\") }~ ``",
        "match shape { Draft => print(s) | _ => print(s) }~ 'Shape' is never 'Draft'",
        "match shape { Circle => print(s) | Square => print(s) }~ ``",
        "const x: Some<Int>|Some<String> = Some(n) | const y: Int|String = match x { Some(value) => value } | print(\"{y}\")~ ``",
        "const x: Some<Int>|Some<String> = Some(n) | const y: Int = match x { Some(value) => value } | print(\"{y}\")~ expected 'Int', found 'Int | String'",
        "const x: Some<Int>|Some<String> = Some(n) | match x { a: Some<Int> => print(\"{a.value}\") | _ => print(s) }~ "
            + "a pattern cannot tell the 'Some' types of 'Some<Int> | Some<String>' apart (their type arguments differ, but not their names)",
        "const x = match n { 1 => { print(s) } | _ => 2 }~ a block has no value (write an expression after '=>', or put the statements into a function)",
    })
    void checksPatterns(String statements, String message) {
        assertEquals(message, inFunction(statements));
    }

    private static final String ERRORS = """
        import skl { Option, Result, capture, print }
        import skl.collections { Vector }
        enum IoError { Gone, Locked }
        enum ParseError { Bad }
        trait WebError { fn status(self) -> Int }
        impl WebError for IoError { fn status(self) -> Int { return 500 } }
        fn read(path: String) -> String raises IoError { raise Gone }
        fn parse(text: String) -> Int raises ParseError { raise Bad }
        fn retry<T, E>(attempts: Int, action: fn() -> T raises E) -> T raises E { return action() }
        fn both<T, E>(a: fn() -> T raises E, b: fn() -> T raises E) -> T raises E { a()
            return b() }
        fn load<T, E>(action: fn() -> T raises IoError | E) -> T raises ParseError | E { return action() catch { e: IoError => raise Bad } }
        fn handle<E: WebError>(handler: fn() -> Int raises E) -> Int { return handler() catch e => e.status() }
        record Route { run: fn() -> Int }
        """;

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f() -> String { return read(\"a\") }~ 'read' raises 'IoError', which 'f' does not declare (handle it with 'catch', or declare 'raises IoError')",
        "fn f() -> Int raises ParseError|IoError { return parse(read(\"a\")) }~ ``",
        "fn f() -> Int { return retry(3, () => 1) }~ ``",
        "fn f() -> String { return retry(3, () => read(\"a\")) }~ 'retry' raises 'IoError', which 'f' does not declare (handle it with 'catch', or declare 'raises IoError')",
        "fn f() -> Int { return both(() => parse(\"a\"), () => parse(read(\"b\"))) }~ 'both' raises 'ParseError' and 'IoError', which 'f' does not declare (handle it with 'catch', or declare 'raises ParseError | IoError')",
        "fn f() -> Int { return load(() => parse(read(\"a\"))) }~ 'load' raises 'ParseError', which 'f' does not declare (handle it with 'catch', or declare 'raises ParseError')",
        "fn f(v: Vector<String>) -> Vector<Int> raises ParseError { return v.iterator().map(s => read(s)).map(s => parse(s)).collect() }~ 'collect' raises 'IoError', which 'f' does not declare (handle it with 'catch', or declare 'raises IoError')",
        "fn f(v: Vector<String>) { for s in v.iterator().map(read) { print(s) } }~ this loop raises 'IoError', which 'f' does not declare (handle it with 'catch', or declare 'raises IoError')",
        "fn f() -> String { return read(\"a\") catch _ => \"\" }~ ``",
        "fn f() -> String { return read(\"a\") catch { Gone => \"\" } }~ 'read' raises 'IoError', which 'f' does not declare ('catch' has no arm for 'Locked'; add one, or declare 'raises IoError')",
        "fn f() -> Int { return parse(read(\"a\")) catch { e: IoError => 1 } }~ 'parse' raises 'ParseError', which 'f' does not declare ('catch' has no arm for 'Bad'; add one, or declare 'raises ParseError')",
        "fn f() -> Int { return 1 catch _ => 2 }~ nothing here can fail (omit 'catch')",
        "fn f() -> Result<String, IoError|ParseError> { return capture(() => read(\"a\")) }~ ``",
        "fn f() -> Result<String, ParseError> { return capture(() => read(\"a\")) }~ expected 'Result<String, ParseError>', found 'Result<String, IoError>'",
        "fn f() -> Int { return handle(() => 1) }~ ``",
        "fn f() -> Int { return handle(() => parse(\"a\")) }~ 'ParseError' does not implement 'WebError' ('handle' requires it)",
        "fn f() -> Route { return Route(() => parse(\"a\")) }~ 'parse' raises 'ParseError', which this callback does not declare (handle it with 'catch', or declare 'raises ParseError')",
        "fn g<E>(a: fn() raises E) { a() }~ this call raises 'E', which 'g' does not declare (handle it with 'catch', or declare 'raises E')",
        "fn g<E, F>(a: fn() raises E|F) { }~ a callback can have only one type parameter after 'raises' (it stands for all errors that are not named)",
        "trait A { fn a(self) } | record R | impl A for R { fn a(self) raises IoError { raise Gone } }~ 'a' raises more than 'A' declares (expected 'fn a(self)')",
        "trait A { fn a(self) raises IoError } | record R | impl A for R { fn a(self) { } }~ ``",
        "fn g(a: fn() -> Int raises ParseError) -> fn() -> Int { return a }~ expected 'fn() -> Int', found 'fn() -> Int raises ParseError'"
    })
    void checksErrors(String source, String message) {
        assertEquals(message, Program.check(Map.of("a.kl", ERRORS + source.replace(" | ", "\n"))).stream()
            .map(p -> p.diagnostic().message() + (p.diagnostic().hint().isEmpty() ? "" : " (" + p.diagnostic().hint() + ")")).collect(Collectors.joining("; ")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f(a: Bool) -> Int { if a { return 1 } }~ 1:1: 'f' can end without 'return' (every path must return a value of type 'Int')",
        "fn f(a: Bool) -> Int { if a { return 1 } else { return 2 } }~ ``",
        "fn f() -> Int { while true { } }~ ``",
        "fn f() -> Int { while true { break } }~ 1:1: 'f' can end without 'return' (every path must return a value of type 'Int')",
        "fn f() -> Int { return }~ 1:17: 'return' needs a value of type 'Int'",
        "fn f<T>(a: T, b: T) -> Bool { return a == b }~ 1:38: values of type 'T' cannot be compared (state the bound 'T: Equatable')",
        "fn f<T: Equatable>(a: T, b: T) -> Bool { return a == b }~ ``",
        "fn f<T: Comparable>(a: T, b: T) -> Bool { return a < b || a >= b }~ ``",
        "fn f<T>(a: T, b: T) -> Bool { return a < b }~ 1:38: '<' does not work with 'T' and 'T' (state the bound 'T: Comparable')",
        "fn f<T: Comparable>(a: T, b: T) -> Bool { return a == b }~ 1:50: values of type 'T' cannot be compared (state the bound 'T: Equatable')",
        "fn f<T: Hashable>(a: T, b: T) -> Bool { return a == b && hash_of(a) == hash_of(b) }~ ``",
        "fn f<T: Equatable>(a: T) { hash_of(a) }~ 1:28: 'T' does not implement 'Hashable' ('hash_of' requires it)",
        "record Shelf | trait Takes<T> { fn take(self, value: T) } | impl<T: Hashable> Takes<T> for Shelf { fn take(self, value: T) {} } |"
            + " fn f(shelf: Shelf, mapping: fn(Int) -> Int) { shelf.take(1) | shelf.take(mapping) }~ 5:1: 'fn(Int) -> Int' does not implement 'Hashable' ('take' requires it)",
        "pub opaque record Tag { n: Int } | impl Equatable for Tag { fn equals(self, other: Self) -> Bool { return true } } | fn f(a: Tag) { hash_of(a) }~ "
            + "3:16: 'Tag' does not implement 'Hashable' ('hash_of' requires it; whoever defines '==' must implement 'Hashable' as well)",
        "record A { a: Option<Int>, b: Option<fn()> } | fn f(a: A) -> Bool { return a == a }~ "
            + "2:29: values of type 'A' cannot be compared (they contain a function or a trait)",
        "fn f(a: Vector<Vector<fn()>>) -> Bool { return a == a }~ 1:48: values of type 'Vector<Vector<fn()>>' cannot be compared (they contain a function or a trait)",
        "fn f(a: Map<fn(), Int>) { a.size() }~ ``",
        "fn f(a: Map<Int, fn()>) { a.contains(1) }~ ``",
        "fn f(a: Map<Int, fn()>) -> Bool { return a == a }~ 1:42: values of type 'Map<Int, fn()>' cannot be compared (they contain a function or a trait)",
        "record Tree { name: String, parts: Map<String, Tree> } | fn f(a: Tree) -> Bool { return hash_of(a) == hash_of(a) }~ ``",
        "fn f(a: Vector<Customer>) { find_if(a, c => c.id == 1) }~ ``",
        "fn f(a: Vector<Customer>) { find_if(a, c => c.age == 1) }~ 1:45: 'Customer' has no field 'age' (its fields are 'id', 'name' and 'is_active')",
        "fn f(a: Customer) { find_if(a, c => c.id == 1) }~ 1:21: 'Customer' does not implement 'Forward' ('find_if' requires it)",
        "fn f(var a: Vector<Customer>) { sort_by(var a, c => c.is_active) }~ 1:33: 'Bool' does not implement 'Comparable' ('sort_by' requires it)",
        "fn f(var a: Vector<Customer>) { sort(var a) }~ 1:33: 'Customer' does not implement 'Comparable' ('sort' requires it)",
        "fn g<A, B>(b: B) -> Vector<A> { return [] } | fn f() { for x in g<Int>(\"a\") { const y: Int = x + 1 } }~ ``",
        "fn g<A, B>(b: B) -> Vector<A> { return [] } | fn f() { g<Int, String>(1) }~ 2:25: expected 'String', found 'Int' (write \"{value}\")",
        "fn g<A, B>(b: B) -> Vector<A> { return [] } | fn f() { g<Int, String, Int>(\"a\") }~ 2:10: 'g' has 2 type parameters",
        "fn g<A, B>(a: A) -> Vector<B> { return [] } | fn f() { g<Int>(1) }~ 2:10: the type 'B' cannot be found (state it, for example with a type for the variable)",
        "fn f<T>(a: T) -> T { return 1 }~ 1:29: expected 'T', found 'Int'",
        "record A { a: A }~ 1:1: 'A' contains itself, so no value of it can be created (use 'Option<A>' or a collection)",
        "record A { a: Option<A> }~ ``",
        "type A = A|Int~ 1:1: 'A' contains itself (only a field of a record can contain the union again)",
        "record A { a: Int = true }~ 1:21: expected 'Int', found 'Bool'",
        "const a: Int = b | const b = \"x\"~ 1:16: expected 'Int', found 'String'",
        "enum E: Info { A(Fine), B(Fine, \"b\") }~ 1:25: 'B' predefines 2 fields, 'A' 1 (every variant of an enum predefines the same fields)",
        "enum E: Int { A(\"a\") }~ 1:17: expected 'Int', found 'String'",
        "enum E { A(1) }~ 1:10: 'A' has a value, but 'E' has no underlying type (write 'enum E: Int')",
        "impl Comparable for Circle { }~ 1:1: 'Circle' does not implement all of 'Comparable' (missing: fn compare)",
        "impl Comparable for Circle { fn compare(self, other: Int) -> Ordering { return Less } }~ "
            + "1:30: 'compare' differs from its declaration in 'Comparable' (expected 'fn compare(self, other: Circle) -> Ordering')",
        "impl Status for Circle { }~ 1:6: 'Status' is not a trait",
        "type A = Comparable|Int~ 1:10: the trait 'Comparable' cannot be part of a union (a value could belong to several members)",
        "fn f() using (all: all Circle) { for c in all { print(\"{c.radius}\") } }~ ``",
        "fn f() using (all: all Circle) { const _c: Circle = all }~ 1:53: expected 'Circle', found 'Vector<Circle>'",
        "fn main() { with (all: all Circle) { print(all) } }~ 1:44: expected 'String', found 'Vector<Circle>'",
        "fn f() using (all: all Circle) { } | fn g() { f() using (all = [Circle(1)]) }~ ``",
        "fn f() using (all: all Unknown) { }~ 1:24: unknown type 'Unknown'",
        "default provide fn f() -> Circle using (all: all Square) { return all[0] }~ 1:67: expected 'Circle', found 'Square'",
        "trait A { } | trait B: A { } | impl B for Circle { }~ 3:1: 'Circle' does not implement 'A' ('B' builds on it)",
        "trait A { } | impl A for Circle { } | impl A for Circle { }~ 3:1: 'A' is already implemented for 'Circle' (see 'a.kl')",
        "record A { a: Vector<Int, Int> }~ 1:15: 'Vector' needs 1 type argument (such as 'Vector<Int>')",
        "fn max<T: Comparable>(a: T, b: T) -> T { return a } | fn f(a: Int, b: Int) -> Int { return max(a, b) }~ ``",
        "fn max<T: Comparable>(a: T, b: T) -> T { return a } | fn f(a: Int|String) -> Int|String { return max(a, a) }~ "
            + "2:44: 'Int | String' does not implement 'Comparable' ('max' requires it)",
        "trait Named { fn name(self) -> String } | impl Named for Circle { fn name(self) -> String { return \"c\" } } | "
            + "impl Named for Square { fn name(self) -> String { return \"s\" } } | fn show<T: Named>(value: T) -> String { return value.name() } | "
            + "fn f(shape: Shape) -> String { return show(shape) }~ ``",
        "trait Has<V> { fn get(self) -> V } | record Box | impl Has<Circle> for Box { fn get(self) -> Circle { return Circle(1) } } | "
            + "fn first<V: Comparable, R: Has<V>>(value: R) -> V { return value.get() } | fn f() { const _x = first(Box) }~ "
            + "5:21: 'Circle' does not implement 'Comparable' ('first' requires it)",
        "trait A { default fn f(self) }~ 1:30: a function with 'default' needs a body (without 'default' every 'impl' must implement it)",
        "trait A { fn a(self) -> Int { return 1 } } | impl A for Circle { fn a(self) -> Int { return 2 } }~ "
            + "2:21: 'A' does not allow to replace 'a' (only functions with 'default' can be replaced)",
        "trait A { default fn a(self) -> Int { return 1 } } | impl A for Circle { fn a(self) -> Int { return 2 } } | impl A for Square { }~ ``",
        "trait A { fn a(self) -> Int { return self.b() } }~ 1:38: 'Self' has no function 'b'",
        "trait A { fn a(self) { } } | trait B { fn a(self) { } } | impl A for Circle { } | impl B for Circle { } | fn f(c: Circle) { c.a() }~ "
            + "5:19: it is not clear which 'a' is meant ('A' and 'B' have such a function)",
        "trait A { fn same(self, other: Self) -> Bool { return true } } | impl A for Circle { } | impl A for Square { } | "
            + "fn f(a: Shape, b: Shape) -> Bool { return a.same(b) }~ ``",
        "trait A { default fn same(self, other: Self) -> Bool { return true } } | impl A for Circle { } | impl A for Square { } | "
            + "fn need<T: A>(value: T) { } | fn f(a: Shape) { need(a) }~ 5:18: 'Shape' does not implement 'A' ('need' requires it)",
        "trait A { fn a(self) } | fn need<T: A>(value: Vector<T>) { } | fn f(a: Vector<none>) { need(a) }~ ``",
        "fn f(a: Option<Circle>) -> Option<Shape> { return a }~ ``",
        "fn f(a: Option<Option<Circle>>) -> Option<Option<Shape>> { return a }~ ``",
        "fn f(a: Result<Int, Status>) -> Result<Int, Status|Code> { return a }~ ``",
        "fn f(a: Option<Shape>) -> Option<Circle> { return a }~ 1:51: expected 'Option<Circle>', found 'Option<Shape>'",
        "fn f(a: Option<Ref<Circle>>) -> Option<Ref<Shape>> { return a }~ 1:61: expected 'Option<Ref<Shape>>', found 'Option<Ref<Circle>>'",
        "fn f(a: Option<Vector<Circle>>) -> Option<Vector<Shape>> { return a }~ "
            + "1:67: expected 'Option<Vector<Shape>>', found 'Option<Vector<Circle>>'",
        "record Ready<T> { value: T } | record Loading | type Loaded<T> = Ready<T>|Loading | "
            + "fn f(a: Loaded<Circle>) -> Loaded<Shape> { return a }~ 4:51: expected 'Loaded<Shape>', found 'Loaded<Circle>'",
        "fn f(a: Comparable) { }~ 1:9: the trait 'Comparable' is not the type of a value (use a type parameter, as in 'fn f<T: Comparable>(value: T)')",
        "record A { all: Vector<Comparable> }~ "
            + "1:24: the trait 'Comparable' is not the type of a value (use a type parameter, as in 'fn f<T: Comparable>(value: T)')",
        "record A<T> { value: T } | trait B { } | impl<T: Comparable> B for A<T> { } | provide fn b() -> B using (c: Comparable) { return A(c) }~ ``",
        "fn f() -> Ordering using (a: Comparable, b: Comparable) { return a.compare(b) }~ 1:76: expected 'a: Comparable', found 'b: Comparable'",
        "trait A { fn f<T: Comparable>(self, value: T) } | impl A for Circle { fn f<T>(self, value: T) { } }~ "
            + "2:21: 'f' differs from its declaration in 'A' (expected 'fn f(self, value: T)')",
        "trait Make { fn make(n: Int) -> Self } | fn build<T: Make>() -> T { return T.make(1) }~ ``",
        "trait Make { fn make(n: Int) -> Self } | fn build<T: Make>() -> T { return T.other() }~ 2:35: 'T' has no function 'other' without 'self'",
        "fn f() raises Circle { }~ 1:15: 'Circle' is not an enum (errors are values of enums)",
    })
    void checksDeclarations(String source, String message) {
        assertEquals(message, check(source));
    }

    @Test
    void hidesTheContentOfOpaqueRecords() {
        String money = "pub opaque record Money { cents: Int }\nfn hidden(self: Money) -> Int { return self.cents }\n";
        assertEquals("a.kl:2:32: 'Money' is opaque (only its module 'lib' can see its fields)\n"
            + "a.kl:3:32: 'hidden' is not visible here (mark it 'pub' in 'lib/b.kl')",
            Program.check(Map.of("lib/b.kl", money, "a.kl",
                "import lib { Money }\nfn a(m: Money) -> Int { return m.cents }\nfn b(m: Money) -> Int { return m.hidden() }")).stream()
                .map(Object::toString).collect(Collectors.joining("\n")));
    }

    @Test
    void createsTheVectorOfTheLibrary() {
        assertEquals("a.kl:2:19: expected 'Vector', found 'Vector<Int>' (one is declared in 'a.kl', the other in 'skl/collections/vector.kl')\na.kl:4:16: expected 'Int', found 'Vector<Int>'", Program.check(Map.of("a.kl",
            "record Vector\nconst a: Vector = [1]\nconst b = [1, 2]\nconst c: Int = b"))
            .stream().map(Object::toString).collect(Collectors.joining("\n")));
    }

    /** Reads and writes JSON through descriptions of fields. The compiler creates the descriptions. */
    @Test
    void acceptsInspectionOfTypes() throws IOException {
        String source = Files.readString(Path.of("src/test/resources/json/main.kl"));
        assertEquals(List.of(), Program.check(Map.of("main.kl", source)));
        String withoutReader = source.replaceAll("(?m)^impl FromJson for Address .*$", "");
        assertEquals(true, Program.check(Map.of("main.kl", withoutReader)).stream().anyMatch(f -> f.toString().contains("'Customer' does not implement")
            || f.toString().contains("does not implement 'ReadableField")), "a field that cannot be read");
    }

    @Test
    void acceptsFunctionsOfTraits() throws IOException {
        assertEquals(List.of(), Program.check(Map.of("a.kl", Files.readString(Path.of("src/test/resources/traits.kl")))));
    }

    /** The members of the union have different positions. */
    @Test
    void doesNotMixAssociatedTypesInUnions() {
        assertEquals("a.kl:10:42: 'Vector<Int> | Z' does not implement 'Forward<Int>' ('first' requires it)",
            Program.check(Map.of("a.kl", """
                import skl.collections { Vector }
                import skl.iteration { Forward }
                pub opaque record Z { n: Int }
                impl Forward<Int> for Z { type Position = String
                    fn begin(self) -> Position { return "" }
                    fn end(self) -> Position { return "x" }
                    fn after(self, position: Position) -> Position { return "x" }
                    fn at(self, position: Position) -> Int { return 1 } }
                fn first<T, C: Forward<T>>(c: C) -> T { return c[c.begin()] }
                fn h(c: Vector<Int> | Z) -> Int { return first(c) }""")).stream().map(Object::toString).collect(Collectors.joining("\n")));
    }

    @Test
    void waitsUntilTheNamesAreKnown() {
        assertEquals("1:15: unknown type 'Unknown'", check("record A { a: Unknown, b: Int = true }"));
    }
}
