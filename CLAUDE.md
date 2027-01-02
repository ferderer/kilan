# Kilan

Kilan (from *KI-Language*) is a general-purpose programming language for software that people and AI agents write and maintain together. This repository contains its specification, a checker and an interpreter in Java 21, and the Standard Kilan Library (SKL), written in Kilan. Compilers for the JVM, QBE and WASM follow.

## Principle: nothing left to remove

Something is finished when nothing more can be left out. This holds for the language, the library and the code of the compiler.

1. Every construct, function, rule and class needs a reason today, shown by a program that needs it. "Maybe later" is not one.
2. Remove before adding. A new rule that replaces two old ones is progress, a new rule beside them is not.
3. One way for each task. What is a short combination of existing parts does not become a part of its own.
4. A feature can be added later without breaking programs, but not removed. When in doubt, leave it out.
5. Measure, don't guess. Claims about speed, size and memory are measured, and the numbers are recorded with the program that produced them.
6. No dead code, no commented-out blocks, no TODOs. Comments explain the why, never the what.
7. When in doubt, the solution with less code, fewer parts and less configuration wins.

Short is not the goal. Cryptic syntax, hidden complexity in the library and code that is harder to check are not minimal.

## What Kilan is founded on

Every proposal is measured against these. A proposal that breaks one of them needs a very good reason and the decision of the author.

1. **What can be wrong is found before the program runs.** No null, exhaustive `match`, no unhandled error, no silent change of a type. Defects such as an index outside of a buffer stop the program and never read foreign memory.
2. **A signature tells the whole truth.** Errors with `raises`, access to state and to the outside world with `using`, changes with `var`. Whoever reads a call knows what can happen, without opening the body.
3. **Understanding stays local.** No module state, no inheritance, no reflection, no hidden registry. A directory is a module, and an import names every declaration.
4. **Values by default.** Assignment behaves like a copy. Shared identity exists only behind a `Ref`, and files and connections end with their scope. No lifetimes and no owners in the program.
5. **Generic code is checked once, against declared traits.** A trait is a condition on types, never the type of a value.
6. **The compiler finds out what it can.** The program does not repeat it, but the compiler shows it: services, lost changes, the way to the outside world. It never changes behaviour to be faster.
7. **The same program behaves alike everywhere and in every run.** No observable difference between backends, no order that depends on a hash code.
8. **The library has one privilege.** It is a package written in Kilan, but the compiler supplies what Kilan cannot express, such as `Buffer`. Everything else uses foreign functions like any other package. They are the only place where the guarantees of the language end.
9. **Messages are part of the language.** Each one says what is wrong, where, and how to correct it if that is certain. Both people and agents work with them.
10. **Least surprise.** If a familiar notation means the same, Kilan uses it. If it means something else, it gets another form.

The [language design specification](docs/Kilan-Specification-v0.1-draft.md) has the reasons in §1 and §2. Its examples and details are older than `Kilan-Core.md`.

## How decisions are made

- The author decides about the language. Agents analyse, propose and implement what is decided.
- An important question starts with a comparison: how do other languages solve it, what does it cost there, what follows for Kilan. Then comes a proposal with a recommendation, and only then code.
- Say plainly if an idea does not work, no matter whose it is. Try claims about the language with the prototype before stating them.
- If a rule has to be added while implementing, name it. It is marked as **Candidate** in the documents until the author confirms it. What nobody can answer yet is marked as **Open**.
- A document states what holds today. Replace outdated text, do not mark it as superseded; Git has the history. Reasons that still matter stay.

## Repository layout

