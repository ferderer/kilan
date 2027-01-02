# Kilan Generics — Open Questions

**Working paper · 2026-12-26 · all questions are decided (§7)**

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

All of them are answered in §7.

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

Stage 3 of the type checker (sets of errors) waited for this, because it relies on type parameters for errors. It works now.

Step 1 is done. The comparison of the models is a separate paper, `Generics-Models.md`.

## 7. Traits as concepts

An idea of the author, worked out here. ⚙ marks what the prototype checks or runs as described.

**Decided by the author on 2026-12-26:**

1. The body of a generic function is checked once, against the traits that its signature states.
2. A trait is a condition on types and never the type of a value, not even in a field.
3. A function without `self` can be called on a type parameter: `C.from_items(items)`.
4. A union can contain a generic type several times. A pattern cannot tell these members apart.
5. A function in a trait can have a body. Only one marked with `default` can be replaced by an `impl` (§7.3).
6. Type arguments match exactly. Only `Option` and `Result` fit if their content does (§7.4).
7. A type satisfies a trait through an `impl`. The compiler adds only what follows from the structure of a type.
8. A type parameter stands for a type or a set of errors, later perhaps for a number, never for a generic type.
9. Code depends on a type only through traits.
10. How generic code is translated cannot be observed.
11. The compiler describes types through `TypeInfo`, `RecordInfo`, `EnumInfo` and `UnionInfo` (§7.2).

Everything else in this section is a candidate.

### 7.1 What follows

- `fn same(a: Comparable, b: Comparable)` does not exist. `fn same<T: Comparable>(a: T, b: T)` does, and `same(1, "a")` finds no `T` ⚙.
- Positions of two collections cannot be mixed, because `A.Position` and `B.Position` are different types ⚙.
- A union satisfies a trait if its members satisfy it with the union as `Self`. `Int | String` is not `Comparable`, a union of errors still satisfies `WebError` ⚙. A trait with an associated type is never satisfied by a union, because each member has its own type ⚙.
- With `using (repo: PolicyRepo)`, the function knows only that `repo` has some type that satisfies the trait. Two services have two types ⚙.

What replaces values of a trait:

| Need | Means |
|---|---|
| One type, known at compile time | Type parameter |
| Several known types, chosen at run time | Union: `SqlRepo | MemoryRepo` satisfies `PolicyRepo` ⚙ |
| Types that are not known, such as plug-ins | Record with functions, like `Route` |

`all T` for a trait is a `Vector` of the union of all provided types. The type checker does not form this union yet.

### 7.2 Inspection of types

**Decided:** the compiler describes the structure of types through four traits. The hierarchy is an idea of the author. No program can implement them:

```text
TypeInfo                type_name()
├── RecordInfo<F>       fields(), create()
├── EnumInfo<F>         variants(), variant(), fields(), free_fields()
└── UnionInfo<M>        members()
```

```kl
pub trait TypeInfo { fn type_name() -> String }

pub trait RecordInfo<F>: TypeInfo {
    fn fields() -> Vector<F>
    fn create(values: Vector<FieldValue<Self>>) -> Self
}

pub trait EnumInfo<F>: TypeInfo {
    fn variants() -> Vector<Variant<Self>>
    fn variant(self) -> Variant<Self>
    fn fields() -> Vector<F>            // those of the underlying type
    fn free_fields() -> Vector<F>       // without those that the variants predefine
}

pub trait UnionInfo<M>: TypeInfo { fn members() -> Vector<M> }
```

| Description | Offers |
|---|---|
| `Field<T, V>` | `name()`, `get(object) -> V`, `default() -> Option<V>`, `value(value) -> FieldValue<T>` |
| `Variant<T>` | `name()`, `value() -> Option<T>` if everything is predefined, `create(values) -> T` |
| `Member<T, V>` | `name()`, `get(object) -> Option<V>`, `wrap(value) -> T` |
| `FieldValue<T>` | nothing; it carries the value of one field to `create` |

