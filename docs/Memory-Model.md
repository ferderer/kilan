# Kilan Memory Model — Analysis and Proposal

**Working draft · 2026-12-24 · nothing in this document is decided yet**

This document compares ways to manage memory, checks them against the errors they should prevent, and proposes a model. Decisions go into `Kilan-Core.md`.

## 1. Starting point

Decisions already made narrow the choice:

- Assignment and argument passing behave like copies. Changing one variable never changes another. There are no references in the language, and no null.
- Hidden copies contradict the goal of minimal processing.
- The programmer states no lifetimes.
- All collections are built on `Buffer<T>`.
- A service belongs to the innermost scope that owns one of its inputs.
- The first implementation runs on the JVM, a later one natively.

One consequence matters more than all others. **A value cannot contain itself.** It is built from values that exist before it, and changing it never changes a value inside of it that someone else holds. Cycles, the classic weakness of reference counting, cannot arise between values.

Two questions must be kept apart:

1. **Semantics:** what can a program observe? This is part of the language.
2. **Implementation:** when is memory copied, reused and freed? This may differ between the JVM and native code.

## 2. The options

| Model | Idea | For Kilan | Against Kilan |
|---|---|---|---|
| Manual (C, Zig) | The program frees memory | No cost at run time | Not memory-safe |
| Tracing GC (Java, Go) | The runtime finds unreachable objects | Handles cycles, nothing to write, free of charge on the JVM | Needs more memory and a runtime; does not close files or connections in time |
| Reference counting (Swift) | Each object counts its owners | Frees at once; shows whether a value is shared | Cost of counting; leaks cycles |
| **Lobster** | Reference counting, but the compiler infers owners and borrowers and removes most counting | Nothing to write; works for every program, because counting remains as a fallback | Objects are references there, so changes are visible through other names; leaks cycles |
| Rust | Ownership and borrowing are checked completely at compile time | No cost, no races | Lifetimes in signatures, rejected programs, much work for people and agents |
| **Mutable value semantics (Hylo, Swift structs)** | Only values; parts can be changed in place | Exactly the semantics of Kilan; no lifetimes | Graphs need identifiers; copying must be avoided by the implementation |
| **Perceus (Koka), Lean** | Purely functional; counting shows when a value can be reused in place | Shows that value semantics can be fast | Speed depends on whether a value happens to be shared |
| Generational references (Vale) | Every access checks whether the object still exists | Flexible | Solves a problem that a language without references does not have |
| Regions, arenas | Memory is freed together with its scope | Fits scopes of services | Values that leave the region must be copied |

Reported figures: Lobster removes about 95 % of the counting operations at compile time [1]. Koka's authors describe their results as competitive with other memory collectors [2]. Vale measured 2 % to 10.84 % overhead in a single program [3]. None of this has been measured for Kilan.

**No option is needed alone.** Mutable value semantics answers the first question, Lobster and Perceus the second. Lobster's two weaknesses, visible aliases and cycles, come from its references. Kilan has none.

## 3. Classes of errors

| ID | Error | Example |
|---|---|---|
| E-01 | Use after free, dangling reference | A view into a `Vector` whose buffer has grown |
| E-02 | Freed twice | Two owners of the same buffer |
| E-03 | Memory never freed | Parent and child refer to each other |
| E-04 | Read of uninitialised memory | Spare capacity of a `Vector` |
| E-05 | Access outside of the bounds | `at(length)` |
| E-06 | Change visible through another name | A list passed to a function comes back changed |
| E-07 | Change lost | An element is read, changed and never written back |
| E-08 | Collection changed while it is traversed | `add` inside of `for` |
| E-09 | Two conflicting accesses in one call | `items.add_all(items)`, `swap_values(a, a)` |
| E-10 | Half-finished change after an error | The third of five steps fails |
| E-11 | Data race | Two requests change the same map |
| E-12 | Resource used after its scope | A repository kept beyond its transaction |
| E-13 | Resource not closed, closed twice or in the wrong order | Connection closed before its transaction |
| E-14 | Hidden copy | A million elements copied because of one `add` |
| E-15 | Large memory held by a small part | A name that keeps a whole file buffer alive |
| E-16 | Stack overflow while freeing | A list of a million linked nodes |

## 4. How the options deal with them

✓ excluded, ! detected at run time, – possible, ○ not affected by the model

