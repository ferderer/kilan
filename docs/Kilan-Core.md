# Kilan Core — Minimal Specification

**Working draft · core v0.1 · 2026-12-24**

This document defines the smallest useful subset of Kilan: enough to write a parser, a checker and an interpreter. The *Language Design Specification* describes the full design. Where the two differ in syntax, this document applies.

Rules are decided unless marked **Candidate** (a proposal not yet confirmed) or **Open**.

## 1. Scope

| Stage | Content |
|---|---|
| **Core (this document)** | `const`/`var`, `record`, unions with `type`, `enum`, `trait`, generics, functions, lambdas, errors, iterators, literals, modules |
| **Stage 2** | Services: `using`, `with`, `provide` (§12); tests (§12.7) |
| **Stage 3** | Tasks (§12.8) |
| **Later** | `Array<T, 7>`, graphemes, time zones |

**Decided, but not implemented yet:**

| Rules | Work package |
|---|---|
| §11 except for imports, `kilan api`, and §11.3 inside of one application; `[replaces]` and the reach of `provide` in §12.3; `[test-dependencies]` in §12.7; `impl ThreadSafe` in §12.8; functions of a type and a trait with the same name (§9), also for `at` and `place` of `Buffer` (§8.4); C-150 to C-168 | C3 |
| Texts in backticks (§12.11); C-171 to C-178 | D6 |

Until C3, the prototype knows only `module.toml`, with a table `[package]` and `foreign = true`. Examples with backticks are not checked by a test until D6.

`Memory-Model.md` gives the reasons for the rules on values, references and resources, and describes how they are implemented.

Until package B5, `print` is an ordinary function that needs no access. This is a temporary exception.

## 2. Lexical rules

**Names** consist of letters, digits and underscores; letters such as `ä` are allowed. The compiler enforces the spelling:

- `snake_case`: functions, variables, parameters, fields, modules
- `PascalCase`: types, traits, type parameters, enum variants

A lowercase name in a pattern therefore always binds a variable, and an uppercase name always refers to a variant.

**Separators.** Commas separate the elements of a list: fields, variants, parameters, arguments and literals. A trailing comma is allowed. Newlines separate statements, `match` arms and declarations. There are no semicolons.

A newline does not end a statement if

- the line ends with a comma, an opening bracket, `=`, `=>`, `->`, `?`, `:` or a binary operator, except `>`, which also ends type arguments, or
- the next line starts with a bracket that closes, with `{`, `.`, `->`, `?`, `:`, `using`, `raises`, `catch` or `else`.

**Literals.** `42`, `1_000`, `19.90`, `1.5e0`, `true`, `'a'`, `b'a'`, `"text"`. Strings interpolate expressions: `"Hello {name}"`. An interpolation contains no braces and no further interpolation; plain strings are allowed: `"{names.join(", ")}"`. A string ends on the line where it starts. Escapes are `\n`, `\t`, `\r`, `\\`, `\"`, `\{` and `\}`, and `\u{E4}` for any character by its number. A `Char` has `\'` instead of the last three. A `Byte` is one ASCII character or two hexadecimal digits: `b'\xFF'`. Texts over several lines stand in backticks (§12.11).

**Comments.** `//` to the end of the line.

**Layout** has no meaning besides these line breaks. `kilan format` derives spaces, indentation and blank lines and keeps the line breaks of the author, with one exception: a `{` stands at the end of the line, but on a line of its own if the line before it is indented deeper than the start of the function or statement. `Format-Models.md` has the reasons.

```kl
pub fn create_policy(request: CreatePolicy, id: Int) -> PolicyCreated
    using (repository: PolicyRepository)
    raises PolicyError | DatabaseError
{
    return repository.create(request, id)
}
```

## 3. Values and bindings

```kl
const limit = 100
var count: Int = 0
count += 1
```

- `const` permits neither reassignment nor changes. This covers all nested fields and elements, up to a `Ref` (§3.1).
- `var` permits both.
- The type may be omitted if it follows from the value.
- Assignment and argument passing behave like copies. Changing one variable never changes another.
- `==` compares contents. Every type is `Equatable` unless it contains a function. Generic code states the bound: `T: Equatable`.
- A change to a variable that is never read afterwards is a compile error. After `var line = order.lines[0]`, a change to `line` does not change `order`.
- At module level only `const` is allowed, and its value must be constant: literals, other constants, operators, and records, variants or collections of these. A `Ref` is not constant, neither here nor as the default value of a field: everyone would share its object. A module therefore has no state and no initialisation.
- There is no null. Absence is `Option<T>`.
- No value changes its type by itself. An `Int` is not a `Decimal` (§3.4), and both sides of an operator have the same type. Text is joined by interpolation, not with `+`.

**Built-in types** are those with literals of their own: `Bool`, `Int`, `Decimal`, `Float` (§3.4), `Char`, `Byte`, `String` (§3.3). Only their names are reserved.

Everything else belongs to the Standard Kilan Library (SKL), a package in Kilan that comes with the compiler. Its names are imported like any others, and a program can use the same names for its own declarations.

```kl
import skl { Option, Result }
import skl.collections { Map, Vector }
```

`Option<T>` is `Some<T> | None`, `Result<T, E>` is `Ok<T> | Err<E>`; importing a union brings its records along. Some constructs of the language use declarations of the SKL. The compiler finds them by their full names, whether they are imported or not:

| Construct | Uses |
|---|---|
| `for` | `Forward`, `InputIterator` and, through `next`, `Option` |
| `[...]` | `FromItems`, `Vector`, `Entry` |
| `..` | `Range` in `skl.iteration` |
| `==`, `!=` | `Equatable` |
| `<`, `<=`, `>`, `>=` | `Comparable` (§9) |
| `"{...}"` | `ToText` |
| `.` | `Ref` |
| End of a scope | `Resource` |
| Type arguments that may differ (§9) | `Some`, `Ok`, `Err` |
| Check of what can be bound to a scope | `Value` |
| Check of what may enter a task (§12.8) | `ThreadSafe` |
| Text in backticks (§12.11) | `BlockProcessor` in `skl.blocks` |

They are otherwise ordinary declarations without special rules. The other examples in this document omit imports.

### 3.1 References

A `Ref<T>` is an object with an identity that contains a value. Assigning it copies the reference, not the object, so several places can know the same object and see its changes.

```kl
record City {
    name: String,
    roads: Vector<Ref<City>> = [],
}

fn connect(a: Ref<City>, b: Ref<City>) {
    a.roads.add(b)
    b.roads.add(a)
}

fn found(name: String) -> Ref<City> {
    return Ref(City { name: name })
}
```

- The dot goes through the reference to the content: `city.name`.
- The content can be changed even if the variable is `const` or a parameter.
- Copying and `==` end at a `Ref`: two of them are equal if they are the same object. `snapshot(city)` returns the content as a value.
- A `Ref` keeps its object alive and always refers to one.
- A `Ref<City>` does not fit where a `City` is expected. `replace(city, value)` exchanges the whole content.

### 3.2 Places

A place is a variable followed by any number of fields, elements and calls that return a place (§6.1). It can be changed in place if it starts with a `var` or passes through a `Ref`:

```kl
order.lines[0].quantity = 3
city.roads.add(other)
```

`a[i]` reads an element with the function `at` of the collection and changes it with `place`. An assignment to a plain variable of type `Ref` replaces the reference, not the object.

`a += b` stands for `a = a + b`, likewise `-=`, `*=`, `/=` and `%=`. The place is found only once: `items[next()] += 1` calls `next` once. As in every assignment, the right side is evaluated first. All of them are statements without a value. There is no `++`.

### 3.3 Texts, characters and bytes

A `String` is a text in Unicode. A `Char` is one code point, a `Byte` a value from 0 to 255 that stands for data. `Text-Models.md` compares this with other languages.

```kl
fn first_word(text: String) -> String {
    const chars = text.chars()
    var position = chars.begin()
    while position != chars.end() && chars[position] != ' ' {
        position = chars.after(position)
    }
    return chars.slice(chars.begin(), position)
}
```

- **A text has no index, no length and no iteration of its own.** The program names what it means:

| View | Type | Element |
|---|---|---|
| `text.bytes()` | `View<Byte>` (§8.4), which is `RandomAccess`; always UTF-8 | `Byte` |
| `text.chars()` | `Chars`, which is `Bidirectional` | `Char` |

- `Chars` is not `RandomAccess`, because characters have different sizes in UTF-8. A position always lies between two characters. It is opaque, so nobody can calculate one. `chars.count()` goes through the whole text.
- `bytes.to_string()` returns an `Option<String>`, because not all bytes are a text. `collect` builds a `String` from characters.
- `Char` and `Byte` can be compared among themselves but are not numbers. Conversions have names: `char.code()`, `number.to_char()`, `char.digit()`, `byte.to_int()`, `number.to_byte()`.
- A `Char` is never one of the surrogates U+D800 to U+DFFF. Those are halves of UTF-16 and no characters.
- `==` compares code points. An `é` made of one or of two code points is not the same text.
- **Searching and splitting** compare whole texts, not conditions; for those there is `text.chars().iterator()`. `contains`, `starts_with`, `ends_with`, `replace(old, new)` and `trim()` return a value, `split(separator)` and `lines()` an iterator:

```kl
fn fields(row: String) -> Vector<String> {
    return row.split(";").map(field => field.trim()).collect()
}
```

- `split` keeps empty parts, so there is always at least one. An empty separator is a defect, also as the first argument of `replace`.
- A line ends with `\n` or `\r\n`. An end of line at the end of the text starts no further line.
- `trim` removes the characters for which `char.is_space()` holds: the property White_Space of Unicode.
- **Upper and lower case, not available yet:** the default mapping of Unicode, the same for every language: `"straße"` becomes `"STRASSE"`. It never reads a setting of the system. It needs the tables of Unicode and comes with the graphemes.
- **Candidate:** `text.graphemes()` for what a reader sees as one character, with `String` elements, as they have no fixed size. It needs the tables of Unicode and comes later.

A native implementation stores UTF-8, so that `bytes()` copies nothing. Others may store a text differently, which must not be observable.

### 3.4 Numbers

| Type | Literal | Content | Suits |
|---|---|---|---|
| `Int` | `42` | Whole number with 64 bits and a sign | Counting |
| `Decimal` | `19.90` | Up to 34 decimal digits with an exponent | Amounts, rates, everything that people write down |
| `Float` | `1.5e0` | Binary number with 64 bits | Measured values, vectors, statistics |

A point makes a `Decimal`, an exponent a `Float`. `Number-Models.md` gives the reasons.

- **Every number is finite.** Division by zero and a result that is too large are defects. There is no infinity and no "not a number", so `==`, sorting and keys work for all numbers.
- `Int`: `/` rounds towards zero, and `%` has the sign of the left side. `-7 / 2` is -3, `-7 % 2` is -1. `%` exists only for `Int`.
- `Decimal`: every operation yields the exact result, rounded once to 34 digits; exactly half-way, to the even digit. `10.0 / 3.0` is `3.333333333333333333333333333333333`. The limits of the exponent are those of Decimal128 in IEEE 754. A literal with more digits is a compile error.
- `Float`: every operation rounds as in IEEE 754. The compiler neither reorders nor joins operations, so the result is the same on every backend. `0.0` and `-0.0` cannot be distinguished.
- **Equal numbers have the same text.** Zeros at the end do not count: `19.90` is shown as `19.9`. The text of a `Decimal` or `Float` always contains a point: `20.0`.
- **Candidate:** the text of a `Float` has the fewest digits that identify it. Below 0.000001 and from 10²¹ on, it has an exponent: `1.5e-7`.

```kl
const tax = (net * 0.19).round(2, HalfUp)
const text = tax.with_places(2)
const pieces = (length / 0.3).round(0, Down).to_int()
```

| Function | Meaning |
|---|---|
| `x.round(places, rounding)` | The rule is always stated: `HalfUp`, `HalfEven`, `Up` or `Down`. They look at the number without its sign: -2.5 becomes -3.0 with `HalfUp` |
| `x.with_places(2)` | Text with at least two digits after the point, such as `20.00`. It never rounds |
| `to_int`, `to_float` of a `Decimal` | An `Option`. `to_int` returns `None` if there are digits after the point or the number is too large, `to_float` only if it is too large |
| `to_decimal` of an `Int` or a `Float`, `to_float` of an `Int` | Always possible. A `Float` turns into the number that its text shows |
| `x.abs()`, `min(a, b)`, `max(a, b)`, `x.square_root()` | The last one only for `Float`. For a negative number it is a defect |

### 3.5 Date and time

`skl.time` has six types, all of them `Comparable`. `Time-Models.md` has the reasons.

```kl
fn due(invoice: Date, months: Int) -> Date { return invoice.plus_months(months) }

fn is_expired(created: Instant) -> Bool using (clock: Clock) {
    return clock.now().since(created) > minutes(30)
}
```

