# Kilan

A general-purpose programming language for human and AI-assisted software engineering. Nothing left to remove.

**Status:** design and first prototype. Parser, name resolution and most of the type checker work. Errors after `raises`, services in `using` and the scope of resources are not checked yet, and there is no way to run programs.

- [Kilan Core](docs/Kilan-Core.md) — the minimal specification that the prototype implements
- [Generics](docs/Generics.md) — open questions for choosing a model of generics

## Build

Requires JDK 21 or later and Maven.

```sh
mvn verify
java -jar target/kilan.jar check example
```

`check` takes the root directory of a program or a single file. It reports syntax errors, names that are unknown, not visible, ambiguous or used in the wrong place, and wrong types, one per line, and exits with 1 if there are any. The types of a file are checked once it has no other errors.

## Structure

| Part of `dev.kilan` | Task |
|---|---|
| `syntax`: `TokenPattern`, `LexerContext`, `Lexer` | Regular expressions per context, tokens, significant line breaks |
| `syntax`: `Parser` | Recursive descent, binding strengths for operators, recovery after errors |
| `syntax`: `Ast` | Syntax tree |
| `names`: `Program`, `Module`, `Package`, `ModuleSettings`, `Resolver` | Modules, `module.toml`, visibility and the meaning of names |
| `types`: `Types`, `TypeChecker`, `Coverage` | Which type fits where, the types of all expressions, cases that a `match` leaves out |
| `skl` (resources) | Standard Kilan Library, written in Kilan |

`SpecificationTest` parses every example in the specification, so the document and the parser cannot drift apart.

[`example`](example) is a small insurance application that follows [Recursive Modulith](https://github.com/ferderer/recursive-modulith).
