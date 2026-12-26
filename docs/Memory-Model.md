# Kilan Memory Model

**Working draft · 2026-12-24 · model decided and part of `Kilan-Core.md`; the prototype checks and runs it, except for tasks (§2.7)**

Kilan has values, one reference type, one marker for functions that change something, and one rule for files and connections:

| Element | Purpose |
|---|---|
| Values | The normal case. Assigning one behaves like copying it |
| `Ref<T>` | Several places know the same object and see its changes |
| `var` parameters | A function changes a variable of its caller: the one before the dot, or an argument marked with `var` |
| Scope rule | Files and connections end with their scope, and nothing that uses them can leave it |

A program states no lifetimes and no owners. Section 2 defines the model, section 3 its implementation. Sections 4 to 6 give the reasons: the alternatives, the errors to prevent, and what remains of them.

Rules are decided unless marked **Candidate** (a proposal not yet confirmed). Section 7 lists the open questions.

## 1. Starting point

- Changing one variable never changes another, unless a `Ref` says so.
- There is no null.
- Hidden copies contradict the goal of minimal processing.
- Signatures show what a function does: its errors with `raises`, its access with `using`, and its changes with `var` and `Ref`.
- The first implementation runs on the JVM, a later one natively. Both must behave alike.

## 2. The model

### 2.1 Values

Records, unions, enums, basic types and collections are values.

```kl
const order = Order { id: 1, lines: [] }
var draft = order
draft.id = 2                    // order is unchanged
```

- Values can be assigned, passed, returned and stored without restriction.
- A parameter gives read access. Passing it copies nothing.
- A write affects only the variable it names. If someone else still needs the old content, the implementation copies it first.

**Copying and `==` end at a `Ref`.** Up to that point they cover the whole content; of a `Ref` itself, only its identity counts. There is no choice between shallow and deep:

| Operation | Belongs to | Meaning |
|---|---|---|
| Assignment, `==` | Language | As above, for every type that contains no function |
| `snapshot`, `replace` | SKL | Read or exchange the content behind one `Ref`; references inside of it stay the same |
| Copy or comparison of a whole graph | Program | Only the program knows where its graph ends |

An opaque record can define its own `==` by implementing `Equatable`. A `Map` needs this, because the order of its entries does not matter. Other records cannot, since everyone sees their fields.

A value cannot contain itself. Lists and trees are unions that contain themselves through a field of a record:

```kl
pub type Tree<T> = Branch<T> | Leaf

pub record Branch<T> { left: Tree<T>, value: T, right: Tree<T> }
pub record Leaf
```

Inserting into such a tree creates new nodes only along the path. All others are shared, which nobody can observe.

### 2.2 References: `Ref<T>`

`Ref<T>` is an object with an identity that contains a value. Copying a `Ref` copies the reference, not the object.

```kl
record City {
    name: String,
    roads: Vector<Ref<City>> = [],
}

fn connect(a: Ref<City>, b: Ref<City>) {
    a.roads.add(b)
    b.roads.add(a)
}

fn print_neighbours(city: Ref<City>) {
    for other in city.roads { print(other.name) }
}
```

- `Ref(City { name: "Wien" })` creates the object.
- The dot goes through the reference: `city.name`, `city.roads.add(b)`.
- The content can be changed even if the variable is `const`. `const` protects the reference, not the object behind it.
- `==` between two `Ref` values asks whether they are the same object. `snapshot(city)` returns the content as a value, which `==` compares by content.
- A `Ref` always refers to an existing object. It keeps the object alive.
- A `Ref` is not constant. It can stand neither in a constant of a module nor in the default value of a field, because everyone would share its object.
- **Candidate:** a `Ref<City>` does not fit where a `City` is expected; `snapshot` makes the copy visible. `replace(city, value)` exchanges the whole content, for example of a `Ref<Int>`.

`City` remains an ordinary record. Sharing is visible at every place where it happens, in fields as well as in signatures.

A service with a state of its own needs nothing else:

```kl
record InMemoryPolicyRepo { policies: Ref<Vector<Policy>> }

impl PolicyRepo for InMemoryPolicyRepo {
    fn save(self, policy: Policy) { self.policies.add(policy) }
}
```

### 2.3 Changing functions: `var` parameters

A parameter marked with `var` is a place of the caller, which the function can change. At the call, the argument is marked as well; the place before the dot needs no mark.