| Type | Content | Text |
|---|---|---|
| `Duration` | Exact time, also negative | `PT1H30M`, `PT-1.5S` |
| `Instant` | A point in time, the same everywhere | `2026-12-31T10:00:00Z` |
| `Date` | A day of the Gregorian calendar | `2026-12-31` |
| `Time` | What a clock shows | `10:00:00`, `10:00:00.5` |
| `DateTime` | A `Date` and a `Time` without a place: `date.at(time)` | `2026-12-31T10:00:00` |
| `DayOfWeek` | An enum from `Monday` to `Sunday` | |

- **Range:** the years 1 to 9999, exact to a nanosecond. A result outside of them is a defect. A `Duration` can be longer.
- **A day that does not exist cannot be created.** `date(2026, 2, 30)` and `time(24, 0, 0, 0)` return `None`. There are no leap seconds.
- `plus_months` keeps the day, or takes the last one of a shorter month: 31 January plus one month is 28 February.
- **A day is not a `Duration`,** because it can have 23 or 25 hours. `hours(24)` is exact time, `date.plus_days(1)` follows the calendar.
- An `Instant` becomes a `DateTime` only for a stated place, so far UTC: `instant.to_utc()` and back `date_time.in_utc()`. Time zones come later.
- **Texts** follow ISO 8601, also in JSON. `parse_date`, `parse_instant` and the others return an `Option`. They read what is written, a space instead of the `T`, and for an `Instant` a distance to UTC such as `+01:00`. Nothing is cut or guessed: a text with ten digits after the second or an `Instant` without `Z` is `None`.
- **`Clock`** is a service that the SKL supplies, and a test can replace it. `now()` can jump when the computer sets its clock. `uptime()` never goes back; only the difference between two results means something. `sleep(duration)` waits.
- **`Stopwatch`** measures how long something takes: `const watch = stopwatch()`, later `watch.elapsed()`. It is a value that knows its start. There is no stopping and no reset: whoever wants to keep a result keeps the `Duration`, and a new measurement gets a new one.

## 4. Records, unions and enums

Three constructs build new types, each with one task:

| Construct | Meaning |
|---|---|
| Record | Several fields belong together |
| Union | One of several types |
| Enum | Named, predefined values of one type |

### 4.1 Records

```kl
pub record Customer {
    id: Int,
    name: String,
    is_active: Bool = true,
}

pub record Some<T> { value: T }

pub record None
```

- A field with a default value may be omitted when the record is created. All other fields are required.
- Fields are as visible as their record, unless the record is opaque.
- A record without fields has exactly one value, written like its name: `None`.

A field of a `var` can be changed:

```kl
fn rename(customer: Customer, name: String) -> Customer {
    var renamed = customer
    renamed.name = name
    return renamed
}
```

**Opaque records.** Everyone who sees an opaque record can use its name, but only its own module can create it, read or change its fields, and take it apart in a pattern:

```kl
pub opaque record Email { text: String }

pub fn parse_email(text: String) -> Option<Email> {
    return text.contains("@") ? Some(Email(text)) : None
}
```

- A value of the record can therefore only be created by functions of the module, which can guarantee its properties.
- The types of the fields are not part of the interface and may be less visible than the record.
- Only a `pub` record can be opaque.
- In a text, an opaque record shows only its name: `"{password}"` is `Password`. With `impl ToText` it can define what to show, as an `Email` or a `Vector` does. This also applies to an opaque record inside of another value. All other types show their content, so nothing secret belongs into them directly.
- An opaque record can define its own `==` with `impl Equatable`. To be a key as well, it returns the hash code of what it compares: `impl Hashable for Email { fn hash(self) -> HashCode { return hash_of(self.address) } }`. Two maps with the same entries in a different order are equal, for example. No other type can, because everyone sees its content.

### 4.2 Unions

`A | B` is a type whose values are the values of `A` and of `B`. `type` gives it a name.

```kl
pub type Option<T> = Some<T> | None

pub type Expression = Number | Variable | Sum

pub record Number { value: Int }
pub record Variable { name: String }
pub record Sum { left: Expression, right: Expression }

fn evaluate(self: Expression, variables: Map<String, Int>) -> Int {
    return match self {
        Number(value) => value
        Variable(name) => variables.get(name).or(0)
        sum: Sum => sum.left.evaluate(variables) + sum.right.evaluate(variables)
    }
}
```

- A union is a set: order and repetition do not matter. A value of a smaller union fits wherever a larger one is expected, and a value of a member fits wherever the union is expected.
- Members can be records, enums, basic types such as `Int`, and other unions, whose members are then included. Traits cannot be members, because a value could then belong to several members.
- Members can be the same generic type with different arguments, as in `Some<Int> | Some<String>`. A pattern cannot tell them apart: `Some(value)` matches both, and `value` is an `Int | String`.
- `type` names a type but does not create a new one. A named union may contain itself only through a field of a record.
- A union satisfies a trait if all its members do and each member can answer for itself: the trait has no associated type, and every function that an `impl` can define has `self` and uses `Self` nowhere else, except as the result. Fixed functions do not matter, since they run for the union as a whole. `Int | String` is therefore not `Comparable`: an `Int` cannot be compared with a `String`. Functions with `self` can be declared for a named union and are then available on its members.
- The compiler forms unions by itself only from error sets. `[1, "a"]` needs an expected type such as `Vector<Int | String>`, and `var found = Some(1)` has the type `Some<Int>`, not `Option<Int>`.

### 4.3 Enums

**Definition.** An enum is a finite, closed set of named variants. Each variant predefines all or some fields of a value of the underlying type. A value of the enum is the pair of a variant's name and a value of the underlying type that agrees with it.

```kl
pub enum PolicyStatus { Draft, Active, Cancelled }

pub enum HttpStatus: Int {
    NotFound(404),
    UnprocessableEntity(422),
    ServiceUnavailable(503),
}

pub record ErrorInfo {
    status: HttpStatus,
    severity: Severity,
    context: Context = [],
}

pub enum PaymentError: ErrorInfo {
    GatewayUnavailable(ServiceUnavailable, Error),
    LimitExceeded(UnprocessableEntity, Warn),
}

fn check_limit(amount: Decimal, limit: Decimal) raises PaymentError {
    if amount > limit {
        raise LimitExceeded { context: ["limit": limit, "attempted": amount] }
    }
}
```

- The underlying type follows the colon. Without it, a value consists of its name only.
- If the underlying type is a record, the variants give values for its first fields, in order. Every variant must give the same number; the predefined fields are derived from this. The other fields are free and are set when a value is created, by name as in a record literal. Free fields with a default value may be omitted.
- If it is any other type, every variant gives exactly one value.
- Predefined values are constant, like those of a module-level `const`.
- Fields can be read without `match`: `error.status`. If the underlying type is not a record, the value is `status.value`. Nothing can be changed.
- `match` looks only at the name. `==` compares name and value. Two variants with equal values are therefore different.
- An enum satisfies the traits of its underlying type and has its functions, except where they take `var self` or use `Self` elsewhere. An `impl` for the enum itself takes precedence.
- An enum value is not a value of the underlying type: `NotFound` cannot be passed as an `Int`.

`Context` is a library collection from names to simple values. It accompanies an error into logs and responses. A value that the program itself needs gets a field of its own.

### 4.4 Matching

```kl
fn format(value: Int | String | PolicyStatus) -> String {
    return match value {
        number: Int => "#{number}"
        text: String => text
        Draft => "draft"
        status: PolicyStatus => "final"
    }
}
```

| Pattern | Matches |
|---|---|
| `name: Type` | All values of the type, bound to the name |
| `Draft` | A variant of an enum, or all values of a record |
| `Some(pattern)` | A record with exactly one field whose value matches |
| `name`, `_` | Everything that is left |
| `42`, `"text"`, `true` | The literal |

- The fields of a record with several fields are read through the name: `sum: Sum => sum.left`.
- The type in a pattern must not be a type parameter alone.
- An arm that can never be reached is a compile error.
- A name that takes everything that is left has the type of what is left. After an arm for `Circle`, `other` in a `Circle | Square` is a `Square`.
- A value whose type is a trait cannot be matched by its type.
- Declaring or importing an enum brings its variants into scope, a named union its records from the same directory. If a name is not unique, it is written with the enum or union: `HttpStatus.NotFound`.

A trait is open: any module can add a type. A union is closed: any module can add a function. Unions suit cases that are fixed, such as `Option` or a syntax tree; traits suit operations that are fixed, such as a repository.

## 5. Literals for records and collections

A record with exactly one field takes its value in parentheses: `Some(1)`. All others name their fields. The outermost record literal names its type. Nested record literals omit it, because the field or element type is known.

```kl
const order = Order {
    id: 1,
    customer: { id: 7, name: "Alice" },
    lines: [
        { product: "A", quantity: 2 },
        { product: "B", quantity: 1 },
    ],
}
```

In the head of `if`, `while`, `for` and `match`, a record literal must be enclosed in parentheses.

`[...]` creates any collection whose type implements `FromItems`. The expected type decides; without one it is a `Vector`. Entries written `key: value` are `Entry<K, V>` records.

```kl
const names = ["Alice", "Bob"]
const ids: Set<Int> = [1, 2, 3]
const ages: Map<String, Int> = ["Alice": 30, "Bob": 41]
```

```kl
pub trait FromItems<T> {
    fn from_items<E, I: InputIterator<T, E>>(items: I) -> Self raises E
}
```

An empty literal needs an expected type. Two keys that are written alike, such as `["a": 1, "a": 2]`, are a compile error. If equal keys turn up only at run time, the last entry counts.

**Keys.** `Map` and `Set` find their entries through hash codes. A key must be `Hashable`, which the compiler adds to every type that is `Equatable`, except to an opaque record with its own `==` (§4.1).

- Both keep the order in which the keys were added. A key that is added again keeps its place. A program therefore behaves alike in every run.
- Hash codes change from run to run, so that nobody can choose keys that collide. A `HashCode` is opaque: it can be passed on, but not looked into.
- A `Ref` as a key is found by its identity, also after a change of its content.
- Two maps or sets with the same entries are equal, whatever their order.

## 6. Functions

```kl
pub fn total(self: Order) -> Int {
    var sum = 0
    for line in self.lines {
        sum += line.quantity
    }
    return sum
}
```

- A value is returned only with `return`. A function without `->` returns nothing.
- A local name must differ from the other local names in scope. It may hide a name of the module.
- There is no overloading: a name denotes one function per file, together with the `pub` functions of the directory, or one per type if the function has `self`.
- A function with `self` is called only as `order.total()`, all others only as `rename(customer, "Bob")`.
- Outside of `trait` and `impl`, `self` states its type, and the function must be in the module that declares that type. The type cannot be a type parameter. Everything that is not part of a type, such as an algorithm for many collections, is a function without `self`, which any module can declare.
- Parameters are read-only, unless they are marked with `var` (§6.1).

**Lambdas.** After `=>` stands an expression or a block. In a block, `return` ends the lambda.

```kl
const by_name = customers.iterator().map(c => c.name)
const sum = numbers.iterator().fold(0, (a, b) => a + b)
```

A lambda captures copies of outer variables and cannot change them. What is behind a captured `Ref` can be changed.

### 6.1 Functions that change something

A parameter marked with `var` is a place of the caller (§3.2), which the function can change:

```kl
pub fn rename(var self: Customer, name: String) {
    self.name = name
}

pub fn swap<T>(var a: T, var b: T) {
    const old = a
    a = b
    b = old
}
```

At the call, `var` marks the argument. The place before the dot needs no mark:

```kl
var customer = Customer { id: 1, name: "Alice" }
customer.rename("Bob")
swap(var first, var second)
```

- Whoever reads a call knows what can change: what stands before the dot, what is marked with `var`, and objects behind a `Ref`.
- The function works in place, without a hidden copy. If it ends with an error, changes made so far remain. A function that needs all or nothing checks first, or works on its own copy and assigns it at the end.
- The other arguments are evaluated before the change begins. In `items.add_all(items)`, the argument keeps the old content.
- **The places that one call changes must not overlap,** the one before the dot included. They start at different variables or differ in a field: `swap(var a.first, var a.last)` is valid, `swap(var items[i], var items[j])` is not, because `i` and `j` may be equal.
- While a function changes an object behind a `Ref`, any other access to this object is an error. The compiler reports it where it can prove it, otherwise it is a defect.
- If a function expects a `var` of type `T`, a place of type `Ref<T>` stands for the content of the object.
- A function with a `var` parameter, `self` included, cannot be passed as a callback. A service in `using` cannot be `var`.

`-> var T` states that the result is a place, which the caller can change:

```kl
fn first_line(var self: Order) -> var Line {
    return self.lines[0]
}
```

The function needs `var self` and must return a place that starts at `self`. The caller can only use the place at once, as in `order.first_line().quantity = 3`. It cannot be kept in a variable or a field.

## 7. Expressions and statements

One rule covers all constructs: **after `=>` stands an expression, inside `{ }` stand statements, and a block has no value.**

