# Models of Foreign Functions

**Draft · 2027-01-02 · decided by the author. Nothing is implemented yet**

Questions: how does a foreign function find its implementation on each platform, what may cross the border, how is the implementation delivered, and what happens if a platform is missing?

⚙ marks what was tried with a throwaway copy of the prototype, ✔ what was tried with other tools (gcc 13, Java 21, Maven 3.9). The rest comes from the sources at the end. The programs are in `docs/measurements/foreign`; `run.sh` repeats the trials with a small network package, `libraries.sh` those with Kafka and JDBC. The browser was not tried.

## 1. What happened elsewhere

| | Where the implementation is named | What may cross | Checked against the implementation | A missing platform |
|---|---|---|---|---|
| Gleam | at the function, once for each platform: `@external(erlang, "lists", "reverse")` | everything | no, not even whether it exists [1] | error where it is used, or a body in Gleam as a replacement [1] |
| MoonBit | at the function: `extern "C" … = "name"`; C files in the settings of the package | numbers, texts, bytes, arrays, foreign objects; each platform has a table of its own [2] | no [2] | files are assigned to platforms in the settings |
| Kotlin | `expect` in common code, `actual` in the directory of each platform | everything, the implementation is Kotlin | yes [3] | error [3] |
| Components of WebAssembly | a separate description of the interface (WIT) | texts, lists, records, variants, results, resources [4] | generated on both sides | – |

Two findings:

- **Without a check, the signature is only a hope.** Gleam and MoonBit leave it to the author whether the types fit. In Kilan, the signature is the only thing that the rest of the program can rely on.
- **Memory is the hard part with C.** MoonBit counts references, so a C function has to follow rules about who releases what, with two modes for parameters [2].

## 2. What the library needs

The SKL has 64 foreign functions. Sorted by their types ⚙:

| | Number | Examples |
|---|---|---|
| Only `Bool`, `Int`, `Float`, `String`, `Buffer<Byte>`, also in an `Option` | 24 | all of `files` except two, clock, environment |
| Generic | 24 | `buffer<T>`, `guard`, tasks, `skl.inspection` |
| Other types | 16 | `Decimal`, `Char`, `Byte`, `Vector<String>`, `FileInfo` |

- **The generic ones cannot be written outside of the compiler.** `place<T>(var self, index) -> var T` returns a place in memory, `create<T>` builds a value of any type. They belong to the representation of values, which every backend chooses for itself.
- **The access to the outside world needs five types.** Of the 18 functions for files, clock and environment, only three need more: two return a `Vector<String>`, one a record.

What programs need from outside, with Negotex as the example: `postgresql`, `h2`, `kafka-clients`, `lettuce`. All of them are existing Java libraries. Without access to them, the JVM would be worth little as a platform.

## 3. The implementation stands beside the Kilan file

> A foreign function of `net.kl` is the function of the same name in `Net.java`, `net.c`, `net.cpp` or `net.js` beside it.

```text
net/
    package.toml
    net.kl          foreign fn open(host: String, port: Int) -> Int raises NetworkError
    Net.java        for the JVM and the interpreter
    net.c           for programs from QBE; or net.cpp
    net.js          for the browser
```

- **Nothing is written at the function.** A new platform is a new file, and neither the Kilan code nor its interface changes.
- **The ending states the platform.** No settings are needed. The JVM takes Java, QBE C, the browser JavaScript.
- **Java:** a static method of the class with the name of the file, in the package with the name of the module. **C:** a function with the name of the module in front, `dev_example_net_open`, because C has only one space of names.
- Further classes stand in the same Java file. What C needs in addition is included by `net.c` and chosen by `include` in `package.toml`.
- The files belong to the code of the package (`Package-Models.md` §6.1), so they are part of the archive and the checksum.

**`foreign = true` is no longer needed.** It repeats what the files say. What is foreign stays visible in three places: as a file in the directory, in `[uses]` of every application that uses the package, and in `kilan api`. The right to write `impl ThreadSafe` (Core §12.8) then belongs to packages with such a file.

## 4. What may cross the border

