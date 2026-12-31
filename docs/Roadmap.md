# Kilan Roadmap

**Working paper · 2026-12-31 · library and work packages. The content of the library (§1) and the division into packages (§2) are decided; what a package has to decide itself is stated there**

Section 1 compares the candidates of the author with the Standard Kilan Library (SKL) as it is. Section 2 divides all open work into packages that can be done in separate chats. ⚙ marks what was tried with the prototype.

State: ✓ exists · ◐ exists, but incomplete · ○ missing

## 1. The library

### 1.1 Rules for what belongs into it

1. **It works on every backend,** or it says that it does not. What needs a large foreign implementation, such as TLS or the time zone database, becomes a package of its own.
2. **One pass is enough: function of `InputIterator`,** so that it can be chained. **Positions are needed: function in `skl.algorithms`.** Nothing exists in both.
3. **Nothing that is a short combination of others:** `none(f)` is `!any(f)`, `count_if(f)` is `filter(f).count()`.
4. What reaches the outside world is a service. A `test` can then replace it.
5. Names are written out: `skl.algorithms`, not `skl.algo`.

### 1.2 `skl.collections`

| Candidate | State | Proposal |
|---|---|---|
| `Vector<T>` | ◐ | Add `insert`, `remove`, `first`, `last`, `clear`, `slice` |
| `Map<K: Hashable, V>` | ✓ | With hashing, `contains` and `remove` (package A3) |
| `Set<T: Hashable>` | ✓ | The same, and `union`, `intersection`, `difference` |
| `Deque<T>` | ○ | Yes, a ring in a `Buffer`; `RandomAccess` |
| `SortedMap<K: Comparable, V>` | ○ | Yes, as a B+ tree. Suits values: a change after a copy creates only the nodes along one path. Its reason to exist are ranges: `from(key)`, `between(a, b)` |
| `SortedSet<T: Comparable>` | ○ | Yes, a thin layer over `SortedMap` |
| `PriorityQueue<T: Comparable>` | ○ | Yes, the smallest first. For the reverse order, a record `Reversed<T>` ⚙, not a function in a field: with one, the queue would be no `Value` |
| `BitSet` | ○ | Later. Kilan has no operations on bits yet |

**Hashing.** The key needs more than `Equatable`: `Map<K: Hashable, V>`.

- The compiler adds `Hashable` wherever it adds `Equatable`, from the structure of the type. An opaque record that defines `==` itself must define its hash as well, otherwise two equal keys could be in different places.
- No program can look into a `HashCode`. It may therefore differ between runs, which protects a server against keys that are chosen to collide.
- **`Map` and `Set` keep the order of insertion.** Otherwise the order would change from run to run, and `test` could no longer rely on "same code, same result".

### 1.3 `skl.inspection`

Complete (✓): `TypeInfo`, `RecordInfo`, `EnumInfo`, `UnionInfo`, `Field`, `FieldValue`, `Member`, `Variant`.

### 1.4 `skl.iteration`

These need only one pass, so they become functions of `InputIterator`:

| Candidate | State | Proposal |
|---|---|---|
| `fold` / `accumulate` | ✓ | Only `fold` |
| `map`, `filter`, `collect` | ✓ | |
| `any`, `all` | ○ | Yes; they stop at the first answer |
| `count` | ○ | Yes, without an argument |
| `none`, `count_if` | – | Leave out (rule 3) |
| `min_element`, `max_element` | ○ | As `min_by(key)` and `max_by(key)` ⚙. A plain `min()` cannot be a function of the trait, because that would have to require more of `T` than the trait does ⚙ |
| `minmax_element` | – | Leave out; it only saves comparisons |
| `take`, `skip`, `zip`, `flat_map`, `with_index` | ○ | Missing in the list, needed often |

### 1.5 `skl.algorithms`

| Candidate | State | Proposal |
|---|---|---|
| `find`, `lower_bound`, `swap`, `swap_elements`, `reverse` | ✓ | |
| `find_if` | ○ | Yes |
| `upper_bound`, `binary_search` | ○ | Yes. `binary_search` returns the position as an `Option` |
| `equal_range` | – | Leave out: `lower_bound` and `upper_bound` |
| `sort`, `sort_by`, `is_sorted` | ○ | Yes. **`sort` is stable**, so there is no second one. `sort_by(var items, c => c.name)` takes a key |
| `sort_with` | ○ | Takes a comparison, for several keys. Needs `Ordering.then(...)` |
| `partition` | ○ | Yes, `sort` can use it as well |
| `fill` | ○ | Yes |
| `unique` | ○ | Yes, as `remove_repeated` for a `Vector`: in C++, the function leaves rubbish at the end |
| `rotate`, `stable_partition`, `nth_element` | – | When an example needs them |