```kl
fn label(status: OrderStatus) -> String {
    return match status {
        Draft => "Draft"
        Sent => "Sent"
        Cancelled => "Cancelled"
    }
}

fn describe(count: Int) -> String {
    const noun = count == 1 ? "item" : "items"
    return "{count} {noun}"
}
```

- `if` is a statement. `a ? b : c` chooses between two values. Nesting it requires parentheses.
- `match` must cover all cases. §4.4 lists the patterns. As an expression, every arm yields a value or leaves with `return`, `raise`, `break` or `continue`. As a statement, arms may be blocks.
- Conditions must be `Bool`.
- `a ? b : c` and `match` have one type. If their values have different types, the expected type must be stated.
- A value that is not used is a compile error, unless it is the result of a call. So is a statement that can never be reached.

| Precedence, high to low | Operators |
|---|---|
| Call, member, element | `f(x)`, `a.b`, `a[i]` |
| Unary | `!`, `-` |
| Multiplicative | `*`, `/`, `%` |
| Additive | `+`, `-` |
| Range | `..` |
| Comparison, not chainable | `==`, `!=`, `<`, `<=`, `>`, `>=` |
| Conjunction | `&&` |
| Disjunction | <code>&#124;&#124;</code> |
| Choice | `? :` |
| Error handling | `catch` |

Operands are evaluated from left to right. `&&` and `||` stop as soon as the result is known.

## 8. Loops, iterators and positions

### 8.1 Loops

There are two loops: `while` and `for`. `for` is defined entirely by single-pass iterators.

```kl
pub trait InputIterator<T, E> {
    fn next(var self) -> Option<T> raises E

    fn map<U, F>(self, f: fn(T) -> U raises F) -> MapIterator<Self, T, U, E, F> {
        return MapIterator { source: self, f: f }
    }

    fn collect<C: FromItems<T>>(self) -> C raises E { return C.from_items(self) }

    // also filter, fold, any, all, count, min_by, max_by, take, skip, zip, flat_map and with_index
}
```

A collection offers one with `iterator()`, which it receives from `Forward` (§8.2).

```kl
for customer in customers {
    print(customer.name)
}
```

is equivalent to

```kl
var items = customers.iterator()
while true {
    match items.next() {
        Some(customer) => { print(customer.name) }
        None => { break }
    }
}
```

- `for` accepts an `InputIterator` or a `Forward`, whose `iterator()` it calls.
- **Whoever passes on an `InputIterator` cannot use it afterwards.** It may read from a file, where a second pass is impossible. Assigning it, storing it, passing it as an argument, calling `map` or `collect` on it and using it in `for` count as passing on; calling `next` does not. An algorithm takes it as an ordinary parameter and advances its own copy.
- Errors of `next` propagate like those of any call.
- `0..10` creates a library value that yields 0 to 9.
- Functions such as `map`, `filter` or `take` are lazy: they return an iterator that does the work in `next`. `collect()` builds the expected collection through `FromItems`.

```kl
const names: Set<String> = customers.iterator()
    .filter(c => c.is_active)
    .map(c => c.name)
    .collect()
```

### 8.2 Positions

Algorithms that revisit, reorder or search elements work with positions. The model follows the C++ iterator categories, but a position is a plain value and not a pointer: every access also names the container.

| C++ | Kilan |
|---|---|
| `*it` | `items[position]` |
| `++it`, `--it` | `items.after(position)`, `items.before(position)` |
| `it + n`, `b - a` | `items.advance(position, n)`, `items.distance(a, b)` |
| `*it = x` | `items[position] = x` |

```kl
pub trait Forward<T> {
    type Position: Equatable

    fn begin(self) -> Position
    fn end(self) -> Position
    fn after(self, position: Position) -> Position
    fn at(self, position: Position) -> T

    // Counts the steps from 'first' to 'last'
    default fn distance(self, first: Position, last: Position) -> Int {
        var steps = 0
        var position = first
        while position != last {
            position = self.after(position)
            steps += 1
        }
        return steps
    }

    // One pass over all items, or over those from 'first' up to, but not including 'last'
    fn iterator(self) -> Steps<T, Self> { return self.between(self.begin(), self.end()) }
    fn between(self, first: Position, last: Position) -> Steps<T, Self> {
        return Steps { items: self, position: first, last: last }
    }

    // also is_empty and first, and last in Bidirectional
}

pub trait Bidirectional<T>: Forward<T> {
    fn before(self, position: Position) -> Position
}

pub trait RandomAccess<T>: Bidirectional<T> {
    fn advance(self, position: Position, steps: Int) -> Position
}

pub trait Writable<T>: Forward<T> {
    fn place(var self, position: Position) -> var T
}
```

**A type implements the strongest trait that it can keep.** `Forward` is the smallest one that is enough for `for`, `map` and `filter`; whoever implements it needs nothing else for them. `Steps` is the `InputIterator` that goes through any `Forward`.

`items[position]` calls `at` to read and `place` to change. A collection decides which places it offers: a `Map` those of its values but not of its keys.

`end` is the position after the last element. A range is a pair of positions that includes the first and excludes the last.

| Capability | Guarantee | Examples | Enables |
|---|---|---|---|
| `InputIterator` | One pass; may fail | CSV reader, database cursor | `map`, `filter`, `fold` |
| `Forward` | Several passes, positions can be kept | Singly linked list, `Map`, `Set` | `for`, `find`, `is_sorted` |
| `Bidirectional` | Also backwards | Doubly linked list, `Chars` | `reverse` |
| `RandomAccess` | `advance` and `distance` in constant time | `Vector`, `Buffer`, `View`, `Deque`, `SortedMap`, `Range` | Fast binary search |
| `Writable` | Elements can be replaced; combines with any row from `Forward` on | `Vector`, lists | `sort`, `fill`, `partition` |

Contract:

- Each operation takes constant time, amortised for `after` and `before`. There are two exceptions: `distance` may count steps, unless the type is `RandomAccess` and replaces it, and `at` of a sorted collection takes logarithmic time.
- Changing an element through `place` keeps all positions valid.
- After insertion or removal, older positions are stale unless the container promises more. Using a stale position, or one from another container, yields some element or stops the program as a defect. It never accesses foreign memory.
- `at(end)` and moving beyond either end are defects.
- Position operations do not raise errors. Only `InputIterator` can fail. A source that is opened anew for each pass and can fail doing so is no `Forward`; it has a function that returns an `InputIterator`.

A container defines its position type:

```kl
impl<T> Bidirectional<T> for LinkedList<T> {
    fn before(self, position: Position) -> Position {
        return self.nodes.at(position).previous
    }
}

impl<T> Forward<T> for LinkedList<T> {
    type Position = NodeId

    fn begin(self) -> Position { return self.first }
    fn end(self) -> Position { return self.sentinel }
    fn after(self, position: Position) -> Position { return self.nodes.at(position).next }
    fn at(self, position: Position) -> T { return self.nodes.at(position).value }
}
```

### 8.3 Algorithms

Algorithms are library functions. Each requires only the capabilities it needs.

```kl
pub fn find<T: Equatable, R: Forward<T>>(items: R, target: T) -> Option<R.Position> {
    var position = items.begin()
    while position != items.end() {
        if items[position] == target { return Some(position) }
        position = items.after(position)
    }
    return None
}

pub fn swap_elements<T, R: Writable<T>>(var items: R, a: R.Position, b: R.Position) {
    const old = items[a]
    items[a] = items[b]
    items[b] = old
}

pub fn reverse<T, R: Bidirectional<T> & Writable<T>>(var items: R) {
    var left = items.begin()
    var right = items.end()
    while left != right {
        right = items.before(right)
        if left == right { return }
        swap_elements(var items, left, right)
        left = items.after(left)
    }
}

pub fn lower_bound<T: Comparable, R: RandomAccess<T>>(items: R, target: T) -> R.Position {
    var first = items.begin()
    var count = items.distance(first, items.end())
    while count > 0 {
        const half = count / 2
        const middle = items.advance(first, half)
        if items[middle] < target {
            first = items.after(middle)
            count = count - half - 1
        } else {
            count = half
        }
    }
    return first
}

pub fn sort<T: Comparable, R: Writable<T>>(var items: R) { sort_with(var items, (a, b) => a.compare(b)) }
```

They are independent of the collections: any module can add an algorithm for all of them, or a collection for all algorithms.

**What needs one pass is a function of `InputIterator`, what needs positions an algorithm.** Nothing exists in both.

**Sorting.** `sort(var items)` uses `Comparable`, `sort_by(var items, c => c.name)` a key, `sort_with(var items, (a, b) => ...)` a comparison. All three are stable: equal items keep their order. They sort a copy and write the result back, so `Forward` and `Writable` are enough. If the key or the comparison raises an error, the items remain as they were.

### 8.4 Memory

All collections are written in Kilan on top of one type, `Buffer<T>` from `skl.memory`. It is a sequence with a fixed capacity:

```kl
pub opaque record Buffer<T>

pub pure foreign fn buffer<T>(capacity: Int) -> Buffer<T>

pub pure foreign fn capacity<T>(self: Buffer<T>) -> Int
pub pure foreign fn length<T>(self: Buffer<T>) -> Int
pub pure foreign fn push<T>(var self: Buffer<T>, value: T)
pub pure foreign fn pop<T>(var self: Buffer<T>) -> T
```

- Elements are read and changed with `buffer[index]`, through `RandomAccess` and `Writable`. Only elements that were added can be read. There are no uninitialised values.
- An index outside of the length, `push` to a full buffer and `pop` from an empty one are defects.
- Like every value, a buffer behaves like a copy when it is assigned. All functions except `buffer` take constant time as long as no other variable holds the same value.

**A part of a buffer is a `View<T>`.** `buffer.slice(first, last)` returns one, and so does `slice` of a view. `Tensor-Models.md` §4 has the reasons.

```kl
fn key_of(line: View<Byte>) -> View<Byte> {
    var end = 0
    while end < line.length() && line[end] != b'=' { end += 1 }
    return line.slice(0, end)
}
```

- It does not copy the elements, so it takes constant time. It is `RandomAccess`, but not `Writable`.
- It is a value like any other: a later change of the buffer does not change the view. That change copies the buffer once.
- `==` compares the elements, wherever they are. An index outside of the view is a defect, even if the buffer has an element there.
- **Bytes that are read or passed on are a `View<Byte>`,** in `text.bytes()`, in files and in `to_string()`. A `Buffer` is for building: `bytes.slice(0, bytes.length())` passes on what was built.
- `joined(parts)` makes one view of several. It copies only if more than one of them has elements.
- A small view keeps the whole buffer in memory. Whoever keeps a few elements of a large one for a long time collects them in a `Vector`.
- `slice` of a `Vector` returns a `Vector`, a copy.

### 8.5 Collections

| Collection | Order | Suits |
|---|---|---|
| `Vector<T>` | As added | The normal case; access by index |
| `Deque<T>` | As added | Adding and removing at both ends |
| `Map<K, V>`, `Set<T>` | As added | Finding by key |
| `SortedMap<K, V>`, `SortedSet<T>` | By key | Ranges of keys, smallest and largest |
| `PriorityQueue<T>` | Smallest first | Always taking the next one; equal items in the order in which they were added |

```kl
const cheap = prices.between(prices.begin(), prices.lower_bound(10.0))
```

- All are values. `==` compares the items, for a `PriorityQueue` in the order in which it returns them. How a collection stores them does not matter.
- `Map` and `Set` need `Hashable`, the sorted ones and `PriorityQueue` need `Comparable`. `Reversed(x)` turns an order around.

## 9. Traits and generics

The body of a generic function is checked once, against the traits that its signature states. A trait is a condition on types, never the type of a value. `Generics.md` gives the reasons.

```kl
pub trait Comparable {
    fn compare(self, other: Self) -> Ordering
}

impl Comparable for Customer {
    fn compare(self, other: Self) -> Ordering {
        return self.name.compare(other.name)
    }
}

pub fn maximum<T: Comparable>(a: T, b: T) -> T {
    return a < b ? b : a
}
```

- **Every comparison stands for a function of a trait.** `==` and `!=` use `equals` of `Equatable`. `<`, `<=`, `>` and `>=` use `compare` of `Comparable`: `a < b` means `a.compare(b) == Less`. Numbers, characters and bytes are compared directly. Both sides have the same type.
- `==` does not follow from `compare`. Two customers with the same name are `Equal` in the order above, but not the same customer. The other direction must hold: equal values are `Equal` in the order.