`F` is the union of all field descriptions, such as `Field<Customer, Int> | Field<Customer, String>`, and `M` that of all members. A description carries the type it belongs to and its own, so a name and its type cannot be separated.

**A library states what it does with one field.** There, `V` is one fixed type:

```kl
impl<T, V: FromJson> ReadableField<T> for Field<T, V> {
    fn read(self, members: Map<String, Json>) -> FieldValue<T> raises JsonError {
        const value = match members.get(self.name()) {
            Some(json) => V.from_json(json)
            None => match self.default() {
                Some(value) => value
                None => raise MissingField
            }
        }
        return self.value(value)
    }
}

pub fn read_record<T: RecordInfo<F>, F: ReadableField<T>>(json: Json) -> T raises JsonError {
    const members = members_of(json)
    return T.create(T.fields().iterator().map(f => f.read(members)).collect())
}
```

The union `F` satisfies `ReadableField<T>` if every member does, and a member does if its `V` satisfies `FromJson`. No new kind of loop is needed.

**The type chooses its form with one line:**

```kl
impl FromJson for Customer { fn from_json(json: Json) -> Customer raises JsonError { return read_record(json) } }
impl FromJson for Status { fn from_json(json: Json) -> Status raises JsonError { return read_name(json) } }
impl FromJson for Shape { fn from_json(json: Json) -> Shape raises JsonError { return read_union(json) } }
```

- **No function asks what kind of type it has.** It requires the kind: `T: EnumInfo<F>`. A record given to a function for enums is an error at the call ⚙.
- **The bound keeps signatures honest.** `fn f<T>(value: T)` cannot even name the type ⚙.
- **Default values** are an `Option`. For a field of type `Option<String>`, `Some(None)` means that `None` is the default, and `None` that there is none.
- **An object is created in one step** ⚙. As in a record literal, fields with a default value can be missing. Any other missing field, a repeated one or a predefined one is a defect. An earlier version filled a `Draft` field by field; it needed more functions and a `var` parameter, and half-finished objects could be seen.
- **`ToJson` and `FromJson` are two traits.** Many types go only one way: a `User` with a password is written without it and cannot be read. A union satisfies `ToJson` through its members, but `from_json` has no `self`, so no member can answer for the union.
- **Predefined fields** of an enum are written but not read.
- **All variants of an enum** can be listed, for example to find a status by its code (Core §15) ⚙.
- **A union has no name of its own.** `type Shape = Circle | Square` is the same type as `Circle | Square`, so `type_name()` can only list the members.
- An opaque record satisfies only `TypeInfo` outside of its module, like `Int` and `String` ⚙.
- `Ref` and resources satisfy only `TypeInfo`, too. They are objects with an identity, not data that can be read from a text.
- `type_name()` is the text of the type with its arguments, `Page<Int>`, and without its module. The members of a union are sorted by name, in the text as in `members()`, because `A | B` and `B | A` are the same type.
- A function that the program declares goes before one of these traits, so an enum can have its own `variant()`.
- An `impl` for a union goes before the rule that a union has the traits of its members ⚙. Otherwise `Shape` would be written without the name of its member and could not be read again.

⚙ The traits and descriptions are in `skl.inspection`. The module `skl.json` uses them for records, nested and optional fields, enums and unions:

- `parse_json(text) -> Json` follows RFC 8259 and raises `JsonSyntaxError` with line and column. A repeated key is an error.
- A number without a point and an exponent is an `Int` if it fits, all others are a `Decimal`. A field of type `Decimal` also accepts an `Int`, one of type `Float` both.
- `JsonError` names the place of a wrong value, such as `lines[1].price`.
- `format_json(json) -> String` writes the shortest form.

**Secrets and other names need nothing from the language.**

- A password gets a type of its own without `ToJson`, `pub opaque record Password { hash: String }`. A record that contains it cannot use `write_record` ⚙. Its `impl` is written by hand, `JsonObject(["userId": self.id, "name": self.name])`, or a record of its own describes the output.
- Other names are a parameter of the library: `write_record_as(self, name => name == "id" ? "userId" : name)` ⚙.
- Private fields were considered and rejected. Visibility says who can see a field, not where it is written: the same password belongs into the database, but not into JSON. Fields that `fields()` leaves out silently would be missing without a message, and the record could not be read.
- The price: whoever writes an `impl` by hand must think of new fields.

