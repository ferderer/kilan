# Kilan Roadmap

**Working paper · 2027-01-02 · library and work packages. The content of the library (§1) and the division into packages (§2) are decided; what a package has to decide itself is stated there**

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
| `Vector<T>` | ✓ | With `insert`, `remove`, `add_all`, `slice`, `remove_repeated`. No `clear`: `items = []` |
| `Map<K: Hashable, V>`, `Set<T: Hashable>` | ✓ | Hashing; `Set` with `union`, `intersection`, `difference` |
| `Deque<T>` | ✓ | Two vectors, back to back, instead of a ring: a `Buffer` has no free places that a ring could leave, and removed items would stay in memory |
| `SortedMap<K: Comparable, V>` | ✓ | B+ tree with up to 32 entries per node. A change after a copy renews only the nodes on one path. Ranges through positions: `between`, `lower_bound`, `upper_bound` |
| `SortedSet<T: Comparable>` | ✓ | The keys of a `SortedMap` |
| `PriorityQueue<T: Comparable>` | ✓ | Smallest first, equal ones as added. `Reversed<T>` for the opposite order |
| `BitSet` | ○ | Later. Kilan has no operations on bits yet |

`first`, `last`, `is_empty` and `between` are functions of `Forward` and `Bidirectional`, so every collection has them.

**Hashing.** The key needs more than `Equatable`: `Map<K: Hashable, V>`.

- The compiler adds `Hashable` wherever it adds `Equatable`, from the structure of the type. An opaque record that defines `==` itself must define its hash as well, otherwise two equal keys could be in different places.
- No program can look into a `HashCode`. It may therefore differ between runs, which protects a server against keys that are chosen to collide.
- **`Map` and `Set` keep the order of insertion.** Otherwise the order would change from run to run, and `test` could no longer rely on "same code, same result".

### 1.3 `skl.inspection`

Complete (✓): `TypeInfo`, `RecordInfo`, `EnumInfo`, `UnionInfo`, `Field`, `FieldValue`, `Member`, `Variant`.

### 1.4 `skl.iteration`

Complete (✓). These need only one pass, so they are functions of `InputIterator`: `map`, `filter`, `fold`, `collect`, `any`, `all`, `count`, `min_by`, `max_by`, `take`, `skip`, `zip`, `flat_map`, `with_index`.

- `any` and `all` stop at the first answer, `zip` ends with the shorter iterator, `min_by` and `max_by` return the first of several.
- Left out by rule 3: `none`, `count_if`, `minmax_element`.
- A plain `min()` cannot be a function of the trait, because it would have to require more of `T` than the trait does ⚙. `min_by(n => n)` does the same.

### 1.5 `skl.algorithms`

Complete (✓). These need positions: `find`, `find_if`, `lower_bound`, `upper_bound`, `binary_search`, `swap`, `swap_elements`, `reverse`, `fill`, `partition`, `is_sorted`, `sort`, `sort_by`, `sort_with`.

- All sorting is stable, so there is no second function for it. It needs only `Writable`, not `RandomAccess`: a stable sort works on a copy in any case.
- `unique` is `remove_repeated` of `Vector`: in C++, the function leaves rubbish at the end.
- `ordering.then(next)` joins several keys.
- When an example needs them: `rotate`, `stable_partition`, `nth_element`, `equal_range`.

### 1.6 `skl.time`

| Candidate | State | Proposal |
|---|---|---|
| `Duration` | ✓ | Signed. Exact time only; days and months are functions of `Date` |
| `Instant` | ✓ | A point in time, independent of any place |
| `Date`, `Time` | ✓ | Calendar and clock without a place |
| `DateTime` | ✓ | **Without a time zone:** `Date` and `Time` together |
| Time zones | ○ | Separate and later: `TimeZone` and conversion between `Instant` and `DateTime`. The rules change several times a year and need a database, which only the JVM brings along. A `DateTime` can exist twice or not at all when clocks change, so the conversion must say what happens then |
| `Clock` | ✓ | Service with `now()`, and `uptime()`, which never goes back |