- Conformance is declared with `impl`. Only the compiler adds traits by itself, and only those that follow from the structure of a type: `Equatable`, `Hashable`, `Value` and `ThreadSafe`.
- An `impl` must be in the module of the trait or of the type. At most one exists for each pair.
- Several bounds are joined with `&`.
- A trait can build on others: `trait Bidirectional<T>: Forward<T>`. A type that implements it must also implement those.
- A trait can declare an associated type, which each `impl` defines: `type Position = Int`. For a type parameter `R` it is written `R.Position`.
- A type argument is used where the caller or context chooses a type, an associated type where the implementing type determines it. `T` in `Forward<T>` stays an argument so that signatures can name the element type directly.
- Type arguments of a function are inferred where possible. The first ones can be stated and the others are still inferred: `read_csv<Customer>(input, b';', name => name)` states one of four. A function therefore begins with those that its callers have to state. The other arguments and the bounds determine the parameters of a lambda: in `find_if(customers, c => c.is_active)`, `c` is a `Customer`, because a `Vector<Customer>` is a `Forward<Customer>`.
- Type arguments must match exactly. A `Vector<Circle>` is not a `Vector<Shape>`, although every `Circle` is a `Shape`. Only `Option` and `Result` fit if their content does: an `Option<Circle>` fits an `Option<Shape>`, and a `Result<Int, IoError>` a `Result<Int, IoError | ParseError>`. Other types are converted by the program, for example with `match`.
- A trait stands only after the colon of a type parameter, in an `impl`, and in `using` and `provide`, where the compiler knows the one type that is meant. It cannot be the type of a field, a variable or a type argument: a record that contains a service has a type parameter for it, `record PolicyService<R> { repo: R }`. Several types that are chosen at run time are a union.
- A function in a trait can have a body, which can use only what the trait and those it builds on promise. Without `default` it is fixed: no `impl` can replace it. With `default` it applies to every type whose `impl` does not define the function itself. Functions without a body must be implemented.
- If two traits of a type have a function of the same name, or a trait and the type itself, a call with a dot is a compile error. Otherwise, a library could change what a program does by adding a function. Only the traits of `skl.inspection` step back: an enum can have a function `variant` of its own.
- A function of a trait without `self` is called on the type: `C.from_items(items)` for a type parameter `C: FromItems<T>`.
- A type parameter stands for a type or for a set of errors (§10.4), not for a generic type. **Later:** numbers, as in `Array<T, 7>`.
- Generic code can depend on a type only through traits. It cannot ask which type a parameter stands for.
- Whether the compiler copies generic code for each type or shares it cannot be observed.
- The compiler describes the structure of types through the traits `TypeInfo`, `RecordInfo`, `EnumInfo` and `UnionInfo` of `skl.inspection`, for example for JSON (`Generics.md` §7.2). No program can implement them.

## 10. Errors

### 10.1 Declaring and raising

Errors are values of enums. `raises` names every error that can reach the caller; a function without it cannot fail.

```kl
pub fn load_config(path: Path) -> Config
    raises IoError | ConfigError
{
    const text = read_file(path)
    if text.is_empty() {
        raise ConfigMissing
    }
    return parse_config(text)
}
```

A call always yields the success value. If it fails, the error leaves the current function at that point. An error that is neither declared nor handled is a compile-time error. Calls carry no marker; `kilan api --uses . policy` lists the places at which an error leaves a function of the module, IDE hints show them later.

### 10.2 Handling an expression

`catch` applies to the whole expression on its left.

```kl
const text = read_file(path) catch error => ""

const customer = repo.insert(input) catch error => raise to_customer_error(error)

const config = read_file(path) catch {
    NotFound => ""
    error => raise ConfigUnreadable
}
```

An arm yields a replacement value or leaves with `return`, `raise`, `break` or `continue`.

There is no `catch` for blocks. To handle the errors of several statements together, put them into a function and handle its call.

### 10.3 Rules

- `catch` uses the patterns of §4.4. The type of a name without a type is the union of the errors that are left.
- Errors without a matching arm propagate. A set names whole enums: if an arm is missing for one variant, the function declares the enum.
- A `catch` where nothing can fail is a compile error.
- Defects are not errors, and `catch` does not see them. Only `guard` is a boundary for them (§12.8).
- The SKL function `capture` turns the outcome into a value of type `Result<T, E>`. It is written in Kilan and needs no support by the language:

```kl
pub fn capture<T, E>(action: fn() -> T raises E) -> Result<T, E> {
    return Ok(action()) catch error => Err(error)
}

const outcomes = paths.iterator().map(p => capture(() => read_file(p)))
```

### 10.4 Callbacks

The type of a callback names its errors like any signature. A type parameter stands for errors that the function does not know:

```kl
impl<T, U, E, F, I: InputIterator<T, E>> InputIterator<U, E | F> for MapIterator<I, T, U, E, F> {
    fn next(var self) -> Option<U> raises E | F {
        return match self.source.next() {
            Some(value) => Some(self.f(value))
            None => None
        }
    }
}

pub fn retry<T, E>(attempts: Int, action: fn() -> T raises E) -> T raises E {
    for _ in 1..attempts {
        match capture(action) {
            Ok(value) => { return value }
            Err(_) => {}
        }
    }
    return action()
}
```

`E` is an ordinary type parameter. The compiler infers it from the `raises` of the argument; it is `none` if the argument cannot fail. At the call nothing is written: `retry(3, () => read_file(path))` can fail with `IoError`.

| Behaviour | Callback | Function |
|---|---|---|
| Pass on | `raises E` | `raises E` |
| Add own errors | `raises E` | <code>raises E &#124; LoadError</code> |
| Handle all | `raises E` | nothing |
| Replace all | `raises E` | `raises LoadError` |
| Replace some | <code>raises DatabaseError &#124; E</code> | <code>raises LoadError &#124; E</code> |

- In the last row, `E` is the remainder without `DatabaseError`. A callback can therefore have only one type parameter in its `raises`.
- A callback without `raises` cannot fail. This also holds for stored callbacks.
- `E` may only be replaced by enums or unions of enums if it stands after `raises`.

A component that stores callbacks is a boundary. It turns errors into something else instead of passing them on, so its signature stays independent of the application. A trait on the errors tells it how:

```kl
pub trait WebError {
    fn status(self) -> HttpStatus
    fn context(self) -> Context
}

impl WebError for ErrorInfo {
    fn status(self) -> HttpStatus { return self.status }
    fn context(self) -> Context { return self.context }
}

pub record Route {
    path: String,
    handle: fn(Request) -> Response,
}

pub fn get<E: WebError>(var self: Router, path: String, handler: fn(Request) -> Response raises E) {
    self.routes.add(Route {
        path: path,
        handle: request => handler(request) catch error => error_response(error),
    })
}

fn error_response<E: WebError>(error: E) -> Response {
    return Response { status: error.status(), body: error.context().to_json() }
}
```

`PaymentError` satisfies `WebError` because `ErrorInfo` does, and a union of errors satisfies it if all its members do. A handler with any other error cannot be registered.

## 11. Modules and packages

A directory is a module. How its declarations are spread over files does not matter to others.

```kl
import policy { Policies, PolicyCreated }
import dev.kilan.http { Request }
```

An import names each declaration. There is no `*` and no passing on of imported names. A function with `self` needs no import; it belongs to its type.

**Two equal names.** If the name of a declaration is taken in the file, the import gives it another one:

```kl
import dev.a { Paid, open }
import dev.b { Paid as OtherPaid, open as open_other }
```

- A name is taken by another import, by a declaration of the file, or by a `pub` declaration of its directory. If it is free, `as` is a compile error. A search for a name therefore finds every use, except where two things have the same name.
- The other name holds everywhere in the file. The type itself keeps its own: messages and `type_name()` show `Paid`.

`Package-Models.md`, `Version-Models.md` and `Foreign-Models.md` have the reasons for the rules on packages, and describe the store and the commands.

### 11.1 Projects, applications and packages

| Term | What it is | Recognised by | Can be used |
|---|---|---|---|
| **Module** | A directory | – | As §11.3 says |
| **Named module** | A module with dependencies of its own | `module.toml` with a `name` | In the whole project |
| **Package** | A named module for everybody | `package.toml` with a `name` | Everywhere |
| **Application** | A program | `main.kl`; settings in `app.toml` | By nobody |
| **Project** | What is developed together | `project.toml` | – |

- What applies to named modules applies to packages as well.
- **A directory belongs to the nearest `project.toml` above it.** Without one, an application or a named module is a project of its own. A `project.toml` is a border in both directions: the project around it neither finds the modules below it nor checks them.
- A directory has only one of `app.toml`, `package.toml` and `module.toml`. `project.toml` can stand beside each of them.
- **Each file contains only what fits its kind:**

| Setting | `project.toml` | `app.toml` | `package.toml` | `module.toml` |
|---|---|---|---|---|
| `kilan`, common `version`, `[sources]` | ✓ | | | |
| `name`, `export`, `[java]` | | | ✓ | ✓ |
| `version`, `include` | | | ✓ | |
| `public` | | | | ✓, without `name` |
| `[dependencies]`, `[test-dependencies]` | | ✓ | ✓ | ✓, with `name` |
| `[uses]`, `[replaces]`, `[overrides]` | for modules that belong to no application | ✓ | | |

- A file that belongs neither to an application nor to a named module is an error. Its module would have no name.

A program starts with `main` in `main.kl`. If it ends with an error, the exit code is not zero. A single file with `main` is a program, too.

### 11.2 Names

**A module is called like the nearest named module above it, followed by the path inside of it.** Without one, the name starts at the directory of the application.

```text
negotex/
    project.toml
    runtime/api/package.toml     name = "dev.negotex.runtime.api"
    runtime/api/events/          dev.negotex.runtime.api.events
    apps/cli/main.kl
    apps/cli/users/              users
```

- An import contains the whole name, also inside of the module itself. The line stays the same wherever the package is: in the project, installed, or in a store.
- The directory of an application has no name, so other directories cannot import from it. What all parts need is in a directory such as `common/`.
- The name of a named module consists of lowercase letters, digits, `_` and dots. Names without a dot belong to the compiler, such as `skl`.
- Two modules with the same name in one project are an error, as is a name that fits into two named modules.

### 11.3 Visibility

A declaration is visible only in its own file unless marked `pub`. **`pub` reaches one level out:** the declaration is visible in the directory above its own, with everything below it.

```text
policy/
    service.kl          pub -> visible in the whole application
    events.kl           pub -> visible in the whole application
    common/
        domain.kl       pub -> visible in policy/
    creation/
        creation.kl     pub -> visible in policy/
```

- Files of the same directory see each other's `pub` declarations without an import. A `pub` name is therefore unique in its directory, and no other file there can declare it.
- The interface of a module consists of its `pub` declarations; `kilan api . policy` lists them. What lies deeper is hidden from outside. No file or directory has a special name or role, `common` included.

**Reach of a module.** A file with settings extends the reach of the `pub` declarations in its directory:

| In the directory | `pub` is visible |
|---|---|
| Nothing | One level out |
| `module.toml` with `public = true` | In the whole application or named module to which it belongs |
| `module.toml` with a `name` | In the whole project |
| `package.toml` | Everywhere |

```toml
# package.toml
name = "dev.ferderer.policy"
version = "1.2.0"
export = ["events", "creation.forms"]

[dependencies]
"dev.ferderer.money" = "2.0"
```

- The reach applies to the files directly in the directory, not to directories below it. `pub` is still required.
- `export` lists the modules inside of a named module that reach as far as the named module itself. It names whole modules, never single declarations. From outside, no others can be imported.
- The reach is a property of the module, never of a single declaration. Declarations that reach further than their neighbours get a directory of their own:

```text
sales/policy/
    service.kl          pub -> visible in sales/
    events/
        module.toml     public = true
        events.kl       pub -> visible in the whole application
```

**Candidate:** the rules of this section, until C3 is implemented and has confirmed them.

**Complete interfaces.** A `pub` declaration names only types that are visible at least as far as itself. This covers fields (except those of opaque records), members of unions, underlying types, bounds and signatures, but not the bodies of functions. Whoever sees a declaration can therefore also use it.

**`kilan api <directory> <module>`** prints an interface in the notation of Kilan: the `pub` declarations and `provide` functions with the comments above them, without the bodies of functions and the fields of opaque records, and every `impl` whose trait and type are visible. Without a module it prints all of the program; modules of the SKL and of packages have to be named. It also works while the program contains errors.

- Under an opaque record it names the traits that the compiler adds: `// Equatable, Hashable`. They follow from fields that nobody else sees. What is missing there, such as `ThreadSafe`, does not hold.
- `--uses` prints what the module uses from others in the same form, followed by the places at which an error leaves one of its functions.

**Circular imports** are allowed inside of an application and of a named module. Modules have no state, so nothing depends on their order, and services that need each other are an error already (§12.3).

There are no further rules for architecture. Whoever wants a boundary, for example between layers, gives the directory a name: it then imports only what stands in its `[dependencies]`, and these form no circle (§11.4). Reasons in `Architecture-Models.md`.

### 11.4 Dependencies

Applications and named modules name in `[dependencies]` what they import from. The SKL needs no entry.

```toml
# app.toml
[dependencies]
"dev.negotex.kafka" = "project"
"dev.kilan.http" = "1.0"

[test-dependencies]
"dev.kilan.testing" = "1.0"
```

