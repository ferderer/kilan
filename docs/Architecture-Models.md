# Models of Architecture Rules

**Working paper · 2027-01-02 · decided; package D4**

Question: which rules about imports does a project need beyond visibility, where are they written, and are circular imports allowed?

✔ marks what was measured with other projects, ⚙ what was tried with the prototype. The programs are in `docs/measurements/architecture`.

## 1. What others do

| | How | What it checks |
|---|---|---|
| **Go** | The compiler | No circle between packages, without exception [1] |
| **ArchUnit** | Tests in Java, freely programmed | Everything that bytecode shows; each project writes its rules itself |
| **Spring Modulith** | A test with fixed rules | No circles between modules, access only to the public part, allowed dependencies on request [2] |
| **import-linter** (Python) | A file with settings | Layers, forbidden imports, independence, and no circles between siblings on every level [3] |
| **Packwerk** (Ruby) | A file with settings in each package | Declared dependencies without circles; the check of privacy was removed in version 3.0 [4] |

Two experiences:

- **A check that comes late is hard to satisfy.** Packwerk kept known violations in lists. They grew faster than anybody could work them off [4].
- **Circles grow together.** Rob Pike argues that a graph without circles is cheap to keep, while the block that circles form over the years is hard to take apart [1]. §3 shows such blocks.

## 2. What is left for Kilan