Text and JSON use ISO 8601.

### 1.7 `skl.log`, `skl.concurrent`, `skl.files` and `dev.kilan.http`

| Candidate | State | Proposal |
|---|---|---|
| `Logger` | ○ | Service with `default provide`. Message and the existing `Context`: `log.info("saved", ["id": 7])`. `print` becomes a service as well, which ends the exception in Core §1 |
| `HttpRequest` and client | ○ | `HttpRequest`, `HttpResponse`, `Url` and a service `HttpClient`. **As the package `dev.kilan.http`: provided by us, but not part of the SKL.** Without the JVM it needs TLS. It is also a good first example of an external package. The server is another package |
| `Shared<T>`, `Channel<T>` | ◐ | With the bound `ThreadSafe`, as named in `Concurrency.md`. `Channel` later |
| `parallel_map`, `parallel_each` | ✓ | Yes, with `both` and `within`. No `first_of`: its result would depend on time |
| `AtomicInt` | ○ | When a measurement asks for it |
| `skl.files` | ✓ | `Files`, `Console`, `Path`, `lines`, `texts`, `memory_files`. Later, with a database: access in the middle of a file (`File-Models.md` §5) |

### 1.8 Missing in the list

| Module | Content |
|---|---|
| **`skl`, texts** | ✓ `contains`, `starts_with`, `ends_with`, `split`, `lines`, `trim`, `replace`. Upper and lower case come with the graphemes, because both need the tables of Unicode |
| **`skl`, numbers** | Done, except for operations on bits as functions. They come with the first program that needs them, such as SHA-256 (`Number-Models.md` §7) |
| **`skl`, `Option`** | ✓ `map`. No function that returns the value or raises an error: `match` calculates the error only when needed |
| **`skl.csv`** | ✓ `read_csv`, `csv_rows`, `FromCsv`. Writing comes with the first program that needs it; it has to decide about formulas (`CSV-Models.md` §1.6) |
| **`skl`, `System`** | Number of processors |
| **`skl.memory`** | ✓ `View<T>`, a part of a `Buffer` without a copy (Core §8.4) |
| **`skl.blocks`** | `BlockProcessor` for texts in backticks (Core §12.11). The processors for HTML and SQL are packages |
| **`skl.random`** | Service `Random`, also needed for identifiers such as UUIDs |
| Later | Hashes such as SHA-256, Base64, graphemes with upper and lower case, regular expressions |

## 2. Work packages

Each package is made for one chat. It ends with code, tests, an updated `Kilan-Core.md` and one line in the table of section 3.

### Group A: can start at once, independent of each other

**A1 Texts.** Functions of §1.8, `Option` included.
*Done when* a field of a CSV file is split, trimmed and quoted without a loop over characters. The JSON writer keeps its loop, which is about three times as fast (`Text-Models.md` §8.5).

**A2 Iterators and algorithms.** §1.4 and §1.5.
*Done when* `sort` of 10,000 elements is stable and tested against a simple reference, and every function in `skl.algorithms` states the weakest trait that it needs.

**A3 Hashing.** `Hashable` in the compiler; `Map` and `Set` with hashing, order of insertion and `remove`.
*Done when* inserting takes the same time per entry for 500 and 50,000 entries.

**A4 Numbers.** `Decimal` with 34 digits, `Float` as a second type, rounding, conversions. Starts with a comparison of languages.
*Done when* `10.0 / 3.0` and the sum of 1,000 amounts have a defined result on every backend.

**A5 Concurrency, decisions.** Way of starting tasks, `ThreadSafe`, `task fn`, cancellation, `guard`, `Shared`, and what happens to a failure in `cleanup` (Core §12.6).
*Done when* the rules stand in Core.

### Group B: builds on A

**B1 More collections** (needs A2, A3). `Deque`, `SortedMap`, `SortedSet`, `PriorityQueue`, and what `Vector` lacks.
*Done when* `SortedMap` is tested with random changes against a sorted `Vector`.

