# Kilan Generics — Models Compared

**Working paper · 2026-12-26 · step 1 of `Generics.md` §6 · the decisions that followed are in `Generics.md` §7**

The models of generics in common languages, measured against the seven questions and the ten programs of `Generics.md`. Statements marked ⚙ were run, either with real compilers or with the Kilan prototype as it was on that day. Everything marked **Proposal** is an opinion to argue with.

Compilers used: g++ 13.3, rustc 1.100.1, Go 1.27.5, Java 21, .NET 8, GHC 9.4.7, OCaml 4.14.1, Zig 0.17.1 and the installed TypeScript. Swift, Scala, Kotlin and Carbon were not run.

## 1. Result in brief

1. The models differ in one basic decision: **is the signature a contract, or is the body a pattern that is filled in?** Most other differences follow from it.
2. The algorithms Kilan takes from C++ do not need templates. `find`, `reverse` and `lower_bound` already pass the prototype with bodies that are checked once. What templates add is choosing by type, arithmetic on numbers, and inspection.
3. The hard conflict is therefore narrow: question 1 against inspection (§5.5). There is a third way besides the two in `Generics.md` §4.
4. Using traits **and unions** as types has three holes in the current rules. They exist whatever model is chosen (§6).
5. The intermediate result on question 4 is the rule OCaml uses. Its reason, avoiding hidden copies, does not hold for recursive records such as `Tree<T>` (§5.4).

## 2. Five families

| Family | Idea | Languages |
|---|---|---|
| **A. Expansion** | The body is a pattern. It is checked again for every type it is used with | C++, D, Zig |
| **B. Declared contract** | Bounds name traits, types declare that they satisfy them. The body is checked once | Rust, Swift, Haskell, Java, C#, Kotlin, Scala, Ada |
| **C. Contract by shape** | As B, but whoever has the right functions satisfies the bound | Go, TypeScript |
| **D. Passed implementation** | The caller passes the operations as a value or module, by hand or found by the compiler | OCaml and Standard ML functors, Scala `given` |
| **E. Both** | Checked parameters and template parameters side by side, marked differently | Carbon |

C++20 concepts are family A with a gate: they check the caller, not the body.

## 3. The models one by one

### 3.1 C++: templates and concepts (A)

A template is checked in two stages: names that do not depend on `T` at the declaration, everything else at each use. Concepts test whether expressions compile.

- **Strength:** no limits. The most constrained overload wins, even through a caller that knows only the weaker concept ⚙. This is how `distance` becomes constant for random access. Numbers, types and templates can be parameters. C++26 adds reflection, with `template for` over the fields of a type.
- **Price:** a concept does not protect the author. A `maximum<Comparable T>` whose body also calls `a.log()` is accepted until somebody passes a type without `log`; the error then points into the library ⚙.
- **History:** C++0x had concepts that also checked the body. They were voted out in 2009 as too complex. Overloading, implicit conversions and existing libraries made it hard; Kilan has none of these.

### 3.2 Zig: `comptime` (A)

Types are ordinary values at compile time; a generic type is a function that returns a type. There are no bounds.

- **Strength:** one mechanism for generics, numbers, choice by type and inspection. `to_json` for nested structs takes about 15 lines ⚙. In concepts removed, this is the most minimal model.
- **Price:** the signature says `anytype` or `type`; the requirements are in the body. A faulty function that is never used is accepted ⚙.
- **Errors:** error sets can be inferred through generic calls, and a missing case is reported by name ⚙. This works because the body is known at every use.

### 3.3 Rust: traits (B)

An `impl` is declared, unique in the program, and stands with the trait or the type. Bodies are checked once; each type gets its own copy of the code.

- **Strength:** errors stand where the mistake is, and the message names the missing bound ⚙. Associated types. Trait values only where they are sound: `dyn Ord` is rejected, and so is a trait with a generic function ⚙.
- **Price:** two overlapping `impl`s are an error ⚙; specialisation has never become stable. `A + B` on number parameters is rejected ⚙. A foreign type cannot receive a foreign trait without a wrapper.
- **Inspection:** so far by `derive` macros. An accepted goal for 2026 adds reflection at compile time that needs **no bound**. How private fields are treated is not settled.

### 3.4 Swift: protocols (B)

Like Rust in checking, different in two points that matter here.

