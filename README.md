# Kilan

A general-purpose programming language for human and AI-assisted software engineering. Nothing left to remove.

**Status:** design and first prototype. Parser and name resolution work; there is no type checker and no way to run programs yet.

- [Kilan Core](docs/Kilan-Core.md) — the minimal specification that the prototype implements

## Build

Requires JDK 21 or later and Maven.

```sh
mvn verify
java -jar target/kilan.jar check example
```

`check` takes the root directory of a program or a single file. It reports syntax errors and names that are unknown, not visible, ambiguous or used in the wrong place, one per line, and exits with 1 if there are any.

## Structure

| Part of `dev.kilan` | Task |
|---|---|
| `syntax`: `TokenPattern`, `LexerContext`, `Lexer` | Regular expressions per context, tokens, significant line breaks |
| `syntax`: `Parser` | Recursive descent, binding strengths for operators, recovery after errors |
| `syntax`: `Ast` | Syntax tree |
| `names`: `Program`, `Module`, `Package`, `ModuleSettings`, `Resolver` | Modules, `module.toml`, visibility and the meaning of names |
| `skl` (resources) | Standard Kilan Library, written in Kilan |

`SpecificationTest` parses every example in the specification, so the document and the parser cannot drift apart.

[`example`](example) is a small insurance application that follows [Recursive Modulith](https://github.com/ferderer/recursive-modulith).