| Value | The package comes from |
|---|---|
| `"1.0"` | A store: the central one, or the one that `[sources]` names |
| `"project"` | The project. The only possible value for its modules |
| `"local"` | This computer, where `kilan install` has put it |
| `"../guard4j"` | A directory |

- **Only what stands there can be imported,** also if another package brings it along, and also if it lies in the same project or below the same directory. A named module can therefore be taken out of its surroundings.
- Named modules cannot depend on each other in a circle.
- A package cannot depend on a module of the project that is no package. Nobody outside could compile it.
- **`[test-dependencies]`** can be used only by tests and by declarations that only tests reach. Circles are allowed here. A package stands in one of the two tables, not in both.

**Versions.** `"1.4.2"` means: at least this version, and below the next incompatible one. The first number that is not zero counts incompatible changes, so this is everything up to 2.0.0, and for `"0.4"` up to 0.5.0. There are no ranges and no upper limits. `kilan publish` compares the interface with the version before and rejects a number that is too small.

- **Each package exists once in a program,** in the highest version that is asked for. If two packages need incompatible ones, this is an error. The application can decide it: `"dev.a" = ["dev.money 1.0.0 -> 2.0.0"]` in `[overrides]` replaces the requirement of `dev.a`. An entry without an effect is an error.
- **The lock file** has a line with version and checksum for each package from a store: `app.lock` of an application, `project.lock` for everything else. A package that is missing in it and another checksum are errors. Only `kilan add` and `kilan update` change it.
- `kilan = "0.3"` in `project.toml` states the oldest version of Kilan that is enough.

### 11.5 Access and replaced services

Signatures show access to the outside world, but not what a package needs inside of its `provide` functions. Therefore, the application states what packages from outside may do:

```toml
# app.toml
[uses]
"dev.kilan.http" = ["skl.time.Clock", "dev.kilan.net.Network"]
"dev.kilan.net" = ["foreign"]

[replaces]
"dev.example.web" = ["skl.System"]
```

- **`[uses]`** names the services from packages with foreign functions, such as `Files` and `Clock`, that the signatures of a package require, and `foreign` if it contains foreign functions itself. A service that is built from others does not count.
- **`[replaces]`** names the services with a `default provide` of another package that a `provide` function of this package replaces (§12.3).
- The entry belongs to the package that requires or replaces the service, also if the application needs it only indirectly. Modules of the project need no entry.
- A missing entry is an error that shows the way, and so is one that is not needed. `kilan add` and `kilan update` ask and write the entries.
- What the application itself passes to a package, such as a callback that reads a file, does not count.

### 11.6 Foreign functions

A `foreign` function has a signature but no body. It is implemented in a file beside the one that declares it:

```text
net/
    package.toml
    net.kl          the declarations
    Net.java        for the JVM and the interpreter
    net.c           for native programs; or net.cpp
    net.js          for the browser
```

```kl
pub record Problem { message: String }
pub enum NetworkError: Problem { Refused, UnknownHost, Interrupted }

pub opaque record Connection { handle: Int }

impl Resource for Connection {
    fn cleanup(self) { close(self.handle) }
}

pub fn connect(host: String, port: Int) -> Connection raises NetworkError {
    return Connection(open(host, port))
}

foreign fn open(host: String, port: Int) -> Int raises NetworkError
foreign fn close(connection: Int)
```

- **Nothing about the implementation is written at the function.** `open` is the static method `open` of the class `Net`, in the Java package with the name of the module. In C, the name of the module stands in front: `dev_example_net_open`.
- The name of the class follows the spelling of Java: `http_client.kl` has `HttpClient.java`.
- **Only these types can cross the border:**

| Kilan | Java | C | JavaScript |
|---|---|---|---|
| `Bool` | `boolean` | `bool` | `boolean` |
| `Int` | `long` | `int64_t` | `bigint` |
| `Float` | `double` | `double` | `number` |
| `String` | `String` | `kl_bytes` in UTF-8 | `string` |
| `Buffer<Byte>`, as an argument also `View<Byte>` | `byte[]` | `kl_bytes` | `Uint8Array` |
| `Option` of a `String` or a `Buffer<Byte>` | the same or `null` | `bytes == NULL` | the same or `null` |
| No result | `void` | `void` | nothing |

- There are no records, no type parameters, no `var`, no `using` and no functions. An object of the other side is an `Int` in an opaque record. Nobody outside can change a value of Kilan.
- **Errors.** An exception with the name of a variant is this error, and its fields are those of the error. Every other exception is a defect.
- **The compiler compares declaration and implementation** as far as the other language allows it: whether the file and the function exist, their types, and the exceptions against `raises`. What comes back is checked when the program runs: `null` without an `Option`, a `Float` that is not finite and a text that is not valid are defects.
- **What remains a promise:** that the function does what its name says, that `pure` is true, and that several tasks can call it at once. This is the only place where the guarantees of the language end.
- **Every foreign function counts as access to the outside world, unless it states `pure`.** `pure foreign fn` promises that its result and what it changes depend only on its arguments. For all other functions the compiler finds out whether they reach the outside world. Reading a clock counts as well.
- **Platforms.** A file that exists must implement all functions. A package supports a platform if every one of its files with foreign functions has an implementation for it. An application gets an error only if it reaches a function that has none for its platform.
- **Java libraries** stand in `[java]` of the package that connects them, with exact versions and complete: `"org.postgresql:postgresql" = "42.7.4"`. Without an implementation in Java, the table is an error.
- **The SKL has one privilege:** only packages whose name belongs to the compiler can declare a foreign function without an implementation beside it, and with other types. The compiler supplies what Kilan cannot express, such as `Buffer`. Everything else, such as access to files, uses this section like any other package.

**Open:** how a foreign function that waits ends when its task is cancelled, and how a package finds libraries for C that belong to the system.

## 12. Services (stage 2)

`import` gives access to code, `using` to everything that has state or an effect: databases, clocks, network, output, but also the current user. There are no global variables, so a function can only affect what was passed to it.

### 12.1 Requiring: `using`

```kl
fn serve() using (policies: Policies, events: Emitter) {
    list_policies()
}

fn list_policies() using (policies: Policies) {
    for policy in policies.all() { print(policy.name) }
}
```

The compiler adds these arguments to the call. It takes them from the enclosing `with` blocks and from the `using` of the function that contains the call, and nowhere else. Nothing is searched at run time.

- The type decides. A trait is satisfied by any value whose type implements it.
- If several values have a matching type, the one with the name of the parameter is taken: `using (report_db: Database)` takes `report_db`. The name of a `provide` function is the name of its service.
- A missing value is a compile-time error, and so are several matching values of which none has the right name. A call can also state the value: `write_rows(rows) using (db = target)`.
- `using` passes access, not a copy.
- `using (routes: all Route)` asks for every service of the type, as a `Vector<Route>` (§12.4).
- In a signature, `using` stands after the result and before `raises`: `fn find(id: Int) -> Policy using (db: Database) raises NotFound`.

### 12.2 Providing for a block: `with`

```kl
fn dispatch(request: Request, route: Route) -> Response raises AuthError {
    with (user = authenticate(request)) {
        return route.handle(request)
    }
}
```

`with` opens a scope for its block. Everything in its head is available to the calls in the block, exactly as if the function had received it through `using`. A called function sees it only if it declares it. The head has three forms:

| Form | Meaning |
|---|---|
| `tx = db.begin()` | A given value, which the block can also use by name |
| `InMemoryPolicyRepo(Ref([]))` | A given value only for the calls in the block |
| `writer: TransactionalWriter` | A service that the compiler supplies, as in `using`, for use in the block itself; `routes: all Route` is possible, too |

```kl
fn create(draft: PolicyDraft) using (db: Database, repo: PolicyRepo) raises DatabaseError {
    with (tx = db.begin(), writer: TransactionalWriter) {
        writer.write(draft)
        tx.commit()
    }
}
```

- A given value belongs to the scope of its block, whatever it was created from. It is cleaned up at the end of the block. A request or a transaction is therefore simply a block.
- An entry can use those before it.
- Ordinary variables are never provided.
- `provide` functions cannot be called here either. The third form asks for a type, not for a function.

**Hiding.** Inside the block, a named value hides outer values of the same type and name. A value without a name hides all outer values of a type it satisfies. A service that is built for the block (§12.3) hides outer values of its type, unless they have the name of another `provide` function. After `with (user = admin)`, no call in the block can therefore receive a repository that was built for the previous user.

Only records and values of a trait can be provided, not numbers, strings, collections or functions. The type of a bare number says nothing about its meaning; `record PageLimit { value: Int }` does.

### 12.3 Building services: `provide`

A `provide` function states how a service is made from others. Only the compiler calls it.

```kl
provide fn database() -> Database using (system: System) raises DatabaseError {
    return open_database(system.env("DATABASE_URL"))
}

provide fn emitter() -> Emitter using (system: System) {
    return LogEmitter(system.output)
}

provide fn current_user() -> User using (request: Request) raises AuthError {
    return authenticate(request)
}

provide fn policy_repo() -> PolicyRepo using (db: Database, user: User) {
    return SqlPolicyRepo { db: db, tenant: user.tenant }
}

provide fn policies() -> Policies using (repo: PolicyRepo, events: Emitter) {
    return PolicyService { repo: repo, events: events }
}

fn main() using (system: System) raises DatabaseError | AuthError {
    for request in system.requests() {
        with (request) { serve() }
    }
}
```

- `provide` is a visibility of its own and cannot be combined with `pub`. Such a function can neither be called nor imported, not even in its own file. It has no ordinary parameters. Several functions can provide the same type under different names.
- The compiler builds only what is needed, dependencies first. Errors belong to the call that needs the service.
- A cycle is a compile-time error.
- Several values can have the type that is needed. **First the rank decides:** a given value goes before a `provide` function, and this before a `default provide` function. What has a lower rank is not called. Only among several of the same rank the name decides (§12.1). If it does not, the compile error names all of them.
- A `provide` function never receives its own result. It can therefore choose between others or extend what it replaces.
- Nobody calls `main`, so `provide` functions supply what it requires, too. The SKL supplies `System` with `default provide`: it is there whenever something needs it, even if `main` does not name it, and a program can replace it like any other service. It offers `env` and `arguments`.

**Defaults.** With `default provide`, a library supplies a service that a program can replace. It is used only if nothing else provides the type:

```kl
// In a web library
default provide fn trie_router() -> Router using (routes: all Route) {
    return TrieRouter { routes: routes }
}

default provide fn dispatcher() -> Dispatcher using (router: Router) {
    return StandardDispatcher { router: router }
}

// In the application or in another library
provide fn fast_router() -> Router using (routes: all Route) {
    return FastRouter { routes: routes }
}
```

The dispatcher receives `fast_router`, because services are chosen for the whole program and not for each package. It does not matter who depends on whom.

- **A `provide` function counts if its package can be reached through `[dependencies]`,** directly or indirectly. An import is not needed. Those of `[test-dependencies]` never count.
- If a package from outside replaces a `default provide` of another one, the application has to agree with an entry in `[replaces]` (§11.5).

If two libraries provide a `Router` by default, the application chooses one by its name:

```kl
provide fn router() -> Router using (trie_router: Router) {
    return trie_router
}
```

If two libraries provide one without `default`, only a given value can decide:

```kl
with (routes: all Route, router = FastRouter { routes: routes }) {
    serve()
}
```

**Scopes.** The active scopes form a tree with the application as its root. A function sees the path from its own scope to the root.

> A service belongs to the innermost scope that owns one of its direct or transitive inputs. Without inputs it belongs to the application.

```text
Application          System -> Database
└── Request          Request -> User -> PolicyRepo (+ Database)
    └── Transaction  DbTx -> TransactionalWriter (+ PolicyRepo)
```

- A scope contains each service once. Two calls in the same request receive the same `PolicyRepo`, two requests receive different ones with the same `Database`.
- A service is built in the scope it belongs to, even if it is first needed further in.
- A service never lives longer than its inputs, so it can keep them in fields. The program states no lifetimes; they follow from the inputs.
- At the end of a scope its contents are cleaned up in reverse order of their creation.

**Where services are built.** Whoever introduces a value can have built what depends on it. `main` introduces `System`, `with` its given values, and the caller of a callback what the type of the callback names (§12.5). `main` and tests are the root and can have everything built. In any other place, a service that depends on no value introduced there must be declared with `using`. In `create` above, `TransactionalWriter` is built because it depends on `tx`; `repo`, its other input, is declared. A signature therefore still shows everything a function has access to.

A test replaces services by giving values. If it provides its own `PolicyRepo`, neither `policy_repo` nor `current_user` is called for it:

```kl
with (InMemoryPolicyRepo(Ref([])), SilentEmitter {}) {
    check_creation()
}
```

A service that changes keeps its state behind a `Ref`:

```kl
record InMemoryPolicyRepo { policies: Ref<Vector<Policy>> }

impl PolicyRepo for InMemoryPolicyRepo {
    fn save(self, policy: Policy) { self.policies.add(policy) }
}
```