- **Translation:** generic code can be compiled once and receives tables that describe size, copying and the functions of a type. No boxing is needed. Copies per type are an optimisation, invisible to the program.
- **Trait values are a separate notation:** `some P` is one unknown type, `any P` a value of any type. `Collection<Int>` names an associated type in angle brackets ("primary associated type").
- `Array` and `Optional` are covariant by a special rule; types of the user are not.
- Since Swift 6, a function can name one type of error, which can be a type parameter; without errors it is `Never`. Since 6.2, integers can be parameters.

### 3.5 Haskell: type classes (B)

The origin of Rust's model, with full inference: `maximum'` without a signature receives the type `Ord a => a -> a -> a` ⚙.

- **Strength:** a parameter can stand for a generic type (`Functor f`), so `map` is written once for all containers. An unknown type promises that the function treats all types alike.
- **Price:** a type has one instance per class; another order needs a wrapper type. Generic types as parameters open a level of abstraction that most readers have to learn first.

### 3.6 Java and Kotlin (B, erased)

- One copy of the code for all types. It handles even types that grow with every recursive call ⚙, and generic functions behind an interface ⚙.
- Numbers are boxed. The first part of Valhalla, value classes, is planned as a preview for JDK 28; generics over primitives come later. A prototype for type classes ("witnesses") exists.
- Variance is stated at the use (`? extends T`), in Kotlin also at the declaration (`out T`).
- `throws X` with a type parameter exists and is inferred as "none" for a callback that cannot fail ⚙. Two errors of **one** callback collapse to `Exception` ⚙, because Java has no unions there.
- Raw `Comparable` lets `1` be compared with `"a"`; it fails at run time ⚙.

### 3.7 C# (B, reified)

- Type arguments exist at run time: `typeof(T)` works, and a static field exists once per type argument ⚙. The program can therefore notice how generics are translated.
- Separate code for each value type, shared code for references; no boxing.
- Declared variance on interfaces (`out T`). Arrays are covariant and fail at run time ⚙.

### 3.8 Go (C)

- An interface is satisfied by shape. No `impl`, no rule about where it stands, but also no statement of intent: a `compare` with another meaning fits by accident.
- Bodies are checked once ⚙. Code is shared by memory layout, with a table for the rest.
- Since 1.27, methods can have type parameters, but functions of an interface still cannot ⚙. The reason given: packages are compiled separately, so the compiler cannot know which copies a call through an interface will need.
- Types that grow with every recursive call are rejected as an "instantiation cycle" ⚙.

### 3.9 TypeScript (C, erased)

- The most powerful inference with unions: `E | F` from two callbacks is inferred, and an error that was handled disappears from the set ⚙.
- Types can be computed from types. This is powerful and becomes a second language.
- Deliberately unsound in places: `maximum(x, y)` with `Circle | Square` is accepted although a circle would be compared with a square ⚙. Kilan has the same hole (§6).

### 3.10 OCaml and Standard ML (D)

- `Set.Make(Order)` creates a module for one order. Two sets with different orders have different types and cannot be mixed ⚙. In Java both are `TreeSet<Integer>` ⚙.
- **Variance is inferred for transparent types, and exact for abstract ones** unless the interface states `+'a` ⚙.
- **Open unions:** two functions with `` `Gone `` and `` `Bad `` give a combined function with both. Handling `` `Gone `` leaves `` `Bad `` ⚙. This is `raises DatabaseError | E` of Core §10.4, with complete inference.
- Price: functors are heavy to use. OCaml 5.5 (June 2026) adds functions that take modules as arguments.

### 3.11 Scala (B and D)

Implementations are values that the compiler finds and passes (`given`/`using`). A caller can replace one locally, at the price that two places can use different orders for the same type. Kilan's `using` for services looks similar, but resolves services and not properties of types. The two should stay apart.

### 3.12 Carbon (E)

`T` is a checked parameter, `template T` one that is checked at each use; one function can have both. The documentation expects checked parameters at public interfaces and templates for metaprogramming and for the transition from C++. Without the legacy of C++, the second reason does not apply to Kilan.

## 4. Overview