| Kilan | Java | C | JavaScript |
|---|---|---|---|
| `Bool` | `boolean` | `bool` | `boolean` |
| `Int` | `long` | `int64_t` | `bigint` |
| `Float` | `double` | `double` | `number` |
| `String` | `String` | `kl_bytes`, in UTF-8 | `string` |
| `Buffer<Byte>` | `byte[]` | `kl_bytes` | `Uint8Array` |
| `Option<String>`, `Option<Buffer<Byte>>` | the same or `null` | `bytes == NULL` | the same or `null` |
| no result | `void` | `void` | nothing |

**Nothing else:** no records, no collections, no type parameters, no `var`, no `using`, no functions. Kilan builds the rest itself:

```kl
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

- **An open file or a connection is an `Int`.** The implementation keeps a table. In Java, this costs two lines ⚙, and a handle that is closed already leads to a defect instead of foreign memory. The SKL does the same with files. Outside of the file, nobody sees the number, because the record is opaque.
- **Every handle belongs to a record with `cleanup`.** Otherwise it stays in the table for ever after an error. In the first version of the adapters in §4.1 this happened twice; with `with`, no handle was left at the end ⚙.
- **Several values come one after the other,** as with a cursor: `next_row(rows)`, then one function for each column. This is how SQLite and JDBC work.
- **Records were considered.** WIT shows that it is possible [4]. But then classes have to be generated for every platform before somebody can write the implementation, and every editor must know them. With five types, nothing is generated for Java, and one header file for C.
- **Functions are left out.** The library would call Kilan from a thread that Kilan does not know: without a scope for services, without a task that can be cancelled, without a boundary for defects. §4.1 shows what takes their place.
- More types can be added later without breaking a program, but not removed.

**Nobody outside can change a value of Kilan.** Java receives and returns copies: a method that keeps an array and changes it later changes nothing ⚙. C receives a pointer to the memory of Kilan, `const` and valid until the function returns, so nothing is copied; a result is allocated with `malloc`, and Kilan releases it. No further rule about memory is needed.

- An argument can also be a `View<Byte>`, a part of a buffer (`Tensor-Models.md` §4).
- In C++, the compiler generates the border, and the author uses `std::string`, `std::vector` and exceptions (`Tensor-Models.md` §6).

**What comes back is checked** ⚙:

| Returned | Result |
|---|---|
| `null` where no `Option` is declared | `defect: the foreign function 'a_text' returned null` |
| a `Float` that is not finite | `defect: … returned NaN` |
| a text with half a character | `defect: … returned a text that is not valid` |

### 4.1 Is this enough for a real library?

Question of the author. Two libraries that Negotex needs were connected ⚙: `kafka-clients` 3.9.0 with a real broker, and JDBC with H2.

| | Kafka | JDBC |
|---|---|---|
| Foreign functions | 30 | 19 |
| Java, lines | 127 | 44 |
| Kilan, lines | 143 | 108 |
| Tried | settings, sending, keys and values that are missing, headers, receiving, committing, rebalancing of a group | `decimal(20, 4)`, `NULL`, time, bytes, many rows at once, rollback, broken constraints |

**Yes, with two patterns and one change.** The interfaces `Producer` and `Consumer` of Kafka have 63 functions:

| What their types need | Number | In Kilan |
|---|---|---|
| Only the types above | 13 | directly |
| Lists, maps, records | 43 | one after the other, with a handle |
| A `Future` or a pattern for names | 2 | a handle that waits; the text of the pattern |
| A callback | 5 | an event |

The functions were sorted by their types. The adapter uses the most important ones of each group, not all 63; `commitAsync`, for example, was not tried.

- **A callback becomes an event.** The hardest case is the rebalancing of a group: Kafka calls the program from inside of `poll` and takes the partitions away as soon as the call returns. Until then, the program should commit what it has done. In the adapter, `poll` runs on a thread of its own, which waits in the callback until Kilan asks for the next event:

```kl
match source.next(400) {
    Messages(items) => work(items)
    Revoked(partitions) => source.commit(open)    // Kafka is still waiting
    Assigned(partitions) => {}
    Lost(partitions) => {}
}
```

  The commit ran inside of the callback, and the broker had the offset afterwards. This costs about 25 lines of Java, once for each library. The program becomes simpler: the events are a union, and `match` demands that `Revoked` is not forgotten.
- **Numbers and times go as text** where a type is missing. `1234567890123456.7891` came back exactly, `to_decimal` turns it into a `Decimal`.
- **The change:** an error with a single text was not enough, because the state of an SQL error was lost (§5).
- **The price for each record** of 100 bytes is 49 ns instead of 20 ns ✔, all fields read one by one and copied. The Kafka client itself needs about 800 ns. With 10,000 bytes, copying dominates: 1.9 µs.

**What does not work:** classes that a library creates by itself from a name in its settings, such as a `Partitioner` or an `Interceptor` of Kafka. Who needs one writes it in Java, in the adapter. Kilan chooses the partition before it sends.

## 5. Errors

> An exception with the name of a variant is this error. Every other one is a defect.

```kl
pub record Problem { message: String }
pub enum NetworkError: Problem { Refused, UnknownHost, Interrupted }
```

```java
static final class Refused extends Exception { Refused(Exception e) { super(e.getMessage()); } }