| Error | Manual | GC (Java) | Lobster | Rust | Value semantics with counting |
|---|---|---|---|---|---|
| E-01, E-02 | – | ✓ | ✓ | ✓ | ✓ |
| E-03 cycles | – | ✓ | – | – with `Rc` | ✓ no cycles between values |
| E-04 uninitialised | – | ✓ | ✓ | ✓ | ✓ `Buffer` never shows spare capacity |
| E-05 bounds | – | ! | ! | ! | ! defect |
| E-06 aliases | – | – | – | ✓ | ✓ |
| E-07 lost change | ○ | ○ | – for inline values | – for copies | – **see 4.1** |
| E-08 traversal | – | ! often | – | ✓ | ✓ the loop keeps the old value |
| E-09 conflict | – | – | ✓ partly | ✓ | ✓ with one changing access per call |
| E-10 half-finished | – | – | – | – | – unless the program works on a copy |
| E-11 race | – | – | outside of the model | ✓ | ✓ for values; resources see 5.3 |
| E-12, E-13 resources | – | – | – | ✓ mostly | Needs a rule of its own, see 5.2 |
| E-14 hidden copy | ✓ | ✓ | ✓ | ✓ explicit | – **see 4.2** |
| E-15 retention | – | – | – | – | – |
| E-16 deep freeing | – | ✓ | – | – | – solved by freeing in a loop |

Value semantics leaves two errors that references do not have: lost changes and hidden copies. They deserve a closer look.

### 4.1 Lost changes (E-07)

```kl
var line = order.lines.at(0)
line.quantity = 3
```

`order` is unchanged, which a Java programmer does not expect. The compiler can detect the harmful case, because the changed value is never read again: **a change to a variable that is not read afterwards is a compile error.** The message can show the correct form, `order.lines.set(0, line)`.

### 4.2 Hidden copies (E-14)

A write copies a buffer only if someone else still needs the old content. How often that happens depends on how changes are written. The table counts copied elements for 1,000 calls of `add`, in a small simulation of the reference counts (growth of the buffer not included):

| Program | Functional, no analysis | Functional, last use is moved | Functional, whole paths are moved | In place |
|---|---|---|---|---|
| Local variable | 499,500 | 0 | 0 | 0 |
| Field of a record: `order.lines` | 499,500 | 499,500 | 0 | 0 |
| Failure of `add` is caught | 499,500 | 499,500 | 499,500 | 0 |
| 10 snapshots that are kept | 499,500 | 4,500 | 4,500 | 4,500 |

"Functional" means `items = add(items, x)`, "in place" `items.add(x)`. The 4,500 copies in the last row are necessary: the program asked for ten independent snapshots.

In the third row, the functional form needs the old value in case the call fails. The price is not a constant factor: ten times as many elements cost a hundred times as many copies.

## 5. Proposal

### 5.1 Values

1. **Everything is a value unless it is a resource.** Values can be assigned, passed, returned and stored without restriction.
2. **A parameter gives read access.** Nothing is copied by passing it. A function that stores or returns a parameter shares it.
3. **A write affects only the variable it names.** If the memory is shared, the implementation copies it first.

The program contains no annotation about ownership. `own` and `share` from the full design are not needed for values: the compiler sees the last use of a variable and hands the memory on.

| Implementation | Frees memory | Recognises sharing |
|---|---|---|
| Native | Reference counting with owners inferred as in Lobster | Count above one |
| JVM | Garbage collector | One bit per buffer, set when it is shared |

The bit is coarser than a count: after a snapshot has been dropped, the next write still copies once. In the simulation, ten dropped snapshots cost 4,500 copied elements instead of none.

`kilan` should be able to report which writes may copy. This makes E-14 visible where it cannot be excluded.

### 5.2 Resources

Files, connections, transactions and services cannot be copied; two copies of a connection would still be the same connection. They form the second kind of type:

1. **A resource has exactly one owner, a scope.** At the end of the scope it is cleaned up, in reverse order of creation.
2. **What contains a resource is a resource.** This includes records with a resource in a field, lambdas that use one, and iterators that read from one.
3. **The rule for services applies to all resources:** a resource made from others belongs to the innermost scope that owns one of its inputs. It can therefore neither be returned from the block of that scope nor assigned to a variable outside of it.

```kl
with (file = open_file(path)) {
    for customer in read_customers(file) {      // the iterator contains file and belongs to this block
        print(customer.name)
    }
}
```

