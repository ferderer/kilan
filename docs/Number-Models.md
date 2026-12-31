# Models of Numbers

**Working paper · 2026-12-31 · the variants marked in bold are decided and work in the prototype; `Kilan-Core.md` §3.4 has the rules**

Questions: which types for numbers with a point does Kilan need, what does `10.0 / 3.0` yield, when and how does a `Decimal` round, and which functions does the library need?

✔ marks what was tried with a real implementation (Java 21, .NET 8, Python 3.13, Ruby 3.3, Node 22, Go 1.27, Rust 1.100, PHP 8.3, PostgreSQL 16, GCC 13). The rest comes from the sources at the end. The programs behind the measurements are in `docs/measurements`.

## 1. Where it started

The first prototype had only `Decimal`. Addition, subtraction and multiplication were exact, without a limit; division rounded to 34 digits. This was never decided and had three consequences ✔:

1. **Numbers grow.** Multiplying 1.01 with itself ten times in a row, as in `x = x * x`, gave a number with 2,053 digits.
2. **Equal values behave differently.** `1.10 == 1.1` held, but `"{1.10}"` and `"{1.1}"` were different texts. In a `Set`, the one that was added first decided what was shown.
3. **A `Decimal` could look like an `Int`.** `6.0 / 2.0` was shown as `3`.

## 2. The languages

| | Digits | `10 / 3` | `10 / 3 * 3` | `1.10 == 1.1` | Shows `1.10` as |
|---|---|---|---|---|---|
| Java `BigDecimal` ✔ | no limit | exception, unless digits and rounding are given | – | `equals` false, `compareTo` 0 | `1.10` |
| C# `decimal` ✔ | 28 to 29, 28 places | 28 places | `10.000000000000000000000000000` | true | `1.10` |
| Python `Decimal` ✔ | 28, can be changed for each thread | 28 digits | 28 nines | true | `1.10` |
| Ruby `BigDecimal` ✔ | no limit | 37 digits here, depends on the operands | 37 nines | true | `1.1` |
| PostgreSQL `numeric` ✔ | no limit in practice | 16 places | 16 nines and a `0` | true | `1.10` |
| JavaScript, proposal | 34 (Decimal128) | 34 digits | 34 nines | true | `1.1` |
| IEEE 754 Decimal128 | 34 | 34 digits | 34 nines | true | `1.10` |

No type of decimal numbers gets `10 / 3 * 3 == 10` right by design. C# returns 10 only because its last digit happens to round that way; its documentation shows `1 / 3 * 3` as 0.9999999999999999999999999999.

## 3. What goes wrong

### 3.1 No limit

A loan with a monthly factor of `1.00291667`, each month `rest * factor - rate` ✔ (Java 21, `BigDecimal`):

| | Digits at the end | Time per month |
|---|---|---|
| 360 months, exact | 2,887 | 8.2 µs |
| 3,600 months, exact | 28,812 | 150 µs |
| 3,600 months, 34 digits | 34 | 0.4 µs |

The relative error of the last line is 4·10⁻³³. Exact arithmetic costs memory and time for digits that nobody can use, and division needs a limit in any case.

### 3.2 A limit in places instead of digits

C# has 28 places after the point. `1e-20m * 1e-20m` is 0 without a message ✔. With 34 significant digits, the result is exact.

### 3.3 Trailing zeros

A number that remembers its zeros has two meanings: a value, and how somebody once wrote it. Java lets them decide about equality: a `HashSet` contains `1.10` and `1.1`, a `TreeSet` only one of them ✔. Python and C# compare the value, but two equal numbers then give different texts. The authors of the JavaScript proposal looked for programs that need the zeros and found that the number of places is needed only for output. They dropped them.

### 3.4 Rounding with a rule that nobody sees

| 2.5 and −2.5, rounded to a whole number | Result ✔ |
|---|---|
| Python, C# | 2 and −2 |
| Ruby, PHP, Rust, PostgreSQL `numeric` | 3 and −3 |
| JavaScript, Java `Math.round` | 3 and −2 |

All call it `round`. The rule is often prescribed: amounts converted into euros are rounded up when they are exactly half-way (Regulation 1103/97, article 5). A program that relies on the default is right in one language and wrong in the next.

### 3.5 Whole numbers

