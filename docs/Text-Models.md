# Models of Text, Characters and Bytes

**Working paper · 2026-12-30 · variant D is decided and works in the prototype; `Kilan-Core.md` §3.3 has the rules · §8 has the reasons for the functions, decided on 2026-12-31**

Question: does Kilan need types for a character and for a byte, and what are they? The author prefers two separate types, `Char` for a Unicode code point and `Byte`. An earlier proposal, a character as a short `String`, is one of the variants here.

✔ marks what was tried with a real compiler (Rust 1.100, Go 1.27, Java 21, .NET 8, GHC 9.4, OCaml 4.14, Zig 0.17, C++, Python 3.13, Ruby 3.3, Node 22). The rest comes from the sources at the end.

## 1. What "character" can mean

The text `aä😀🇩🇪é`, with the last letter written as `e` plus an accent, has a different length on every level ✔:

| Level | Count | Counted by default in |
|---|---|---|
| Byte of UTF-8 | 18 | Rust, Go, Zig, C++, OCaml |
| 16-bit unit of UTF-16 | 10 | Java, C#, JavaScript |
| Code point | 7 | Python, Ruby, Haskell |
| Grapheme, what a reader sees as one character | 5 | Swift, Raku, Gleam |

No level is right for everything. Bytes suit storage and protocols, code points suit parsers and formats, graphemes suit cursors and shortening a text on a screen.

A **scalar value** is a code point without the surrogates U+D800 to U+DFFF. Those exist only as halves in UTF-16 and cannot be written in UTF-8.

## 2. The languages

| Language | Type of a character | Type of a byte | Literals | `text[i]` |
|---|---|---|---|---|
| C, C++ | `char`, one byte | the same `char` | `'a'` | byte |
| Java | `char`, 16 bits; code points are `int` | `byte`, signed | `'a'` | 16-bit unit |
| C# | `char`, 16 bits; `Rune` for scalar values | `byte` | `'a'`, `"..."u8` | 16-bit unit |
| JavaScript | none, a short string | number | none | 16-bit unit as a string |
| Python, Ruby | none, a short string | number | none | code point as a string |
| Go | `rune`, another name for `int32` | `byte`, another name for `uint8` | `'ä'` | byte |
| Zig | none, a number | `u8` | `'ä'` is a number | byte |
| Rust | `char`, a scalar value | `u8` | `'ä'` and `b'a'` | not allowed |
| Swift | `Character`, a grapheme; `Unicode.Scalar` | `UInt8` | only with a type: `let c: Character = "a"` | only with a `String.Index` |
| Haskell | `Char`, a code point, surrogates included | `Word8` | `'ä'` | code point, linear |
| OCaml | `char` is a byte; `Uchar` for scalar values | the same `char` | `'a'` | byte |
| Julia | `Char`, 32 bits | `UInt8` | `'ä'` | code point at a byte index, error in between |
| D | `char`, `wchar`, `dchar` for the three encodings | `ubyte` | `'a'` | unit |
| Elixir, Gleam | none, a code point is a number (Elixir) or a type without literal (Gleam) | number | `?a` in Elixir | not allowed |

## 3. What goes wrong

### 3.1 Characters and bytes that can be compared

The first byte of `ä` in UTF-8 is 195, the code point of `ä` is 228, and 195 is the code point of `Ã`. A program that compares the byte with a character:

| Comparison | Go ✔ | Zig ✔ | C# ✔ | Java ✔ | Python, Ruby ✔ | Rust ✔ |
|---|---|---|---|---|---|---|
| with `'ä'` | false | false | false | false | false | compile error |
| with `'Ã'` | **true** | **true** | **true** | false, bytes are signed | false | compile error |

It works in every test with ASCII and fails silently with the first umlaut. The cause is not the missing type but the conversion: `'ä'` turns into the number 228 wherever a number is expected. In Go and Zig, even `byte b = 'ä'` compiles ✔.

Rust avoids this with two types that do not mix and two literals. `b'ä'` is an error, because `ä` is not one byte ✔.

### 3.2 A character type that became too small

Java and C# chose 16 bits when Unicode had fewer than 65,536 characters. Today, `"😀".charAt(0)` is half of a character ✔. Java later examined seven ways out and used `int` for code points, so the compiler cannot distinguish them from other numbers. C# added a second type, `Rune`. Neither could repair `char`.

A scalar value cannot suffer this fate: Unicode has fixed its upper limit at U+10FFFF.

### 3.3 Graphemes as the basic unit

Swift is closest to what a reader sees. The price: `Character` has no fixed size, its limits can change with the version of Unicode, and access needs a large table. Parsers in Swift usually work on `utf8` instead, and then lack a literal: `UInt8(ascii: "{")`. A proposal for single quotes (SE-0243) was rejected in 2019 because it also turned them into integers. The core team supported the literals themselves.

### 3.4 Decoding without being asked