Two limits:

1. A field of type `Int | Shape` is the union `Int | Circle | Square`. The `impl` for `Shape` no longer applies to it. A record around `Shape` keeps it.
2. Two types with the same name from different modules have the same `type_name()`. A union of both does not satisfy `UnionInfo`, because a reader could not tell its members apart ⚙.

### 7.3 Functions with a body in traits

**Decided:** a function in a trait can have a body. With `default` an `impl` can replace it, without it the function is fixed.

```kl
pub trait InputIterator<T, E> {
    fn next(var self) -> Option<T> raises E                 // every impl must define it

    fn map<U, F>(self, f: fn(T) -> U raises F) -> MapIterator<Self, T, U, E, F> {
        return MapIterator { source: self, f: f }           // fixed
    }
}

pub trait Forward<T> {
    default fn distance(self, first: Position, last: Position) -> Int {
        // counts the steps; Vector replaces it
    }
}
```

| In the trait | An `impl` |
|---|---|
| `fn f(self)` | must define it |
| `default fn f(self) { }` | can define it |
| `fn f(self) { }` | cannot define it |

**Why.** `items.map(...)` needs a type or a trait to belong to, and `distance` needs a slow way for all collections and a fast one for some. `default` has the same meaning as in `default provide`: it applies if nothing else is there.

**What the difference achieves.**

- Whoever reads `items.map(f)` knows which code runs. Only `default` tells that a type may do it differently.
- A fixed function runs for a union as a whole, so it can use `Self` anywhere. With `default`, each member could have its own version, so the rule for unions applies.
- A trait can later turn a fixed function into a `default` one without breaking an `impl`, but not the other way round.

**Rules.**

1. The body is checked once and can use only what the trait and those it builds on promise.
2. A replacement has the same signature.
3. If two traits of a type have a function of the same name, or a trait and the type itself, a call with a dot is an error.

**When.** A function belongs into a trait only if it must be called with a dot in a chain, or if a type can do it better. Everything else remains a free function, as in Core §8.3.

⚙ The library has `map`, `filter`, `fold` and `collect` as fixed functions and `distance` as a `default` one. `src/test/resources/traits.kl` uses them.

**Price.**

- Other modules cannot add a function with a dot to a trait. They write `chunks(items, 3)` instead of `items.chunks(3)`.
- Types become long: `items.filter(...).map(...)` is a `MapIterator<FilterIterator<...>, ...>`. It is inferred, but it appears in messages and must be written in signatures and fields.
- A type with `RandomAccess` can forget to replace `distance`. Nobody is told that it still counts steps.

### 7.4 Type arguments

**Decided:** `X<A>` fits `X<B>` only if `A` and `B` are the same type. `Option` and `Result` are the exception: they fit if their content does.

| From | To | |
|---|---|---|
| `Option<Circle>` | `Option<Shape>` | fits ⚙ |
| `Result<Int, IoError>` | `Result<Int, IoError | ParseError>` | fits ⚙ |
| `Option<Ref<Circle>>` | `Option<Ref<Shape>>` | error, since a `Square` could be stored through the second one ⚙ |
| `Vector<Circle>` | `Vector<Shape>` | error ⚙ |
| `Loaded<Circle>`, a union of the program | `Loaded<Shape>` | error ⚙ |

- Both stay ordinary declarations of the library. The compiler knows `Some`, `Ok` and `Err` by name, as it knows `Equatable`.
- `raises` is not affected: it contains a set of errors, and a smaller set fits a larger one.
- An earlier idea compared all records field by field. It needed exceptions for opaque records and for types that contain themselves, because converting a whole tree would copy it unnoticed in native code. With the exact rule, at most the one value inside of `Option` or `Result` is converted.
- The price: a union of the program does not have this privilege and is converted with `match` ⚙. The rule can be relaxed later without breaking a program.