The compiler checks this without annotations, by assuming the worst: every resource passed to a function may be contained in its result or in the object it changes. This is cautious but simple, and concerns only arguments that can contain a resource. A `String` read from a file is a value and can go anywhere.

This replaces the candidate rule of `Kilan-Core.md` §12.3, needs no lifetimes in signatures and excludes E-12 and E-13.

It also closes a gap in the current specification. An iterator is a value there, so it could be copied. For a database cursor this is wrong: both copies would advance the same cursor.

### 5.3 State that is shared

A repository for tests, a cache or a counter is shared and changes. This needs a resource that contains a value, as a type of the SKL:

```kl
pub record InMemoryPolicyRepo { policies: State<Vector<Policy>> }
```

- `State<T>` has an identity and belongs to a scope. Everyone who has access to it sees changes.
- `T` must be a value. A `State` can therefore not contain itself, directly or through others, and **cycles remain impossible**.
- It is the only place where E-06 can occur, and it is visible in the type. It is also the only place in Kilan code where E-11 could occur, and thus the place for a lock.

### 5.4 Can Kilan do without `mut`?

| Variant | Example | Result |
|---|---|---|
| A. As today | `fn sort(mut items: R)` | Works; two changing parameters need a rule against conflicts |
| B. Purely functional | `items = sort(items)` | No keyword, no half-finished changes (E-10). But `pop` and `next` must return two results, and speed depends on 4.2 |
| C. Inferred by the compiler | `sort(items)` changes `items` | Nobody sees at the call or in the signature that `items` changes |
| **D. Only the object before the dot** | `items.sort()`, declared with `var self` | One changing access per call |

**Variant D is proposed.** Of the 14 uses of `mut` in the standard library, 11 are already `mut self`. The other three are parameters named `items`: two take an iterator that can be passed as a value, and `reverse(items)` becomes `items.reverse()`.

`mut` can then be replaced by a word the language already has. `var` means "this variable can change", which is precisely what is meant:

```kl
pub fn add<T>(var self: Vector<T>, value: T) { ... }
```

- The keyword `mut` disappears. All other parameters are read-only without exception.
- The rule against passing one variable to two `mut` parameters disappears, because there is only one changing access. In `items.add_all(items)`, the argument is a value and keeps the old content.
- Whoever reads a call knows: only the object before the dot can change.
- Functions that change two objects are not possible. They return a value or are written as two calls.

It requires one extension: algorithms such as `reverse` need `self` with a type parameter, `fn reverse<T, R: Bidirectional<T> & Writable<T>>(var self: R)`. The module that declares one of the traits would be allowed to declare it.

Variant B is the purer one, and the only one that also excludes E-10. It is rejected because the speed of a program would depend on analyses whose limits nobody sees while writing it.

## 6. Result

| Error | With the proposal |
|---|---|
| E-01 to E-04, E-06, E-08, E-09 | Excluded by the language, without annotations |
| E-05 | Defect |
| E-07 | Compile error if the change is never read |
| E-10 | Remains possible; a function that needs all or nothing works on its own copy |
| E-11 | Excluded for values; `State` to be decided with concurrency |
| E-12, E-13 | Excluded by the rule for resources |
| E-14 | Only if a shared value is written; reported by the tool |
| E-15 | Remains possible; a copy can be made explicitly |
| E-16 | Matter of the implementation |

These are intended properties, not proven ones. The proposal needs a prototype and at least the counterexamples from section 7.

## 7. Open questions

1. How is a resource declared, and how does it state its cleanup? What happens if the cleanup fails?
2. Can a collection contain resources, for example several open files? The simplest answer is no.
3. A trait can be implemented by values and by resources. Is `InputIterator` therefore always treated as a possible resource, or must a signature say so?
4. Is the cautious assumption in 5.2 too strict in practice? The SKL and an example with a database cursor should show it.
5. Do tasks share values by atomic counting, or does each task receive its own copy?

## Sources

1. [Lobster: memory management](https://aardappel.github.io/lobster/memory_management.html)
2. [Perceus: Garbage Free Reference Counting with Reuse](https://www.microsoft.com/en-us/research/publication/perceus-garbage-free-reference-counting-with-reuse/)
3. [Vale: zero-cost borrowing with regions](https://vale.dev/blog/zero-cost-borrowing-regions-overview)
4. [Native Implementation of Mutable Value Semantics](https://arxiv.org/abs/2106.12678)