| | Overflow | `-7 / 2`, `-7 % 2` | `1 << 64` | `1 << -1` |
|---|---|---|---|---|
| Java ✔ | wraps | −3, −1 | 1 | −9223372036854775808 |
| C# ✔ | wraps | −3, −1 | 1 | −9223372036854775808 |
| Go ✔ | wraps | −3, −1 | 0 | panic |
| Rust ✔ | panic when debugging | −3, −1 | panic when debugging | does not compile |
| Python ✔ | none | −4, 1 | 2⁶⁴ | exception |
| JavaScript ✔ | loses digits | −3.5, −1 | 1, because it uses 32 bits | −2147483648 |
| PostgreSQL ✔ | error | −3, −1 | 1 | not tried |

Operators for bits also inherit the precedence of C: `1 & 3 == 3` is `1 & (3 == 3)` in JavaScript ✔.

## 4. What it costs

One million amounts with two places, time per operation ✔:

| | Java 21 | GCC 13 |
|---|---|---|
| Sum, cents in a 64-bit integer | 0.5 ns | – |
| Sum, `double` | 0.6 ns | 1.1 ns |
| Sum, decimal, exact | 8 ns | – |
| Sum, decimal, 34 digits | 32 ns | 20 ns |
| Sum, 34 digits, zeros removed after each step | 44 ns | – |
| Dot product, `double` | 1.0 ns | – |
| Dot product, 34 digits | 37 ns | 48 ns |
| Division, 34 digits | 536 ns | 88 ns with an addition |

- For amounts this is enough: a million of them take 0.04 s.
- Zeros need not be removed after each step, only when a number is shown or hashed.
- A Decimal128 takes 16 bytes. `BigDecimal` of the JVM does not know the limits of the exponent, and rounding first to 34 digits and then to the smallest exponent can give another result than rounding once. The interpreter therefore rounds once. In 400,000 random calculations, 6,174 of them near the smallest number, it agrees with the Decimal128 of Python ⚙. For QBE and WASM there are libraries in C.

## 5. Decimal, binary or both

### 5.1 The languages

| | Languages | `1.5` is | The other type |
|---|---|---|---|
| Binary, decimal in a library | Java, Go, Rust, Python, Ruby, JavaScript, Swift | binary | a type without a literal |
| Both built in, binary first | C# | binary | `1.5m` |
| Both built in, decimal first | Groovy | decimal | `1.5d` |
| | XPath, XQuery | decimal | `1.5e0` |
| Fractions and binary | Raku | fraction | `1.5e0` |
| Only decimal | none of these | | |

Groovy chose it because `1.1 + 0.1 == 1.2` should hold. In the discussion about SPARQL, which took over the rule of XPath, somebody objected that nobody wants to write `3.4e0` often.

### 5.2 What goes wrong with binary numbers ✔

- `0.1 + 0.2` is `0.30000000000000004`.
- 19 % tax for every amount from 0.01 to 10,000.00, calculated with `double` and rounded half up: 302 of 1,000,000 results are wrong by a cent.
- "Not a number" is not equal to itself. Python and JavaScript leave `[3, NaN, 1, 2]` unsorted without a message. Rust therefore does not sort `f64` with `sort` and does not allow it as a key; both are compile errors.
- Two equal values, `0.0` and `-0.0`, can be distinguished.
- `Math.sin` and `StrictMath.sin` of Java differ for 34,000 of 1,000,000 numbers. Only `+`, `-`, `*`, `/` and the square root are defined to the last bit.

### 5.3 What goes wrong with only decimal numbers ✔

Finding the most similar of 10,000 vectors with 1,536 entries, a usual size for embeddings:

| | Time |
|---|---|
| Java, `double` | 23 ms |
| Java, 34 digits, 500 vectors measured and multiplied by 20 | about 2,000 ms |
| One square root, `double` | 1.2 ns |
| One square root, 34 digits | 3,900 ns |

- The factor is about 85, and one entry takes 16 bytes instead of 8.
- The digits are of no use. A measured value, an angle or a weight is not exact in any base.
- Statistics, geometry, sound, images and machine learning would need foreign functions. This contradicts a general-purpose language, and one for software with AI in particular.

### 5.4 Variants