```kl
pub fn add<T>(var self: Vector<T>, value: T) { ... }
pub fn reverse<T, R: Bidirectional<T> & Writable<T>>(var items: R) { ... }

var names = ["Alice"]
names.add("Bob")
reverse(var names)
```

- All other parameters are read-only.
- Functions with `self` belong to a type and stand in its module. Algorithms are functions without `self`, independent of the collections, and can be declared anywhere.
- **The places that one call changes must not overlap.** They start at different variables or differ in a field. `swap(var a, var a)` is a compile error.
- The function works in place, without a hidden copy. If it ends with an error, changes made so far remain.
- It can be called on a `var` and on anything behind a `Ref`. `fn rename(var self: City, name: String)` is therefore written once and serves both.
- Other arguments are values. In `items.add_all(items)`, the argument keeps the old content.
- **While a function changes an object behind a `Ref` through a `var` parameter, any other access to this object is an error.** The compiler reports it where it can prove it; otherwise it is a defect at run time. Nobody sees a half-changed object.

```kl
fn merge(var self: City, other: Ref<City>) {
    for road in other.roads { self.roads.add(road) }
}

wien.merge(wien)        // error: wien is read while it is being changed
```

`Ref` and `var` parameters do different things. A `Ref` can be kept, a `var` parameter ends with the call.

### 2.4 Places

A place is a variable followed by any number of fields and indexes. It can be changed directly if it starts with a `var` or passes through a `Ref`:

```kl
order.lines[0].quantity = 3
city.roads.add(other)
```

Nothing is read, copied and written back. `a[i]` thereby moves from "later" into the core.

A collection offers its elements through two functions. Reading `a[i]` calls `at`, which returns a value. Changing it calls `place`, which returns a place:

```kl
pub trait Writable<T>: Forward<T> {
    fn place(var self, position: Position) -> var T
}

impl<T> Writable<T> for Vector<T> {
    fn place(var self, position: Position) -> var T {
        return self.items[position]
    }
}
```

- `-> var T` states that the result is a place. The function must return a place that starts at `self`.
- The caller can only use the place at once: assign to it, continue the path, or pass it as a `var` parameter. It cannot be kept in a variable or a field.
- The collection decides what it offers. A `Map` returns the place of a value but not of a key, a sorted collection none at all.
- `Writable` needs only this one function. `items[a] = x` replaces `set`, and `swap` becomes a function of the SKL.
- `Buffer` provides its places itself.

### 2.5 Files and connections

Some objects need more than memory: they must be closed. They are called resources. A type becomes one by stating its cleanup:

```kl
impl Resource for Transaction {
    fn cleanup(self) { ... }
}
```

**A resource is an object with an identity, like the one behind a `Ref`, but it belongs to a scope.** Copying copies the access, never the resource itself.

**Cleanup.** The scope is responsible, not the record that contains the resource. It keeps a list of its resources and cleans them up in reverse order of their creation. Each one is therefore cleaned up exactly once.

- Only the compiler calls `cleanup`. It cannot raise errors.
- What can fail, such as `commit`, is an ordinary function that the program calls before. `cleanup` handles whatever state it finds, for example by rolling back what was not committed.
- Inner scopes end before outer ones.

**Creation.** Only `main`, tests and `with` blocks are scopes, functions are not. A new resource belongs to the innermost scope that is active when it is created. For a service it is the scope determined by §12.3 of `Kilan-Core.md`. A factory therefore transfers nothing:

```kl
fn open_orders(path: String) -> Orders raises IoError {
    const file = open_file(path)            // belongs to the scope of the caller
    check_header(file)                      // if this fails, that scope still closes the file
    return Orders { file: file }
}
```

The price: a loop that opens files without a `with` of its own collects them until the end of the surrounding block. `kilan` should report this.

**Binding.** What contains access to a resource is bound to its scope: a record with one in a field, a lambda that uses one, a `Ref` to one, an iterator that reads from one. Something made from several resources is bound to the innermost of their scopes. It can be copied, but neither be returned from the block of that scope nor stored outside of it.

```kl
with (file = open_file(path)) {
    for customer in read_customers(file) {      // the iterator contains file and belongs to this block
        print(customer.name)
    }
}
```

This is the rule for services from `Kilan-Core.md` §12.3, applied to everything. The compiler checks it without lifetimes in signatures:

- A resource passed to a function may be contained in its result or in the object it changes. Arguments that cannot contain a resource, such as a `String`, are not affected.
- The type of a record shows exactly whether it can contain a resource. Behind the type of a trait or a function there can be one, so the compiler assumes it.
- A function in an `impl` cannot store such a parameter in an object that `self` refers to. The caller sees only the trait and could not know.
- The trait `Value` removes this assumption. Every type without `Ref`, without a resource and without a function type satisfies it automatically, as with `Equatable`. After `trait Event: Value`, no `Event` can hide a resource.