**B2 Files and streams** (needs A5 for failures in `cleanup`). Comparison of languages, then `skl.files`, standard input and output, arguments, `IoError`. Uses the foreign functions of the interpreter.
*Done when* a file of 100 MB can be copied without being in memory as a whole.

**B3 Time** (needs A1). `Duration`, `Instant`, `Date`, `Time`, `DateTime`, `Clock`. No time zones.
*Done when* the calendar is tested over 400 years and every type survives text and JSON.

**B4 CSV to JSON** (needs A1, A4, B2). The first real program, experiment 1 of the language design specification, with `skl.csv`.
*Done when* it runs with constant memory, and two questions are answered: is the binding to resource scopes too strict (`Memory-Model.md` §7, point 1), and what is missing in the language.

**B5 Log and output** (needs B2, B3). `Logger`, `print` as a service.

**B6 Views.** `View<T>` in `skl.memory`: a part of a buffer without a copy. `slice` returns it and is no longer a foreign function (`Tensor-Models.md` §4).
*Done when* lines are read from a file without copying bytes that do not change, and `View` is tested with random parts against copies. Core §8.4 has the rule.

### Group C: concurrency and the outside

**C1 What may enter a task** (needs A5). `task fn`, `ThreadSafe` and `guard` in the compiler and the interpreter.
*Done when* the acceptance cases C-89 to C-92, C-95 and C-99 hold.

**C2 `skl.concurrent`** (needs C1). `parallel_map`, `parallel_each`, `both`, `Shared`, cancellation, and tasks one after another in a `test`. Services that a task needs are built before it starts. `within`, `Channel` with the first program that needs it.
*Done when* C-93, C-94 and C-96 hold, also under load with real parallelism.

**C3 External packages and foreign functions.** How a program obtains a package (`Package-Models.md`), which version is chosen (`Version-Models.md`), and how a foreign function is connected to its implementation (`Foreign-Models.md`). Core §11 has the rules. Four parts, one after the other, because each one changes the names, the settings or the services that the next one needs:

**C3.1 Projects and visibility.** `project.toml`, `app.toml`, `package.toml` and `module.toml`, each with what fits its kind. Names of modules from the nearest named module, borders of projects, what a command works on. `[dependencies]` with `"project"` and with a directory, circles included, `[test-dependencies]`, and which `provide` functions count.
*Done when* C-150 to C-156 and C-163 hold, and the SKL and `example` use the new files.

**C3.2 Foreign functions and access** (needs C3.1). A Java file beside the Kilan file, compared with the declarations, translated and cached; `foreign = true` disappears, also for `impl ThreadSafe`. Files, clock and environment leave the interpreter. `[uses]` and `[replaces]`, because access is counted from the packages with foreign functions.
*Done when* C-160 to C-162 and C-164 to C-167 hold, C-161 without `[overrides]`, and `skl.files` reaches the operating system through a Java file beside it.

**C3.3 Versions** (needs C3.2). Everything that reads a store, which can be a directory: choosing versions in rounds, `app.lock` and `project.lock`, checksums over the content, the common cache, `[overrides]`, `[sources]`, `[java]`, the oldest version of Kilan, and the commands `add`, `update` and `dependencies`. In addition, functions of a type and a trait with the same name, because otherwise a new version could change the output without a message.
*Done when* C-157 to C-159, C-161 for `[overrides]`, and C-168 hold, and the choice is tested with random stores against `docs/measurements/packages/resolve.py`.

**C3.4 Store and `publish`** (needs C3.3). Everything that writes: `install` with `"local"`, the archive with `include`, `publish` with the comparison of interfaces, `withdraw`, and the central store `packages.kilan.dev` with its accounts.
*Done when* a package is published, used by a program on another computer, and withdrawn, and `publish` judges the 24 changes of `docs/measurements/packages/changes.py` as `Version-Models.md` §2 does.

**C4 `dev.kilan.http`, client** (needs C2, C3). First external package, provided by us.

**C5 Web server** (needs C4, and D6 for pages in HTML). A failed task must then also interrupt an iterator that waits, such as one for connections. Experiment 5: routes, requests, defects as status 500.