In D, algorithms see a `string` as a range of code points, although it is an array of bytes. Its own designers later listed this as a mistake that could no longer be removed: it costs time where bytes are enough, and is still wrong where graphemes are meant. Rust and Swift have named views instead: `chars()`, `bytes()`, `utf8`.

### 3.5 Index as a number

`text[1]` is a byte, half of a character, or a code point, depending on the language. In Rust ✔ and Julia, an index in the middle of a character stops the program. In Go, `s[0:2]` cuts `ä` in half without a message ✔. Swift has a type of its own for positions, which prevents most of this and is often criticised as laborious.

### 3.6 Characters as numbers

`'a' + 1` is 98 in Java, C# and Go, not `b` ✔. Rust and Haskell do not allow it; they have functions for it.

## 4. Cost

Counting brackets, digits and quotes in 30 MB of JSON with umlauts, best of several runs ✔:

| Access | Rust | Java |
|---|---|---|
| Bytes | 31 ms | 35 ms |
| Code point at a position, then the next position | 38 ms | 45 ms |
| Short string, a view into the text | 54 ms | – |
| Short string, a new object each time | 409 ms | 361 ms |

- A code point costs about a quarter more than a byte. A parser does not need to work on bytes to be fast.
- A short string is about eight to ten times slower than a code point, unless the compiler avoids the object. This speaks against the earlier proposal.

## 5. Variants for Kilan

| | Variant | For | Against |
|---|---|---|---|
| A | Short strings, as in Python | Nothing new to learn | Slow without optimisation; the type does not say that it is one character |
| B | One number type, as in Go and Zig | Small | The error of §3.1 |
| C | `Char` is a grapheme, as in Swift | Matches what readers see | No fixed size, depends on the Unicode version |
| **D** | **`Char` is a scalar value, `Byte` is separate, as in Rust** | Errors of §3.1, 3.2 and 3.6 cannot occur; fast | Two more types and literals |

**Recommendation: D.** It is the preference of the author, and the tests support it.

## 6. How D looks in Kilan

Decided by the author on 2026-12-30: the two types, their names, both literals, and that a `String` offers its content only through views. The names below are those of the proposal; `Kilan-Core.md` §3.3 has the final ones: `text.bytes()` instead of `to_utf8(text)`, `number.to_char()` instead of `char_of(number)`.

```kl
const brace = '{'                       // Char
const line_end = b'\n'                  // Byte, only ASCII
const marker = b'\xFF'                  // any other byte

match reader.peek() {                   // Option<Char>
    Some('{') => { return reader.read_object() }
    Some('"') => { return reader.read_string() }
    Some(_) => { return reader.read_number() }
    None => { raise UnexpectedEnd }
}
```

1. **`Char` is a scalar value.** The literal contains exactly one, so `'é'` with a separate accent is a compile error, as in Rust ✔.
2. **`Byte` is a number from 0 to 255 that stands for data.** Both types are built in, because they have literals (Core §3).
3. **No type turns into another by itself.** `'a' == b'a'`, `'a' == "a"` and `'a' + 1` are compile errors. Conversions have names: `letter.code()` is an `Int`, `char_of(228)` an `Option<Char>`, `byte.to_int()`, `number.to_byte()` an `Option<Byte>`.
4. **Both can be ordered:** `letter >= '0' && letter <= '9'`.
5. **A `String` has no index, no length and no iteration of its own.** The program names the level: `text.chars()`, later `text.graphemes()` in a library, and `to_utf8(text)` for a `Buffer<Byte>`.
6. **`text.chars()` offers positions (Core §8.2).** `chars[position]` is a `Char`. A position is opaque, so nobody can compute one in the middle of a character, and the JVM can keep its own strings.
7. **`==` compares code points.** `é` as one or as two code points are different texts, as in most languages. Swift treats them as equal.

## 7. Open question

A view for graphemes. The elements would be `String`, because a grapheme has no fixed size. "Glyph" would be the wrong name: it is a shape in a font, and one glyph can show several characters.

## 8. Functions for texts

Decided by the author on 2026-12-31. ✔ here: Rust 1.99, Python 3.13, Node 24, Java 25 (Java 21 for the tables of Unicode), .NET 10. The functions were tried as part of the library, and all existing tests passed with them.

### 8.1 Where the languages differ

| Question | Results ✔ |
|---|---|
| `",a,,b,".split(",")` | Five parts everywhere, but four in Java, which drops empty ones at the end |
| `"abc".split("")` | Error in Python; the whole text in C#; characters in JavaScript, which cuts `😀` in half, and in Java; the same with an empty text at both ends in Rust |
| Lines of `"a\rb"` | One in Rust; two in Python and Java. Python also ends a line at U+000B, U+0085 and U+2028 |
| What `trim` removes | The 25 characters of the Unicode property White_Space in Rust and C#. Python adds four control characters, JavaScript U+FEFF but not U+0085. Java has two functions, and neither removes U+00A0 |
| `ß` in upper case | `SS` in Rust, Python, JavaScript and Java; unchanged in C# |
| `i` in upper case | `İ` in Java and C# if the language is Turkish |