| | Body checked | Bound satisfied by | Parameters besides types | Variance | Choice by type | Trait as a type | Translation |
|---|---|---|---|---|---|---|---|
| C++ | at each use | expression compiles | numbers, templates | no | yes | no | copy per type |
| Zig | at each use | – | anything known at compile time | no | yes | no | copy per type |
| Rust | at declaration | `impl` | numbers | lifetimes only | no | `dyn`, restricted | copy per type |
| Swift | at declaration | declaration | integers | built-in types only | at run time | `any` | shared, copies as optimisation |
| Haskell | at declaration | `instance` | generic types | no | no | by a wrapper | shared with tables, copies as optimisation |
| Java | at declaration | `implements` | – | at the use | at run time, limited | yes | shared, boxed |
| C# | at declaration | declaration | – | declared | at run time | yes | mixed, visible |
| Go | at declaration | shape | – | no | at run time | yes, without generic functions | mixed |
| TypeScript | at declaration | shape | literals | by shape | in types | yes | erased |
| OCaml | at declaration | passed module | modules, open unions | inferred or declared | no | by a wrapper | shared |
| Scala | at declaration | `given` | generic types, literals | declared | at compile time | yes | shared, boxed |
| Carbon | both | `impl` | values | – | most specific `impl` | planned | copy or shared |

## 5. The seven questions

### 5.1 When is a body checked?

| Program | At the declaration | At each use |
|---|---|---|
| Faulty body, never called | Error at once: Rust, Java, C#, Go, TypeScript, Haskell ⚙ | Accepted: C++, C++ with a concept, Zig ⚙ |
| Wrong argument | Error at the call | C++: error in the body, with a concept at the call; Zig: in the body ⚙ |
| Body uses more than promised | Error for the author | Error for a later caller, inside code that is not theirs ⚙ |

For Kilan's goals this is the strongest criterion. An agent that writes a library gets its feedback before anybody uses the library, and `kilan api` can show signatures only if they are complete. Family A contradicts both.

What is lost, by the programs of §5:

| Program | Needs checking at each use? |
|---|---|
| `reverse`, `lower_bound`, `find` | No, they pass the prototype ⚙ |
| `distance`, fast for `RandomAccess` | No: a default in `Forward`, replaced by the collection. Rust prints "steps" and "constant" through the same weak caller ⚙ |
| `map`, `retry` with errors | No ⚙ |
| `SortedSet` with an order | No: `SortedSet<T, O: Order<T>>` passes the prototype ⚙ |
| Matrix with checked dimensions | No, with numbers as parameters; arithmetic on them is the difficult part |
| `to_json` | The only real candidate, see §5.5 |

The solution for `distance` needs default functions in traits, which Core lists under "Later".

**Proposal:** at the declaration, without a second construct.

### 5.2 How does a type satisfy a bound?

| | `impl` | Shape |
|---|---|---|
| Intent and contract | Stated; needed for promises such as "constant time" | Accidental matches |
| Foreign types | Needs a rule about where an `impl` may stand | Works at once |
| Compiler message | "does not implement `Comparable`" | "missing method `compare`" |

Kilan's iterator traits promise more than their signatures: `Bidirectional` and `Forward` differ in guarantees. Shape cannot express that.

Kilan already has a second way: `Equatable` and `Value` hold automatically, by the content of a type. That is not a flaw. It is a small class of properties that follow from structure, and §5.5 can use it.

**Proposal:** `impl`; automatic only for traits whose meaning follows completely from the fields.

### 5.3 What can a parameter stand for?

- **Errors:** required by Core §10.4. OCaml and TypeScript show that unions with a remainder can be inferred. Java shows the failure without unions, and Swift is limited to one type. The rule "only one type parameter in the `raises` of a callback" is what keeps the inference unique.
- **Numbers:** the need is real but small (`Array<T, 7>`, matrices). The plain form is well understood in Rust and Swift. `Matrix<Two, Three>` with empty records as dimensions works today ⚙ and covers fixed dimensions. Adding numbers later breaks nothing.
- **Generic types:** `map` on every container with the same container as result. Kilan has iterators with `collect()` instead.

**Proposal:** types and errors now, numbers later without arithmetic, generic types not at all.

### 5.4 When does `X<A>` fit `X<B>`?

The intermediate result, exact for opaque records and field by field for others, equals OCaml's inferred variance ⚙. It is proven in practice and needs no annotations. Three points are open:

