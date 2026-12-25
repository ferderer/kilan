# Kilan Generics — Open Questions

**Working paper · 2026-12-26 · nothing here is decided**

Starting point for choosing a model of generics from the ground up. `Kilan-Core.md` §9 describes what the prototype does today. That was assumed on the way and never discussed, so it is no argument for keeping it.

## 1. What the prototype assumes

The type checker (`dev.kilan.types`) follows Rust in essence:

- The body of a generic function is checked once, at its declaration. It can use only what the bounds promise.
- A type satisfies a bound only through an `impl`.
- A parameter stands for a type or for a set of errors (`raises E`, `none`).
- Type arguments must match exactly.
- Associated types belong to a trait (`R.Position`).
- How generics are translated is open.

## 2. Requirements

What is decided elsewhere and has to work with any model:

- Algorithms are free functions over all collections: `reverse`, `find`, `lower_bound` on positions (Core §8.3). The author values the power of C++ here.
- Collections are written in Kilan on top of `Buffer<T>` (Core §8.4).
- A callback passes its errors on through a type parameter (Core §10.4).
- Values behave like copies; `Ref<T>` has an identity (Memory model).
- Unions are ordinary types, and a member fits where the union is expected (Core §4.2).
- `all T` collects services at compile time (Core §12.4).
- Targets are an interpreter in Java, then JVM bytecode, then native code. Numbers must not need boxing in native code.
- The first draft (`Kilan-Specification-v0.1-draft.md` §4.4) wants constraints and good inference, avoids unrestricted template metaprogramming, and leaves variance, specialisation and numbers as parameters open. This is a direction, not a decision.
- Clear for people and AI: a signature should say what a caller has to know. Nothing left to remove.

## 3. Questions

| | Question | Range |
|---|---|---|
| 1 | When is a body checked? | At the declaration (Rust, Java, Swift) · at each use (C++, Zig) · both, as separate constructs |
| 2 | How does a type satisfy a bound? | `impl` (Rust) · by its shape (Go, TypeScript) · by an expression that must compile (C++ concepts) |
| 3 | What can a parameter stand for? | Types · errors · numbers (`Array<T, 7>`) · generic types |
| 4 | When does `X<A>` fit `X<B>`? | Never · if every field fits · declared variance (`out T`) |
| 5 | Can code depend on the type argument? | No · specialisation · inspection of types (§4) |
| 6 | What does a trait mean as a type? | Any implementation, chosen at run time · only a bound |
| 7 | How is it translated? | One copy per type · shared code · mixed. Must a program be able to notice? |

Question 4 has an intermediate result, not a decision: exact for opaque records, field by field for all others. `Option<Circle>` then fits `Option<Shape>` and `Result<Int, IoError>` fits `Result<Int, IoError | ParseError>`, but `Vector<Circle>` does not fit `Vector<Shape>`, because this could copy a million elements unnoticed. Function fields and `Ref` fields come out right without special rules.

## 4. Inspection of types

An idea of the author, at first for JSON: `TypeInfo` and a function such as `fields_of<T>()`. It would also serve database rows, configuration, path parameters, forms, test data, comparison and readable output. An earlier proposal, a trait `Data` whose `impl` the compiler writes, was put aside.

It bears directly on questions 1 and 5:

- **When does it run?** At run time, `fields_of` returns values that describe fields. The type of a field's value is then unknown to the checker. At compile time, a loop over the fields is unrolled and each step has its exact type, but its body can only be checked for a given `T`.
- **Does the signature show it?** If any function can inspect its `T`, `fn f<T>(value: T)` no longer promises to treat all types alike. A bound such as `T: Inspectable` would keep this visible.
- **What about opaque records?** Their fields are hidden from other modules. Otherwise JSON could create an `Email` that was never checked.
- **How is a value created?** Reading JSON needs to build a `T` from fields found one by one.
- What about unions, enums, field names that differ in JSON, and fields that must never leave the program, such as a password?

## 5. Programs to try with every model

1. `maximum`, once with and once without the bound: where does the error appear, and what does it say?
2. `reverse` and `lower_bound` over positions
3. `distance`, in constant time for `RandomAccess` and by steps for `Forward`
4. `map` and `retry` with errors of the callback
5. `SortedSet<T>` with an order chosen by the caller
6. `Option<Circle>` and `Vector<Circle>` where `Shape` is expected
7. `to_json` and `from_json` for a record with an `Option`, a nested record, a `Vector` and a union
8. A matrix product whose dimensions are checked, `Matrix<A, B>` by `Matrix<B, C>`
9. A list of different types with a common trait, such as routes
10. A caller's view: what is known from the signature alone?

## 6. Suggested procedure

1. Describe the models from the ground up: C++ templates and concepts, Zig `comptime`, Rust, Java, C#, Go, Swift, Haskell and ML.
2. Write the programs of §5 in Kilan syntax for the promising ones and compare signatures, errors and what is missing.
3. Decide the questions of §3 in order; the first and the fifth determine most of the others.
4. Try the result in the type checker, then rewrite Core §9.

Stage 3 of the type checker (sets of errors) waits for this, because it relies on type parameters for errors.