### 8.2 What a function accepts

| | Variant | For | Against |
|---|---|---|---|
| **A** | **Only a `String`** | One signature. A condition is already possible: `text.chars().iterator().any(c => c.is_space())` | No splitting at a condition |
| B | A second function for conditions, such as `split_if` | Simple | Doubles the list |
| C | A trait that `String`, `Char` and functions implement, as `Pattern` in Rust. Kilan can express it ✔ | One name for everything | One more trait, which every reader of the signature must know |

**Decision: A.** No program so far splits at a condition. C can be added later without breaking a call.

### 8.3 The functions

| Function | Rule |
|---|---|
| `contains(text)`, `starts_with(text)`, `ends_with(text)` | The empty text is part of every text |
| `split(separator)` | An iterator, so that nothing is stored. Empty parts stay, and there is always at least one. An empty separator is a defect |
| `lines()` | An iterator. A line ends with `\n` or `\r\n`. An end of line at the end starts no further line, and an empty text has none |
| `replace(old, new)` | All places, from left to right. An empty `old` is a defect |
| `trim()` | Both ends, White_Space |
| `char.is_space()` | White_Space. The 25 characters stand in the library |
| `option.map(f)` | `None` stays `None` |

All are written in Kilan without a new foreign function. The name `replace` does not collide with the one for a `Ref` ✔.

**Left out:**

- **A function that returns the value of an `Option` or raises an error.** It works ✔, but its argument is calculated even if there is a value. All five places in the library where `None` raises an error calculate it, four of them by going through the text for line and column. `match` does this only when needed.
- `trim_start`, `trim_end`, `index_of`, `repeat`, `pad`: no program needs them yet.

### 8.4 Upper and lower case

- **Rule:** the default mapping of Unicode in full: `"straße"` becomes `"STRASSE"`. It never reads a setting of the system, as Java does: on a Turkish computer, `"title".toUpperCase()` is `TİTLE` there. The result can be longer, so it is a function of `String`, not of `Char`.
- **Price:** the result is wrong for some languages. `istanbul` should be `İSTANBUL` in Turkish; Azerbaijani, Lithuanian and Greek have exceptions, too. A conversion for a language takes it as an argument and belongs into a package for localisation, with sorting and formats of numbers.
- **Problem:** the tables depend on the version of Unicode. For 110 characters, Java 21 gives another result than Rust 1.99 and Node 24 ✔. With the tables of the platform, a program would behave differently on each backend.
- **Decision:** the rule holds, and `to_upper` and `to_lower` follow together with the graphemes, when the library brings its own tables. No program needs them today. Names in HTTP headers need only ASCII, which C4 can decide.

### 8.5 Cost

Splitting a text into lines and fields, then replacing its quotes; time of the interpreter including about one second for the start ✔:

| Rows | Search in Kilan | Search as a foreign function |
|---|---|---|
| 2,000 (45 kB) | 8 s | 4 s |
| 5,000 (114 kB) | 17 s | 5 to 6 s |
| 20,000 (0.5 MB) | 61 s | not measured |

The time grows with the length of the text, not faster. **Decision: Kilan.** A foreign function would have to be written for every backend, and the interpreter shows what is right, not what is fast.

The JSON writer could do without its loop over characters: `text.chars().iterator().map(c => escape(c))`, then `join`. It takes 18 s instead of 6 s for 2,000 texts of about 65 characters ✔, because every character becomes a text. The loop therefore stays in the writer. A field of a CSV file needs none in any case.

## Sources

1. [Rust reference: textual types](https://doc.rust-lang.org/reference/types/textual.html)
2. [Go blog: strings, bytes, runes and characters](https://go.dev/blog/strings)
3. [Oracle: supplementary characters in the Java platform](https://www.oracle.com/technical-resources/articles/javase/supplementary.html)
4. [.NET: character encoding](https://learn.microsoft.com/dotnet/standard/base-types/character-encoding-introduction)
5. [Swift: UTF-8 strings](https://www.swift.org/blog/utf8-string/)
6. [Swift evolution: decision on SE-0243](https://forums.swift.org/t/se-0243-codepoint-and-character-literals/21188/341)
7. [D forum: the case against autodecode](https://forum.dlang.org/thread/nh2o9i$hr0$1@digitalmars.com)
8. [Julia manual: strings](https://docs.julialang.org/en/v1/manual/strings/)
9. [Elixir: binaries, strings and charlists](https://elixir.hexdocs.pm/binaries-strings-and-charlists.html)
10. [Gleam: string module](https://gleam-stdlib.hexdocs.pm/0.59.0/gleam/string.html)
