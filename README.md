# Kilan

A general-purpose programming language for human and AI-assisted software engineering. Nothing left to remove.

**Status:** design and first prototype. The parser works; there is no type checker and no way to run programs yet.

- [Kilan Core](docs/Kilan-Core.md) — the minimal specification that the prototype implements

## Build

Requires JDK 21 or later and Maven.

```sh
mvn verify
java -jar target/kilan.jar check example.kl
```

`check` reports syntax errors, one per line, and exits with 1 if there are any.

## Structure

| File in `dev.kilan.syntax` | Task |
|---|---|
| `TokenPattern`, `LexerContext`, `Lexer` | Regular expressions per context, tokens, significant line breaks |
| `Parser` | Recursive descent, binding strengths for operators, recovery after errors |
| `Ast` | Syntax tree |

`SpecificationTest` parses every example in the specification, so the document and the parser cannot drift apart.
