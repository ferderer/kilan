# Models of Files and Streams

**Working paper · 2026-12-31 · variant C is decided and works in the prototype; `Kilan-Core.md` §12.9 has the rules. §5 is an outlook**

Question: how does a Kilan program read and write files, so that no error is lost, a `test` can replace the file system, and a large file does not fill the memory?

✔ marks what was tried with a real implementation (Rust 1.100, Go 1.27, Java 21, .NET 8, Python 3.13, Ruby 3.3, Node 22, GHC 9.4, OCaml 4.14) on Linux, ⚙ what was tried with the prototype. The rest comes from the sources at the end. The programs are in `docs/measurements/files`.

## 1. What goes wrong elsewhere

### 1.1 The full disk that nobody notices

Ten bytes are written to `/dev/full`, a device without space. They are still in a buffer when the scope ends. Who reports the error? ✔

| Language | Usual form | Result |
|---|---|---|
| Python, Ruby, Haskell | `with open(...)`, block, `withFile` | error |
| Java | `try (var w = Files.newBufferedWriter(...))` | error |
| Java | `try (var w = new PrintWriter(...))` | **silent** |
| C# | `using (var w = new StreamWriter(...))` | error |
| Node | stream | error, as an event that the program must listen to |
| Rust | `BufWriter`, end of the scope | **silent** |
| Go | `defer w.Flush()`, `defer f.Close()` | **silent** |
| OCaml | `Out_channel.with_open_text` | **silent** |

Whoever writes at the end of a scope must either be able to fail there or keep quiet. If it can fail, a second error can hide the first: in C#, an exception inside of the `using` is replaced by the one of the full disk ✔.

Core §12.6 excludes both: `cleanup` cannot raise errors, and a function with a callback takes its place where the end can fail.

### 1.2 The file that is half gone

A file of 300 KB is overwritten with 2 MB on a disk of 1 MB ✔:

| Way | Afterwards |
|---|---|
| Open for writing, as in all languages above | 1 MB of the new content. The old one is lost |
| Write a new file beside it, then rename | The old file, unchanged |

The same happens if the program stops halfway, and a reader can see a file that is not complete. Every language can do it right, none does it by default.

What it costs, 1,000 files of 4 KB on a virtual disk ✔:

| | Per file |
|---|---|
| Overwrite | 16 µs |
| New file, rename | 81 µs |
| New file, wait until it is on the disk, rename | 211 µs |

Without waiting, the name can be on the disk before the content. After a power failure, the file is then empty. On a hard disk, waiting takes milliseconds.

### 1.3 A path from outside

`folder` is `/data`, the name comes from a request ✔:

| | `/etc/passwd` | `../etc` |
|---|---|---|
| Python, Rust, Java, C# | **`/etc/passwd`** | `/data/../etc` |
| Go, Node (`join`) | `/data/etc/passwd` | **`/etc`** |
| Ruby | `/data/etc/passwd` | `/data/../etc` |

All of them leave the folder in at least one case. Go 1.24 added `os.Root`, which opens files only below a directory and also checks symbolic links.

### 1.4 Bytes that are no text

The file contains `61 FF 62`, which is not UTF-8 ✔:

| Reading as text | Result |
|---|---|
| Python, Java (`readString`), Rust | error |
| C#, Node | **`FF` silently turns into `EF BF BD`**; writing the text back changes the file |
| Go, Ruby | a text that is not valid |

A file name on Linux can also be any sequence of bytes. For `a\xFF.txt` ✔: Go and Ruby pass on the bytes, Rust has a type `OsString`, Python hides the byte in half of a surrogate and then fails to print it, and in Node and with `java.io.File` the file is listed but cannot be opened.

### 1.5 Errors by name

Java reports `FileNotFoundException: /tmp (Is a directory)` ✔. Go, Rust and Python have names for the frequent causes and a number for the rest.

### 1.6 Tests

In most languages, a function calls the file system directly, and a test needs a temporary directory. Go has the interface `fs.FS`, but only for reading. Zig 0.16 went further: every function that reads or writes receives a value `Io`, and tests pass another one. This is what `using` is in Kilan.

## 2. Size of a piece

Copying 100 MB, file in the cache ✔:

| Bytes at once | Rust | Java |
|---|---|---|
| 512 | 144 ms | – |
| 4,096 | 76 ms | 95 ms |
| 65,536 | 47 ms | 75 ms |
| 1,048,576 | 45 ms | 82 ms |