A `Ref` without a resource is not bound to a scope. It lives as long as something refers to it.

### 2.6 Iterators

An `InputIterator` can be a simple value or read from a resource. Copies of the first are independent, copies of the second advance the same cursor. Generic code must not depend on the difference. The rule is that of C++ input iterators:

**Whoever passes on an `InputIterator` cannot use it afterwards.** The compiler checks this. Assigning it to another variable, storing it and using it in a `for` loop count as passing on; calling `next` does not.

```kl
const rows = read_customers(file)
const names = rows.map(c => c.name).collect()
const ids = rows.map(c => c.id).collect()       // compile error: rows is used up
```

- **Candidate:** the rule covers iterators in variables and in their fields. It does not follow an iterator inside of another record, or a lambda that is called several times. A `var` parameter must not be passed on, because it belongs to the caller; it can be given a new iterator afterwards.
- An algorithm takes the iterator as an ordinary parameter and advances its own copy. It needs no changing parameter.
- Several passes need a collection or a `Forward`.

### 2.7 Tasks (preliminary)

These rules apply until concurrency is designed. They only set the boundary:

| Direction | Allowed |
|---|---|
| Into a task | Types that satisfy `Value` |
| Out of a task, as its result at the end | Everything except resources, also with `Ref` |
| To other tasks while it runs | Types that satisfy `Value` |

A result may contain `Ref`, because no `Ref` came in and none could leave. Once the task has ended, only the result knows these objects.

Results are collected by returning them, not by writing into a shared list. The syntax is only a sketch:

```kl
const prices = policies.parallel_map(policy => calculate(policy))
```

A task belongs to a scope, so outer resources live long enough. State that running tasks change together, such as a cache, needs a type of the SKL with a lock. A repository that keeps its data in a `Ref` can therefore not serve parallel requests.

### 2.8 Guidance for agents

The compiler does not enforce style. The language guide for agents should state:

1. Prefer `const`. Use `var` only for a value that is built up step by step.
2. Prefer returning a new value over a `var` parameter. It belongs in collections, iterators and similar building blocks, rarely in application code.
3. Use `Ref` only if several places must see the same changes, not to avoid copies. The implementation avoids them.

## 3. Implementation

### 3.1 Values

| Implementation | Frees memory | Recognises sharing |
|---|---|---|
| Native | Reference counting, with owners inferred by the compiler as in Lobster | Count above one |
| JVM | Garbage collector | One bit per buffer, set when it is shared |

Counting is complete for values, because they have no cycles. The bit is coarser than a count: after the other user is gone, the next write still copies once.

### 3.2 References

On the JVM, a `Ref` is an ordinary object. Natively, the compiler chooses the cheapest safe form. The program does not show the choice.

| What the compiler sees | What it generates |
|---|---|
| The `Ref` never leaves the function | No management, the object is on the stack |
| There is one clear owner | The object is freed at a fixed point, without a counter |
| Ownership is not clear | A counter |

### 3.3 Cycles

Counting does not free cycles. A cycle needs two conditions, and the compiler can see both:

1. **The type reaches itself through `Ref`.** `City` does, `Ref<Vector<Policy>>` does not.
2. **Something behind such a `Ref` is changed after its creation.** A new object can only refer to objects that already exist, so only a later change can close a circle. A shared syntax tree that is never rebuilt has no cycles, although its type contains itself.

Only for types that meet both conditions does the program contain a search. It examines only objects whose counter was reduced without reaching zero. The end of a scope, such as a request, is a good moment for it.

The analysis needs the whole program. Behind a field with the type of a trait, or behind a lambda, there can be many types. If the compiler cannot exclude a cycle there, it includes the search.

### 3.4 Places

Before a change, the implementation makes every shared buffer along the path its own, from the outside inwards. After that, the change happens in place. On the JVM, which has no pointers into objects, a function with `-> var T` is inlined or returns the buffer and the index.

### 3.5 Overlapping access

Each object behind a `Ref` has a mark that is set while a function changes it through a `var` parameter. An access through a `Ref` checks the mark. The check is omitted if the running function cannot reach an object of that type. In `city.roads.add(b)`, `add` knows only the `Vector`, so nothing has to be checked.

## 4. The alternatives

