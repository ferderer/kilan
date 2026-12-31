# Models of Text, Characters and Bytes

**Working paper · 2026-12-30 · variant D is decided and works in the prototype; `Kilan-Core.md` §3.3 has the rules**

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