[Recursive Modulith](https://github.com/ferderer/recursive-modulith) has seven rules in ArchUnit and one test of Spring Modulith. Its deliberate violations were written in Kilan (`violations.sh`):

| Rule | In Kilan |
|---|---|
| `common` is visible only in its own context | Error ⚙: `'PolicyDraft' is not visible here (it is visible only in 'policy/')` |
| Contexts use only the service and the events of each other | The same: everything else lies deeper |
| Nobody imports from `config` | Error ⚙: a `provide` function cannot be imported, and nothing else there needs `pub` |
| A use case does not use another one | Error ⚙, as long as it has no `pub`. It needs none: it contributes its route with `provide` ⚙, and `kilan api` shows that nothing is offered |
| `config` exists only at the top | Accepted ⚙. A `provide` function has the same effect everywhere, so nothing depends on it |
| Repositories are in `common/persistence` | Accepted. Who can use them is decided by `pub`; the rest is a matter of names |
| Only use cases begin transactions (two rules) | No rule about imports. A transaction is a `with`, and access to the database stands in the signature |
| **No circles** | **Accepted ⚙:** `policy` and `claims` can import from each other |

Visibility covers what is about access. **Of the rules about imports, only the one about circles is left.**

**Layers and forbidden imports** need nothing new, either. A directory with `module.toml`, a name and `[dependencies]` can import only what it names (Core §11.4):

```toml
# domain/module.toml
name = "dev.example.domain"
```

If `domain` then imports from `persistence`, this is an error ⚙: `the package 'app.domain' cannot import 'persistence' (add 'app.persistence' to its dependencies)`. Negotex demands the same of `ops`, which must stay free of Spring, with a plug-in for Maven.

## 3. Circles in practice

There are two ways to count. Between **modules**, every directory stands for itself. On one **level**, a directory includes everything below it, and only directories with the same parent are compared; what happens between a directory and those below it does not count.

| | Modules | In a circle | Directories in a circle on their level |
|---|---:|---:|---:|
| hibernate-core | 344 | 326 | 193 |
| tomcat-embed-core | 78 | 38 | 17 |
| kafka-clients | 70 | 48 | 23 |
| h2 | 58 | 49 | 26 |
| jgit | 54 | 45 | 26 |
| archunit | 41 | 12 | 4 |
| postgresql | 37 | 24 | 15 |
| lucene-core | 35 | 29 | 9 |
| assertj-core | 25 | 22 | 11 |
| jackson-databind | 23 | 21 | 18 |
| **spring-core** | 58 | 10 | **0** |
| **spring-context** | 58 | 0 | **0** |
| **spring-web** | 57 | 8 | **2** |
| guava | 16 | 0 | 2 |
| junit-jupiter-engine | 8 | 0 | 0 |

✔ (`jars.sh`). In the projects of the author, Negotex and Recursive Modulith have none, Guard4j one on a level: `autoconfigure` and `internal` (`sources.py`).

- **In ten of these fifteen libraries, more than a quarter of the packages are in a circle.** In nine of them, it is about half or more, up to 95 %. Nobody can use or understand one of these packages without the others.
- **Spring shows that it works without them.** Its packages are as many, and on their level almost none is in a circle.
- **Circles between a directory and its parent are normal.** All of `spring-core` are of this kind. In `example`, `policy.creation` imports `PolicyCreated` from `policy`. Counting modules would forbid that `policy` in turn uses something from `policy.creation`.

The library of Kilan has such a circle as well ⚙: `algorithms`, `collections`, `iteration` and `memory`. In the compiler, `names` and `types` import from each other.

**A circle of imports need not be a circle of calls.** Of the 69 circles on a level, 3 are a circle of calls as they stand in the source. If every method that could override the called one counts, it is at most 50. In at least 19 of them, nothing is recursive: different functions call each other ✔ (`calls.py`, from bytecode).

## 4. Which circles are plausible

| Case | In Kilan today | Without the circle |
|---|---|---|
| **Two contexts ask each other.** `claims.filing` asks `policy` whether a policy exists, `policy.cancellation` asks `claims` whether there are claims | Runs ⚙. Between modules this is no circle, so even Go would accept it | `policy` declares a trait `PolicyUse`, `claims` provides it ⚙: one more file with 15 lines, and a trait with one implementation |
| **Types name each other.** `Customer` has an `Option<OrderId>`, `Order` has a `CustomerId` | Runs ⚙ | The identifiers move to a third directory, away from what they identify |
| **Real recursion,** such as expressions and blocks in a parser | Runs | Both belong into the same directory |
| **Two services need each other when they are created** | Error already ⚙: `'policies', which needs 'claims', which needs itself` | The same |

None of them is unavoidable: one directory for both always removes the circle. But the first two are natural, correct, and the way out makes them longer without making them better.

**What a circle does not cause in Kilan:** modules have no state, so there is no order in which they are initialised. What is wrong at run time, services in a circle, is found already.

**What it does cause:** neither of the two directories can be understood, tested or taken out alone. This is a matter of structure, and it becomes one of size: two contexts in a circle are harmless, 323 packages are not.

## 5. Variants

| | Variant | For | Against |
|---|---|---|---|
| **A** | **Circles are forbidden only between named modules** | Decided already (Core §11.4), no new rule. The project decides where a boundary is worth it | Without named modules, nobody is warned |
| B | The compiler forbids circles on every level | One rule without settings; prevents blocks | Rejects correct programs as in §4, more strictly than Go |
| C | The compiler forbids circles between modules, as in Go | Simplest to explain | Forbids a directory and its parent to use each other; does not find the first case of §4 |
| D | A table with rules in the settings, as in import-linter | Every project decides | A second language for rules, although §2 leaves only one rule |
| E | Tests in Kilan, as with ArchUnit | Everything can be checked | The library would have to offer the whole program as data. No rule needs it today |

**Decided: A,** without a table of rules and without tests for architecture.

- A compile error is for what is wrong. A circle of imports is a decision about structure, and the compiler cannot know whether it is a good one.
- Whoever wants the boundary draws it: a directory with a name imports only what stands in its `[dependencies]`, and those have no circles. Everything that it uses from the project needs a name as well, such as `common`.
- Imports that only tests need do not count: they stand in `[test-dependencies]`, where circles are allowed.
- In doubt, a rule is left out.

Against it speaks that B could hardly be introduced after version 1.0, because it would break programs. What remains possible is a check outside of the compiler, as it knows all imports.

## 6. What follows

- **No code in the compiler.** Names and `[dependencies]` come with C3.
- **Layers** are named modules with `[dependencies]` (Core §11.3 and §11.4).
- **Recursive Modulith** forbids circles between contexts. In Kilan, a project that wants this gives its contexts names.
- **The circle in the library can stay.** Removing it was tried (`library.patch`, against commit `5a34b55`: 40 lines in 13 files, all 692 tests green), and one part is useful without the rule: `sort` on a `Buffer` instead of a `Vector` is twice as fast in the interpreter, 20,000 numbers in 0.95 s instead of 2.05 s ⚙ (`sort.kl`).

## Sources

1. [Go, issue 30247 on import cycles](https://golang.org/issue/30247)
2. [Spring Modulith, verification](https://docs.spring.io/spring-modulith/reference/2.0/verification.html)
3. [import-linter, contract types](https://import-linter.readthedocs.io/en/latest/contract_types/), [acyclic siblings](https://import-linter.readthedocs.io/en/latest/contract_types/acyclic_siblings/)
4. [A Packwerk retrospective](https://railsatscale.com/2024-01-26-a-packwerk-retrospective/)
