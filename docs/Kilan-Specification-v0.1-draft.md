# Kilan — Language Design Specification

**Second working draft · v0.2-draft · 2026-12-21**

> Nothing left to remove.

| Project | Identity |
|---|---|
| Name | Kilan — from *KI-Language* |
| Source file extension | `.kl` |
| Website | [kilan.dev](https://kilan.dev) |
| Repository | Existing GitHub project; repository URL not yet recorded in this draft |
| Status | Design and research; no implementation or performance claims |

## Status and scope

Kilan is a proposed general-purpose programming language for human and AI-assisted software engineering. Its objective is not to invent the most expressive language, but to achieve the greatest useful expressiveness, correctness, architectural locality and resource efficiency with the fewest necessary concepts.

This document consolidates the design discussion up to Experiment 4 (desktop GUI). It is a working specification, not a normative language standard. No compiler, formal semantics, executable grammar or benchmarks are assumed to exist.

Version 0.2 revises bindings, data types, traits and the error model. §18.4 lists the changes.

Three status categories are used throughout:

- **Baseline:** a design direction established in the discussions and used as a starting point for the specification. It remains revisable as evidence emerges.
- **Candidate:** a concrete proposal worth investigating; not a settled requirement.
- **Open:** a question that must be resolved by further design, experiments or proof of feasibility.

All Kilan code in this document is illustrative. The spelling of keywords, type constructors, imports, generic parameters and library APIs is provisional. The examples describe intended semantics, not currently compilable programs. Requirements expressed with *must* describe proposed conformance expectations under the corresponding status.

## Contents

1. [Motivation and evaluation criteria](#1-motivation-and-evaluation-criteria)
2. [Language principles and non-goals](#2-language-principles-and-non-goals)
3. [Syntax and program structure](#3-syntax-and-program-structure)
4. [Types, values and generic constraints](#4-types-values-and-generic-constraints)
5. [Functions, capabilities and effects](#5-functions-capabilities-and-effects)
6. [Typed error handling](#6-typed-error-handling)
7. [Ownership, sharing and memory safety](#7-ownership-sharing-and-memory-safety)
8. [RAII and resource lifetimes](#8-raii-and-resource-lifetimes)
9. [Recursive modules and distribution](#9-recursive-modules-and-distribution)
10. [Collections, iterators and algorithms](#10-collections-iterators-and-algorithms)
11. [Identity and object stores](#11-identity-and-object-stores)
12. [Concurrency and parallelism](#12-concurrency-and-parallelism)
13. [Typed DSL blocks and streaming output](#13-typed-dsl-blocks-and-streaming-output)
14. [Toolchain and ecosystem](#14-toolchain-and-ecosystem)
15. [Specification-driven development](#15-specification-driven-development)
16. [Representative program experiments](#16-representative-program-experiments)
17. [Validation and benchmarks](#17-validation-and-benchmarks)
18. [Decision register and open research](#18-decision-register-and-open-research)
19. [References and provenance](#19-references-and-provenance)

---

## 1. Motivation and evaluation criteria

Kilan originated in a discussion about which language features and architectural practices produce smaller, faster and more maintainable software, especially when AI agents implement and maintain it. The motivating experience is practical: the project founder reports producing software substantially smaller and faster than competing implementations even before AI-assisted development, with the difference growing when AI is combined with strict minimal architecture. The original framework article describes a concrete internal comparison; those observations motivate hypotheses, not a general benchmark result for Kilan.

AI makes unnecessary abstractions unusually expensive. Each additional file, adapter, mapping, dependency, undocumented convention and correction cycle can increase development-time computation and the amount of context an agent needs. At runtime, unnecessary materialisation, reflection, allocation, background work and indirection can impose separate costs.

Kilan therefore optimises the entire software lifecycle:

- **Development:** fewer tokens, smaller context, fewer correction loops, lower human review effort.
- **Build:** fast, incremental, deterministic validation; small dependency and toolchain overhead.
- **Operation:** low CPU and memory consumption, efficient I/O and data movement, predictable resource lifetimes.
- **Maintenance:** local reasoning, explicit contracts, enforced boundaries, extractable modules.

Low source-code line count alone is not the objective. Compressed or cryptic syntax, hidden complexity in libraries, unsafe shortcuts and code that is harder to validate do not represent successful minimalism.

### 1.1 Evaluation rubric

The original language article proposes five criteria: type expressiveness and soundness; compiler feedback; local reasoning; canonical unambiguity; runtime efficiency. The architecture article adds context-window footprint, boundary enforcement, low magic, contract and error determinism, and abstraction minimalism.

Kilan combines them as follows.

| Dimension | Design objective | Example measurement |
|---|---|---|
| Correctness | Make invalid states difficult or impossible to express | Defects caught before execution; acceptance and property tests |
| Locality | Understand a feature without navigating unrelated layers | Files read/changed, context tokens, dependency span |
| Diagnostics | Rapid, actionable, machine-readable feedback | Edit-to-check latency; repair iterations |
| Canonicality | Few orthogonal concepts and idioms | Equivalent solutions, review consistency |
| Architecture | Mechanically enforced module and capability boundaries | Detected boundary violations |
| Development efficiency | Useful functionality per AI/human effort | Total tokens, review time, failed builds |
| Runtime efficiency | Minimal unnecessary allocation and computation | Peak RSS, allocations, CPU, throughput, latency, energy per operation |

The connection to resource-efficient software, including the German Blue Angel initiative, is a motivation. Kilan does not claim certification or automatic environmental compliance. Runtime resource use and total lifecycle cost must be measured independently of source size.

## 2. Language principles and non-goals

**Baseline.**

1. Every language feature must justify its existence through correctness, locality, useful expressiveness or resource efficiency.
2. Prefer orthogonal concepts that compose over specialised mechanisms that duplicate each other.
3. Semantics describe programmer intent. The compiler chooses an efficient representation when the choice is not observable.
4. The programmer should not repeat facts the compiler can reliably infer.
5. The compiler must not silently change a program's observable semantics in the name of efficiency.
6. Ordinary values have value semantics; shared identity and authority are distinct concepts.
7. Ownership is retained by default; read-only sharing is preferred when safe; relinquishment is part of consuming operations.
8. Deterministic scoped resource management is fundamental.
9. Error propagation is implicit; error handling and abstraction-changing error conversion are explicit.
10. Side effects require authority. Pure computation is the normal case, including computation that uses internal mutation.
11. Architecture is part of the language, not solely a collection of conventions.
12. Native platform standards such as SQL, HTML and CSS should not require redundant languages or runtime layers.
13. Diagnostics, formatting, testing and reproducible builds are part of the language experience.

### 2.1 Non-goals

- A clone of C++, Rust, Go, Java, Haskell or another language.
- Full class-based object orientation, implementation inheritance, arbitrary class hierarchies or a mandatory object runtime.
- A mandatory framework, ORM, reflection-based DI container, virtual DOM or template interpreter.
- Maximising syntactic compression at the expense of human comprehension.
- Introducing unchecked pointers or silently unsafe operations to obtain efficiency.
- Requiring arbitrary programmer-written lifetime expressions, proof terms or allocation annotations in routine application code.
- Taking a position on absolute performance, GC overhead, LLM quality or Green IT compliance without measurements.
- Creating a compiler before the semantics and representative programs are sufficiently understood.

Some facilities, such as advanced verification and optional managed storage, may be developed later if the experiments demonstrate their usefulness.

## 3. Syntax and program structure

**Candidate syntax; baseline canonicality.** The leading design is a restrained C-family syntax with explicit braces, functional expressions, conventional operators, no mandatory statement semicolons and a single canonical formatter. Indentation aids readability but does not define block structure. Lisp-like or indentation-sensitive alternatives remain useful comparison candidates for token and human-readability experiments.

The syntax of the minimal subset is defined in `Kilan-Core.md`, which takes precedence over this document. Decided there: commas between fields and variants, explicit `return`, named record literals, `self` functions called only with a dot, imports of individual names, and the loops `for` and `while`. Most examples in this document still use the earlier notation.

Illustrative example:

```kl
record Customer {
    id: CustomerId,
    name: String,
    email: String,
}

fn display_name(customer: Customer) -> String {
    return customer.name
}
```

- `fn` declares functions, `record` data aggregates and `enum` finite discriminated alternatives.
- `const` and `var` are the only binding forms (baseline). `var` permits reassignment and mutation; `const` permits neither.
- Mutability belongs to the binding, not to the type. **Candidate:** `const` is deep, so no field or element reachable through a `const` binding can be changed. The spelling of compile-time constants is open.
- `match` is exhaustive for finite alternatives and can produce a value.
- Conventional loops and expression-oriented conditionals are supported in the proposed model.
- Local types may be inferred; public contracts should be inspectable without reading implementation bodies.
- Directories as modules are the primary organisational unit; classes are not required.
- Free functions are fundamental. Receiver notation such as `customer.display_name()` may be syntactic convenience for functions associated with a type or authorised module, rather than a separate object model.

**Open:** exact grammar, newline/statement separation, operator precedence, identifier casing, named argument/record initialisation syntax, lambda syntax, function overloading, method lookup, visibility keywords and format rules. The first grammar should prefer a single clear spelling for each common construct.

## 4. Types, values and generic constraints

### 4.1 Type system

**Baseline.** Strong, static typing with sound safe-code guarantees, non-nullable values by default, explicit absence, algebraic data types (ADTs), exhaustive pattern matching, nominal domain types and generic type parameters.

```kl
record PolicyId { value: UInt64 }
record CustomerId { value: UInt64 }

enum PolicyStatus {
    Draft
    Active
    Cancelled
}

enum Option<T> {
    Some(T)
    None
}
```

The Option declaration illustrates the semantics; its actual standard-library or built-in representation is not fixed. Absence and failure are distinct. A missing optional field is not an implicit null, and an unsuccessful operation is not silently treated as absence.

```kl
fn label(status: PolicyStatus) -> String {
    match status {
        Draft     => "Draft"
        Active    => "Active"
        Cancelled => "Cancelled"
    }
}
```

Distinct domain types such as `CustomerId` and `PolicyId` must not become interchangeable merely because their representation is identical. Unsafe casts and accidental implicit narrowing/conversion must not be required for ordinary application code. Refinement types and value constraints are future research (§15).

### 4.2 Data types without classes

**Baseline.** No class inheritance. Composition, data types, functions, traits and capabilities are sufficient starting points.

- Records represent structured data with independent value semantics. A record held by a `var` binding or received as a `mut` parameter can be modified; other copies are unaffected.
- An enum is a finite, closed set of named variants, each of which predefines all or some fields of a value of the underlying type: `enum HttpStatus: Int { NotFound(404) }`.
- Unions express one of several types and can be named: `type Option<T> = Some<T> | None`. They replace enum variants with payloads, which some examples in this document still use. `Kilan-Core.md` §4 defines both.
- Traits express behavioural contracts, both as generic constraints and as service contracts.
- Resources represent non-copyable values with deterministic cleanup obligations (§8).
- Recursive types may require storage indirection. The programmer need not necessarily specify physical pointers or boxes to express a recursive tree.

There is no separate `struct` or `interface` construct (baseline). Open: whether a resource needs its own declaration or is a record with a `Drop` conformance, and when a trait may be dispatched dynamically.

### 4.3 Traits and capabilities

PHP traits are primarily mechanisms for mixing implementation into classes; Kilan's proposed traits are closer to Rust traits, Haskell type classes and C++ concepts: explicit, composable contracts that permit generic algorithms to reason about operations and guarantees.

```kl
trait Comparable {
    fn compare(self, other: Self) -> Ordering
}

fn maximum<T: Comparable & Copy>(a: T, b: T) -> T {
    if compare(a, b) == Less { b } else { a }
}
```

**Candidate trait features:** required operations, optional default implementations, associated types and constants, explicit conformances, static dispatch and optional dynamic dispatch. No trait fields, unrestricted overlapping implementations, PHP-style state injection or multiple inheritance of implementation. Constraint coherence and conformance discovery rules must be predictable.

Foundational capability candidates:

| Area | Capability examples |
|---|---|
| Comparison and hashing | Equatable, Comparable, Hashable |
| Duplication | Copy, Clone |
| Iteration and storage | InputIterator, ForwardIterator, Sized, Contiguous |
| Format and conversion | Display, Debug, From, TryFrom |
| Numeric algorithms | Numeric, add/multiply/order capabilities |
| Safety and lifetime | Transferable, concurrent read-sharing, Resource/Drop |

A capability may include semantic guarantees beyond method signatures, e.g. amortised complexity or validity under mutation. A type checker can enforce structural conditions, while behavioural guarantees may require trusted implementations, tests or proofs. Use the same concept for generic requirements and service interfaces wherever possible.

### 4.4 Generics

**Baseline direction.** Parametric polymorphism with explicit constraints, strong type inference for local code, associated types in suitable abstractions and compact public signatures.

```kl
trait Iterable {
    type Item
    type Error
    type Iter: InputIterator<Item, Error>

    fn iterator(self) -> Iter
}
```

Studied alternatives include C++ templates/concepts, Java erasure, C# reification, Rust monomorphisation, Go's restrained generics, ML/Haskell inference and type classes, Swift protocols and TypeScript structural constraints.

Kilan should avoid unrestricted C++-style template metaprogramming, complex overload tricks and advanced type-level computation unless demonstrated necessary. Nominal contracts are a promising default, with structural constraints for simple generic algorithms a candidate. Variance, associated-type resolution, higher-kinded types, const generics and explicit specialisation remain open.

**Implementation candidate:** choose shared generic implementations or monomorphised implementations based on type representations, optimisation opportunities and code-size costs. Reification only where semantically required. Provide diagnostics and predictable compilation; generics must not intrinsically require boxing of ordinary numerical values. Precisely specified semantics are more important than prescribing one compiler strategy.

## 5. Functions, capabilities and effects

### 5.1 Functional by default

**Baseline.** Kilan aims to be functional at observable boundaries and permits imperative implementation internally.

```kl
fn sorted<T: Comparable>(values: Vector<T>) -> Vector<T> {
    var result = values
    sort(result) // sort requires exclusive mutable access to result
    return result
}
```

This function must not change the caller's value. It may use in-place sorting and storage reuse when those changes are unobservable. In the illustrative assignment `values = sorted(values)`, the old value can potentially be consumed at the replacement boundary.

Unlike purely functional syntax, Kilan permits loops, local state and efficient algorithms that mutate storage. Purity is observable semantics, not an instruction-set restriction.

### 5.2 Lexical capability injection

**Baseline direction; candidate resolution rules.** A capability is an explicitly obtained authority to perform operations or access a service. A `using` clause declares contextual parameters; `with` establishes their lexical availability.

```kl
trait PolicyRepo {
    fn save(self, draft: PolicyDraft)
        using (mut tx: DbTx)
        raises PolicyError
}

fn create_draft(req: Request)
    -> Response
    using (repo: PolicyRepo, db: Database)
    raises PolicyError {

    with tx = db.begin_tx() catch { error => raise to_policy_error(error) } {
        const draft = create_policy_draft(req.holder_name, req.coverage)
        repo.save(draft)
        tx.commit() catch { error => raise to_policy_error(error) }
        return Response(draft.id, draft.status)
    }
}
```

The example assumes that the domain permits direct transaction authority and that `to_policy_error` maps infrastructure failures. A domain-specific transaction trait may be justified where stronger isolation is needed; do not introduce a wrapper merely because a pattern prescribes it.

`Kilan-Core.md` §12 defines the resolution rules and adds `provide` functions, from which the compiler builds the services of an application. It takes precedence over the examples here.

The intended semantics of contextual injection:

1. Required capabilities are visible in public signatures.
2. A capability is an argument passed by the compiler, not a lookup in a runtime container, global registry or thread-local variable.
3. `with` establishes a lexical environment. A newly acquired resource is owned by that scope unless ownership is explicitly transferred under its contract.
4. Contextual resolution follows the same visibility, access-mode and lifetime rules as ordinary arguments.
5. An unavailable or ambiguous required capability is a compilation error.
6. Injection does not grant ownership or mutation authority beyond what the declaration specifies.
7. For multiple matching capabilities, an explicit selection must be possible.
8. The specific capability and its implementation must satisfy applicable lifetime, execution-context and compatibility constraints.

```kl
fn replicate()
    using (source: Database, target: Database) {

    const rows = read_customers() using (db = source)
    write_customers(rows) using (db = target)
}
```

A trait conformance alone is insufficient to guarantee that a transaction belongs to the correct database. The compatibility relationship must be guaranteed by the types, contextual scope or runtime validation.

Public capability requirements should be explicit and stable. Inference for private functions is a candidate; automatically changing a public requirement set is a potentially breaking API change. No automatic global priority, arbitrary type-based selection or framework-driven runtime discovery.

### 5.3 Effects and authority

Access to time, randomness, network, persistent storage, system resources and other externally observable state must come from explicit authority in safe application code. The same applies to authority passed as an ordinary parameter or captured in a closure: merely omitting a `using` clause does not establish purity.

```kl
fn premium(policy: Policy) -> Money
fn normalize(mut policy: Policy)
fn current_age(person: Person) -> Int using (clock: Clock)
fn save(policy: Policy) using (repo: PolicyRepo) raises PolicyError
```

| Declaration | What the caller can infer |
|---|---|
| No external authority or mutation | Candidate for inferred purity if transitive operations are pure |
| `mut` argument | Authority to modify designated input |
| `using (clock: Clock)` | May access externally provided time |
| `using (repo: PolicyRepo)` | May invoke permitted repository operations |

Availability of a capability is an upper bound on permitted effects, not proof that the effect occurs. A precise effect system may additionally infer actual read/write effects and callback requirements. Resource destruction, panic, FFI, interior mutability, compiler-generated operations, nondeterminism, allocation and termination must all be addressed before stronger purity guarantees are formalised.

**Candidate:** infer purity instead of requiring a `pure` annotation for routine functions. Explicit proof or effect restrictions may matter for optimisation and public APIs. Purity does not imply termination, absence of errors or automatic profitable parallelism.

### 5.4 SOLID without classes

| SOLID principle | Kilan support |
|---|---|
| Single responsibility | Cohesive, recursively nested modules |
| Open/closed | Traits and composition |
| Liskov substitution | Explicit conformance and behavioural contracts |
| Interface segregation | Small capability-based contracts |
| Dependency inversion | Lexical capability provision and explicit composition |

The compiler can verify some boundary and conformance rules; it cannot generally prove cohesion or substitutability from signatures alone. The goal is to make good architecture natural rather than compulsory ceremonial abstraction.

### 5.5 Testing via capability substitution

```kl
test "creates a policy draft" {
    var repo = InMemoryPolicyRepo()
    const db = TestDatabase()

    with repo, db {
        const response = create_draft(sample_request)
        assert(response.status == Draft)
        assert(repo.count() == 1)
    }
}
```

Whatever concrete implementation type is supplied, the compiler verifies its contract and admissible access. A fake with mutable state needs a suitable explicit mutation or synchronised-service capability. When concrete implementations are statically known, dispatch and composition can be specialised without a mandatory runtime DI mechanism.

## 6. Typed error handling

### 6.1 Declared, finite error sets

**Baseline.** Expected recoverable failures are values of enums. A function declares every error that can reach its caller with `raises`, separately from its return type. Ordinary errors do not use unrestricted exceptions. A function without `raises` cannot fail.

```kl
fn load_config(path: Path) -> Config
    raises IoError | ConfigError {

    const text = read_file(path)
    const config = parse_config(text)
    return config
}
```

`Result<T, E>` remains available as an ordinary data type, for example to collect several outcomes. It is not the propagation mechanism.

`IoError | ConfigError` is a union. Unions are ordinary types and not limited to errors; `Kilan-Core.md` §4 defines them. Multiple failures need not be wrapped in a new bespoke error enum for every operation. Domain-specific named errors remain useful for API abstraction.

The compiler derives which error types can reach the function boundary after local handling. Private functions may infer an error set. Public functions declare the contract; adding an unhandled error outside that contract is invalid. Precise union normalisation and nominal identity rules are open.

### 6.2 Implicit propagation, explicit handling

**Baseline.** The programmer writes the successful computation. The compiler inserts the necessary propagation that a Rust-like language would express using a propagation operator.

```kl
const text = read_file(path)
```

A call always yields the success value. An error exits the current function and passes the same error to its caller, if the declared error set permits it. Cleanup at the affected scope exits still runs. This does not depend on the type expected by the surrounding context.

Errors are handled locally with `catch` (candidate syntax):

```kl
const text = read_file(path) catch {
    NotFound => ""
    other    => raise ConfigUnreadable
}
```

Turning a failure into a value is always explicit. `capture` is a provisional name:

```kl
const outcome: Result<String, IoError> = capture read_file(path)
```

**Baseline for the first prototype:** the call site carries no marker such as `try`. Tooling shows the possible exits instead: hints in the IDE for people, `kilan api` for agents (§14.1). Whether a marker reduces defects should be measured later.

An out-of-contract failure that is not handled or transformed locally is a compile-time error. Infallible functions may only call fallible operations if they handle the errors locally. A discarded result must not silently swallow a failure; a statement call either propagates or explicitly handles it.

**Open:** overload resolution, failure ordering, the exact `catch` grammar and the final name of `capture`. The compiler should expose potential propagation edges in diagnostics and structured metadata.

### 6.3 Explicit error translation

```kl
fn create(input: CustomerInput)
    -> Customer
    using (repo: CustomerRepo)
    raises CustomerError {

    validate(input)
    const customer = repo.insert(input) catch { error => raise to_customer_error(error) }
    return customer
}

fn to_customer_error(error: DatabaseError) -> CustomerError {
    match error {
        UniqueViolation("customers_email_key") => EmailAlreadyExists
        other => PersistenceFailure
    }
}
```

Translation is explicit at architectural boundaries. Infrastructure error details may be retained privately for diagnostics, without leaking types or sensitive information into the public business contract. Automatic open-ended error conversion tables are not part of the baseline.

`catch` covers both local handling and translation. Do not introduce further error syntax without evidence.

### 6.4 Failure classes

| Kind | Representation or mechanism |
|---|---|
| Expected business/operational error | Typed error declared with `raises` |
| Successful optional absence | Option |
| Programming defect or violated invariant | Panic or another defined defect mechanism (open) |
| Cancellation, fatal failure, exhaustion | Semantics to be defined alongside concurrency and resource management |

Every normal control-flow exit, including implicit error propagation, must respect RAII obligations. Panic unwinding, abrupt termination and out-of-memory behaviour are not yet specified; no guarantee of cleanup on process termination or hardware failure is implied.

### 6.5 Errors from callbacks

**Baseline.** The type of a callback names its errors like any signature. A type parameter stands for errors the function does not know. The compiler infers it at the call.

```kl
fn map<T, U, E>(items: Vector<T>, f: fn(T) -> U raises E) -> Vector<U> raises E

fn load<T, E>(read: fn() -> T raises DatabaseError | E) -> T
    raises LoadError | E
```

`map(customers, display_name)` cannot fail. `map(paths, read_file)` can fail with `IoError`. `load` replaces `DatabaseError` and passes on the rest.

A component that stores callbacks, such as a router or an event dispatcher, is a boundary: it accepts `E` together with a handler for it and does not pass `E` on. Its signature therefore does not accumulate the errors of the application. `Kilan-Core.md` §10.4 shows the pattern.

An earlier version passed callback errors on implicitly and listed suppressed ones with `catches`. It was dropped because complete signatures need fewer rules and are exact for several callbacks.

**Open:** whether capabilities needed by a callback appear in its type or are only captured from its environment.

## 7. Ownership, sharing and memory safety

This is Kilan's central research topic. The baseline intent is to obtain safe value semantics and predictable lifetime management without making programmer-facing general borrowing the universal programming model.

### 7.1 Semantic guarantees versus storage strategy

**Baseline.** Values are independent in their observable data semantics. An assignment of an ordinary copyable value does not create shared mutable identity. The compiler may reuse registers, stack space, inline storage, heap storage or an allocation region, provided the selected representation preserves the language's guarantees.

Records and fixed-size aggregates should support automatic, inline storage without mandatory heap allocation. A collection descriptor can be automatic while it owns a dynamically allocated backing buffer. A physical stack location is not guaranteed for every local value.

**Safety goals in safe code:** no dangling references, use after free, double destruction, invalid pointer dereference, uninitialised-value access, unchecked out-of-bounds access or data race. These are intended guarantees, not currently proved properties of a compiler.

### 7.2 Ownership is hierarchical; relationships need not be

An owner is responsible for a value's lifetime and, when mutable, is the source of write authority. Contained values and allocated storage form an ownership hierarchy. Logical references (e.g. identifiers of symbols, windows or graph nodes) may form arbitrary graphs without forming ownership cycles.

Ownership retention is the default. Access to an owner's data does not by itself transfer ownership, extend the owner's lifetime or confer permission to mutate it.

### 7.3 Read-only sharing is not shared ownership

The motivating example is a CSV reader that exclusively owns and reuses a byte buffer. Only the reader can authorise writes to that buffer. Read-only index iterators can identify ranges in its storage. Strings constructed from suitable iterator ranges may initially share the bytes.

```kl
const buffer = read_buffer(input)

const name = String(name_begin, name_end)
const email = String(email_begin, email_end)
const customer = Customer(id, name, email)

print(name)
```

Neither the string nor the record needs to own the source buffer. The buffer remains owned by the reader and retains its automatic lifetime. Multiple consumers may read the relevant range until its validity ends.

The essential distinction:

| Concept | Semantic meaning |
|---|---|
| Value | An independent logical value |
| Share | Non-owning, read-only access while source storage is valid |
| Own | Exclusive responsibility for a contained value or resource |
| Logical identity | Reference to a particular entity, not a copy of its state |
| Service authority | Access to controlled operations on state |

Physical sharing of storage for a value is permitted only if the value's observable contents remain correct. Sharing is not promises of current live mutable state and does not imply reference counting. A specialised live identity handle, if introduced, has different semantics.

### 7.4 Automatic materialisation

**Key candidate.** Before storage is invalidated, a surviving value that shares a snapshot of its data must be made independent of the invalidation. The compiler may:

- Keep sharing while the relevant storage remains valid.
- Transfer backing storage at an allowed ownership boundary.
- Materialise an independent copy of the necessary data.
- Construct the value directly in its destination.
- Use an eager safe representation when proving a deferred optimisation is impossible.

Invalidation is not limited to lexical scope exit. It includes a potentially conflicting write, overwrite of a reader's buffer, collection reallocation, element removal, resource destruction or asynchronous execution that might overlap source mutation.

```kl
const first = customers.next()
const second = customers.next()
print(first.name)
```

If `first` is an ordinary independent customer value, its name must still be the first customer's name after the second read. If both were backed by the same reusable buffer, a materialisation, suitable immutable backing storage or an equivalent safe strategy is required before that buffer can be overwritten.

The programmer does not specify which physical strategy is used. Sharing dependencies propagate transitively through strings, aggregates, iterators and permitted closures. A range must carry or allow derivation of sufficient storage-provenance information; two arbitrary integers alone do not identify a safe range.

The rule applies to *copyable snapshot values*. It cannot solve every reference problem. Non-copyable resources, weak identities, external handles and already-running concurrent readers cannot be duplicated or retargeted merely to preserve a value. The compiler must reject a conflict where the semantic contract provides no valid alternative. If parallel readers already hold a direct view into a buffer, a write must wait for them or be prevented; copying after an unsynchronised read/write conflict is invalid.

### 7.5 Ownership transfer and move optimisation

**Baseline.** Explicit ownership relinquishment is a semantic contract. No universal call-site `move` operator is required by the current design.

```kl
fn print(value: Customer)
fn modify(mut value: Customer)
fn enqueue(own value: Customer)
```

| Parameter | Permission |
|---|---|
| Default | Read-only access; caller retains ownership |
| `mut` | Temporary exclusive mutation authority |
| `own` | Consumes the source value; transfers ownership |

The declaration, not redundant syntax at the call site, establishes consuming behaviour. An argument passed to an `own` parameter cannot subsequently be used as if still owned. Exact call-site syntax for mutation and consumption is open.

Operations that explicitly remove elements from a collection can transfer ownership while the collection survives and retains its invariants.

```kl
fn pop<T>(mut self) -> Option<T>
```

The implementation removes the element and transfers it directly to the result. There is no need to declare `own` on an ordinary return type if the return contract establishes the result's semantics. The compiler must know the implementation's removal/transfer operation; it need not infer it from the function name and must not guess when it lacks proof.

```kl
fn push<T>(mut self, own value: T)
```

Here the consuming parameter is meaningful because the caller deliberately gives up ownership. A non-consuming insertion for copyable values may also be useful; whether distinct collection methods are needed remains open.

Automatic physical relocation or reuse is allowed when the source's logical lifetime ends (scope exit, replacement, or provable last use where no observable destruction or invalid access changes). For instance:

```kl
fn wrap() -> Customer {
    const name = "Alice"
    return Customer(1, name)
}
```

The compiler may transfer movable backing storage instead of copying. Ordinary application code should not expose partially moved-from objects or dangling subobjects. If an aggregate's field is explicitly extracted while the aggregate survives, the operation must preserve its invariants, e.g. collection removal or atomic field replacement.

Copy elision, memberwise movement, direct construction and last-use optimisation are implementation mechanisms, not extra semantic requirements placed on users.

### 7.6 Copying costs

A copyable value may require storage duplication to preserve its semantics. Cheap `Copy` and explicit potentially expensive `Clone` capabilities were proposed. Automatic materialisation creates a tension with explicit duplication: hidden large copies are correct for many value operations but may be undesirable for resource efficiency.

**Open:** distinguish the guaranteed semantics of copyable types from cost-related capabilities, determine when an explicit clone must be requested, provide no-allocation or complexity guarantees and surface costly materialisation in compiler reports. Avoid presenting inferred storage decisions as guaranteed zero-copy behaviour.

### 7.7 Strings

**Baseline.** String is an immutable value. An immutable backing allocation may be shared safely without exposing mutable aliases. A string constructed from a suitable range may temporarily share source bytes, subject to valid text encoding and the snapshot/materialisation rules.

Candidate mutable alternatives are fixed-size `Array<Char, N>`, growable `Vector<Char>` or byte buffers. A special StringBuilder need not be core syntax and may not be necessary if library collections suffice.

**Open:** Unicode encoding and character semantics (byte, code unit, scalar value or grapheme cluster), valid substring boundaries, length/index complexity, small-string optimisation, retention of large backing buffers by small slices and text manipulation APIs.

### 7.8 Compiler obligations and feasibility

A practical implementation must represent source/storage provenance and the relationship between owners, snapshots, aliases, effects and identity handles. Candidate mechanisms include escape and liveness analysis, region analysis, alias and effect summaries, recursive aggregate analysis, representation-specific operations and interoperable compiled contract metadata.

Safety cannot depend on an optimiser succeeding. A conservative eager materialisation is a possible fallback for copyable values. For resources and identities that cannot be copied, use explicit valid transfer, a checked lifetime relationship or reject code for which safety cannot be established. Separate compilation and dynamic dispatch must not bypass these constraints.

The challenge is to determine whether this model can be formalised and implemented without Rust-like lifetime annotation complexity or a prohibitively expensive runtime mechanism. This is not yet resolved. Particular scrutiny is needed for arbitrary aliases, mutable recursive values, FFI, closure capture, multi-threaded invalidation and error cleanup.

### 7.9 Allocation and garbage collection

**Open.** Kilan does not conclude that tracing GC is inherently slow or that a GC-free design is inherently superior. The relevant comparison includes development cost, total CPU and RAM, allocation rate, workload, latency and implementation complexity.

Experiments 1–4 can be modelled using automatic values, uniquely owned allocations, RAII, snapshot sharing, scoped access and typed object identifiers. No mandatory tracing collector has been demonstrated necessary for those conceptual applications. This is a result of the selected architectures, not evidence that all useful programs can avoid GC.

Candidate implementations include escape-analysis-based automatic storage, owned allocations, root-owned arenas, explicit managed reference types or an optional tracing collector for appropriate workloads. Region/arena inference may be useful for compilation phases, requests or temporary computations. Bulk reclamation does not remove obligations to execute observable destructors. Simple arenas may retain dead storage until a region ends.

A no-dynamic-allocation or GC-free target profile for embedded and critical code remains a research item, not an established language guarantee.

## 8. RAII and resource lifetimes

### 8.1 Deterministic cleanup

**Baseline.** Resource acquisition establishes a unique, scoped cleanup obligation. Resource acquisition and lifetime are represented by values, not by an implicit container lifecycle or finaliser.

```kl
fn convert(source: Path, target: Path)
    raises IoError | CsvError {

    const input = io.open(source)
    var output = io.atomic_writer(target)
    json.write_array(output, csv.read<Customer>(input))
    output.commit()
}
```

Local resources are cleaned up on ordinary scope exit and implicit error propagation in an order that respects dependencies. A transaction whose commit has not succeeded should attempt rollback on cleanup. A connection lease returns usage rights to its pool. A subscription unregisters its callback under its defined lifetime protocol.

Cleanup must not silently commit a potentially fallible operation. Observable success operations such as committing data, closing a writer that can fail or finishing a response are explicit and return errors where appropriate. Rollback/unsubscribe failures and destructor failure policy must be defined; no destructor can make externally fallible operations infallible merely by hiding their error.

**Candidate:** `resource` and `drop` declarations or a suitable trait. The exact destructor syntax, order, interaction with partial initialisation, failure and cancellation are open.

### 8.2 Connection leases and non-owning dependencies

```kl
resource ConnectionLease {
    share pool: DatabasePool
    id: ConnectionId

    drop {
        pool.release(id)
    }
}
```

This is conceptual syntax. `share pool` denotes a non-owning service dependency, not ordinary snapshot data. The pool owns connections; the lease owns the exclusive right to use one of them.

Destroying a lease does not destroy its pool. Independently, the pool must remain available until the lease is released. Application/request composition can establish the necessary lifetime relationship and shutdown ordering.

If a lease escapes a scope in which its pool would be destroyed, the compiler cannot invent a copy of the pool. It must establish a permissible dependent transfer, a longer-lived pool or reject the operation. Non-owning known-live dependencies are not weak references; weak handles require validation on use.

### 8.3 Scoped capabilities and destruction

A `with` block can introduce a transaction, lock, request, rendering or another capability; the token grants only its declared authority. Contextual arguments do not transfer the cleanup obligation by default.

Owned resources transferred into a lazy iterator, callback or response must be destroyed when that new owner completes, fails or is cancelled. Related non-owned resources must still outlive that owner. The compiler must not silently extend the lifetime of an arbitrary resource to make a reference valid.

## 9. Recursive modules and distribution

### 9.1 Architectural modules: Matryoshka / Recursive Modulith

**Baseline.** Kilan uses one recursively nestable, file-oriented module concept rather than independent package, namespace, class and project hierarchies. Architecture should be visible in the filesystem and mechanically enforced at every level.

A representative application layout:

```text
insurance/
    module.toml
    main.kl
    config/
        config.kl
    common/
        types.kl
    policies/
        policies.kl
        common/
            policy.kl
        creation/
            creation.kl
            validation.kl
            view.kl
        renewal/
            renewal.kl
        persistence/
            store.kl
    claims/
        claims.kl
        filing/
            filing.kl
```

Directories are the modules and establish recursively nested boundaries; files only divide them. There is no facade file. There is no separate namespace declaration that can contradict its filesystem position.

At each level, distinguish configuration/composition, explicitly shared common declarations and cohesive domain functionality. The same recursive structural idea applies from application through bounded context, use case and action. The layout is an example, not a requirement to create empty `config` or `common` directories.

### 9.2 Visibility and dependency policy

**Baseline.** A directory is a module, and imports name the directory. `pub` reaches one level out, to the directory above the declaration's own and everything below it. In the `module.toml` of a directory, `public = true` extends this to the whole package or application, and `[package]` with its `export` list to other programs. A `pub` declaration names only types visible at least as far as itself. `Kilan-Core.md` §11 defines this. Special directories such as `common` and `config`, facade files, re-exports and a general ban on circular imports are not part of the language; a project that wants a boundary gives the directory a name (`Architecture-Models.md`). The list below states the earlier considerations.

- Declarations are private by default. Public exports are explicit.
- A module can expose selected declarations from its descendants; outside clients cannot reach through that boundary into hidden implementation details.
- Siblings interact through visible contracts, not each other's private implementation.
- Ancestor state and implementation are not implicitly imported into descendants.
- Import/importer identity and resolved dependencies are inspectable by the compiler.
- Strongly coupled cyclic imports across architectural boundaries are prohibited by the baseline direction; permissible recursion within modules and interfaces must be defined separately.
- A common module is a deliberately shared dependency, not an exemption from visibility restrictions.
- Required capabilities form part of a module's dependency surface; they cannot bypass boundaries.

The precise rule matrix for parent, child, sibling, ancestor/common/config access and explicit re-exports is open. It should be expressed as a small recursive rule set rather than a list of special cases, and tested against the Recursive Modulith architecture.

### 9.3 Distribution modules: module.toml

**Baseline proposal.** Placing a `module.toml` at a directory root marks the subtree as an independently buildable, extractable and versionable distribution module. Ordinary architectural boundaries do not require a manifest.

```toml
[module]
name = "insurance.policies"
version = "1.2.0"

[dependencies]
database = "1.4"
validation = "2.0"
```

`Kilan-Core.md` §11 defines the schema of the prototype: the table is called `[package]`, lists the exported modules, and such a package imports only from itself, its dependencies and the standard library.

The manifest contains facts that cannot be derived from source, such as distribution identity, version and external dependency selections. Exported APIs and required capability contracts should be derived if possible, rather than duplicated in TOML.

The compiler and toolchain must verify an extractable module can be used without its original parent, that external dependencies are declared, that public types and capability contracts do not leak inaccessible implementation details and that it can be checked, tested and built independently. Nested manifests are supported conceptually; workspace composition, nested publication and version compatibility are open.

### 9.4 Composition root and DI

Application construction establishes long-lived services and provides explicitly required interfaces. A statically known composition can be validated for missing requirements, incompatibility, construction cycles and lifetime ordering. Construction follows dependencies; teardown must respect dependent resource lifetimes.

The language does not require annotation scanning, runtime proxies or a container. Ordinary functions, `using` requirements and `with` provision can express composition. Optional declarative application/lifetime syntax is open and should be introduced only if necessary.

## 10. Collections, iterators and algorithms

### 10.1 Standard collection set

**Baseline direction.** Generic collections belong to the Standard Kilan Library (SKL). It is a package written in Kilan whose names are imported like any others; only the types with literals of their own (`Bool`, `Int`, `Decimal`, `String`) are built in. The compiler provides types, indexing/iteration syntax and efficient representations where necessary, not a separate built-in implementation of every container.

| Collection | Intended role |
|---|---|
| Array<T, N> | Fixed-size contiguous values |
| Vector<T> | Dynamic contiguous values |
| Slice<T> | Range or sub-sequence, with defined access and validity semantics |
| List<T> | Linked sequence where justified |
| Deque<T> | Efficient manipulation at both ends |
| HashMap<K, V>, HashSet<T> | Hash-based lookup and membership |
| OrderedMap<K, V>, OrderedSet<T> | Ordered lookup and membership |
| Queue<T>, Stack<T> | FIFO and LIFO interfaces/adaptors |
| ObjectStore<T> | Candidate identity-oriented collection (§11) |

The exact API, default mutation rules, allocation guarantees, iteration ordering and invalidation rules are open. Prefer adaptors over duplicating storage implementations.

### 10.2 Capability-based iterators

**Baseline.** Inspired by precise C++ iterator contracts, algorithms specify the weakest sufficient capabilities rather than concrete container types.

| Traversal capability | Guarantee to specify |
|---|---|
| Input | Read and advance; potentially single pass |
| Forward | Multipass traversal with independent valid positions |
| Bidirectional | Advance and move backwards |
| Random access | Constant-time position arithmetic/distance under the defined contract |

**Baseline.** From Forward upwards, traversal uses positions: plain values that are only meaningful together with their container, instead of pointer-like iterators. `Kilan-Core.md` §8 defines the traits and their contract.

Writable output is independent of readable input. In the proposed abstraction, contiguity is a separate storage guarantee rather than a universal requirement of random access.

Other orthogonal capabilities include exact/efficient size, contiguity, indexing, writable elements, stable identity or reference validity, splittability and allowed concurrent access. A pair of index iterators can denote a read-only range. An iterator's provenance, storage access mode and invalidation rules are distinct from its traversal category.

An iterator over a streaming CSV parser is normally an input iterator, not a forward iterator. Multipass guarantees are not inferred merely because a value can be moved or returned.

**Candidate:** ranges and independent sentinels, associated item/error types, fallible iteration and output writers with efficient bulk operations. Where a fallible iterator is used in a loop, its errors must participate in the function's error set.

### 10.3 Algorithms and complexity

```kl
fn find<T: Equatable, R: Forward<T>>(items: R, target: T) -> Option<R.Position>
fn reverse<T, R: Bidirectional<T> & Writable<T>>(mut items: R)
fn sort<T: Comparable, R: RandomAccess<T> & Writable<T>>(mut items: R)
```

Algorithms must declare their actual requirements, including mutability, swapping/permutation, comparator requirements and failure modes where relevant.

| Algorithm | Minimum useful constraint |
|---|---|
| Count, reduce | Input |
| Find a position | Forward |
| Copy, transform | Readable input + writable output |
| Reverse in place | Bidirectional + writable |
| Binary search | Sorted range; forward can be sufficient but iterator movement costs differ |
| General comparison sort in place | Random access + writable/permutable elements |
| Parallel transformation | Transfer or safe sharing of items; bounded scheduling |

Time and space complexity should distinguish comparisons, iterator steps, allocation, copying and auxiliary storage. An algorithm may promise a weaker bound for a weaker iterator category. An API's semantic requirements must not depend on unspecified implementation assumptions.

### 10.4 Streaming as a natural consequence

Input/output iterators should compose across file conversion, database cursors, parsing, serialisation and HTML rendering. Bounded streaming should be expressible without constructing an intermediate collection or string by default when the required operation needs only one pass.

The standard library must specify whether a given iterator owns its source, depends on a longer-lived source, produces independent values or provides restricted non-escaping access. These contracts are important even if final Kilan syntax hides most representation detail.

## 11. Identity and object stores

**Candidate.** Many applications require references to a specific entity, not shared snapshots of its fields. A compiler symbol reference, GUI window identifier or graph edge cannot be turned into an independent copy without changing its meaning.

A standard `ObjectStore<T>` or generational arena could support typed, stable identity while a single store owns the actual data.

```kl
var symbols = ObjectStore<Symbol>()
const price = symbols.insert(Symbol("price", Int))
const quantity = symbols.insert(Symbol("quantity", Int))

print(symbols[price].name)
```

Records can contain `SymbolId` or `Handle<Symbol>` values. Stores can use contiguous arenas, stable indices or other efficient representations independently of physical addresses. A generational identifier can prevent an old ID from referring to a new entity after slot reuse. The meaning of an ID must include store identity or enforce its validity for the intended store.

A fallible or optional lookup is required when the entity may have been destroyed:

```kl
match windows.find(window_id) {
    Some(window) => window.dispatch(event)
    None         => {}
}
```

A successful lookup followed by access must be protected against concurrent destruction, e.g. by confinement to the UI thread, a synchronous operation on the store or another verified protocol. Typed identity handles are not automatically lifetime-safe just because their representation is an integer.

A store provides multiple logical relationships without cyclic ownership. Explicit general managed references and weak pointer abstractions remain open; the experiments will compare how often stores suffice versus when they add unacceptable indirection or expressiveness costs.

## 12. Concurrency and parallelism

**Open research area.** Experiments 1–4 already use concurrency concepts, but the dedicated concurrent-server experiment is not yet completed. This section records constraints and candidates, not a selected scheduler or memory model.

### 12.1 Separate the questions

| Concern | Question |
|---|---|
| Ownership and access | Which data can become visible to another task? |
| Concurrency | How do tasks make overlapping progress? |
| Parallelism | When is work distributed simultaneously across cores? |
| Scheduling | How are tasks mapped to execution resources? |
| Cancellation | How are lifetime, failure and cancellation communicated? |
| Communication | How do tasks exchange values without races? |

### 12.2 Established constraints from prior experiments

- The owner retains write authority. Conflicting reads/writes may not race.
- Ordinary values entering a worker must be independent of invalidated source storage.
- Safe immutable storage may be shared across workers while its lifetime is guaranteed.
- Read-only sharing of data differs from access to synchronised service operations.
- Exclusive mutation may be granted to a worker for a disjoint portion of an aggregate under a verified access contract.
- Thread-affine authority, e.g. the UI capability, must not be sent to arbitrary workers.
- Resource cleanup should follow actual task completion and lifetime constraints, not just the end of the function that started a task.

**Candidate:** recursively infer capabilities such as `Transferable` and safe concurrent sharing from type contents and contracts. A resource may be transferable even when non-copyable; a type containing a thread-confined dependency may not be transferable. Names and rules are open.

### 12.3 Bounded parallel pipelines

```kl
customers(path)
    .parallel_map(calculate)
    .write_to(output)
```

A reader owns and reuses its buffer. The calculation function is the same in sequential and parallel variants. Before worker access can overlap the next buffer write, implementations must materialise independent records, transfer allowed whole allocation units, or guarantee safe immutable sharing. In the chosen CSV case the reader retains its buffer; copies of surviving data are the natural fallback. A bounded reusable buffer pool may avoid per-item allocation.

The pipeline contract must specify resource bounds, backpressure, output ordering, error selection, cancellation and ownership of in-flight values. A limit on queue length is not necessarily a limit on bytes when items have variable sizes.

Parallel execution should be requested explicitly where it affects ordering, effects, failure semantics or resource consumption. Pure independent computations are easier to parallelise, but purity does not guarantee that parallel execution is beneficial or that the runtime can freely reorder all failures.

### 12.4 Candidate execution model

Compare OS threads, Go-like lightweight tasks, Java-style virtual threads, stackless async/await, structured concurrency, channels, actors, event loops and parallel data-processing libraries. Their interaction with resource management, blocking foreign calls, debugging, memory overhead, scheduling fairness and cancellation must be assessed.

A promising target is ordinary synchronous-looking effectful functions running on lightweight tasks:

```kl
fn handle(request: Request)
    -> Response
    using (db: Database, http: HttpClient)
    raises RequestError {

    const customer = db.find(request.customer_id)
    const rating = http.get(customer.rating_url)
    return render(customer, rating)
}
```

This example assumes errors have been mapped or covered by RequestError. No explicit `async`/`await` is required in the candidate syntax. Achieving that may require stackful tasks, suspension-aware libraries or another runtime strategy. It is not a claim that arbitrary blocking system or foreign calls can yield efficiently.

Structured concurrency is a strong candidate: child tasks have defined owners; scope exit handles completion, errors and cancellation; task-owned resources live through completion. The compiler and runtime must distinguish a request cancellation from actual completion of an operation and from transactional rollback.

### 12.5 GUI and service concurrency

A GUI event handler can receive its window state through event dispatch instead of capturing arbitrary mutable state.

```kl
fn on_name_changed(mut state: EditorState, name: String) {
    state.draft.name = name
    state.errors = validate(state.draft)
}
```

A background save receives an independent draft and permitted repository authority, then sends a result event to a window handle. If the editor has closed, the registry discards the event safely. Closing a window may request cancellation, but cannot undo a database commit.

A shared pool or service owns its mutable internals and exposes synchronised operations. The caller does not gain unrestricted shared mutation of service state. A `using (ui: UiThread)` capability can constrain operations to a permitted execution context.

RAII subscriptions need a clear protocol for an in-flight callback: deregistration alone does not establish that no callback is running. Serial UI dispatch is a promising simplification.

**Open:** scheduler, memory ordering, task/local storage, atomics, mutexes, channels, select, cancellation API, deadlock/reentrancy, fairness, timeouts, resource destruction during failure, task error ordering and whether concurrency needs dedicated language syntax beyond capabilities and library APIs.

## 13. Typed DSL blocks and streaming output

### 13.1 Extensible language blocks

**Baseline proposal.** Rather than hardwire HTML, SQL or a GUI toolkit into the language, Kilan provides a restricted integration point for typed language blocks inspired by Okygraph. The host language owns expressions, types, scope, capabilities and control flow; a sandboxed compiler plugin interprets the named DSL.

```kl
const page = `html
    <h1>{customer.name}</h1>
`
```

Other candidate blocks include SQL, CSS, GUI descriptions and domain-specific notations. Do not invent a CSS dialect merely to embed CSS. Host interpolation and control flow must remain unambiguous. The delimiter/raw-text/escaping grammar is open.

Plugins should emit a validated restricted intermediate representation with source maps, rather than arbitrary unchecked host-language text. Host compilation rechecks generated code's type, ownership, capability and visibility constraints. Generated operations must remain inspectable.

### 13.2 Plugin sandbox and repeatability

Plugins receive relevant type information, their block source and declared inputs. They return diagnostics and validated generated representation. Direct filesystem, environment, clock, network and process access is denied by default. Execution must have resource budgets. Declared schema files used to validate SQL are preferable to querying an arbitrary live database during compilation.

WebAssembly is a candidate sandbox, not a requirement. The compiler plugin API version, trust model, determinism requirements, validation algorithm, execution limits and dependency resolution need specification. Compiler plugins must not become an unconstrained second programming system that bypasses core safety.

### 13.3 Streaming HTML

A named HTML block should be usable as an output operation, not necessarily a materialised string or object tree.

```kl
fn list_page<E>(mut customers: InputIterator<Customer, E>, mut output: HtmlOutput)
    raises E | IoError {

    output << `html
        <table>
            <thead>
                <tr><th>Name</th><th>Email</th></tr>
            </thead>
            <tbody>
                {for customer in customers {
                    `
                    <tr>
                        <td>{customer.name}</td>
                        <td>{customer.email}</td>
                    </tr>
                    `
                }}
            </tbody>
        </table>
    `
}
```

Markup and interpolation syntax are illustrative. The plugin may generate direct writes of static fragments and context-appropriately escaped dynamic values to a buffered output iterator.

Target dataflow:

```text
Database cursor -> current record -> generated renderer
                -> response buffer -> network
```

The reader owns the cursor buffer. The current record may share valid data until it is consumed; a rendering function needs only read authority. Compatible implementations could avoid intermediate per-row string allocations, collections, template interpretation and a fully materialised HTML document. This is a hypothesis, not a measured result or universal guarantee.

Safety requirements include contextual escaping (text, attribute, URL and other permitted contexts), explicitly controlled raw content, parameterised SQL binding and validation of plugin-generated capabilities. Typed interpolation alone does not guarantee safe HTML or SQL.

### 13.4 HTTP response typestate

Headers/status must be committed before body bytes are transmitted. Once committed, they cannot be silently replaced to report a later failure.

```kl
fn list(request: Request, own response: ResponseWriter)
    using (db: Database, repo: CustomerRepo)
    raises DatabaseError | IoError {

    const connection = db.acquire()
    var customers = repo.list(connection)

    response.status(200)
    response.header("Content-Type", "text/html; charset=utf-8")

    var body = response.begin_body()
    list_page(customers, body)
    body.finish()
}
```

Candidate: `begin_body` consumes a response-preparation state and returns a body writer. Types plus ownership can express typestate without an additional language feature. Finishing the response explicitly reports fallible completion. RAII cleans up on failure.

If the cursor fails after headers have been sent, the HTTP library cannot turn the response into an ordinary HTTP 500 response. It must apply a defined streaming failure policy (e.g. abort or application-specific protocol). A response that lazily owns a cursor must also hold any required connection lease safely. The latency/connection-pool cost of streaming to slow clients warrants comparison with bounded buffering and pagination.

### 13.5 Desktop UI

A `ui` plugin may provide strongly typed widgets, properties and event handlers. Prefer compiled bindings or persistent native widgets where suitable; no virtual DOM is mandated. Reactivity can initially use a library abstraction with explicit batched mutation boundaries, rather than a language-wide reactive subsystem. Dynamic dependency analysis and lifecycle-safe callback binding remain research questions.

## 14. Toolchain and ecosystem

### 14.1 One default workflow

**Baseline proposal.** One command-line tool, provisionally named `kilan`, provides a zero-configuration-by-default workflow with four canonical public phases. Necessary explicit manifests, target settings and publication credentials are not eliminated by a default workflow.

| Command | Responsibility |
|---|---|
| `kilan check` | Parse AST, check Matryoshka visibility, resolve capabilities, validate types and error sets, analyse ownership/sharing, run sandboxed DSL plugins, produce diagnostics |
| `kilan test` | Execute unit and integration test suites against the same contracts; support lexical capability substitution |
| `kilan build` | Produce deterministic optimised native or selected target-platform artifacts using resolved dependencies |
| `kilan publish` | Verify extractability, package versioned module.toml subtrees and sign/publish artifacts |

All four commands use the same incremental compiler infrastructure and resolved dependency graph. Checking, testing and DSL expansion themselves require dependency metadata; resolution cannot be deferred exclusively until build.

The desired edit-to-check loop is sub-second for representative incremental edits. This is a target that must be benchmarked, not a promised threshold for arbitrary codebases, cold builds or proof checking.

**Signature queries (baseline direction, provisional names).** In addition to the four phases, a read-only query gives an agent the signatures it needs in one call:

| Command | Output |
|---|---|
| `kilan api <module>...` | Public signatures the modules offer |
| `kilan api <module>... --uses` | Signatures from other modules that are actually used, and each call that can exit early with its computed error set |

Because the errors of generic functions such as `map` are inferred per call (§6.5), the second form reports facts that signatures alone do not show. IDE hints use the same data. `kilan check` should include the affected signatures in its diagnostics, so that an agent does not depend on running the query first.

### 14.2 Dependency selection and reproducibility

**Candidate:** deterministic Minimal Version Selection (MVS) inspired by Go, with a lockfile recording resolved inputs. Version compatibility rules must include public types, capabilities, error sets, DSL plugin APIs and behaviour contracts. Adding a new required capability or widening a public error contract can be a breaking change even without changing ordinary parameters.

The dependency graph, toolchain version, relevant build options, declared inputs, target and compiler-plugin versions form part of build identity. A content-addressed cache and fine-grained dependency invalidation should reduce repeated work. Given the same inputs and build environment, equivalent builds should produce byte-reproducible artifacts where supported. Signing and publication metadata may be separate from reproducible build payloads.

Package identity/versioning, source authentication, lockfile schema, explicit updates, compatibility enforcement, registry trust, offline availability and signing protocol are open.

### 14.3 Compiler diagnostics and agent-facing interface

**Baseline.** The compiler is a verifiable feedback mechanism for both people and AI agents, not merely an executable generator. Diagnostics should be concise, specific and actionable.

A machine-readable diagnostic should include:

- Stable error code and severity.
- File/range and relevant origin locations.
- Violated rule, actual and expected information.
- Contextual capability, error-set, lifetime or import dependency chain where applicable.
- Suggested corrections with stated uncertainty, when a deterministic suggestion exists.

In addition to a human interface, the toolchain should expose structured semantic data such as module exports, import graph, symbols, canonical signatures, required capabilities, observable effect summaries, typed errors, ownership contracts, invalidation dependencies and generated DSL locations. AI tools should be able to query the relevant slice without repeatedly loading a complete repository.

**Candidate:** an inspectable optimisation report identifying significant materialisations, escaping allocations, generic instantiations and other expensive transformations. This supports Green IT and predictable performance without requiring low-level syntax everywhere.

An official formatter establishes canonical code style. An incremental language server and structured compiler APIs are high-priority tooling objectives. Exact integration and output formats remain open.

### 14.4 Runtime and targets

Native compilation and efficient startup are goals, not a commitment to a specific backend. Other compilation targets may be useful for portable applications or browser code. The required runtime depends on the outcome of resource, allocation and scheduling research.

The compiler and standard library must specify their trusted boundary. Any future unsafe operations, foreign-function interface or host runtime integration must be explicit, auditable and unable to silently invalidate ordinary safe-code guarantees. Target-specific capability requirements and profiles should be studied before selecting a backend.

## 15. Specification-driven development

**Candidate research track, preserved for later design.** Kilan should explore first-class support for specifications beyond conventional function signatures. Anthropic Rattle/AnTT and Dafny are relevant research references. The objective is to allow a stronger contract to guide AI generation and independent verification without making every developer write formal proofs.

### 15.1 Recursive specifications

| Level | Examples |
|---|---|
| Application | Intent, acceptance criteria, resource budgets |
| Module | Responsibility, public behaviour, dependencies, invariants, effects and lifetime contracts |
| Function/type/capability | Preconditions, postconditions, refinement types, state transitions, error sets, complexity and iterator guarantees |

Specifications should live near what they constrain or in clearly associated specification files. Do not duplicate information already encoded in types, capability signatures or module declarations.

A conceptual declaration for atomic file conversion:

```kl
spec convert {
    preserves source

    on success {
        target == json.encode(csv.decode<Customer>(source))
    }

    on failure {
        target == old(target)
    }

    working_memory O(max_record_size)
}
```

This example assumes the source and target can be distinguished and that the filesystem provides the relevant atomicity semantics. The memory statement omits fixed buffer/runtime overhead and may require a corrected bound for the real CSV and JSON implementations. The grammar and ability to prove these clauses are open.

The key concept is an externally checkable contract that remains fixed when an AI changes the implementation.

### 15.2 Gradual strength of guarantees

1. **Typed contracts:** ordinary data types, errors, capabilities and boundaries.
2. **Executable contracts:** pre/postconditions, runtime invariants, property tests and differential reference implementations.
3. **Formal proof obligations:** optional static verification, refinement types, effect restrictions and complexity or resource bounds where practical.

A declaration does not constitute a proof. Distinguish statically verified, runtime-checked, tested, trusted-assumption-dependent and unverified claims. A proof only establishes the stated property relative to its model and assumptions; it does not replace correct requirements, environmental modelling, security review or test coverage.

The language should support machine-readable diagnostics, proof obligations and counterexamples suited to automated self-correction. Formal proof tooling must be benchmarked for verification time, tokens, human effort and reliability before becoming a mandatory part of routine builds.

### 15.3 Behavioural library contracts

The precision of the C++ standard's iterator and algorithm classifications is an especially useful inspiration. Kilan should aspire to a precise library specification of:

- Preconditions, postconditions and invariants.
- Traversal categories and complexity of operations.
- Read/write and thread-safety capabilities.
- Allocation, sharing and invalidation guarantees.
- Error and cleanup conditions.

Some contracts can be machine-checked; others need trusted library implementations, proof or empirical verification. The standard's guarantees should describe observable behaviour without unnecessarily fixing internal representations.

## 16. Representative program experiments

**Status:** conceptual design experiments only, not executable benchmarks. The purpose is to discover necessary concepts from representative workloads instead of accumulating language features in advance.

### 16.1 Completed design walkthroughs

#### Experiment 1 — CSV-to-JSON converter

```kl
fn convert(source: Path, target: Path)
    raises IoError | CsvError {

    const input = io.open(source)
    var target_file = io.atomic_writer(target)
    var customers = csv.read<Customer>(input)
    json.write_array(target_file, customers)
    target_file.commit()
}
```

The reader owns and reuses a byte buffer, immutable string values can share ranges and the JSON writer needs only one record at a time. When a record outlives valid reader storage, only surviving data needs independent storage. Parallel processing uses bounded queues and materialisation before conflicting writes. Output must be transactionally replaced if that is a requirement.

Findings: iterator capabilities, RAII, typed error propagation, retained ownership, automatic materialisation and bounded parallel pipelines. Mandatory GC or a universal user-facing general borrowing model were not demonstrated necessary.

#### Experiment 2 — CRUD web application

A customer/policy use case integrates validation, database operations, lexical dependency injection, typed business errors, transactions, response headers and direct streaming HTML.

```kl
fn create(request: Request)
    -> Response
    using (repo: CustomerRepo, db: Database)
    raises CustomerError {

    const input = request.form<CustomerInput>() catch { error => raise to_customer_error(error) }
    validate(input)

    with tx = db.begin_tx() catch { error => raise to_customer_error(error) } {
        repo.insert(input)
        tx.commit() catch { error => raise to_customer_error(error) }
        return redirect("/customers")
    }
}
```

Application-owned pools and request-owned leases are distinct. A lease holds usage rights and a non-owning service dependency. Lazy responses may consume and own a cursor/lease rather than extend arbitrary shared lifetimes. Stream failure after headers is a separate protocol state.

Findings: service authority distinct from read-only data, lexical capability injection, resource lifetime ordering, explicit error conversion and direct output. Database correctness, security and error handling still require precise library contracts and testing.

#### Experiment 3 — Compiler/parser

```kl
enum Expression {
    Integer(Int)
    Variable(SymbolId)
    Add(Expression, Expression)
    Multiply(Expression, Expression)
}
```

Recursive value types require finite representation through appropriate indirection. A lexer shares immutable source ranges and may provide a lazy input iterator. The AST has a root owner; compiler-generated arena allocation is a candidate for efficient creation/reclamation. Typed identifiers refer to declarations without cyclic ownership.

```kl
fn fold(own expression: Expression) -> Expression {
    match expression {
        Add(left, right) => simplify_add(fold(left), fold(right))
        Multiply(left, right) => simplify_multiply(fold(left), fold(right))
        other => other
    }
}
```

Assume arithmetic and simplification preserve the specified overflow and evaluation semantics. Explicit consumption permits reuse of owned nodes and transfer of children. Replacement of the old value can create further automatic reuse opportunities.

Findings: automatic recursive indirection, ownership at replacement boundaries, region inference, generational identity and logical cycles without ownership cycles. Region fragmentation and safe recursive reclamation remain research issues.

#### Experiment 4 — Desktop GUI

Window state and widget trees are owned by the window. Event dispatch supplies exclusive access to state instead of capturing arbitrary mutable references. Background work uses independent snapshots and delivers results through a validated window handle.

```kl
enum EditorEvent {
    NameChanged(String)
    SaveRequested
    SaveCompleted(Customer)
    SaveFailed(CustomerError)
}
```

A thread-affine UI capability prevents ordinary worker code from directly operating on widgets. RAII subscriptions unregister on destruction under an explicit in-flight-callback protocol. Window closure and cancellation cannot undo already-committed database operations.

Findings: scoped state, non-escaping mutation, typed identities, callback lifetime checks, declarative UI compiler plugins, potential compiled reactivity, service authority and structured task ownership. No mandatory tracing GC is established by this architecture, although a managed model may simplify other GUI designs.

### 16.2 Remaining design walkthroughs

| Experiment | Representative problems to investigate | Status |
|---|---|---|
| 5. Concurrent web server | Lightweight tasks, blocking I/O, scheduling, cancellation, failure propagation, confined capabilities, shared services, bounds | Next |
| 6. Graph editor | General cyclic relationships, stores, stable and weak IDs, mutation, undo/redo, persistence, complex lifetimes | Planned |
| 7. Numerical computation | Contiguous data, multidimensional arrays, slices, SIMD, cheap vs expensive copies, parallel reductions | Planned |
| 8. Embedded application | Fixed budgets, deterministic timing, no-allocation profiles, hardware capabilities, small executables | Planned |

A new mechanism should be considered only when the current model cannot express the requirement correctly and with acceptable simplicity and efficiency.

### 16.3 Language-level acceptance cases

The future prototype should contain small regression cases for each guarantee, including negative compile tests.

| ID | Scenario | Intended outcome |
|---|---|---|
| E-01 | Fallible operation with a declared matching error set | Implicit propagation, scope cleanup |
| E-02 | Unhandled error outside public contract | Compilation error |
| E-03 | Explicit Result capture and match | Both branches visible and checked |
| E-04 | Pass an infallible callback to `map` in a function without `raises` | Accepted |
| E-05 | Call a callback with `raises E` without handling or declaring `E` | Compilation error |
| E-06 | Store a fallible callback in a field whose type has no `raises` | Compilation error |
| B-01 | Change a field through a `const` binding | Compilation error |
| M-01 | Read a string from a reusable buffer, then overwrite buffer | Surviving value unchanged; no dangling access |
| M-02 | Share a record, then modify the original | Snapshot semantics preserved |
| M-03 | Consume an argument then use it again as owner | Compilation error |
| M-04 | Pop element from an owning collection | Direct transfer; no double destruction |
| M-05 | Return a lease dependent on a destroyed local pool | Reject unless valid dependent transfer is established |
| M-06 | Pass a buffer-derived record into asynchronous calculate | No race; materialise or establish safe immutable storage before invalidation |
| R-01 | Error occurs after opening input and acquiring transaction | Deterministic cleanup; no silent commit |
| D-01 | Missing or ambiguous contextual capability | Compilation error |
| D-02 | Application-scoped service retains request-scoped resource | Reject invalid lifetime |
| D-03 | Test substitutes valid contextual implementation | Static conformance, no runtime container requirement |
| A-01 | Access private implementation across module boundary | Compilation error |
| A-02 | Extract module with undeclared parent dependency | Check must fail |
| I-01 | Stream one-pass rows into response writer | No required collection/materialised page; ordered non-racing writes |
| I-02 | Modify headers after beginning body under typestate API | Compilation error |
| P-01 | Plugin attempts undeclared system access | Denied and diagnosed |
| G-01 | Deleted window's handle delivered to registry | No access to destroyed or unrelated replacement window |
| G-02 | Worker invokes thread-confined widget operation | Forbidden by capability/transfer rules |

These cases specify intended outcomes, not existing tests. The distinction between guarantees, candidate optimisations and implementation details must be retained in their final assertions.

## 17. Validation and benchmarks

Kilan's intended advantages must be established through comparison rather than assumed. All language and framework ratings from the motivating articles should be treated as qualitative assessments, unless a measurement protocol is independently available.

### 17.1 Comparative protocol

Build equivalent reference applications in Kilan (when a prototype exists) and selected existing stacks, e.g. Go, Rust, modern Java with minimal architecture and one or more additional candidates. Use the same functional specification, test suite, workload, hardware and comparable optimisation settings.

For AI-assisted development experiments, control model version, prompting, allowed tools/context, budget, task definition, acceptance criteria and stopping conditions. Distinguish model familiarity/training distribution from intrinsic language properties; a new language will have little existing model exposure. Repeat experiments to account for variability.

Measure independently:

| Category | Metrics |
|---|---|
| Development | Source tokens/LOC/files/dependencies, total input/output/reasoning tokens where available, time, repair iterations, human interventions |
| Verification | Cold/incremental check and build time, diagnostic utility, negative tests, failed attempts, formal proof effort |
| Runtime | Startup, peak/idle RSS, allocation count and bytes, CPU time, throughput, latency distributions, binary/deployment size |
| Resource efficiency | Energy per representative completed task; hardware and measurement method recorded |
| Maintenance | Change-impact locality, correctness under extension, code review effort, robustness of public contracts |

Include library/runtime costs and avoid hiding complexity in prewritten infrastructure. Streaming and materialised solutions must be compared under equivalent output correctness, failure handling and resource guarantees.

### 17.2 Design microbenchmarks before full implementation

- Measure syntax length and actual model token count for identical small programs.
- Compare value-copy, shared immutable buffer, eager snapshot and safe deferred materialisation costs.
- Measure generic code sharing versus specialisation and build costs.
- Prototype row-to-HTML streaming versus materialised collections/pages.
- Compare identifiers/stores, explicit managed references and tracing GC for changing graphs.
- Compare scheduling overhead, bounded memory and cancellation behaviour under realistic I/O.

Use results to remove unnecessary features or revise prior decisions. The stated target is simplicity with performance, not performance at the cost of all usability.

## 18. Decision register and open research

### 18.1 Design baseline and candidates

| ID | Direction | Status |
|---|---|---|
| K-01 | Name Kilan, extension .kl, domain kilan.dev | Fixed project identity |
| K-02 | Minimality, human/AI locality and lifecycle resource efficiency | Baseline |
| K-03 | Static typing, explicit absence, ADTs and exhaustive matching | Baseline |
| K-04 | C-family syntax, canonical formatter, no mandatory semicolons | Candidate |
| K-05 | No classes/inheritance; module functions, records, enums and traits; no `struct` or `interface` | Baseline |
| K-06 | Constrained parametric generics, associated types | Baseline direction |
| K-07 | Typed error sets declared with `raises`, implicit propagation without call-site marker, explicit handling and translation | Baseline |
| K-08 | Value semantics, automatic inline storage, immutable strings | Baseline |
| K-09 | Exclusive ownership, default read access, explicit consuming contracts | Baseline |
| K-10 | Transitive sharing and automatic materialisation / storage reuse | Key candidate |
| K-11 | No exposed partially moved-from objects | Baseline direction |
| K-12 | RAII, explicit fallible commit/finish | Baseline |
| K-13 | Directories as modules; `pub` reaches one level out, `module.toml` extends this to the application or the world | Baseline |
| K-14 | Declarative module.toml distribution boundary and extractability check | Baseline proposal |
| K-15 | Lexical using/with contextual capabilities, functional-by-default effects | Baseline direction |
| K-16 | Standard collections and precise generic iterator capabilities | Baseline |
| K-17 | ObjectStore and typed generational IDs | Candidate |
| K-18 | Typed sandboxed DSL blocks compiled to validated representation | Baseline proposal |
| K-19 | Direct streaming output, headers/body typestate | Candidate |
| K-20 | Four-command deterministic toolchain and machine-readable diagnostics | Baseline proposal |
| K-21 | MVS, dependency lock, signed module publication | Candidate |
| K-22 | Structured concurrency, lightweight tasks, bounded pipelines | Candidate |
| K-23 | Progressive SDD and optional formal verification | Research |
| K-24 | `const` and `var` as the only binding forms | Baseline |
| K-25 | `raises` is complete; callback errors are type parameters; no `catches` | Baseline |
| K-26 | Signature query for agents (`kilan api`), IDE hints from the same data | Baseline direction |
| K-27 | Unions as ordinary types; only enums can be raised | Baseline |
| K-28 | Enums as named, fully or partially predefined values of an underlying type; they satisfy its traits | Baseline |
| K-31 | Cases with different data are named unions of records; `Option` and `Result` are such unions | Baseline |
| K-29 | `provide` as a visibility for service factories that only the compiler calls | Baseline |
| K-35 | Scopes form a tree; a service belongs to the innermost scope that owns one of its inputs (`Kilan-Core.md` §12.3) | Baseline |
| K-30 | No module state: only constants at module level | Baseline |
| K-32 | Opaque records: public name, fields and creation only in the own module (`Kilan-Core.md` §4.1) | Baseline |
| K-33 | `Buffer<T>` as the only memory primitive; collections are written in Kilan (`Kilan-Core.md` §8.4) | Baseline |
| K-34 | Foreign functions without a body, declared per package in `module.toml`, without privileges for the standard library (`Kilan-Core.md` §11) | Baseline |

### 18.2 Highest-priority open design questions

| ID | Question | Why it matters |
|---|---|---|
| O-16 | Decided: `var self` replaces `mut`, and shared state is behind a `Ref` (`Memory-Model.md`) | Takes precedence over §7, §8 and §11 of this document |
| O-01 | What exact observational semantics distinguish a snapshot value, non-owning share, live identity and service authority? | Foundation for all safety and compiler rules |
| O-02 | How are invalidation, materialisation and exclusive writes verified under aliases and separate compilation? | Avoid hidden races, unsound optimisations and unbounded compile complexity |
| O-03 | How do automatic transfers, explicit consuming operations and non-copyable resources interact with cleanup and failure? | Precise RAII and absence of moved-from states |
| O-04 | What guarantees can be achieved without programmer-written general lifetime annotations? | Main complexity trade-off versus Rust-like borrowing |
| O-05 | When, if ever, is GC required, and how should optional managed storage interact with deterministic resources? | Runtime simplicity and realistic application design |
| O-06 | What task model, scheduler, memory ordering and cancellation rules are appropriate? | Experiment 5; affects resource and capability safety |
| O-07 | Decided: no rules beyond visibility and the `[dependencies]` of named modules (`Architecture-Models.md`) | Takes precedence over this document |
| O-08 | When may a trait be dispatched dynamically, and is `resource` more than a record with `Drop`? | Prevent redundant language mechanisms |
| O-09 | What contextual resolution, conformance, dispatch and effect rules work across public APIs and callbacks? | Make DI statically predictable |
| O-10 | How do error sets compose with stored callbacks, lazy iterators, traits and cancellation? | Ensure implicit propagation remains deterministic |
| O-11 | How are recursive types, collection storage, slices and expensive copy guarantees specified? | Memory efficiency and iterator safety |
| O-12 | How much proof/specification support belongs in the language and what can be verified efficiently? | SDD without compulsory complexity |
| O-13 | What are the formal grammar, core types, numeric/Unicode rules, ABI and FFI trust boundary? | Required for a first implementation |
| O-14 | How are plugins, package artifacts, manifests and deterministic builds secured and versioned? | Reproducible and trustworthy toolchain |
| O-15 | Which compiler/runtime representations and backends deliver measured benefits? | Avoid premature architectural commitment |

### 18.3 Proposed next steps

1. Complete Experiments 5–8, starting with the concurrent web server.
2. Specify the smallest sound core of value, owner, shared snapshot, mutation, resource, typed error and capability semantics. Include counterexamples and invalid programs.
3. Resolve recursive visibility, dynamic trait dispatch, collection contracts and identity handling.
4. Write a provisional grammar and type/effect/lifetime contract specification. Formalise the boundary between required language semantics and optional optimisations.
5. Define reference library operations and the typed DSL plugin contract.
6. Investigate SDD and verification levels in parallel, beginning with executable contracts and precise library guarantees.
7. Design controlled comparative microbenchmarks before undertaking a large compiler implementation.
8. Consider a minimal compiler or semantic prototype only when the core rules are coherent.

A first prototype need not include the full UI ecosystem, formal proof assistant, optimising backend, distribution registry and scheduler simultaneously. Each should have an independent validation goal.

### 18.4 Changes from v0.1 to v0.2

- `const` and `var` replace `let`; mutability belongs to the binding (§3).
- `struct` and `interface` are removed; `record` and `trait` cover their roles (§4.2).
- Errors move from the return type to `raises`; contextual `Result` typing is removed (§6.1, §6.2).
- `raises` names all errors, callback errors are type parameters (§6.5); unions are ordinary types, and enums can have constant fields (§4.2).
- Calls carry no `try` marker; `kilan api` and IDE hints expose early exits (§6.2, §14.1).
- Examples follow the new rules. Corrected along the way: missing `self`, `own`, `mut`, `Copy` and undeclared `repository` in §4.3, §5.2, §6.3, §13.3 and §13.4.

## 19. References and provenance

This document synthesises the founder's articles and the Kilan language-design discussions through December 21, 2026. Project ideas and illustrative examples are not claims of existing Kilan features.

### Project sources

- *Which Programming Languages Are Actually Best for AI?* (Part 1; user-provided article).
- *Nothing Left to Remove: Scoring Frameworks & Architectures for AI-Assistance (and Green IT)* (Part 2; user-provided article).
- [Recursive-Modulith](https://github.com/ferderer/recursive-modulith) — recursive architecture and mechanically enforced boundaries.
- [Guard4j](https://github.com/ferderer/guard4j) — typed and finite error contracts.
- [Okygraph](https://github.com/ferderer/okygraph) — compile-time embedding of HTML with host-language expressions.
- Prior internal research note: specification-driven development (2026-12-20).

### Research directions discussed

C++ and its precise standard-library concepts; Rust traits, types and static ownership; Go and lightweight execution/GC trade-offs; ML/Haskell polymorphism and effect isolation; Swift and C# generic and value-oriented mechanisms; contextual parameters and capability-oriented programming; formal verification in [Rattle/AnTT](https://github.com/anthropics/rattle) and [Dafny](https://dafny.org/).

These are research references, not adopted specifications or proof that Kilan's proposed mechanisms are feasible.

---

**End of v0.2 working draft.**

Kilan's central hypothesis: a small number of precise semantic mechanisms can make correct, resource-efficient and architecturally local software the natural output of human and AI development. Every feature must earn its place.
