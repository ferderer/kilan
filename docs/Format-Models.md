# Models of Formatters and Interfaces

**Working paper · 2026-12-31 · decided by the author and implemented; `Kilan-Core.md` §2 and §11 have the rules**

Questions: who decides where a line breaks, the formatter or the author? And what does `kilan api` show?

✔ marks what was tried: gofmt 1.27, rustfmt 1.11, Prettier 3.10, Black 26.5, and Kilan with a throwaway program (`docs/measurements/format`).

## 1. Who decides about line breaks

| Case | gofmt ✔ | rustfmt ✔ | Prettier ✔ | Black ✔ |
|---|---|---|---|---|
| Limit for the length of a line | none | 100 | 80 | 88 |
| A call that the author has broken, although it fits | stays broken | joined | joined | joined |
| A call that is too long | stays long | one argument per line | one argument per line | one argument per line |
| Short function on one line | stays | broken | broken | broken |
| `if a > b { return a }` on one line | broken | broken | broken | broken |
| A way for the author to demand a break | every break | – | a break after `{` of an object | a comma at the end |
| Several blank lines in a function | one | one | one | one |

Two results of trying them:

- **A small change can alter many lines.** If a name becomes one letter longer and the call no longer fits, rustfmt and Prettier change 7 lines of the diff, Black 4, gofmt always 2 ✔.
- **A limit can give up silently.** With one text that is longer than the limit, rustfmt left the whole statement as it was, wrong spaces included, and reported success ✔.

Prettier and Black therefore let the author demand a break. Width alone does not know what belongs together.

## 2. The existing code

53 files in `src/main` and `example`, 3,525 lines ✔:

| Finding | Number |
|---|---|
| Blocks on one line: functions, `if`, loops, `impl` | 370 |
| Blocks with one statement on several lines, although they would fit into 120 characters | 53 |
| Records and enums on several lines, although they would fit | 7 |
| Lines longer than 120 characters | 66 |

Whether a short block stands on one line is a choice today: `if` with a `return` usually does, a step of an algorithm often does not.

## 3. Variants

| | Variant | For | Against |
|---|---|---|---|
| **A** | **Line breaks stay, everything else is fixed,** as in gofmt | Small. Changes only what is wrong. Cannot change the meaning | The same program can have several forms; long lines stay |
| B | A width decides everything, as in rustfmt | One form for each program | Needs a printer for every construct and for comments in every place. Small changes move lines that nobody has touched |
| C | As A, but every block gets its own lines | Fewer forms | 370 places become three lines each |

**Decision: A,** with one exception for `{` (§4, rule 3).

- **It is safe by construction.** The formatter changes only spaces, indentation and blank lines, never a token and never where a statement ends. A test compares the tokens of all Kilan files after their layout was destroyed at random.
- **It suits agents.** They change a file by naming the text that is to be replaced. A formatter that moves other lines makes the text they have read outdated.
- **It is small.** The throwaway program has about 70 lines and changed 17 of the 3,525 lines ✔: each time, `{ }` became `{}`. A second run changes nothing.
- One form for each program is not needed for the tests: their hash ignores layout already (Core §12.7).
- B can follow later without making a program invalid. The way back would be as easy, but each change reformats all code.

## 4. The rules

1. Four spaces for each level. Several brackets that open on one line are one level.
2. A line that continues a statement is indented by one level: after an operator, or before `.`, `->`, `using`, `raises`, `catch`, `?` and `:`.
3. **`{` separates a head from its body** (idea of the author). If the line before is indented deeper than the start of the function or statement, `{` has its own line. Otherwise head and body would have the same indentation and look like one block. In all other cases it stands at the end of the line. rustfmt does the same after `where`. A body on one line stays: `raises E { return x }`.
4. One space around operators, after a comma and after the colon of a type; none inside of `(...)` and `[...]`, one inside of `{ ... }`, and `{}` if it is empty.
5. At most one blank line, none at the start and at the end of a file. A file ends with a line break.
6. Spaces before a comment at the end of a line stay, so that several can be aligned. gofmt aligns them itself, which changes neighbouring lines.

Not part of it: sorting imports (all are sorted already ✔), commas at the end, a limit for the length of a line. There are no settings.

**The command:** `kilan format [<directory or file>]` changes the files and names them. `kilan format --check` only names them and ends with 1 if there are any. `kilan check` does not mention the layout. A file with a syntax error is reported and left alone.

## 5. `kilan api`

| Language | What shows an interface |
|---|---|
| Go | `go doc package`: signatures and comments |
| Rust | `rustdoc` as web pages; `cargo public-api` as a list, an extension |
| Java | `javap`: signatures without comments |
| Swift | `.swiftinterface`, a file in the language itself, written by the compiler |
| Kotlin | An `.api` file in the repository, checked by a plug-in |

**Decision:** `kilan api <directory> <module>` prints Kilan, as in Swift, with the comments above the declarations:

```text
// A sequence that grows and shrinks quickly at both ends.
pub opaque record Deque<T>
// ThreadSafe, Value if T is

pub fn size<T>(self: Deque<T>) -> Int
pub fn add_first<T>(var self: Deque<T>, value: T)
impl<T> Forward<T> for Deque<T> { type Position = Int }
```

- For the whole library, this is 31 % of the characters of the source, comments included ✔: 38,000 of 122,000.
- The module stands behind the directory, as with `kilan test`: a name alone could mean either.
- A function of a trait that has a body already ends with `{ ... }`, so that whoever implements the trait knows what is left.
- It also works for `skl` and for packages.
- It lists `provide` functions, because their services are available in the whole program.
- **It adds what an opaque record hides.** Whether one is `Equatable`, `Hashable`, `Value` or `ThreadSafe` depends on its fields, which nobody else sees. An `Account` with a `Ref` inside is rejected in a task: "'Account' is not 'ThreadSafe' (it contains 'Ref<Int>')" ✔, but no signature says so before. `kilan api` therefore shows under it: `// Equatable, Hashable` ✔.

**`--uses`** prints what a module uses from others, and each place at which an error leaves a function. Core §10.1 refers to it, because a call has no marker for this. An agent then gets everything it needs for a change with one command.