static long open(String host, long port) throws Refused, UnknownHost, Interrupted { … }
```

- **Java helps.** Its compiler demands that checked exceptions are handled or declared, and Kilan compares what is declared with `raises`. The same promise therefore holds on both sides.
- **The fields of the error are fields of the exception with the same name,** of the types of §4. `message` is its message. If `SqlError` has a field `state`, a missing one is found before the program runs ⚙: `'Failed' in 'Sql.java' needs a field 'state', because 'SqlError' has one`. What only Kilan knows, such as the path, is added with `catch`.
- Unchecked exceptions are defects and name their cause ⚙: `defect: the foreign function 'fails' failed: java.lang.ArithmeticException: / by zero`. `guard` stops them like any other.
- **C** receives a last parameter `kl_error *error` and sets the variant and the message ✔; further fields were not tried. A variant that does not exist is a defect, found only when it happens. An invalid access ends the whole program; nobody can prevent this in C.

## 6. What is found before the program runs

| Mistake | Message ⚙ |
|---|---|
| No file | `net/net.kl: there is no 'Net.java' with the foreign functions 'open', 'send', 'receive', 'close'` |
| A function is missing | `net/net.kl:28:9: 'Net.java' needs 'static void close(long)'` |
| Another type | `net/net.kl:23:9: 'Net.java' needs 'static long open(String, long)', found 'long open(String, int)'` |
| An exception too many | `net/net.kl:23:9: 'Net.java' throws 'UnknownHost', which 'open' does not raise` |
| An exception that is not handled | `net/Net.java:28:13: unreported exception java.net.UnknownHostException; must be caught or declared to be thrown` |

With C, the compiler generates a header file from `net.kl`, and gcc reports a wrong type ✔: `conflicting types for 'dev_example_net_open'`. With C++, it generates the whole border, which names what is missing ✔. With JavaScript, only the name can be checked; types are checked when the value comes back.

Today, `check` accepts a foreign function without an implementation, and `run` ends with a defect.

**What remains a promise:** that the function does what its name says, that `pure` is true, and that it can be called by several tasks at the same time.

## 7. Delivery

**The implementation is delivered as source code,** like everything else in a package.

| | Java | C |
|---|---|---|
| Translating the example | 0.4 to 0.6 s ⚙ | 0.1 s ✔ |
| Needed on the computer of the user | a JDK, which the interpreter and the JVM backend need anyway | a C compiler. QBE writes assembler text and needs an assembler and a linker anyway |

- The result is cached by the checksum of the file, so that `check` stays quick.
- **Translated files are left out.** They are needed for each operating system and processor, and nobody can compare them with the source. npm packages load them while installing and compile if there is none, which then fails because a tool is missing [5].

**A Java library is used through an adapter** (remark of the author): one package connects it, and all others depend on this package. They see only Kilan.

```text
dev.negotex.kafka  ──>  dev.kilan.kafka  ──>  org.apache.kafka:kafka-clients
   only Kilan              Kafka.java            a line in [java]
```

```toml
# package.toml of dev.kilan.kafka
name = "dev.kilan.kafka"

