package dev.kilan.types;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.kilan.names.Program;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FlowTest {

    private static final String DECLARATIONS = """
        import skl { Option, Ref, Result, capture, print }
        import skl.collections { Vector }
        import skl.iteration { InputIterator }
        enum Failure { Broken }
        record Line { quantity: Int }
        record Order { lines: Vector<Line> }
        record Numbers { last: Int }
        impl InputIterator<Int, none> for Numbers { fn next(var self) -> Option<Int> { return Some(self.last) } }
        record Table { rows: Numbers, name: String }
        fn sum<I: InputIterator<Int, none>>(items: I) -> Int { return items.fold(0, (a, b) => a + b) }
        fn both<I: InputIterator<Int, none>>(a: I, b: I) -> Int { return 0 }
        fn pop(var self: Order) -> Int { self.lines = []
            return 1 }
        fn check(var self: Order) raises Failure { raise Broken }
        fn swap(var a: Int, var b: Int) { const old = a
            a = b
            b = old }
        """;

    private static String check(String source) {
        return Program.analyse(Map.of("main.kl", DECLARATIONS + source.replace(" | ", "\n"))).findings().stream()
            .map(f -> f.toString().replaceFirst("^main\\.kl:", "")).collect(Collectors.joining("; "));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "fn f(order: Order) -> Line { var line = order.lines[0] | line.quantity = 3 | return line }",
        "fn f(var order: Order) { order.lines[0].quantity = 3 }",
        "fn f(order: Ref<Order>) { const same = order | same.lines[0].quantity = 3 }",
        "fn f() -> Int { var i = 0 | while true { if i == 3 { return i } | i = i + 1 } }",
        "fn f() { var last = 0 | for i in 0..3 { print(\"{last}\") | last = i } }",
        "fn f(order: Order) -> Int { var rest = order | return rest.pop() }",
        "fn f(order: Order) { var rest = order | rest.check() catch _ => { print(\"broken\") } }",
        "fn f(order: Order) raises Failure { var rest = order | rest.check() }",
        "fn f() -> Int { var a = 1 | var b = 2 | swap(var a, var b) | return a }",
        "fn f() -> fn() -> Int { var a = 1 | a = 2 | return () => a }",
        "fn f(a: Bool) { var n = 0 | n = 1 | if a { print(\"{n}\") } }",
    })
    void acceptsChangesThatSomebodyReads(String source) {
        assertEquals("", check(source));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f(order: Order) { var line = order.lines[0] | line.quantity = 3 }~ "
            + "'line' is a copy of 'order.lines[0]'; change the original, or use the copy afterwards",
        "fn f(order: Order) { for i in 0..3 { var line = order.lines[i] | line.quantity = 3 } }~ "
            + "'line' is a copy of 'order.lines[i]'; change the original, or use the copy afterwards",
        "fn f() { var line = Line(1) | print(\"{line.quantity}\") | line.quantity = 3 }~ use it afterwards, or leave out the change",
        "fn f() { var line: Vector<Int> = [] | line.add(1) | line.add(2) }~ use it afterwards, or leave out the change",
        "fn f() { var line = 1 | while true { line = 2 | break } }~ use it afterwards, or leave out the change",
        "fn f(a: Bool) { var line = 1 | if a { print(\"{line}\") } else { line = 2 } }~ use it afterwards, or leave out the change",
        "fn f(order: Order) { var line = order | line.pop() }~ 'line' is a copy of 'order'; change the original, or use the copy afterwards",
    })
    void reportsLostChanges(String source, String hint) {
        assertEquals("nobody reads 'line' after this change (" + hint + ")", check(source).replaceFirst("^\\d+:\\d+: ", ""));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "fn f(var rows: Numbers) -> Option<Int> { rows.next() | return rows.next() }",
        "fn f(rows: Numbers, a: Bool) -> Int { if a { return sum(rows) } | return sum(rows) }",
        "fn f(rows: Numbers, a: Bool) -> Int { return a ? sum(rows) : rows.map(n => n).fold(0, (x, y) => y) }",
        "fn f(rows: Numbers) -> Int { var rest = rows | const n = sum(rest) | rest = Numbers(4) | return n + sum(rest) }",
        "fn f() { for i in 0..3 { const rows = Numbers(i) | print(\"{sum(rows)}\") } }",
        "fn f(rows: Numbers) { for i in 0..3 { print(\"{sum(rows)}\") | break } }",
        "fn f(table: Table) -> String { print(\"{sum(table.rows)}\") | return table.name }",
        "fn f(items: Vector<Int>) -> Int { return sum(items.iterator()) + sum(items.iterator()) }",
        "fn f(rows: Numbers) -> Int { return match capture(() => sum(rows)) { Ok(n) => n | Err(_) => 0 } }",
    })
    void acceptsOnePass(String source) {
        assertEquals("", check(source));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
        "fn f(rows: Numbers) -> Int { const a = sum(rows) | const b = sum(rows) | return a + b }~ 19:15: 'rows' was used up in line 18",
        "fn f(rows: Numbers) -> Int { const a = rows.map(n => n + 1) | return sum(rows) + sum(a) }~ 19:12: 'rows' was used up in line 18",
        "fn f(rows: Numbers) -> Int { return both(rows, rows) }~ 18:48: 'rows' was used up in line 18",
        "fn f(rows: Numbers) -> Int { var other = rows | other.next() | return sum(rows) + sum(other) }~ 20:12: 'rows' was used up in line 18",
        "fn f(rows: Numbers) { for row in rows { print(\"{row}\") } | print(\"{sum(rows)}\") }~ 19:13: 'rows' was used up in line 18",
        "fn f(rows: Numbers) { for i in 0..3 { print(\"{sum(rows)}\") } }~ 18:51: the next round of the loop uses 'rows' again",
        "fn f(rows: Numbers) -> Int { const n = capture(() => sum(rows)) | return sum(rows) }~ 19:12: 'rows' was used up in line 18",
        "fn f(table: Table) -> Int { return sum(table.rows) + sum(table.rows) }~ 18:58: 'table.rows' was used up in line 18",
        "fn f<I: InputIterator<Int, none>>(rows: I) -> Int { return sum(rows) + sum(rows) }~ 18:76: 'rows' was used up in line 18",
    })
    void reportsUsedUpIterators(String source, String message) {
        assertEquals(message + " (an iterator allows only one pass; collect it first, or create another one)", check(source));
    }

    @ParameterizedTest
    @ValueSource(strings = {"fn f(var rows: Numbers) -> Int { return sum(rows) }"})
    void reportsIteratorsOfTheCaller(String source) {
        assertEquals("18:45: this uses up 'rows', which belongs to the caller (take it without 'var', or give the caller another one)", check(source));
    }
}