From 64 KB on, nothing more is gained.

## 3. Variants

| | Variant | For | Against |
|---|---|---|---|
| A | Functions such as `read_file(path)` | Shortest | Reaches the outside world directly; no `test` can replace it |
| B | An object `File` with `read`, `write`, `seek`, `close` | Known from everywhere | A file opened for reading has a `write`; closing can fail (§1.1); overwriting is the default (§1.2) |
| **C** | **A service `Files`; reading yields an `InputIterator`, writing takes a callback** | Replaceable; uses what Kilan already has; the end can raise errors | No access in the middle of a file |

**Decided: C.** Whoever needs access in the middle, such as a database, uses a second service (§5).

## 4. How C looks

### 4.1 The service

```kl
pub trait Files: ThreadSafe {
    type Reader: InputIterator<Buffer<Byte>, IoError>
    type Target: Writer

    fn read(self, path: Path) -> Reader raises IoError
    fn write<E>(self, path: Path, action: fn(Target) raises E) raises IoError | E
    fn append<E>(self, path: Path, action: fn(Target) raises E) raises IoError | E
    fn list(self, path: Path) -> Vector<Path> raises IoError
    fn info(self, path: Path) -> Option<FileInfo> raises IoError
    fn create_directory(self, path: Path) raises IoError
    fn remove(self, path: Path) raises IoError

    // fixed, written with the ones above: read_text, write_text
}

pub trait Writer { fn write(self, bytes: Buffer<Byte>) raises IoError }
```

```kl
fn copy(from: Path, to: Path) using (files: Files) raises IoError {
    with (input = files.read(from)) {
        files.write(to, output => { for bytes in input { output.write(bytes) } })
    }
}
```

It needed no change of the language ⚙. The two associated types let each implementation have its own reader and writer. Copying 100 MB takes the interpreter 1.8 s with a heap of 80 MB ⚙.

- **Reading** yields pieces of at most 64 KB. A reader is a resource and ends with its `with`. Closing it cannot lose anything.
- **Writing replaces the file as a whole.** The content goes into a new file beside the old one. When the callback has ended, `write` waits until the content is on the disk and renames the file. If anything fails before, the old file stays and the new one is removed. If the path is a symbolic link, the file behind it is replaced, and the permissions stay. Something else than a file is refused: taking the place of `/dev/null` would damage the computer.
- A buffer collects small pieces. What it still contains is written before `write` returns, so every error arrives (§1.1).
- `append` changes the file in place, for logs.
- `create_directory` also creates the ones above it and accepts one that exists.
- There is no `exists`. Between the question and the use, the answer can change. `info` returns `None` if nothing is there.
- `default provide` supplies the file system of the computer. The SKL also contains `memory_files()` for tests. One program makes the same calls to both and compares the results ⚙.
- **Several tasks can use the service,** so it builds on `ThreadSafe`. When a task is cancelled during `write`, nothing is left beside the old file ⚙.

**Most code should not know files.** A function that reads customers takes an `InputIterator<Buffer<Byte>, E>`. It then works with files, network and tests alike.

### 4.2 Texts

```kl
for line in lines(input) { print(line) }
```

- `lines` looks for the end of a line in the bytes, before it decodes them. In the interpreter this takes 5 s for 690 KB instead of 14 s ⚙.
- `lines(pieces)` and `texts(pieces)` turn pieces of bytes into texts, also when a character lies across two pieces. They raise `TextError` if the bytes are not UTF-8. Nothing is replaced (§1.4).
- A byte order mark at the start is left out. Excel writes one, and otherwise it becomes part of the name of the first column.
- Ends of lines are not converted. `lines` accepts `\n` and `\r\n`, like `String.lines`.

### 4.3 Paths

```kl
const orders = "data/orders.csv".to_path()

const upload = match uploads.within(name) {
    Some(path) => path
    None => raise InvalidUpload
}
```

- `Path` is an opaque record. The separator is `/` on every system.
- What the program itself writes is joined as text: `"{folder}/orders.csv".to_path()`.
- **What comes from outside goes through `within`.** It returns `None` for an absolute path and for one with `..` (§1.3), even if `a/../b` would stay inside: such a name has no honest use. It looks only at the path, not at symbolic links.
- `name()` and `parent()` take a path apart.
- A file whose name is not a text is an error of `list`, not left out silently. Because `Path` is opaque, it can contain other names later without breaking a program.

### 4.4 Errors