[java]
"org.apache.kafka:kafka-clients" = "3.9.0"
"com.github.luben:zstd-jni" = "1.5.6-4"
"org.lz4:lz4-java" = "1.8.0"
"org.slf4j:slf4j-api" = "1.7.36"
"org.xerial.snappy:snappy-java" = "1.1.10.5"
```

- **The table stands only where a Java file uses it,** in a package or a named module with an implementation in Java. Anywhere else it is an error. An application has none; who needs a library only there writes the adapter as a module of the project.
- **The version is stated in one place.** No package names `kafka-clients` except its adapter, and the interface of the adapter shows nothing of it.
- **The list is complete, also for what is needed indirectly.** Kilan then does not have to understand POM files with their parents, ranges and exclusions. For `kafka-clients` these are 5 entries, for `postgresql` 2, for the S3 client of Amazon 46 ✔.
- They come from Maven Central or from a mirror in `[sources]` under the name `java`. The lock file has a line with a checksum for each.
- **Two adapters can need the same library,** such as `slf4j-api`. Then the higher version applies. Java does not know which versions are compatible, so nothing better can be decided here.
- **A security hole does not have to wait for the adapter:** `kilan update com.fasterxml.jackson.core:jackson-databind 2.15.3` raises it in the lock file (`Version-Models.md` §5.2). When the adapter states a newer one, that applies by itself.
- Only the adapter needs `foreign` in `[uses]`. What depends on it does not.

**Libraries for C** that the system brings along, such as OpenSSL, are open until the backend for QBE exists. There is no program yet with which a rule could be tried.

## 8. Platforms

> A package supports a platform if every one of its files with foreign functions has an implementation for it. The compiler finds this out, nobody states it.

- **A file that exists must be complete.** A `net.c` in which a function is missing is an error, even if nobody builds for C.
- **An application gets an error only for what it reaches.** If a package has one module for the JVM only, the others can still be used everywhere. The message shows the way, as it does for tests today:

```text
'dev.example.net' has no implementation for the browser (there is no 'net.js')
    required by dev.kilan.http, required by the application
```

- `check` looks at the platform on which `run` runs, `build` at the one it builds for.
- The store and `kilan api` show the platforms of a package. If a new version loses one, it is incompatible (`Version-Models.md` §3).
- A body in Kilan as a replacement, as in Gleam, is left out: two implementations of one function could behave differently, and no signature would show it.

## 9. The library has one privilege

Core §11 says that the SKL uses the same mechanism and has no privileges. This is not quite true today: its foreign functions are a `switch` in the interpreter ⚙, and 24 of them cannot be written outside of the compiler (§2).

> Only packages whose name belongs to the compiler can declare a foreign function without an implementation beside it. The compiler supplies it.

- Every other rule holds for the SKL as well. Files, clock and environment move into Java files beside `computer.kl`, `clock.kl` and `system.kl`, and their code disappears from the interpreter.
- This is the test of the design: if the border of §4 is enough for `skl.files`, it is enough for most packages.
- The names without a dot belong to the compiler (`Package-Models.md` §4), so nobody else can use the privilege.

**What it costs:**

- Who connects a library writes a file for each platform, and a few lines of Kilan that turn numbers into types.
- Copying takes time: about 30 ns for a record of 100 bytes, 2 µs for 10,000 bytes (§4.1).
- A library with callbacks needs a thread and two queues in its adapter.
- A foreign function that waits must end when its task is cancelled. On the JVM, this is an interrupt, to which not every library reacts. **Open** until the web server (C5), which needs it first.

## 10. What changes in Core

- §11: a foreign function finds its implementation in a file beside it, which the compiler checks. `foreign = true` is dropped.
- §11: the SKL has one privilege, §9 of this document. The eighth foundation in `CLAUDE.md` says so as well.
- §12.8: `impl ThreadSafe` is possible in a package with an implementation in another language.

## Sources

1. [Gleam, externals](https://gleam.run/documentation/externals/)
2. [MoonBit, foreign function interface](https://docs.moonbitlang.com/en/stable/language/ffi.html), [settings of a package](https://docs.moonbitlang.com/en/stable/toolchain/moon/package.html)
3. [Kotlin, expected and actual declarations](https://kotlinlang.org/docs/multiplatform/multiplatform-expect-actual.html)
4. [WebAssembly components and WIT](https://jsmanifest.com/wasm-component-model-wasi-javascript-developers)
5. [Common problems with node-gyp](https://blog.openreplay.com/node-gyp-troubleshooting-guide-fix-common-installation-build-errors/), [fallback to building](https://nodejs.org/learn/node-api/build-tools/node-pre-gyp.html)
