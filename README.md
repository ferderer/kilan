# Kilan

A general-purpose programming language for human and AI-assisted software engineering. Nothing left to remove.

**Status:** design and first prototype. Parser, name resolution, the type checker and an interpreter work.

- [Kilan Core](docs/Kilan-Core.md) — the minimal specification that the prototype implements
- [Generics](docs/Generics.md) — the model of generics and how it was chosen

## Build

Requires JDK 21 or later and Maven.

```sh
mvn verify
java -jar target/kilan.jar check example
java -jar target/kilan.jar run example
java -jar target/kilan.jar test example
```

`check` takes the root directory of a program or a single file. It reports syntax errors, names that are unknown, not visible, ambiguous or used in the wrong place, and wrong types, one per line, and exits with 1 if there are any. The types of a file are checked once it has no other errors.

`run` checks the program and then calls `main` in `main.kl` or in the given file. The exit code is 1 after an error that nobody handled, and 3 after a defect.

`test` runs the tests that are not known to be green, `verify` those that may reach the outside world. A second name chooses a module or a single test: `test example policy.creation`. With `--unreached` both list the functions that no test reaches; `verify --changed` skips what is green and unchanged. The exit code is 1 if a test is red.

## Structure

| Part of `dev.kilan` | Task |
|---|---|
| `syntax`: `TokenPattern`, `LexerContext`, `Lexer` | Regular expressions per context, tokens, significant line breaks |
| `syntax`: `Parser` | Recursive descent, binding strengths for operators, recovery after errors |
| `syntax`: `Ast` | Syntax tree |
| `names`: `Program`, `Module`, `Package`, `ModuleSettings`, `Resolver` | Modules, `module.toml`, visibility and the meaning of names |
| `types`: `Types`, `TypeChecker`, `Coverage`, `Services`, `Flow`, `Lifetimes` | Which type fits where, the types of all expressions, cases that a `match` leaves out, where services come from, which changes are lost, which iterators are used up, what would outlive a resource |
| `run`: `Interpreter`, `Value`, `Place` | Runs the syntax tree; copies a value only when somebody changes it while others still hold it |
| `tests`: `TestRun`, `Reach`, `GreenTests` | Runs tests, finds what can influence them, remembers which were green |
| `skl` (resources) | Standard Kilan Library, written in Kilan |

`SpecificationTest` parses every example in the specification, so the document and the parser cannot drift apart.

[`example`](example) is a small insurance application that follows [Recursive Modulith](https://github.com/ferderer/recursive-modulith).
