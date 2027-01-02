# Kilan

A general-purpose programming language for human and AI-assisted software engineering. Nothing left to remove.

**Status:** design and first prototype. Parser, name resolution, the type checker and an interpreter work.

- [Kilan Core](docs/Kilan-Core.md) — the minimal specification; §1 names what the prototype does not implement yet
- [Generics](docs/Generics.md) — the model of generics and how it was chosen, with a [comparison of languages](docs/Generics-Models.md)
- [Memory model](docs/Memory-Model.md) — values, references and resources
- [Texts, characters and bytes](docs/Text-Models.md) — comparison of languages and decision
- [Files](docs/File-Models.md) — comparison of languages and decision
- [CSV](docs/CSV-Models.md) — comparison of libraries and decision
- [Formatter and interfaces](docs/Format-Models.md) — comparison of tools and decision
- [Language blocks](docs/Block-Models.md) — HTML, SQL and long texts in a program: comparison of languages and decision; not implemented
- [Architecture rules](docs/Architecture-Models.md) — comparison of tools, and why circular imports are allowed
- [Packages](docs/Package-Models.md) — comparison of languages and decision; not implemented; [versions](docs/Version-Models.md) and [foreign functions](docs/Foreign-Models.md) as well. [Numeric libraries and views](docs/Tensor-Models.md) — decided, not implemented
- [Concurrency](docs/Concurrency.md) — tasks and common state
- [Backends](docs/Backends.md) — working paper, mostly not decided
- [Roadmap](docs/Roadmap.md) — content of the library and work packages
- [Language design specification](docs/Kilan-Specification-v0.1-draft.md) — the first draft with the goals; older than Core

## Build

Requires JDK 21 or later and Maven.

```sh
mvn verify
java -jar target/kilan.jar check example
java -jar target/kilan.jar run example
java -jar target/kilan.jar test example
java -jar target/kilan.jar api example policy
java -jar target/kilan.jar format example
```

`check` takes the root directory of a program or a single file. It reports syntax errors, names that are unknown, not visible, ambiguous or used in the wrong place, and wrong types, one per line, and exits with 1 if there are any. The types of a file are checked once it has no other errors.

`run` checks the program and then calls `main` in `main.kl` or in the given file. Everything behind the name of the program belongs to it. The exit code is 1 after an error that nobody handled, and 3 after a defect.

`test` runs the tests that are not known to be green, `verify` those that may reach the outside world. A second name chooses a module or a single test: `test example policy.creation`. With `--unreached` both list the functions that no test reaches; `verify --changed` skips what is green and unchanged. The exit code is 1 if a test is red.

`api` prints what a module offers, or with `--uses` what it uses from others and where an error can leave its functions. `format` brings files into the common form and names those that it has changed; with `--check` it only names them and exits with 1 if there are any.

## Structure

| Part of `dev.kilan` | Task |
|---|---|
| `syntax`: `TokenPattern`, `LexerContext`, `Lexer` | Regular expressions per context, tokens, significant line breaks |
| `syntax`: `Parser` | Recursive descent, binding strengths for operators, recovery after errors |
| `syntax`: `Ast` | Syntax tree |
| `syntax`: `Formatter`, `SourceText` | Layout from the tokens; the text of declarations |
| `names`: `Program`, `Module`, `Package`, `ModuleSettings`, `Resolver` | Modules, `module.toml`, visibility and the meaning of names |
| `types`: `Types`, `TypeChecker`, `Coverage`, `Services`, `Flow`, `Lifetimes`, `Reach` | Which type fits where, the types of all expressions, cases that a `match` leaves out, where services come from, which changes are lost, which iterators are used up, what would outlive a resource, what can influence a test |
| `run`: `Interpreter`, `Value`, `Place` | Runs the syntax tree; copies a value only when somebody changes it while others still hold it |
| `api`: `Interface`, `Uses` | What modules offer and what they use |
| `tests`: `TestRun`, `GreenTests` | Runs tests and remembers which were green |
| `skl` (resources) | Standard Kilan Library, written in Kilan |

`SpecificationTest` parses every example in the specification, so the document and the parser cannot drift apart.

[`example`](example) is a small insurance application that follows [Recursive Modulith](https://github.com/ferderer/recursive-modulith).