### 1.6 `skl.time`

| Candidate | State | Proposal |
|---|---|---|
| `Duration` | ○ | Signed. Exact time only; months and years are functions of `Date` |
| `Instant` | ○ | A point in time, independent of any place |
| `Date`, `Time` | ○ | Calendar and clock without a place |
| `DateTime` | ○ | **Without a time zone:** `Date` and `Time` together |
| Time zones | ○ | Separate and later: `TimeZone` and conversion between `Instant` and `DateTime`. The rules change several times a year and need a database, which only the JVM brings along. A `DateTime` can exist twice or not at all when clocks change, so the conversion must say what happens then |
| `Clock` | ○ | Service with `now()`, and one function that measures elapsed time and never goes back |

Text and JSON use ISO 8601.

### 1.7 `skl.log`, `skl.concurrent`, `skl.fs` and `dev.kilan.http`

| Candidate | State | Proposal |
|---|---|---|
| `Logger` | ○ | Service with `default provide`. Message and the existing `Context`: `log.info("saved", ["id": 7])`. `print` becomes a service as well, which ends the exception in Core §1 |
| `HttpRequest` and client | ○ | `HttpRequest`, `HttpResponse`, `Url` and a service `HttpClient`. **As the package `dev.kilan.http`: provided by us, but not part of the SKL.** Without the JVM it needs TLS. It is also a good first example of an external package. The server is another package |
| `Shared<T>`, `Channel<T>` | ○ | With the bound `ThreadSafe`, as named in `Concurrency.md`. `Channel` later |
| `parallel_map`, `parallel_each` | ○ | Yes, with `both`, `first_of` and `within` |
| `AtomicInt` | ○ | When a measurement asks for it |
| `skl.fs` | ○ | Open: comparison of languages first. `Path`, reading and writing bytes and text, directories, writing that replaces a file only when it is complete |

### 1.8 Missing in the list

| Module | Content |
|---|---|
| **`skl`, texts** | The largest gap: a `String` has only `is_empty`, `bytes`, `chars`, `to_int` and `to_decimal`. Missing: `contains`, `starts_with`, `ends_with`, `split`, `lines`, `trim`, `replace`, upper and lower case |
| **`skl`, numbers** | `abs`, `min`, `max`, `clamp`; rounding of `Decimal`; operations on bits as functions |
| **`skl`, `Option`** | `map`, and a way to get the value or raise an error |
| **`skl.csv`** | Reading and writing records through `RecordInfo`, like `skl.json` |
| **`skl`, `System`** | Arguments of the program, standard input and output, number of processors |
| **`skl.random`** | Service `Random`, also needed for identifiers such as UUIDs |
| Later | Hashes such as SHA-256, Base64, graphemes, regular expressions |

## 2. Work packages

Each package is made for one chat. It ends with code, tests, an updated `Kilan-Core.md` and one line in the table of section 3.

### Group A: can start at once, independent of each other

**A1 Texts.** Functions of §1.8, `Option` included. Decide: do they work on `Char` and accept only text, or also conditions; how upper and lower case treat `ß`.
*Done when* the JSON writer and the CSV reader need no loops over characters for simple tasks.

**A2 Iterators and algorithms.** §1.4 and §1.5, `sort` included.
*Done when* `sort` of 10,000 elements is stable and tested against a simple reference, and every function in `skl.algorithms` states the weakest trait that it needs.

**A3 Hashing.** `Hashable` in the compiler; `Map` and `Set` with hashing, order of insertion and `remove`.
*Done when* inserting takes the same time per entry for 500 and 50,000 entries.

**A4 Numbers.** Precision and rounding of `Decimal` (Core §15, point 2), functions of §1.8, operations on bits. Starts with a comparison of languages.
*Done when* `10.0 / 3.0` and the sum of 1,000 amounts have a defined result on every backend.

**A5 Concurrency, decisions.** Points 1 to 5 of `Concurrency.md` §9: way of starting tasks, `ThreadSafe`, `task fn`, cancellation, `guard`, and what happens to a failure in `cleanup` (Core §12.6). Running in another chat.
*Done when* the rules stand in Core.