| Model | Idea | For Kilan | Against Kilan |
|---|---|---|---|
| Manual (C, Zig) | The program frees memory | No cost at run time | Not memory-safe |
| Tracing GC (Java, Go) | The runtime finds unreachable objects | Handles cycles; present on the JVM anyway | Needs more memory and a runtime; does not close files in time |
| Reference counting (Swift) | Each object counts its owners | Frees at once; shows whether a value is shared | Cost of counting; leaks cycles |
| **Lobster** | Counting, but the compiler infers owners and removes most of it | Nothing to write; counting remains as a fallback, so every program works | Leaks cycles |
| Rust | Ownership and borrowing are checked at compile time | No cost, no races | Lifetimes in signatures, rejected programs |
| **Mutable value semantics (Hylo, Swift structs)** | Only values; parts can be changed in place | Changes stay local; no lifetimes | Graphs need identifiers instead of references |
| Perceus (Koka), Lean | Purely functional; counting shows when memory can be reused | Shows that value semantics can be fast | Speed depends on whether a value happens to be shared |
| Generational references (Vale) | Every access checks whether the object still exists | Flexible | A reference can fail at run time |
| Regions, arenas | Memory is freed together with its scope | Fits scopes | Objects that leave the region must be copied |

Reported figures: Lobster removes about 95 % of the counting operations at compile time [1]. Koka's authors describe their results as competitive with other memory collectors [2]. Vale measured 2 % to 10.84 % overhead in a single program [3]. None of this has been measured for Kilan.

Kilan combines two of them: the semantics of mutable values, extended by `Ref`, and the implementation of Lobster, extended by a search for cycles where the types require it.

### 4.1 Why a reference type

Without one, a graph is a collection of nodes that name each other by index. This works, but the program rebuilds pointers by hand: every access needs the collection, an index can become stale, and a change must be written back.

| Variant | Example | Result |
|---|---|---|
| Indexes | `roads: Vector<CityId>` | No language support needed, laborious to use |
| A second kind of record | `entity City { ... }` | The use does not show that a `City` is shared; the declaration must be looked up |
| Owner and reference | `City` owns, `&City` refers | No cycles of owners, but a reference can lose its object |
| **A type** | `roads: Vector<Ref<City>>` | Visible at every use, no new kind of declaration |

It is written `Ref<City>` and not `&City`, because `&` stands for borrowed access in Rust and C++, which does not keep an object alive.

### 4.2 Why `var` parameters

| Variant | Example | Result |
|---|---|---|
| Marked only in the signature | `sort(items)` | The call conceals the change |
| Purely functional | `items = items.add(x)` | No marker and no half-finished changes, but hidden copies; `pop` and `next` must return two results |
| Only with `Ref` | `fn add(self: Ref<Vector<T>>, ...)` | Every growing list would have to be a `Ref`, and copies of an order would share their lines |
| Inferred by the compiler | `fn add(self: Vector<T>, ...)` | The signature conceals the change; impossible for traits and foreign functions |
| Only the object before the dot | `items.sort()` | One changing access per call, but algorithms would have to belong to the collections, and no other module could add one |
| **Marked in the signature and at the call** | `sort(var items)`, `items.add(x)` | Visible in both places; algorithms stay independent. Needs the rule against overlapping places |

The hidden copies of the functional form can be counted. The table shows the elements copied by 1,000 calls of `add` in a small simulation of the reference counts, without the growth of the buffer:

| Program | Functional, no analysis | Functional, last use is moved | Functional, whole paths are moved | In place |
|---|---|---|---|---|
| Local variable | 499,500 | 0 | 0 | 0 |
| Field of a record: `order.lines` | 499,500 | 499,500 | 0 | 0 |
| Failure of `add` is caught | 499,500 | 499,500 | 499,500 | 0 |
| 10 snapshots that are kept | 499,500 | 4,500 | 4,500 | 4,500 |

The 4,500 copies in the last row are necessary: the program asked for ten independent snapshots. The others grow with the square of the number of elements.

Of the 14 uses of `mut` in the standard library at the time of this decision, 11 were `mut self`. The insurance example contained none.

## 5. Classes of errors

✓ excluded, ! detected at run time, – possible, ○ not affected by the model