**C6 `dev.kilan.onnx`, JVM** (needs C4). Models for machine learning through ONNX Runtime (`Tensor-Models.md`).
*Done when* a network gives the same numbers as in Python.

### Group D: compiler and tools

**D1 Intermediate form** (needs C1, C3). Draft, then translation of the interpreter's tree into it. `Backends.md` has the measurements.

**D2 Backends** (needs D1). JVM first, because everything foreign already exists there. Then QBE, then WASM for the playground.

**D3 Formatter and `kilan api`.** Independent.
*Done when* all Kilan files of the repository have the form of the formatter, and a module can be used without reading its source.

**D4 Architecture rules.** Which imports are allowed, circular ones included. Starts with a comparison. Independent, but its settings have to fit the files of C3.

**D5 Last rules of the language.** All six comparisons through traits, `as` in imports for names that are taken, no `UnionInfo` for a union with two equal names (`Block-Models.md` §7). Independent.
*Done when* Core contains them, and no rule in Core is open except those for modules.

**D6 Blocks** (needs D5). `BlockProcessor` in `skl.blocks`, texts in backticks, `parse` while compiling, and the formatter (`Block-Models.md` §3 and §5). Core §12.11 has the rules. The processor for HTML is the package `dev.kilan.html`, which the web server (C5) uses first.
*Done when* the page of the trial gives the same output as Okygraph, and an attribute without a value is left out.

### Later

Time zones, graphemes, upper and lower case, `Array<T, 7>`, `BitSet`, `AtomicInt`, incremental `check`.

### Small decisions without a package

The rules for the visibility of modules (Core §11.3) are still a candidate. Their condition, a library written in Kilan, is met; they are confirmed after C3, which can still change them.

### When the language is finished

Two stages: **complete** when no rule is open any more, and **frozen** with version 1.0, after C5 and D2. From then on, no update breaks an old program (`Block-Models.md` §9). The first stage needs D6, and the rules for the visibility of modules after C3.

## 3. Order and state

What is left, and what it waits for:

```text
B5 Log                          can start
D4 Architecture rules           can start
D6 Blocks ─────────────────────────────┐
C3 Packages ──┬──> C4 HTTP client ──┬──┴──> C5 Web server
              │                     └─────> C6 ONNX
              └──> D1 Intermediate form ──> D2 Backends
```

| Package | State |
|---|---|
| A1 | Done; Core §3.3, reasons in `Text-Models.md` §8 |
| A2 | Done; Core §8.1 and §8.3 |
| A3 | Done; Core §5 and §4.1 |
| A4 | Done; Core §3.4, reasons in `Number-Models.md` |
| A5 | Done; Core §12.8, reasons in `Concurrency.md` |
| B1 | Done; Core §8.2 and §8.5 |
| B2 | Done; Core §12.9, reasons in `File-Models.md` |
| B3 | Done; Core §3.5, reasons in `Time-Models.md` |
| C1 | Done; Core §12.8 |
| C2 | Done, without `Channel`; Core §12.8 |
| B4 | Done, reading only; Core §12.10, reasons in `CSV-Models.md` |
| B6 | Done; Core §8.4, reasons in `Tensor-Models.md` §4 |
| D3 | Done; Core §2 and §11, reasons in `Format-Models.md` |
| D5 | Done; Core §9 and §11, reasons in `Block-Models.md` §7 |
| C3.1 to C3.4, D6 | Decided and described in Core, not implemented |
| All others | Not started |

## 4. Rules for parallel chats

`CLAUDE.md` in the repository has the rules for branches: `main` is protected, one branch per package such as `work/a1-texts`, always from the current `origin/main`. The documents in `docs` are the original, the ones here a copy. In addition:

- Two places collide regularly: the list of library files in `Program.java`, and `Kilan-Core.md`. Whoever comes second adapts both while rebasing.
- Only one chat at a time changes the type checker.
- A package that needs a design decision starts with a comparison and a proposal, not with code.