Scopes say nothing about memory. An implementation can give each scope an arena, a garbage collector needs none. Cleaning up means closing connections and rolling back transactions, and happens in either case.

- Module boundaries stay intact: whoever requires a `PolicyRepo` must be able to import the type. If it is not visible outside of `policy`, no other module can obtain the repository.

Plug-ins that are known only at run time are not part of this mechanism. They register with an object that the application passes to them, and are looked up as `Option`.

### 12.4 Collecting services: `all`

Routes, health checks or event handlers are declared in many places and needed in one. `all` collects them at compile time, without a registry and without reflection:

```kl
provide fn policy_list() -> Route using (policies: Policies) {
    return get("/policies", request => list_policies(request))
}

provide fn health() -> Route {
    return get("/health", request => check_health(request))
}
```

The router of §12.3 receives both.

- `all T` consists of the results of all `provide` functions for `T` in the whole program, including the packages that it reaches, and of the given values of this type. If there are none, it is empty.
- `default provide` is ignored. It supplies what can be replaced; a library that contributes to a collection uses `provide`. What it contributes is switched off by configuration, which it requires as a service with a default. Nothing in the language is needed for this.
- Given values hide others as described in §12.2: `with (FakeRoute)` replaces the whole content, `with (health = ...)` only the one with this name.
- Nothing is left out silently. If a `provide` function needs a service that does not exist where the collection is built, the compile error names the function and what it lacks.
- The collection belongs to a scope like any other service: to the innermost one that owns an input of one of its elements.
- The order is fixed, by module and name, but has no meaning. Whoever needs an order gives the elements a field for it.
- Elsewhere in a program, a function passes on what it has declared: a call to a function with `using (routes: all Route)` needs the same in its own signature, unless it stands where services are built.

`all` and `default` are ordinary names everywhere else.

### 12.5 Callbacks

A function that requires services can be passed as a callback. Its services are taken from the place where it is passed on. If the caller of the callback supplies a value, the type says so:

```kl
pub trait UserRouter {
    fn get<E: WebError>(var self, path: String, handler: fn(Request) -> Response using (User) raises E)
}
```

The caller provides the `User` in a `with` block. What depends on it, such as `PolicyRepo`, is built in the scope of that block, although the router does not know the type. All callbacks called in the same block share these services.

### 12.6 Resources

A resource is an object that must be closed, such as a file, a connection or a transaction. A type becomes one by stating its cleanup:

```kl
impl Resource for Transaction {
    fn cleanup(self) {
        if !self.is_committed() { rollback(self.handle) }
    }
}
```

- A resource has an identity like the object behind a `Ref`, but it belongs to a scope. Copying copies only the access to it, `==` compares the identity, and it can be changed through a `const`.
- The scope cleans up its resources in reverse order of their creation, each exactly once, also when an error, `return`, `break` or `continue` leaves the block. Only the compiler calls `cleanup`, and it cannot raise errors. What can fail, such as `commit`, is called by the program before.
- Inside of `cleanup`, an error must be handled with `catch` like in every function without `raises`. A defect in it is a defect like any other; if the program continues, the remaining resources are still cleaned up, and the first defect counts.
- If the end can fail and the caller must know, a function with a callback takes the place of the `with`. It can raise errors: `files.write(path, output => ...)` (§12.9) closes the file and reports a full disk.
- `main` and `with` blocks are scopes, functions are not. A new resource belongs to the innermost scope that is active when it is created, or to the scope of the service that a `provide` function builds.
- What contains access to a resource is bound to its scope: a record with one in a field, a lambda that uses one, a `Ref` to one, an iterator that reads from one. If there are several, the innermost scope counts. It can neither be returned from the block of that scope nor stored outside of it.
- The compiler assumes that a resource passed to a function may be contained in the result or in the object that the function changes. Behind a trait or a function type there can be a resource, unless the trait builds on `Value`: `trait Event: Value`.
- `Value` is satisfied automatically by every type without `Ref`, without a resource and without a function type. It cannot be implemented.
- Only records can be resources. A defect that stops the program leaves everything as it is; in a test (§12.7) and inside of `guard` (§12.8) the scopes are cleaned up. A function in an `impl` cannot store a parameter that may contain a resource in an object that `self` refers to, because the caller sees only the trait.

```kl
with (file = open_file(path)) {
    for customer in read_customers(file) { print(customer.name) }
}
```

### 12.7 Tests

```kl
test rejects_missing_at {
    assert(parse_email("example.com").is_none())
}

verify reads_the_path {
    with (system: System) { assert(system.env("PATH").is_some()) }
}
```

A test has a name and a body, no parameters and no result. It stands beside the code that it tests, sees everything that its file sees, and cannot be called. Its name is unique among the tests of its module and does not collide with functions. `test` and `verify` are ordinary names everywhere else.

| | `test` | `verify` |
|---|---|---|
| Command | `kilan test` | `kilan verify` |
| Outside world | not within reach, otherwise a compile error | allowed |
| Result depends on | the program | also on the outside world |
| Green and unchanged | is skipped | runs again, unless `--changed` is stated |

- `assert(condition)` of the SKL is a defect if the condition does not hold. If the condition is a comparison, the message shows both sides: `assertion failed: 3 == 4`.
- An error that nobody handles makes the test red. Tests therefore have no `raises`.
- A defect ends only its test. The scopes of the test are cleaned up, because the program continues.
- The compiler names the way to the foreign function (§11) that leads outside: `'greet' -> 'config' -> 'system' -> 'System' for 'OperatingSystem' -> 'environment_variable'`. A service that is replaced with `with` is not on it. Code that a `test` could reach but does not run counts, too.
- `print` is allowed for now, because the output is caught.
- Packages that only tests use stand in `[test-dependencies]` (§11.4). Their `provide` functions never count, because a `verify` could otherwise receive another clock than the program. The test gives the value: `with (fixed_clock(start)) { ... }`. Tests of packages from outside do not run.
- In a `test`, tasks (§12.8) run one after another in the order of the input, so that the result is the same in every run. In `verify` they run in parallel.

**What runs again.** Not the changes since the last run count, but what is not known to be green in the present state. Two hashes answer this:

- The hash of a declaration covers its syntax without comments, layout and place, and what its names stand for, including the services that the compiler has chosen.
- The hash of a test covers all declarations within its reach. An `impl` belongs to it as soon as its type does. The compiler with the SKL counts as well.

`.kilan/green` in the root directory contains the hashes of green tests. A red test is not in it and therefore runs again. Older states stay, so that going back to one needs no new run. The same analysis tells which functions no test reaches.

### 12.8 Tasks (stage 3)

A task runs beside others. No program starts one directly, only through functions of `skl.concurrent`:

```text
pub fn parallel_map<T: ThreadSafe, U, E, F, I: InputIterator<T, E>>(
    items: I, limit: Int, action: task fn(T) -> U raises F) -> Vector<U> raises E | F

pub fn parallel_each<T: ThreadSafe, E, F, I: InputIterator<T, E>>(
    items: I, limit: Int, action: task fn(T) raises F) raises E | F

pub fn both<A, B, E>(
    first: task fn() -> A raises E, second: task fn() -> B raises E) -> Both<A, B> raises E
```

```kl
fn extract_all(entries: Vector<String>) -> Vector<Entry> using (llm: LlmClient) raises LlmError {
    return parallel_map(entries.iterator(), 8, entry => llm.extract(entry))
}
```

- The call returns when all of its tasks have ended. No task outlives it.
- At most `limit` tasks run at once. The next item is read only when one of them has ended. A `limit` below 1 is a defect.
- A function that waits looks like any other. There is no `async` and no `await`.
- How tasks are distributed over threads is a matter of the implementation and cannot be observed.

**Time limit.** `within` cancels an action that takes too long:

```text
pub fn within<T, E>(limit: Duration, action: task fn() -> T raises E) -> Option<T> using (clock: Clock) raises E
```

```kl
fn rating(customer: Customer) -> Rating using (http: HttpClient, clock: Clock) raises HttpError {
    return within(seconds(2), () => http.rating(customer)).or(unknown_rating())
}
```

- The result is `None` if the action has not ended in time, also if it has failed later. A program that needs an error raises its own.
- The call returns when the action has ended. An action that only calculates is not interrupted and can therefore exceed the limit; its result is then `None` as well.
- In a `test`, a replaced `Clock` decides: if its `sleep` only adds to its `uptime`, an hour passes at once.

**What may enter.** A task may use only what several tasks can use at once. The trait `ThreadSafe` says so. As with `Value`, the compiler adds it by itself:

| Type | `ThreadSafe` |
|---|---|
| Basic types; records, unions, enums and collections whose parts are | yes |
| `Shared<T>` | yes |
| `task fn` | yes |
| `Ref<T>`, any other function | no |
| Resource | only with an `impl` |
| Opaque record | also with an `impl` |

- A trait demands it for the types that implement it: `trait LlmClient: ThreadSafe`. The error then appears at the `impl` that contains a `Ref`. In `using`, it cannot be demanded in addition.
- Only a service that is passed into a task needs it, not one that is built inside of it.
- A resource can be changed by everyone who has access to it, whatever its fields are. `impl ThreadSafe for Pool {}` promises that its functions allow this from several tasks at once. The compiler cannot check it, so it is possible only in a module with an implementation in another language (§11.6).
- An opaque record can promise it as well, because only its own module reaches its content. `Shared` does so and needs no privilege.
- It excludes that two tasks change the same memory at once, but not a wrong order of steps: after `if !repo.exists(id)`, another task can be faster.

**`task fn`** is the type of a function that has captured only what is `ThreadSafe`, services included. The compiler checks this where a lambda or a function is passed on as a `task fn`. What the function calls needs no check, because without module state it reaches only what it was given. A `task fn` fits wherever the same type without `task` is expected, but not the other way round. `task` is an ordinary name everywhere else.

```kl
pub record Route {
    path: String,
    handle: task fn(Request) -> Response,
}
```

- Services that live longer than the task are built where the `task fn` is created. Their errors belong to this place.
- A `task fn` is a scope. Its result can contain everything except a resource that was created inside, also a `Ref`: nobody else knows it.

**Errors.** `parallel_map` and `parallel_each` raise the same error as a `for` loop that handles one item after another: the one of the first item that fails in the order of the input, not the one that happens first. If a task fails, no new one starts, those of later items are cancelled, those of earlier items run to their end, because one of them can still fail. An error of the iterator stands behind all items read before. Results have the order of the input. With `both`, a failure of one side cancels the other at once. To keep single failures, the program uses `capture` inside of the task. The order also counts for defects, so that a program ends in the same way in every run.

**Cancellation** ends a task whose result nobody needs any more. It is neither an error nor a defect: no signature mentions it, and nothing can stop it. It takes effect only where a task waits, such as for input and output, for a `Shared` or for its inner tasks. Scopes are cleaned up, and `cleanup` itself is not interrupted.

**Defects.** A defect in a task stops the program. `guard` is the only boundary, for example around each request of a server:

```kl
pub record Defect { message: String, trace: Vector<String> }

pub pure foreign fn guard<T, E>(action: task fn() -> T raises E) -> Result<T, Defect> raises E
```

```kl
match guard(() => answer(request)) {
    Ok(response) => { request.reply(response) }
    Err(defect) => { request.reply(internal_error(defect)) }
}
```

`guard` starts no task. It accepts only a `task fn`, so that nobody can see afterwards what was half changed. Resources that were created inside are cleaned up after a defect. Errors pass through it.

**Common state.** `Shared<T: ThreadSafe>` holds a value that several tasks read and replace. It has two functions:

```kl
const counter = shared(0)
const id = counter.update(n => n + 1)

cache.update(old => {
    var entries = old
    entries.put(key, value)
    return entries
})

const current = cache.get()
```

- `get` returns the present value and does not wait for an `update` that is running.
- `update` calls the function once, while no other task can replace the value, and returns the new one. If the function ends early, through an error, a defect or cancellation, the old value stays.
- An `update` of a `Shared` inside of its own `update` is a defect. Two tasks that nest the updates of two objects in different order can block each other.
- `shared(value)` creates one.

### 12.9 Files

`skl.files` contains two services that the SKL supplies. `File-Models.md` has the reasons.

```kl
fn copy(from: Path, to: Path) using (files: Files) raises IoError {
    with (input = files.read(from)) {
        files.write(to, output => { for bytes in input { output.write(bytes) } })
    }
}
```

| Function of `Files` | Meaning |
|---|---|
| `read(path)` | The content as an `InputIterator` of `View<Byte>`, in pieces of at most 64 KB. A resource |
| `write(path, action)` | Replaces the whole file when the action has ended and everything is on the disk. If anything fails before, the old file stays |
| `append(path, action)` | Adds to the end. What was written before an error can remain |
| `read_text(path)`, `write_text(path, text)` | The whole content at once, in UTF-8 |
| `list(path)` | The entries of a directory, by name |
| `info(path)` | Size and whether it is a directory, or `None` |
| `create_directory(path)`, `remove(path)` | The first also creates the directories above, the second removes a file or an empty directory |

