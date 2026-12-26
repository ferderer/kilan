# Kilan Generics — Open Questions

**Working paper · 2026-12-26 · questions 1 and 6 are decided (§7), the others are open**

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

Step 1 is done. The comparison of the models is a separate paper in the project, `Kilan-Generics-Models.md`.

## 7. Traits as concepts

An idea of the author, worked out here. ⚙ marks what the type checker accepts or rejects as described. It only checks types; programs cannot run yet.

**Decided by the author on 2026-12-26:**

1. The body of a generic function is checked once, against the traits that its signature states.
2. A trait is a condition on types and never the type of a value, not even in a field.
3. A function without `self` can be called on a type parameter: `C.from_items(items)`.
4. A union can contain a generic type several times. A pattern cannot tell these members apart.

Everything else in this section is a candidate.

### 7.1 What follows

- `fn same(a: Comparable, b: Comparable)` does not exist. `fn same<T: Comparable>(a: T, b: T)` does, and `same(1, "a")` finds no `T` ⚙.
- Positions of two collections cannot be mixed, because `A.Position` and `B.Position` are different types ⚙.
- A union satisfies a trait if its members satisfy it with the union as `Self`. `Int | String` is not `Comparable`, a union of errors still satisfies `WebError` ⚙.
- With `using (repo: PolicyRepo)`, the function knows only that `repo` has some type that satisfies the trait. Two services have two types ⚙.

What replaces values of a trait:

| Need | Means |
|---|---|
| One type, known at compile time | Type parameter |
| Several known types, chosen at run time | Union: `SqlRepo | MemoryRepo` satisfies `PolicyRepo` ⚙ |
| Types that are not known, such as plug-ins | Record with functions, like `Route` |

`all T` for a trait is a `Vector` of the union of all provided types. The type checker does not form this union yet.

### 7.2 Inspection: `Record` and `Field`

The description of a field carries two types: the record it belongs to and its own. The compiler implements the trait `Record` for every record, as it does with `Equatable`:

```kl
// F is the union of all field descriptions, such as Field<Customer, Int> | Field<Customer, String>
pub trait Record<F> { fn fields() -> Vector<F> }

pub opaque record Field<T, V> { name: String }
pub fn get<T, V>(self: Field<T, V>, object: T) -> V

pub opaque record Draft<T>              // an object under construction
pub fn set<T, V>(var self: Draft<T>, field: Field<T, V>, value: V)
pub fn finish<T>(self: Draft<T>) -> T
```

A library states what it does with one field. There, `V` is one fixed type:

```kl
impl<T, V: FromJson> ReadableField<T> for Field<T, V> {
    fn read(self, members: Map<String, Json>, var target: Draft<T>) raises JsonError {
        target.set(self, V.from_json(members.get(self.name()).or(JsonNull)))
    }
}

pub fn read_record<T: Record<F>, F: ReadableField<T>>(json: Json) -> T raises JsonError {
    var target = draft<T>()
    match json {
        JsonObject(members) => { for field in T.fields() { field.read(members, var target) } }
        _ => raise WrongType
    }
    return target.finish()
}
```

- `set` takes a `Field<T, V>` and a `V`, so the name of a field and its type cannot be separated.
- The union `F` satisfies `ReadableField<T>` if every member does, and a member does if its `V` satisfies `FromJson`. No new kind of loop is needed.
- ⚙ `src/test/resources/json` reads and writes nested and optional fields. Its `impl Record` is written by hand.
- A type states with a one-line `impl` that it can become JSON or be read from it. An opaque record satisfies `Record` only in its own module.
- Copying a function for each type is an optimisation after the check. Copying it before would mean checking at each use, as in Zig.

Open: default values of fields that are missing, other names in JSON, enums, the names of the members of a union.

### 7.3 Default functions in traits

A function in a trait can have a body. It applies to every type that does not implement the function itself:

```kl
pub trait InputIterator<T, E> {
    fn next(var self) -> Option<T> raises E

    fn map<U, F>(self, f: fn(T) -> U raises F) -> MapIterator<Self, T, U, E, F> {
        return MapIterator { source: self, f: f }
    }
}
```

**Why.** Two gaps have no other solution so far. `items.map(...)` needs a type or a trait to belong to, and `distance` needs a slow way for all collections and a fast one for some.

**Rules.**

1. The body is checked once and can use only what the trait and those it builds on promise.
2. An `impl` can replace the function with the same signature. It must implement all functions without a body.
3. If two traits of a type have a function of the same name, a call with a dot is an error.
4. A default function does not prevent a union from satisfying the trait, even if it uses `Self` elsewhere: it runs for the union as a whole.

**When.** A default function belongs into a trait only if it must be called with a dot in a chain, or if a type can do it better. Everything else remains a free function, as in Core §8.3.

⚙ Tried in a changed copy of the type checker: `map`, `filter`, `fold` and `count` on iterators, although the type checker does not check errors after `raises` yet; `distance` replaced by one type and called through a function that knows only the trait; a union that takes a default with `Self`; one error for each of the rules 1 to 3.

**Price.**

- Other modules cannot add a function with a dot to a trait. They write `chunks(items, 3)` instead of `items.chunks(3)`.
- Types become long: `items.filter(...).map(...)` is a `MapIterator<FilterIterator<...>, ...>`. It is inferred, but it appears in messages and must be written in signatures and fields.
- A type can forget to replace a slow default. If `distance` moves to `Forward`, nobody is told that a `RandomAccess` type still counts steps.