| ID | Error | Example | GC (Java) | Lobster | Rust | Kilan |
|---|---|---|---|---|---|---|
| E-01 | Use after free | View into a buffer that has grown | ✓ | ✓ | ✓ | ✓ |
| E-02 | Freed twice | Two owners of a buffer | ✓ | ✓ | ✓ | ✓ |
| E-03 | Memory never freed | Two cities refer to each other | ✓ | – | – with `Rc` | ✓ by the search for cycles |
| E-04 | Read of uninitialised memory | Spare capacity of a `Vector` | ✓ | ✓ | ✓ | ✓ |
| E-05 | Access outside of the bounds | `items[items.size()]` | ! | ! | ! | ! defect |
| E-06 | Unexpected change through another name | A list passed to a function comes back changed | – | – | ✓ | ✓ for values; with `Ref` it is intended and visible |
| E-07 | Change lost | A copy is changed instead of the original | ○ | – for inline values | – for copies | ✓ if the copy is never read, see below |
| E-08 | Collection changed while it is traversed | `add` inside of `for` | ! often | – | ✓ | ✓ the loop keeps the old value |
| E-09 | Overlapping changes | An object is changed through a second `Ref` during a call on it | – | ✓ partly | ✓ | ✓ for values; ! defect with `Ref`, if not found at compile time |
| E-10 | Half-finished change after an error | The third of five steps fails | – | – | – | – |
| E-11 | Data race | Two requests change the same map | – | not examined | ✓ | ✓ no `Ref` enters a task (preliminary) |
| E-12 | Resource used after its scope | A repository kept beyond its transaction | – | – | ✓ | ✓ |
| E-13 | Resource not closed, or in the wrong order | Connection closed before its transaction | – | – | ✓ mostly | ✓ |
| E-14 | Hidden copy | A million elements copied because of one `add` | ✓ | ✓ | ✓ explicit | – only when a shared value is written |
| E-15 | Large memory held by a small part | A name that keeps a whole file buffer alive | – | – | – | – |
| E-16 | Stack overflow while freeing | A list of a million nodes | ✓ | – | – | ✓ if the implementation frees in a loop |

These are intended properties, not proven ones.

**E-07.** After `var line = order.lines[0]`, a change to `line` leaves `order` unchanged, which a Java programmer does not expect. A change to a variable that is not read afterwards is therefore a compile error. The message names the original, `order.lines[0]`. **Candidate:** a call counts as such a change only if nothing else can come of it: it has no used result, no `raises`, no `using`, and no argument through which it could reach an object that others know.

**E-10.** A function that needs all or nothing checks first, or works on its own copy and assigns it at the end.

**E-14.** `kilan` should be able to report which writes may copy.

## 6. Consequences for `Kilan-Core.md`

Applied on 2026-12-24:

- `var` replaces `mut` before parameters and marks the argument at the call. The keyword `mut` disappears, and a service in `using` cannot be `var`.
- `Ref<T>`, `snapshot` and `replace` become part of the SKL. The compiler must know `Ref`, because the dot goes through it.
- `a[i]` and results of the form `-> var T` become part of the core. `Writable` contains only `place`; `set` disappears from it and `swap` becomes a function of the SKL.
- `Equatable` receives a function that opaque records can implement. This settles the open point about their `==`.
- `Resource` and `Value` become traits of the SKL that the compiler knows.
- The scope rule replaces the candidate in §12.3.
- An `InputIterator` is used up when it is passed on. Acceptance case C-09, collecting the same iterator twice, becomes a compile error.
- `own`, `share` and the object store of the full design are not needed for the reasons given there.

## 7. Open questions

To be tested with the SKL and the prototype:

1. **Is the cautious assumption in 2.5 too strict in practice?** An example with a database cursor should show it.
2. **Are defects from overlapping access (2.3) rare enough?** Observers and callbacks are the critical cases.
3. **Failed cleanup:** `cleanup` cannot raise errors. Where is a failure inside of it reported?

To be decided with concurrency:

4. The rules in 2.7, the type with a lock, and what happens to the other tasks if one fails.
5. Which services can be used by several tasks at once, and how a type says so.
6. How the type of a callback states that it can run in a task, since a lambda can hide a `Ref`.
7. Whether tasks share values by atomic counting or receive copies.

## Sources

1. [Lobster: memory management](https://aardappel.github.io/lobster/memory_management.html)
2. [Perceus: Garbage Free Reference Counting with Reuse](https://www.microsoft.com/en-us/research/publication/perceus-garbage-free-reference-counting-with-reuse/)
3. [Vale: zero-cost borrowing with regions](https://vale.dev/blog/zero-cost-borrowing-regions-overview)
4. [Native Implementation of Mutable Value Semantics](https://arxiv.org/abs/2106.12678)