| | Variant | For | Against |
|---|---|---|---|
| A | Only `Decimal` | One type, nothing to choose | §5.3 |
| **B** | **Both, `1.5` is a `Decimal`, `1.5e0` a `Float`** | The harmless type is the default; no silent errors with money | A second type; long literals in numerical code |
| C | Both, `1.5` is a `Float`, as in C# | Familiar | Whoever forgets the suffix gets the errors of §5.2 |
| D | Only `Float`, decimal in a library | Small language | Amounts without operators, because Kilan does not let types define any |

**Decided: B.** A suffix, `1.5f`, would be shorter, but in Java and C# it means 32 bits.

Reasons for the rules:

1. It has 64 bits as in IEEE 754, and each operation rounds as defined there. The compiler neither reorders nor joins operations, so all backends agree. The price in C: 19 ms instead of 11 ms for the search, whose results differ in the 14th digit ✔.
2. **It is always a finite number.** An operation that would yield infinity or "not a number" is a defect, as division by zero is for `Int`. Then `==`, sorting and keys work without exceptions. The check costs 24 % in Java (23 to 29 ms) and 53 % in C (18 to 28 ms) ✔. `-0.0` is shown as `0.0`.
3. Nothing changes its type by itself. `price.to_float()` and `weight.to_decimal()` have names. The first returns an `Option`, because a `Decimal` can be larger than any `Float`: JSON from outside may contain `1e400`.
4. Functions such as the sine need one implementation for all backends. The square root comes first, the others with a program that needs them.

## 6. Variants for `Decimal`

| | A: exact, division with digits | **B: 34 digits** | C: fixed number of places |
|---|---|---|---|
| Example | Java | IEEE 754, JavaScript | SQL columns |
| `a / b` | needs two more arguments, so no operator | yes | yes |
| Size | grows | 16 bytes | 8 or 16 bytes |
| Sum of amounts | exact | exact up to 10³² with cents | exact |
| Rates, factors | exact, but long | 34 digits | too few places, or a type for each number of places |
| Same result everywhere | yes | yes | yes |

**Decided: B, without the zeros and without the special values of the standard.** C would need numbers as type arguments, which Kilan does not have.

## 7. Reasons for the functions

- **`round` always states its rule,** because of §3.4. The four rules look at the amount without its sign, so that a refund mirrors its invoice.
- **`with_places` never rounds.** A text that hides digits would look like the value. The price of dropping the zeros is that whoever shows an amount must call it: `"{19.90}"` is `19.9`.
- **`to_int` returns `None` if there are digits after the point.** `round` says how they disappear.
- **Rounding happens only when calculating, never when reading.** A literal or a text with more than 34 digits is an error or `None`.
- **Left out until a program needs them:** `clamp`, which is `max(low, min(x, high))`, powers, sine and logarithm, `%` for `Decimal` and `Float`, and reading a `Float` from a text, which is `text.to_decimal()` and then `to_float()`. Commas and separators of thousands depend on the language of the reader.
- **Bits, too.** The first programs that need them are hashes such as SHA-256, or a random number generator. Then, as functions instead of operators because of §3.5: `bit_and`, `bit_or`, `bit_xor`, `shift_left`, `shift_right`. A shift by less than 0 or more than 63 would be a defect.

## Sources

- [System.Decimal, .NET documentation](https://learn.microsoft.com/en-us/dotnet/fundamentals/runtime-libraries/system-decimal)
- [Decimal proposal for JavaScript, draft](https://tc39.es/proposal-decimal) and [slides on trailing zeros, October 2024](https://notes.igalia.com/p/tc39-decimal-october-2024)
- [Python, module `decimal`](https://docs.python.org/3.11/library/decimal.html)
- [PostgreSQL, mathematical functions](https://www.postgresql.org/docs/17/functions-math.html)
- [Groovy, model for numbers](https://apache.googlesource.com/groovy/+/refs/tags/GROOVY_1_0_BETA_4/groovy/groovy-core/xdocs/math.wiki)
- [XQuery, literals](https://www.oreilly.com/library/view/xquery/0596006349/ch03s04.html) and [discussion about SPARQL, 2005](https://lists.w3.org/Archives/Public/public-rdf-dawg/2005OctDec/0194.html)
- [Raku, numbers](https://docs.raku.org/language/numerics)
- [Regulation (EC) No 1103/97, summary](https://eur-lex.europa.eu/EN/legal-content/summary/legal-certainty-conversion-rates-and-rounding-rules.html)