| Path | Content |
|---|---|
| `docs/Kilan-Core.md` | **The specification that applies.** Rules, grammar (§13), acceptance cases (§14), open points (§15) |
| `docs/Generics.md`, `docs/Memory-Model.md`, `docs/Concurrency.md` | Reasons for the rules on traits and generics, on values, references and resources, on tasks |
| `docs/Generics-Models.md`, `docs/Text-Models.md`, `docs/Number-Models.md`, `docs/File-Models.md`, `docs/Time-Models.md`, `docs/Format-Models.md`, `docs/CSV-Models.md`, `docs/Package-Models.md`, `docs/Version-Models.md`, `docs/Foreign-Models.md`, `docs/Tensor-Models.md`, `docs/Block-Models.md`, `docs/Architecture-Models.md` | Comparisons of languages behind decisions that are made |
| `docs/measurements` | Programs behind the numbers in the documents |
| `docs/Backends.md` | Working paper; what is not marked as decided is a proposal |
| `docs/Roadmap.md` | Content of the library, work packages, their order and state |
| `src/main/java/dev/kilan/syntax` | Lexer, parser, syntax tree, formatter |
| `src/main/java/dev/kilan/names` | Modules, visibility, the meaning of names |
| `src/main/java/dev/kilan/types` | Types, services, and the analyses that follow: `Flow` (lost changes), `Lifetimes` (resources), `Reach` (what a test can reach) |
| `src/main/java/dev/kilan/run` | Interpreter |
| `src/main/java/dev/kilan/api` | `kilan api` |
| `src/main/java/dev/kilan/tests` | `kilan test` and `kilan verify` |
| `src/main/resources/dev/kilan/skl` | The library |
| `example` | A small insurance application that follows Recursive Modulith |

The documents also exist in the Claude project "Kilan", there with the prefix `Kilan-`. The ones here are the original, and a change is copied to the project.

## Build and test

JDK 21 and Maven 3.9. The only dependency is JUnit, and it stays that way: the compiler is to be written in Kilan one day.

```bash
mvn verify                                    # everything, about 30 seconds
java -jar target/kilan.jar check example      # also: run, test, verify
java -jar target/kilan.jar run program.kl     # a single file is a program, too
java -jar target/kilan.jar format src/main/resources   # a test requires the form
java -jar target/kilan.jar api example skl.collections # what a module offers, without reading its source
```

- A rule of the language has at least two tests: a program that is accepted and one that is rejected with the exact message.
- Programs that run stand in `src/test/resources/run/*.kl`, their expected output beside them.
- A collection or an algorithm is tested with random changes against the simplest implementation that can be right.
- A new error in the compiler is first shown by a test, then fixed.

## Writing Kilan

- Write out names: `algorithms`, not `algo`. Functions and variables in `snake_case`, types in `PascalCase`.
- A function requires the weakest trait that is enough, a type implements the strongest one that it can keep.
- What needs one pass is a function of `InputIterator`, what needs positions is one in `skl.algorithms`. Nothing exists in both.
- What reaches the outside world is a service, so that a `test` can replace it. A foreign function states `pure` only if its result and what it changes depend on nothing but its arguments.
- What a type must guarantee belongs into an opaque record.

## Writing the compiler

- Records and sealed interfaces for data. A `switch` that has to consider every construct has no `default`, so that the Java compiler names every place that a new one needs.
- The syntax tree is never changed. What an analysis finds out is stored in `Facts`, by the identity of the node: two equal nodes are not the same.
- Types that depend on an unknown one are `UNKNOWN` and cause no further messages. One mistake gives one message.
- The interpreter shows what is right, not what is fast. It is worth making it faster only if that keeps it simple.

Easily forgotten:

- A new file of the library must be added to `LIBRARY_SOURCES` in `Program.java`.
- A type that the compiler creates without a name in the program must be added to `CREATED` in `Reach.java`. Otherwise, a test could be skipped although it is affected.
- Every example in `Kilan-Core.md` must parse; `SpecificationTest` checks it. A new construct also changes the grammar in §13 and gets an acceptance case in §14.
- The analyses in `types` run only if everything before them has found nothing.

## Language and style

Code, comments, documents and commit messages are in English. Discussions with the author are in German. Sentences are short and concrete, claims are supported by an example or a number, and adjectives that praise are left out.

## Git

- `main` is protected. Every change arrives there through a pull request, which the author merges.
- One branch per work package, `work/<package>-<topic>` such as `work/a2-algorithms`, always from the current `main`: `git fetch origin && git switch -c work/a2-algorithms origin/main`. Never branch off another work branch.
- Stay current by rebasing, never by merging: `git fetch origin && git rebase origin/main`. After it, push only with `git push --force-with-lease`, and only your own branch.
- Only one branch at a time changes the type checker.
- Push the branch after the author has agreed.
- Commit as `Vadim Ferderer <1075387+ferderer@users.noreply.github.com>`. Set it once per clone: `git config user.name "Vadim Ferderer" && git config user.email "1075387+ferderer@users.noreply.github.com"`.
- Few, self-contained commits; each one builds and is green. The message says what changes, in the imperative, without "wip" and without attribution lines such as `Co-Authored-By`.