- `write` follows a symbolic link and keeps the permissions. It refuses what is no ordinary file, such as a device.
- `IoError` has the variants `NotFound`, `NotPermitted`, `StorageFull` and `Other`, each with `path` and `message`.
- `memory_files()` contains files that exist only in memory. A `test` gives them with `with (memory_files())`.
- **`Path`** is an opaque record: `"data/orders.csv".to_path()`. `/` separates the names on every system. `"a//b/"` and `"./a/b"` are the same path. `name()` and `parent()` take one apart.
- **A name from outside goes through `folder.child(name)`.** It returns `None` for an absolute path and for one that contains `..`, `\` or the character 0. It does not notice a symbolic link that leads outside.
- **Texts.** `lines(pieces)` and `texts(pieces)` turn an `InputIterator` of bytes into texts, however the bytes are cut. Bytes that are no UTF-8 raise `TextError`. A byte order mark at the start is left out.
- `Console` offers `input()` and `output()` with the same types. `system.arguments()` returns what stands behind the name of the program: `kilan run program.kl a b`.
- Both services build on `ThreadSafe`, so that tasks can use them: `parallel_map(paths, 8, path => files.read_text(path))`. Before each of their functions, a cancelled task ends.

### 12.10 CSV

`skl.csv` reads the rows of a CSV file into records. `CSV-Models.md` has the reasons.

```kl
record Customer { id: Int, name: String, city: Option<String>, limit: Decimal = 100.0 }

fn print_customers(path: Path) using (files: Files) raises IoError | TextError | CsvError {
    with (input = files.read(path)) {
        for customer in read_csv<Customer>(input, b';', name => name == "id" ? "Kunden-Nr." : name) {
            print("{customer.id}: {customer.name}")
        }
    }
}
```

- The separator is always stated. The function translates the name of a field into that of its column.
- **The header is checked before the first row.** A missing column is `MissingColumn`, unless the field has a default value. Two columns with the same name are `RepeatedColumn` if the record reads them. Other columns are ignored.
- A row has as many fields as the header, otherwise it is `WrongCount`. An empty line is skipped, unless there is only one column.
- A field in quotes can contain the separator, ends of lines and `""` for a quote. A quote at any other place, or a missing one, is `WrongQuote`. Spaces belong to the field.
- `FromCsv` states how a type is read. The SKL implements it for `String`, `Int`, `Decimal`, `Float`, `Option` and the types of `skl.time`. What it does not accept is `WrongValue`. An empty field is `None` for an `Option`.
- A `CsvError` names line and column, but not the value. After `WrongCount` and `WrongValue`, `next` goes on with the next row; after any other error there are no more rows.
- `csv_rows(pieces, separator)` returns the rows as texts, for files whose columns the program does not know.

### 12.11 Texts in backticks

HTML, SQL and other texts stand in the program as they are. A backtick switches between code and text. `Block-Models.md` has the reasons.

```text
fn food_view(foods: Vector<Food>) using (user: Principal, html: Html) raises IoError {`
    <p>Greetings {user.name}!</p>
    <ul>
    `for food in foods {`
      <li>{food.name}: {food.protein} g</li>
    `}`
    </ul>
`}
```

The text goes to a block processor, and so does every value in braces. It is a service:

```text
pub trait BlockProcessor<T, E> {
    fn text(self, text: String) raises E
    fn value(self, value: T) raises E
    default fn parse(pieces: Vector<Piece>) -> Vector<Piece> | Mistake { return pieces }
}