1. **The reason does not cover recursive records.** `Tree<T>` in the memory model consists of transparent records. By the rule, `Tree<Circle>` fits `Tree<Shape>`. In OCaml this costs nothing, because all values have the same size. In native code with a copy per type, a `Shape` may need more space than a `Circle`, and the whole tree would be rebuilt. This is exactly the hidden cost the rule wants to avoid for `Vector`. Ways out: exclude types that reach themselves, or accept the cost and report it.
2. **`Vector<Circle>` as `Vector<Shape>`** stays impossible even where it would be harmless. OCaml's answer is a mark in the interface, `+T`. A function such as `items.widen()` would be enough and makes the cost visible.
3. **Traits with arguments** must be included: `InputIterator<Circle, none>` does not fit `InputIterator<Shape, none>` today ⚙, although it could.

The prototype rejects all these cases, `Option<Circle>` included ⚙.

**Proposal:** the intermediate result, without types that reach themselves.

### 5.5 Can code depend on the type argument?

Two different wishes are mixed here.

**Choosing a faster way** (`distance`): solved by a default function that a type replaces. No inspection of types, no specialisation.

**Inspecting the structure** (`to_json`): the options are

| | When | Body checked | Precedent |
|---|---|---|---|
| a. Description at run time | Run time | Once, but field values have no type | Java, Go |
| b. Loop unrolled at compile time | Compile time | For each `T` | Zig, C++26 |
| c. Generated `impl` | Compile time | The generated code | Rust `derive`, Haskell `deriving` |
| **d. Loop with a bound on every field** | Compile time | **Once** | Swift's iteration over parameter packs, Haskell's generic programming |

Option d is the third way. The loop does not know the type of a field, but it knows a bound that every field satisfies. Syntax only as a sketch:

```text
impl<T: Fields<Json>> Json for T {
    fn to_json(self) -> String {
        for field in fields_of(self) {
            // field.name: String
            // field.value: some type F with F: Json
        }
    }
}
```

- `Fields<Json>` means: a record whose fields all satisfy `Json`. The compiler decides it from the structure, just as it does for `Equatable`.
- The body is checked once, because the only thing it may do with a value is what `Json` promises.
- A field without `Json`, such as a function, is reported at the call. Zig reports the same case inside of the library ⚙.
- The signature shows it. A plain `fn f<T>(value: T)` keeps its promise.
- An opaque record does not satisfy `Fields` outside of its module. It needs its own `impl Json`, which can check what it reads. This protects `Email`.
- A password needs a type of its own without `Json`; the record that contains it then has no `Json` either and says so.

Not solved yet: `from_json` has to build a value and needs a callback that is itself generic; unions need a way to choose the member; and names that differ in JSON. Before a decision, both directions should be written out.

**Proposal:** no choice by type; option d as the candidate for inspection.

### 5.6 What does a trait mean as a type?

All languages with trait values had to restrict them, and Rust and Swift later introduced a word (`dyn`, `any`) for them. Kilan needs trait values for services, routes and iterators. §6 shows which rules are missing.

**Proposal:** no keyword, but a trait can be used as a type only if each of its functions makes sense for an unknown implementation.

### 5.7 How is it translated?

| | Copy per type | Shared code with tables | Shared and boxed |
|---|---|---|---|
| Speed for numbers | Best | Medium | Poor |
| Size and build time | Grow with use | Small | Small |
| Generic function behind a trait | Needs the whole program | Works | Works |
| Types that grow in recursion | Impossible: Rust stops with an error, g++ was still running when I stopped it after minutes ⚙ | Works | Works |

The prototype accepts both a generic function behind a trait and a type that grows in recursion ⚙. Core §12.5 needs the first: `UserRouter.get<E: WebError>` is a generic function of a service. Pure copying is therefore not enough, unless the compiler sees the whole program.

**Proposal:** not observable, so no `typeof(T)`. The interpreter shares code, and native code copies as an optimisation with sharing as the fallback. Growing types can stay allowed.

## 6. Holes in the current rules

Found while trying the programs. All five are accepted or rejected as described by the prototype ⚙. The first three can lead to wrong types at run time.

**H-1. `Self` behind a trait.** An `Int` is compared with a `String`:

```kl
fn same(a: Comparable, b: Comparable) -> Ordering { return a.compare(b) }
fn f() -> Ordering { return same(1, "a") }
```

**H-2. `Self` behind a union.** Core §4.2 says that a union satisfies a trait if all its members do. For `Comparable` this is wrong. The direct call `a.compare(b)` is rejected, the way through `maximum` is not:

```kl
fn maximum<T: Comparable>(a: T, b: T) -> T { return a.compare(b) == Less ? b : a }
fn f(a: Int | String, b: Int | String) -> Int | String { return maximum(a, b) }
```

