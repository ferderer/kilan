# Kilan Backends

**Working paper · 2026-12-31 · ideas of the author with an assessment and a first measurement (§7), nothing is decided**

## 1. Idea of the author

Three backends, each for one purpose:

| Backend | Purpose |
|---|---|
| JVM | Enterprise applications |
| QBE | The compiler itself, fast tools, desktop |
| WASM | Online playground |

The translation works on the whole program: build the complete call tree, inline the leaves, turn tail calls into loops, and only then translate the flattened branches. This also makes the analysis of variables easier, and many copies of values disappear.

## 2. Why the language suits it

Inlining needs to know which function a call reaches. Decisions made for other reasons help here:

| Decision | Effect |
|---|---|
| A trait is never the type of a value | No virtual calls; the types at a call determine the `impl` |
| Services are chosen at compile time | Dependency injection leaves no indirection |
| No reflection, no loading of unknown code | The whole program is known |
| Values instead of shared objects | Moving or removing a copy cannot be observed |
| No module state | The order of initialisation does not matter |

Two kinds of calls remain open: functions stored in values, such as the handler of a `Route`, and functions of a union, which are a choice between known targets.

The approach is proven. MLton, a compiler for Standard ML, translates whole programs in this way: it copies generic code for each type, turns function values into ordinary data, and optimises only then [1].

## 3. What to watch

1. **A graph instead of a tree.** A tree repeats a function for every path that leads to it and never ends with recursion. The call graph contains each function once. Recursion appears as a cycle, and everything else can be processed from the leaves upwards.
2. **Inlining needs a budget.** Worth it are small functions, functions with one caller, and those that receive a lambda. Everything else makes the code larger and slower.
3. **The JVM wants small methods.** HotSpot does not compile methods above 8,000 bytes of bytecode [2]; they stay interpreted. It also inlines by itself. For the JVM, only what HotSpot cannot do should be flattened, above all small records and `Option` values.
4. **QBE does not inline.** Version 1.3 left it out on purpose, because QBE processes one function after the other [3]. There, this step is ours and matters most.
5. **Tail calls.** A function that calls itself last becomes a loop on every platform. Whether calls between several functions are guaranteed must be decided by the language; otherwise a program works on one platform and overflows on another. Removed calls are also missing in the trace of a defect.
6. **Time to compile.** Every change concerns the whole program. Development needs a second way without optimisation; the interpreter can take this role.

## 4. Copies

Flattening shows the last use of a value. A copy whose original is not read afterwards is not needed. The type checker already goes backwards through every function and knows what is read later (`Flow`); the same analysis on the flattened code finds these places.

Example `text.chars()`: the text itself is never copied, `Chars` only refers to it. What costs time are the small values of each step, a `CharPosition` and an `Option<Char>`. After inlining, both are a number in a register.

## 5. A common structure

```text
Source → type checker → intermediate form (typed, one copy per type)
       → call graph → inlining, loops, copies   ← the same for all
       → JVM bytecode | QBE | WASM
```

The intermediate form is the most important decision: everything before and after it can be exchanged. The interpreter can run it as well, and then checks that all backends behave alike.

## 6. Open questions

1. Memory in QBE and WASM: counting as in `Memory-Model.md` §3, or the garbage collector of the WASM platform?
2. Are tail calls guaranteed?
3. Which budget for inlining, separately for each backend?
4. How do foreign functions look on the three platforms?

## 7. First measurement

Two programs, analysed and run with an instrumented copy of the interpreter:

- **Parser:** builds a JSON text of about 100 KB, reads it and writes it again.
- **Records:** the JSON example with records, enums and unions, through `skl.inspection`.

"Function" means one copy for each combination of type arguments. Size is the number of statements and expressions.

### Calls

| | Parser | Records |
|---|---|---|
| Functions written in Kilan | 100 | 269 |
| Call sites with exactly one target, foreign and built-in functions included | 301 of 304 | 616 of 637 |
| Choice between the members of a union | 0 | 9 |
| Through a function value | 3 | 12 |
| Functions with exactly one call site | 68 | 205 |
| Recursive functions | 5 | 2 |

The function values are mostly the lambdas of `map` and `filter`. They become known as soon as `map` is inlined.

### Inlining

Functions with one call site are always inlined, others up to a size. Recursive functions stay.

| Limit | Parser: size | Parser: calls left at run time | Records: size | Records: calls left |
|---|---|---|---|---|
| No inlining | 1.0 | 100 % | 1.0 | 100 % |
| Only one call site | 1.0 | 51 % | 1.0 | 35 % |
| 20 | 1.3 | 24 % | 1.1 | 18 % |
| 80 | 2.3 | 2.9 % | 1.9 | 3.2 % |
| 160 | 3.1 | 2.3 % | 2.1 | 2.3 % |
| Everything | 9.0 | 0.5 % | 7.9 | 0.7 % |

A limit of about 80 removes 97 % of the calls and doubles the code. Everything beyond that costs a lot and gains almost nothing.

### Copies and small values

| Parser | Number |
|---|---|
| Records created, copies not included | 2,299,000 |
| of these `Some`, `None`, `CharPosition`, `Steps` and `Range` | 2,185,000 (95 %) |
| Records copied because of a change | 46,000 |
| of these, original used again later | 0 |
| Buffers copied | 4,000, with 6,000 elements together |
| of these, original used again later | 0 |

- **Every copy was unnecessary in this program.** The original was never used again. An analysis at compile time cannot be better than this; how close it gets is open.
- **Copies are not the main cost.** For each copied record, 50 small ones are created that live for one step. The larger gain is to keep these in registers, which requires inlining first.

### Limits

- Two small programs. With larger ones, inlining everything grows faster than here.
- Calls that the interpreter makes by itself for literals such as `["a": 1]` are missing in the graph. In the parser, these are 2,000 of 5 million calls.
- The number of calls says nothing about time.

## Sources

1. [Whole-Program Compilation in MLton](https://typeset.io/pdf/whole-program-compilation-in-mlton-38gjrtl1sf.pdf)
2. [JDK-8366118: DontCompileHugeMethods](https://bugs.openjdk.org/browse/JDK-8366118)
3. [QBE 1.3, release notes](https://c9x.me/compile/release/qbe-1.3.html)