impl<T: ToHtml> BlockProcessor<T, IoError> for Html { ... }
```

- **A function with text needs a processor** in its `using`, in an enclosing `with` or through the type of a callback, such as `fn() using (Query)`. The innermost one receives the text, whatever its name is. Two in the same `using` are an error.
- **Only the compiler calls `text` and `value`.** `text` therefore receives only what stands in the program, never the input of a user. Each call is checked like any other: a value without `ToHtml` is an error at its place in the text.
- Between two texts, every kind of code can stand: `for`, `if`, `match`, `const`, calls.
- In a text, only `` \` `` and `\{` are escapes. An expression in braces contains no braces itself.

**Texts as values.** Where an expression is expected, a text in backticks is a `String`. It can contain values, but no code:

```text
const usage = `
    usage: kilan <command>

      check   finds mistakes
`
```

**Spaces.** Each line loses the indentation of the line in which the text starts, and one level more. A line in which only code or only the backtick stands writes nothing, not even its end. The formatter leaves texts as they are.

**`parse` runs while the program is compiled.** It receives the pieces of a block in the order of the source, before anything is known about types:

```kl
pub type Piece = Text | Hole | Code
pub record Text { text: String }
pub record Hole { function: String = "value", name: String = "" }
pub record Code

pub record Mistake { piece: Int, message: String }
```

- It returns as many pieces in the same order. It can change a text, and choose another function of the processor for a value: `<input name="{field.name}">` becomes a call of `attribute("name", field.name)`, which can leave out the whole attribute. The compiler checks these calls as well.
- A `Mistake` is a compile error at the place of its piece.
- `parse` must be pure, and the compiler stops it after a limit of steps.

## 13. Grammar

Notation: `[x]` optional, `{x}` repeated, `|` alternative. `list(x)` stands for `[ x { "," x } [ "," ] ]`. `NL` is a newline that is significant according to §2. `lname` and `uname` are names starting with a lowercase or uppercase letter.

```ebnf
file        = { import NL } { declaration NL } ;
import      = "import" lname { "." lname } "{" list(name [ "as" name ]) "}" ;
name        = lname | uname ;

declaration = [ "pub" ] ( record | union | enum | trait | function | foreign | constant )
            | "pub" "opaque" record | [ "default" ] "provide" function | impl | test ;
test        = ( "test" | "verify" ) lname block ;
foreign     = [ "pure" ] "foreign" signature ;
constant    = "const" lname [ ":" type ] "=" expr ;
record      = "record" uname [ type_params ] [ "{" list(field) "}" ] ;
field       = lname ":" type [ "=" expr ] ;
union       = "type" uname [ type_params ] "=" type ;
enum        = "enum" uname [ ":" type ] "{" list(variant) "}" ;
variant     = uname [ "(" list(expr) ")" ] ;
trait       = "trait" uname [ type_params ] [ ":" bounds ] "{" { trait_item NL } "}" ;
trait_item  = signature | [ "default" ] function | "type" uname [ ":" bounds ] ;
impl        = "impl" [ type_params ] simple_type "for" simple_type "{" { impl_item NL } "}" ;
impl_item   = function | "type" uname "=" type ;
bounds      = simple_type { "&" simple_type } ;
function    = signature block ;
signature   = "fn" lname [ type_params ] "(" list(param) ")"
              [ "->" [ "var" ] type ] [ "using" "(" list(using_param) ")" ] [ "raises" type ] ;
param       = [ "var" ] ( "self" [ ":" type ] | lname ":" type ) ;
using_param = lname ":" [ "all" ] type ;

type_params = "<" list(type_param) ">" ;
type_param  = uname [ ":" bounds ] ;
type        = simple_type { "|" simple_type } ;
simple_type = uname [ type_args ] [ "." uname ] | function_type | "(" type ")" ;
type_args   = "<" list(type_arg) ">" ;
type_arg    = "none" | type ;
function_type = [ "task" ] "fn" "(" list(type) ")" [ "->" type ] [ "using" "(" list(type) ")" ] [ "raises" type ] ;

block       = "{" [ statement { NL statement } ] "}" ;
statement   = binding | assignment | if | while | for | with | exit | text | expr ;
binding     = ( "const" | "var" ) lname [ ":" type ] "=" expr ;
assignment  = postfix ( "=" | "+=" | "-=" | "*=" | "/=" | "%=" ) expr ;
if          = "if" head block [ "else" ( if | block ) ] ;
while       = "while" head block ;
for         = "for" lname "in" head block ;
with        = "with" "(" list([ lname "=" ] expr | using_param) ")" block ;
exit        = "return" [ expr ] | "raise" expr | "break" | "continue" ;

expr        = lambda | match | choice [ catch ] ;
lambda      = ( lname | "(" list(lname) ")" ) "=>" body ;
match       = "match" head "{" arm { NL arm } "}" ;
catch       = "catch" ( lname "=>" body | "{" arm { NL arm } "}" ) ;
arm         = pattern "=>" body ;
body        = block | exit | expr ;
pattern     = literal | lname [ ":" type ]
            | uname [ "." uname ] [ "(" pattern ")" ] ;

choice      = or [ "?" or ":" or ] ;
or          = and { "||" and } ;
and         = compare { "&&" compare } ;
compare     = range [ ( "==" | "!=" | "<" | "<=" | ">" | ">=" ) range ] ;
range       = sum [ ".." sum ] ;
sum         = product { ( "+" | "-" ) product } ;
product     = unary { ( "*" | "/" | "%" ) unary } ;
unary       = { "!" | "-" } postfix ;
postfix     = primary { "." ( lname | uname ) | "[" expr "]" | call } ;
call        = [ type_args ] "(" list([ "var" ] expr) ")" [ "using" "(" list(lname "=" expr) ")" ] ;
primary     = literal | text | lname | "self" | "(" expr ")" | list_literal
            | uname [ type_args ] [ [ "." uname ] "{" list(init) "}" ] ;

init        = lname ":" value ;
list_literal = "[" list(value [ ":" value ]) "]" ;
value       = "{" list(init) "}" | expr ;
head        = expr ;
text        = "`" { character | "{" expr "}" } "`" ;
literal     = integer | decimal | float | char | byte | string | "true" | "false" ;
```

Rules the grammar does not express:

1. In a `head`, a `{` after a type name starts the block, not a record literal. Inside brackets this restriction does not apply.
2. After a function name, `<` starts type arguments if a matching `>` followed by `(` can be read as such. The same holds after the name of a type or variant, where `{` or `.` can follow as well. Otherwise `<` compares, as in `Small < Large`. This is unambiguous because comparisons cannot be chained.
3. After `=>`, a `{` always starts a block.
4. `using`, `raises` and `|` belong to the nearest function type. Parentheses change this.
5. An unused variable is written with a leading underscore, or `_` alone.
6. The left side of an assignment and an argument after `var` are places (§3.2): they start with a variable or `self`.
7. A `text` at the start of a statement goes to the block processor, everywhere else it is a `String`. Before and after such a statement, no `NL` is needed: code between two texts is the code between two statements.

## 14. First acceptance cases

| ID | Program | Expected |
|---|---|---|
| C-01 | Assign to a field of a `const` | Compile error |
| C-02 | Copy a record, change the copy | Original unchanged |
| C-03 | Omit a required field in a literal | Compile error naming the field |
| C-04 | `match` without one variant | Compile error naming the variant |
| C-05 | Function with `->` that can end without `return` | Compile error |
| C-06 | Undeclared error leaves a public function | Compile error naming call and error |
| C-07 | `map` with a callback that cannot fail | No error at the caller |
| C-08 | Callback `raises E`, function calls it without handling or naming `E` | Compile error |
| C-09 | Collect the same `InputIterator` twice | Compile error naming the first use |
| C-10 | Import a `pub` declaration from two levels further in | Compile error naming the directory where it is visible; accepted if its module has `public = true` or a name |
| C-11 | Use a name that another directory declares, without importing it | Compile error with the import to add |
| C-12 | Call a `self` function without a dot | Compile error with the correct form |
| C-13 | `reverse` on a container without `Bidirectional` | Compile error naming the missing trait |
| C-14 | Use a position after removing elements | Some element or a defect, never foreign memory |
| C-15 | Implement `Bidirectional` without `Forward` | Compile error |
| C-16 | Function changes a `var` parameter, then raises an error | Caller sees the change |
| C-17 | `items.add_all(items)` | Accepted; the argument has the old content |
| C-18 | `raise` with a value that is not an enum | Compile error |
| C-19 | `match` on a union without one member | Compile error naming the member |
| C-20 | Register a handler with an error that does not satisfy `WebError` | Compile error naming the error |
| C-21 | `var` at module level | Compile error |
| C-22 | Call without a value for `using`, outside of `main` and tests | Compile error naming the type, even if a `provide` function exists, unless it depends on a value introduced there |
| C-23 | Two matching values for `using`, none with the name of the parameter | Compile error naming both |
| C-24 | Call or import a `provide` function | Compile error |
| C-25 | Circular `provide` functions | Compile error showing the circle |
| C-26 | Replace a repository with `with` in a test | Services built by `provide` receive the replacement |
| C-27 | Variants of an enum predefine different numbers of fields | Compile error naming the variant |
| C-28 | Two variants with equal predefined values | Accepted; not equal, distinguished by `match` |
| C-29 | Pass an enum over `Int` where an `Int` is expected | Compile error suggesting `.value` |
| C-30 | Create a value without a free field that has no default | Compile error naming the field |
| C-31 | `Option<Option<Int>>`: compare `Some(None)` and `None` | Different values |
| C-32 | Two files of a directory declare the same `pub` name | Compile error naming the other file |
| C-33 | Use a type visible only in the file as a field of a `pub` record | Compile error naming both reaches |
| C-34 | A package imports from the application around it | Compile error naming the package |
| C-35 | Import a module of a package that is not exported | Compile error naming the package |
| C-36 | Declare a record `Vector` | Accepted; `[1, 2]` still creates the `Vector` of the SKL |
| C-37 | Create an opaque record, read its field or take it apart in another module | Compile error naming the module that can |
| C-38 | Field of an opaque record with a type that is less visible | Accepted |
| C-39 | Foreign function without an implementation beside it, outside of the SKL | Compile error naming the missing file |
| C-40 | Read an element of a `Buffer` beyond its length | Defect, never an uninitialised value |
| C-41 | Two calls in one request need `PolicyRepo`, which depends on the user | The same instance; another request gets another one |
| C-42 | A transaction is the first to need the `PolicyRepo` of the request | Built in the scope of the request, not of the transaction |
| C-43 | `with (user = admin)` in a function that received a `PolicyRepo` | Calls in the block receive a new repository for `admin` |
| C-44 | `with (writer: TransactionalWriter)` without a transaction | Compile error naming the missing `DbTx` |
| C-45 | Change a field through a `const` of type `Ref` | Accepted; visible through every other `Ref` to the object |
| C-46 | Compare two `Ref` to different objects with equal content | Not equal; their snapshots are |
| C-47 | Change a copy that is never read | Compile error naming the original |
| C-48 | `-> var T` without `var self`, or with a result that is not part of `self` | Compile error |
| C-49 | Return an iterator over a file from the block of the file | Compile error naming the resource |
| C-50 | Block with two resources ends with an error | Both cleaned up once, the later one first |
| C-51 | Read an object through a second `Ref` while `var self` changes it | Compile error or defect, never a half-changed object |
| C-52 | Implement `Value`, or `Equatable` for a record that is not opaque | Compile error |
| C-53 | `Ref` in a constant outside of functions or in the default value of a field | Compile error |
| C-54 | `swap(var a, var a)` or `swap(var items[i], var items[j])` | Compile error; `swap(var a.first, var a.last)` is accepted |
| C-55 | `reverse(items)` without `var`, or `find(var items, x)` with it | Compile error with the correct form |
| C-56 | Function with `self` for a type of another module | Compile error naming that module |
| C-57 | `all Route` with two `provide` functions and one `default provide` for `Route` | The two ordinary ones, always in the same order |
| C-58 | `all Route` without any `provide` for `Route` | Empty |
| C-59 | `default provide` for `Router` in a library, `provide` in the application, both named like the parameter or not | The one of the application |
| C-60 | Two `default provide` for `Router`, none without `default` | Compile error naming both |
| C-61 | The same with `provide fn router() -> Router using (trie_router: Router)` | `trie_router` everywhere |
| C-62 | `provide fn logging_router() -> Router using (router: Router)` and one `default provide` for `Router` | It receives the default; everyone else receives `logging_router` |
| C-63 | An element of `all Route` needs the `Request`, the router is needed in `main` | Compile error naming the function that provides the element |
| C-64 | `with (FakeRoute)` around a call that needs `all Route` | Contains only the `FakeRoute` |
| C-65 | `impl` that defines a function with a body in the trait | Accepted with `default`, otherwise a compile error |
| C-66 | Trait as the type of a parameter or a field | Compile error showing the type parameter |
| C-67 | `maximum` with two values of type <code>Int &#124; String</code> | Compile error naming `Comparable` |
| C-68 | `Option<Circle>` where `Option<Shape>` is expected, and the same with `Vector` | Accepted; compile error with `Vector` |
| C-69 | `catch` with an arm for one of two variants, in a function without `raises` | Compile error naming the other variant |
| C-70 | `catch` after an expression that cannot fail | Compile error |
| C-71 | `["a": 1, "a": 2]` | Compile error naming the key |
| C-72 | `'a' == b'a'`, `'a' + 1` or `'ab'` | Compile error |
| C-73 | `text[0]` or `for char in text` | Compile error naming `chars` and `bytes` |
| C-74 | `b'ä'`, or a letter with a separate accent as a `Char` | Compile error |
| C-75 | `"{user}"` with an opaque `Password` without `ToText` in a field | Shows the name `Password`, not its content |
| C-76 | `test` that reaches a foreign function without `pure`, also through a `provide` function | Compile error showing the way; accepted in `verify` or with a replacement |
| C-77 | `assert(a == b)` that does not hold | The message shows both values |
| C-78 | Defect in a test with an open resource | The resource is cleaned up, the next test runs |
| C-79 | Change a function that only one of two green tests reaches | Only this test runs |
| C-80 | Change only a comment, or go back to an earlier state | No `test` runs |
| C-81 | `items[next()] += 1` | `next` runs once |
| C-82 | `count++` | Compile error suggesting `+= 1` |
| C-83 | `pure` before a function with a body | Compile error |
| C-84 | Opaque record with its own `==`, but without `Hashable`, as a key | Compile error naming `Hashable` |
| C-85 | Remove a key and add it again | It stands at the end |
| C-86 | Record with a function inside of an `Option`, compared with `==` | Compile error |
| C-87 | `sort_by` with a key that raises an error for one item | The items are unchanged |
| C-88 | `find_if(customers, c => c.age > 30)` without a type for `c` | Accepted; the bound of the first parameter determines it |
| C-89 | Lambda that captures a `Ref`, passed as a `task fn` | Compile error naming the variable |
| C-90 | Function type without `task` where a `task fn` is expected, and the reverse | Compile error; the reverse is accepted |
| C-91 | `impl` of a trait that builds on `ThreadSafe`, for a record with a `Ref` | Compile error naming the field |
| C-92 | `impl ThreadSafe` in a module without an implementation in another language, or for a record that is neither a resource nor opaque | Compile error |
| C-93 | `parallel_map` where the third item fails first and the second one later | The error of the second item |
| C-94 | `parallel_map` with `capture` in the task and one failure | All results, one of them an `Err` |
| C-95 | Defect inside of `guard` with an open resource | The resource is cleaned up, the result is an `Err` |
| C-96 | Error in the function of `update` | The old value stays |
| C-97 | `cleanup` with a call that can fail, without `catch` | Compile error naming the error |
| C-98 | Compare two sorted maps with the same entries, added in different order | Equal |
| C-99 | `guard(() => open_file(path))` | Compile error: the file is closed at the end |
| C-100 | `10.0 / 3.0 * 3.0` | 34 nines, not 10 |
| C-101 | `"{1.10}"` and `"{1.1}"` | The same text, `1.1` |
| C-102 | `1.5 + 1.5e0`, or `1.5 == 1.5e0` | Compile error |
| C-103 | `1e308 * 10e0`, or `0e0 / 0e0` | Defect |
| C-104 | `2.5.round(0, rule)` and `-2.5` with the same rule | The same digits for each of the four rules |
| C-105 | `",a,".split(",")` and `"a\r\nb\n".lines()` | Three parts, two of them empty; two lines |
| C-106 | `text.split("")` | Defect |
| C-107 | `date(2026, 2, 30)`, `parse_time("23:59:60")` or `parse_instant("2026-12-31T10:00:00")` | `None` |
| C-108 | One month after 31 January 2026 | 28 February 2026 |
| C-109 | One day after 31 December 9999 | Defect |
| C-110 | `parse_date_time("2026-12-31 10:00:00")` | Accepted; its text has a `T` |
| C-111 | `both` where one side fails while the other never ends | The other is cancelled, its resources are cleaned up |
| C-112 | `provide` function that can fail, used only inside of a `task fn` | Its error belongs to the place where the `task fn` is created |
| C-113 | `parallel_each` over an endless iterator, one task fails | Ends; at most `limit` items more were read |
| C-114 | `test` with several tasks that change a `Shared` | The same result in every run |
| C-115 | `update` inside of an `update` of the same `Shared`, or a `limit` of 0 | Defect |
| C-116 | `within` around an action that waits longer than the limit | `None`; the resources of the action are cleaned up |
| C-117 | `within` in a `test` with a `Clock` that only counts | Decided by this clock, without waiting |
| C-118 | `within` inside of a `within` with a shorter limit | The outer one cancels both |
| C-119 | `with (input = files.read(path)) { return lines(input) }` | Compile error naming the resource |
| C-120 | The action of `files.write` raises an error | The old file is unchanged, nothing is left beside it |
| C-121 | The disk is full when `files.write` or `files.append` ends | `StorageFull` at the call |
| C-122 | `uploads.child("../a")` or `uploads.child("/etc/passwd")` | `None` |
| C-123 | A `test` calls a function with `using (files: Files)` | Compile error showing the way; accepted with `memory_files()` |
| C-124 | `{` of a function or statement on the next line | Accepted; the same program |
| C-125 | Call with the first of several type arguments | Accepted if the others can be inferred, otherwise a compile error naming the one that is missing |
| C-126 | Call with more type arguments than the function has type parameters | Compile error |
| C-127 | `read_csv` with a separator that the file does not use | `MissingColumn` in line 1 |
| C-128 | An empty field for an `Option<Int>`, and for an `Int` | `None`; `WrongValue` naming line and column |
| C-129 | A row whose closing quote is missing | `WrongQuote`, no further rows |
| C-130 | `a < b` for a record with `impl Comparable`, and for `T: Comparable` | The result of `compare` |
| C-131 | `a < b` for a type without `Comparable` | Compile error naming the trait |
| C-132 | Two customers that are `Equal` in the order but differ in their number | `a <= b` and `b <= a`, but not `a == b` |
| C-133 | Import two records with the same name, one of them with `as` | Accepted; both can be created and matched |
| C-134 | `as` for a name that is free in the file | Compile error |
| C-135 | Union of two types with the same name, given to a function with `UnionInfo` | Compile error naming both reasons |
| C-150 | Import from a package that stands only in `[dependencies]` of another one | Compile error naming the missing entry |
| C-151 | Take a named module to another place in the project | No `import` changes |
| C-152 | `project.toml` below another project | Neither finds the modules of the other |
| C-153 | Two named modules with the same name, or a circle in `[dependencies]` | Compile error naming both, or the circle |
| C-154 | Package that depends on a named module without `package.toml` | Compile error |
| C-155 | `public = true` together with a `name`, or `[uses]` in `package.toml` | Compile error |
| C-156 | `provide` function of a package in the project that nobody names | Does not count |
| C-157 | Two packages ask for 1.1.0 and 1.4.0 of a third one | 1.4.0 |
| C-158 | Two packages ask for 1.0.0 and 2.0.0 of a third one | Compile error naming both; accepted with an entry in `[overrides]` |
| C-159 | Package that is missing in the lock file, or with another checksum | Error; the first one names the command that adds it |
| C-160 | Package from outside that requires `Files` without an entry in `[uses]` | Compile error showing the way |
| C-161 | Entry in `[uses]`, `[replaces]` or `[overrides]` without an effect | Compile error |
| C-162 | Package from outside that provides a `System` | Compile error without an entry in `[replaces]` |
| C-163 | Import from `[test-dependencies]` in a function that `main` reaches | Compile error |
| C-164 | `Net.java` with `open(String, int)` for `open(host: String, port: Int)` | Compile error naming the expected method |
| C-165 | `Net.java` throws a checked exception that `raises` does not name | Compile error naming the exception |
| C-166 | Foreign function with a record or a type parameter, outside of the SKL | Compile error |
| C-167 | Foreign function that returns `null` without an `Option` | Defect |
| C-168 | `value.describe()`, where the type and one of its traits have `describe` | Compile error naming both |
| C-169 | Change a buffer after taking a `View` of it | The view keeps the old content |
| C-170 | `"abc".bytes().slice(0, 2)[2]`, or a part beyond the length | Defect, although the buffer has an element there |
| C-171 | Text in backticks as a statement, without a processor | Compile error |
| C-172 | Two block processors in the same `using` | Compile error |
| C-173 | Text in a callback `fn() using (Query)` inside of a function with `Html` | Goes to `Query` |
| C-174 | Call `html.text(comment)` | Compile error |
| C-175 | Value in braces whose type the processor does not accept | Compile error at its place in the text |
| C-176 | Text in backticks as an argument where a `String` is expected | Accepted |
| C-177 | `parse` returns a `Mistake`, or more pieces than it has received | Compile error |
| C-178 | `required="{field.is_required}"` with `false` in a block for `Html` | The attribute is left out |
| C-179 | `"ab".bytes() == "abc".bytes().slice(0, 2)` | `true`, with the same hash code |
| C-180 | Two directories of an application import from each other | Accepted |

## 15. Open points

1. Foreign functions that wait when their task is cancelled, and libraries for C that belong to the system (§11.6)
2. How the code of a package reads the files that it brings along (`Package-Models.md` §14)
3. Graphemes, what a reader sees as one character (§3.3)
