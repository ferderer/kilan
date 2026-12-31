package dev.kilan.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.kilan.names.Program;
import dev.kilan.syntax.Ast.FunctionDeclaration;
import dev.kilan.syntax.Ast.TestDeclaration;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Tasks under load. A task that never ends shows itself through the time limit. */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ConcurrencyTest {

    private static final String IMPORTS = """
        import skl { None, Ok, Err, Option, Resource, Result, Some, assert, capture, print }
        import skl.collections { Map, Vector }
        import skl.concurrent { Shared, both, parallel_each, parallel_map, shared }
        import skl.iteration { InputIterator }
        """;

    private static String run(String source) {
        Program.Analysis program = Program.analyse(Map.of("main.kl", IMPORTS + source));
        assertEquals(List.of(), program.findings());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Interpreter interpreter = new Interpreter(program.types(), new PrintStream(output, true, StandardCharsets.UTF_8));
        for (var declaration : program.files().stream().filter(n -> n.file().name().equals("main.kl")).findFirst().orElseThrow().file().syntax().declarations()) {
            switch (declaration) {
                case FunctionDeclaration d when d.signature().name().equals("main") -> interpreter.run(d);
                case TestDeclaration d -> interpreter.test(d, new PrintStream(output, true, StandardCharsets.UTF_8));
                default -> { }
            }
        }
        return output.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** Compares with a loop, for many patterns of failures and durations. */
    @Test
    void failsLikeALoop() {
        assertEquals("different: 0, failed: true, succeeded: true\n", run("""
            enum Failure: Int { A(0), B(1), C(2), D(3), E(4), F(5), G(6), H(7) }
            fn failure(n: Int) -> Failure {
                return match n { 0 => A
                    1 => B
                    2 => C
                    3 => D
                    4 => E
                    5 => F
                    6 => G
                    _ => H }
            }
            fn random(seed: Int) -> Int { return (seed * 1_103_515_245 + 12_345) % 2_147_483_648 }
            fn act(seed: Int, n: Int) -> Int raises Failure {
                const mixed = random(random(seed * 8 + n)) / 65_536
                var sum = 0
                for i in 0..mixed % 300 { sum += i }
                if mixed % 9 == 0 { raise failure(n) }
                return sum
            }
            fn loop(seed: Int) -> Vector<Int> raises Failure {
                var results: Vector<Int> = []
                for n in 0..8 { results.add(act(seed, n)) }
                return results
            }
            fn main() {
                var different = 0
                var failed = false
                var succeeded = false
                for seed in 0..300 {
                    const expected = capture(() => loop(seed))
                    if expected != capture(() => parallel_map((0..8).iterator(), seed % 8 + 1, n => act(seed, n))) { different += 1 }
                    match expected { Ok(_) => { succeeded = true }
                        Err(_) => { failed = true } }
                }
                print("different: {different}, failed: {failed}, succeeded: {succeeded}")
            }
            """));
    }

    /** All tasks read, copy and change the same values. */
    @Test
    void keepsValuesApart() {
        assertEquals("true [[1], [2], [3]] 400 [[400], [], []]\n", run("""
            fn change(seen: Vector<Vector<Int>>, n: Int) -> Int {
                var own = seen
                for i in 0..20 {
                    own[i % 3].add(n)
                    own.add([n, i])
                }
                var sum = 0
                for item in own { for value in item { sum += value } }
                return sum
            }
            fn main() {
                const items = [[1], [2], [3]]
                const sums = parallel_map((0..400).iterator(), 8, n => change(items, n))
                var right = true
                for n in 0..400 { if sums[n] != 6 + 20 * n + 20 * n + 190 { right = false } }
                const counts: Shared<Vector<Vector<Int>>> = shared([[0], [], []])
                parallel_each((0..400).iterator(), 8, _ => {
                    counts.update(old => {
                        var next = old
                        next[0][0] += 1
                        return next
                    })
                })
                print("{right} {items} {counts.get()[0][0]} {counts.get()}")
            }
            """));
    }

    /** Nothing may be left behind: each cancelled group ends, and each resource is closed. */
    @Test
    void cancelsNestedTasks() {
        assertEquals("open 0\n", run("""
            enum Failure { Broken }
            record Open { count: Shared<Int> }
            impl Resource for Open { fn cleanup(self) { self.count.update(n => n - 1) } }
            fn open(count: Shared<Int>) -> Open { count.update(n => n + 1)
                return Open(count) }
            fn spin(count: Shared<Int>, own: Shared<Int>) -> Int {
                with (open(count)) { while true { own.update(n => n + 1) } }
            }
            fn fail(rounds: Int) -> Int raises Failure {
                var sum = 0
                for i in 0..rounds { sum += i }
                raise Broken
            }
            fn main() {
                const count = shared(0)
                for round in 0..60 {
                    const own = shared(0)
                    both(() => parallel_map((0..4).iterator(), 3, _ => both(() => spin(count, own), () => spin(count, own)).first), () => fail(round * 20)) catch _ => { continue }
                }
                print("open {count.get()}")
            }
            """));
    }

    /** An endless source ends with the first failure, and what has ended is not collected. */
    @Test
    void readsNoMoreThanNeeded() {
        assertEquals("true\n", run("""
            enum Failure { Enough }
            record Numbers { read: Shared<Int>, next: Int = 0 }
            impl InputIterator<Int, none> for Numbers {
                fn next(var self) -> Option<Int> {
                    self.next += 1
                    self.read.update(n => n + 1)
                    return Some(self.next)
                }
            }
            fn stop(n: Int) raises Failure { if n == 1000 { raise Enough } }
            fn main() {
                const read = shared(0)
                parallel_each(Numbers { read: read }, 4, n => stop(n)) catch _ => { }
                print("{read.get() >= 1000 && read.get() <= 1004}")
            }
            """));
    }

    @Test
    void runsTasksOfATestInOrder() {
        assertEquals("1 2 3 \n", run("""
            test runs_in_order {
                const text = shared("")
                parallel_each([1, 2, 3].iterator(), 3, n => { text.update(t => "{t}{n} ") })
                print(text.get())
            }
            """));
    }

    @Test
    void stopsTheProgramAtADefect() {
        assertEquals("division by zero", assertThrows(Defect.class, () -> run("""
            fn main() { parallel_each([1, 0].iterator(), 2, n => { print("{1 / n}") }) }
            """)).getMessage());
    }
}