### Group B: builds on A

**B1 More collections** (needs A2, A3). `Deque`, `SortedMap`, `SortedSet`, `PriorityQueue`, and what `Vector` lacks.
*Done when* `SortedMap` is tested with random changes against a sorted `Vector`.

**B2 Files and streams** (needs A5 for failures in `cleanup`). Comparison of languages, then `skl.fs`, standard input and output, arguments, `IoError`. Uses the foreign functions of the interpreter.
*Done when* a file of 100 MB can be copied without being in memory as a whole.

**B3 Time** (needs A1). `Duration`, `Instant`, `Date`, `Time`, `DateTime`, `Clock`. No time zones.
*Done when* the calendar is tested over 400 years and every type survives text and JSON.

**B4 CSV to JSON** (needs A1, A4, B2). The first real program, experiment 1 of the language design specification, with `skl.csv`.
*Done when* it runs with constant memory, and two questions are answered: is the binding to resource scopes too strict (`Memory-Model.md` §7, point 1), and what is missing in the language.

**B5 Log and output** (needs B2, B3). `Logger`, `print` as a service.

### Group C: concurrency and the outside

**C1 Tasks in the compiler and the interpreter** (needs A5). `ThreadSafe`, `task fn`, `guard`, cancellation, `cleanup` after a defect.

**C2 `skl.concurrent`** (needs C1). `parallel_map`, `parallel_each`, `both`, `first_of`, `within`, `Shared`. `Channel` with the first program that needs it.

**C3 External packages and foreign functions.** How a program obtains a package, which version is chosen, and how a foreign function is connected to its implementation on each platform.

**C4 `dev.kilan.http`, client** (needs C2, C3). First external package, provided by us.

**C5 Web server** (needs C4). Experiment 5: routes, requests, defects as status 500.

### Group D: compiler and tools

**D1 Intermediate form** (needs C1, C3). Draft, then translation of the interpreter's tree into it. `Backends.md` has the measurements.

**D2 Backends** (needs D1). JVM first, because everything foreign already exists there. Then QBE, then WASM for the playground.

**D3 Formatter and `kilan api`.** Independent; can start at any time.

**D4 Architecture rules.** Which imports are allowed, circular ones included. Independent.

### Later

Blocks for HTML and SQL, `spec`, time zones, graphemes, `Array<T, 7>`, `BitSet`, `AtomicInt`, incremental `check`.

### Small decisions without a package

These rules in Core are still candidates and have worked in the prototype. They could be confirmed together:

- A lambda captures copies and cannot change outer variables (§6).
- A local name differs from the other local names in scope (§6).
- A `Ref<City>` does not fit where a `City` is expected; `replace` exchanges the content (§3.1).
- An `impl` for an enum takes precedence over the one of its underlying type (§4.3).
- Only records and values of a trait can be provided, no bare numbers or texts (§12.2).
- `bytes.to_string()` returns an `Option<String>` (§3.3).
- If two equal keys turn up at run time, the last entry counts (§5).
- The rules for modules (§11), whose condition, a library written in Kilan, is met.

## 3. Order and state

```text
A1 Texts ──────────┬────────────> B3 Time ──> B5 Log
A4 Numbers ────────┼─> B4 CSV      ^
A2 Algorithms ─┬─> B1  ^           │
A3 Hashing ────┘       │           │
A5 Concurrency ──> B2 Files ───────┘ (B5)
       └─────────> C1 ──> C2 ──> C4 ──> C5
                   │      C3 ────^
                   └──────┴──> D1 ──> D2
```

| Package | State |
|---|---|
| A3 | Done; Core §5 and §4.1 |
| A5 | Analysis exists, decisions open |
| All others | Not started |

## 4. Rules for parallel chats

`CLAUDE.md` in the repository has the rules for branches: `main` is protected, one branch per package such as `work/a1-texts`, always from the current `origin/main`. The documents in `docs` are the original, the ones here a copy. In addition:

- Two places collide regularly: the list of library files in `Program.java`, and `Kilan-Core.md`. Whoever comes second adapts both while rebasing.
- Only one chat at a time changes the type checker: next is C1. A1, A2 and A4 hardly touch it.
- A package that needs a design decision starts with a comparison and a proposal, not with code.