Enums already have the right rule in Core §4.3: not for functions that use `Self` elsewhere. The same condition for unions and trait values closes H-1 and H-2. `WebError` for unions of errors is not affected.

**H-3. Associated types behind a trait.** A position of `b` is used in `a`. One can be an `Int`, the other a `NodeId`:

```kl
fn cross(a: Forward<Int>, b: Forward<Int>) -> Int { return a[b.begin()] }
```

Swift and Rust treat each value as having its own unknown type. The simple rule for Kilan: a trait with an associated type is only a bound.

**H-4. The element type is not determined.** `Forward<T>` has `T` as an argument, so a type may implement `Forward<Int>` and `Forward<String>`. The prototype permits both and then confuses their `Position`. Core §9 keeps `T` as an argument so that signatures can name it. Swift shows how to have both: `T` is determined by the type and still written in angle brackets. The rule would be: a type implements a trait at most once, whatever the arguments.

**H-5. `collect` cannot be written.** `FromItems` has a function without `self`, but nothing can call it on a type parameter:

```kl
fn collect<T, E, C: FromItems<T>>(items: InputIterator<T, E>) -> C raises E {
    return C.from_items(items)      // 'C' is a type, not a value
}
```

A gap in the prototype rather than in the model: Core §9 does not check where an `impl` stands either. `impl Comparable for Bool` is accepted in any module ⚙.

## 7. What this narrows down

Together, the proposals form family B with small additions:

| Question | Proposal | Taken from |
|---|---|---|
| 1. Body | Checked once, at the declaration | Rust, Swift |
| 2. Bound | `impl`; automatic if it follows from the fields | Rust, Kilan's `Equatable` |
| 3. Parameters | Types and errors; numbers later | OCaml's open unions |
| 4. Variance | Field by field, exact for opaque and self-reaching types | OCaml |
| 5. Dependence | Default functions; inspection with a bound on every field | Rust, Swift |
| 6. Trait as type | Only without `Self` elsewhere, without associated types | Rust |
| 7. Translation | Not observable, mixed | Swift |

This is close to what the prototype assumed, but now with reasons, and it differs in questions 4, 5 and 6.

**The strongest counter-proposal is Zig.** One mechanism replaces bounds, numbers, specialisation and inspection; by "nothing left to remove" it wins. It loses on "a signature says what a caller has to know". Whoever weighs the first principle higher should choose family A.

## 8. Next step

1. Decide question 1. It excludes either family A or families B to D.
2. Write `to_json` and `from_json` completely with option d and, for comparison, with option b. This is the test that could overturn the decision on question 1.
3. Then questions 6 and 4, since H-1 to H-3 are errors in rules that are already in use.

## Sources

- C++: [Reflection for C++26, P2996R13](https://isocpp.org/files/papers/P2996R13.html) · [Expansion statements, P1306R5](https://open-std.org/JTC1/SC22/WG21/docs/papers/2025/p1306r5.html) · [C++0x concepts, historical FAQ](https://isocpp.org/wiki/faq/cpp0x-concepts-history) · [N3629 on concepts lite](https://www.open-std.org/JTC1/sc22/WG21/docs/papers/2013/n3629.pdf)
- Rust: [Goal 2026: minimal type reflection](https://goals.rust-lang.org/2026/min-type-reflection.html)
- Swift: [Implementing Swift Generics](https://llvm.org/devmtg/2017-10/slides/Pestov-McCall-ImplementingGenerics.pdf) · [SE-0452, integer parameters](https://github.com/swiftlang/swift-evolution/blob/main/proposals/0452-integer-generic-parameters.md)
- Go: [Generic methods](https://go.dev/blog/generic-methods) · [Implementation by GC shape](https://go.googlesource.com/proposal/+/master/design/generics-implementation-gcshape.md)
- Java: [Value classes in JDK 28](https://theregister.com/devops/2026/06/15/javas-project-valhalla-finally-lands-a-preview-in-jdk-28/5255557) · [Goetz on witnesses](https://thenewstack.io/java-language-architect-brian-goetz-on-how-java-could-evolve)
- OCaml: [Release 5.5.0](https://ocaml.org/changelog/2026-06-19-ocaml-550)
- Carbon: [Generics overview](https://docs.carbon-lang.dev/docs/design/generics/overview.html)

Without a link and not marked ⚙: general knowledge of the languages, not looked up for this paper.