```kl
pub enum IoError: IoFailure { NotFound, NotPermitted, StorageFull, Other }

pub record IoFailure { path: Path, message: String }
```

A variant exists where a program reacts differently. `message` comes from the operating system and is meant for people.

### 4.5 The program itself

A service `Console` offers `input()` and `output()`, with the same types as `Files`. It is not part of `System`, because every program that replaces `System` in a test, for one variable of the environment, would have to implement both. For the same reason, `arguments()` of `System` has a body with `default`: no arguments. `print` stays as it is until package B5.

## 5. Access in the middle of a file

Not part of B2. This section shows that C does not block the way. The hardest case is a database: it reads and writes in the middle, keeps the file open as long as the program runs, uses it from several tasks and must survive a power failure.

### 5.1 Three ways to do it

| | Cursor: `seek`, then `read` | Offset with every call | File mapped into memory |
|---|---|---|---|
| Examples | C, Python, `RandomAccessFile` in Java | `pread`, `ReadAt` in Go, `read_at` in Rust, `FileChannel` in Java | `mmap`, used by some databases |
| Four threads read 200,000 pages through one file ✔ | **182,245 wrong pages** | 0 wrong | not tried |
| 4 KB from the cache ✔ | 0.7 µs | 0.6 µs | not tried |
| Error while reading | an ordinary error | an ordinary error | **the program is killed**, for example if somebody else shortens the file ✔ |

A cursor is hidden state that all users of a file share. A mapped file turns every access to memory into one that can fail, which no signature could show. Only the offset suits Kilan.

### 5.2 A second service

```kl
pub trait Storage {
    type File: StoredFile
    fn open(self, path: Path) -> File raises IoError
}

pub trait StoredFile: ThreadSafe {
    fn size(self) -> Int raises IoError
    fn read(self, offset: Int, count: Int) -> Buffer<Byte> raises IoError
    fn write(self, offset: Int, bytes: Buffer<Byte>) raises IoError
    fn resize(self, size: Int) raises IoError
    fn sync(self) raises IoError
}
```

- **Why not one more function in `Files`?** Every program with an implementation of its own, for example in a test, would no longer compile. A trait cannot grow without breaking somebody; a second one can be added at any time. The signature also says more: `using (storage: Storage)` can change a file in place, `using (files: Files)` cannot. One implementation can satisfy both, so that both see the same files ⚙.
- **A stored file is a resource.** A database that is built by a `provide` function keeps it open until the scope of the service ends ⚙. A callback, as in `Files.write`, would not suit it.
- **Closing cannot lose an error.** There is no buffer of its own: `write` hands the bytes to the operating system, and `sync` waits until they are on the disk. As with `commit` of a transaction, the program calls `sync` itself. What was not confirmed by `sync` can be missing after a power failure.
- **A stored file is no `RandomAccess` and no `Writable`.** Their functions cannot raise errors (Core §8.2). Algorithms work on the pages that were read.
- Several tasks can use one file at once, because every call names its offset. If two of them write to the same place, the order is open; the database must prevent this.
- Open: whether a second program can open the same file.

### 5.3 Tried: a database that survives crashes

`docs/measurements/files/storage.kl` contains the two traits, an implementation in memory and a small database in about 50 lines. Each `put` adds an entry with its length and a check at the end of the file, and `sync` follows. When it is opened, it reads all entries and cuts off what is not complete.

The implementation in memory lets the power fail after a given number of bytes. The program tries this for 120 places, opens the file again, adds an entry, opens it once more and compares: no confirmed entry is lost, none is wrong ⚙. If the repair is taken out, the same test reports 92 wrong results. With real files, such a test would hardly be possible; here it can be an ordinary `test`, because the storage is a service.

It needed no change of the language. Not tried yet: writing in the middle of existing pages, several tasks at once, and a disk that writes in another order than the program.

## Sources

- [Rust, `BufWriter`](https://doc.rust-lang.org/std/io/struct.BufWriter.html) and [the discussion about lost errors](https://github.com/rust-lang/rust/issues/37045)
- [Go, traversal-resistant file APIs](https://go.dev/blog/osroot)
- [Zig 0.16, `Io` as a parameter](https://debasishg.github.io/blog/effects/) and [the reasons for it](https://kristoff.it/blog/zig-new-async-io/)
- [OWASP, path traversal](https://cheatsheetseries.owasp.org/cheatsheets/Path_Traversal_Prevention_Cheat_Sheet.html)
