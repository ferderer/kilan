# Models of Numeric Libraries

**Draft · 2027-01-02 · idea of the author: libraries for data science and machine learning through C and C++, and views without copies. Decided by the author, only the view (§4) is implemented. `Kilan-Core.md` §8.4 has its rules**

Questions: how does a Kilan program use ONNX Runtime, llama.cpp, LibTorch or OpenBLAS, does this need views without copies, and does it need numbers with 32 or 8 bits?

⚙ marks what was tried with the prototype (for Java libraries with the throwaway copy of `Foreign-Models.md`), ✔ what was tried in C, Java and Python. The rest comes from the sources at the end. The programs are in `docs/measurements/tensor`; `run.sh` repeats everything, `torch/run.sh` the trial with LibTorch.

## 1. Which libraries can be reached

Python is the surface of these libraries, C and C++ do the work. Kilan can leave the surface out, with one limit: what exists only in Python cannot be reached.

| Library | Interface | Reachable | Tried |
|---|---|---|---|
| **ONNX Runtime** | C; official Java library with the binaries for all systems | yes, on the JVM at once | ⚙ |
| **OpenBLAS** | C | yes | ✔ |
| **llama.cpp** | C, stable since version 1.0.0 of November 2026 [1] | yes | its header file ✔ |
| **LibTorch** | C++ without a stable binary interface [2]; a small part as C [3] | yes, with an adapter in C++ | ✔ |
| **PyTorch** | Python above LibTorch | only what is exported, for example to ONNX. TorchScript is deprecated [4] | no |
| **NumPy** | an extension of Python, needs its interpreter | no. What it does, a package of Kilan can do with OpenBLAS | no |

**Embedding Python was considered.** Everything would be reachable, but each program would bring along an interpreter, its packages and their versions, a global lock, and objects whose types nobody knows. The signature would no longer tell the truth.

**This is about using models, not about developing them.** Research happens in Python and will stay there. A Kilan program loads the result.

## 2. A model runs today

A network with three layers and 5.8 million weights, 23 MB, was written in Python, and a Kilan program calculated with it ⚙. All ten results are equal to those in Python, to the last digit:

```kl
with (digits = model("digits.onnx"), image = tensor(1, 784)) {
    for index in 0..784 { image.write(index, pixel(index)) }
    with (result = digits.run(image)) {
        const best = result.iterator().with_index().max_by(entry => entry.value)
    }
}
```

The adapter has 7 foreign functions with the types of `Foreign-Models.md` §4. Nothing had to be added, neither a view nor a numeric type.

## 3. The numbers stay in the library

Whether copying matters depends on what the library does with the data ✔:

| OpenBLAS, `Float` | Computes | Copying in and out | Share |
|---|---|---|---|
| Product of two matrices, 100 × 100 | 57 µs | 6.7 µs | 12 % |
| Product, 1000 × 1000 | 50 ms | 1.8 ms | 4 % |
| Sum of two vectors, 100,000 numbers | 20 µs | 150–180 µs | 800 % |

Large operations do not notice the copy. Small ones are ruined by it, but a view would only repair half of this: on a graphics card, the numbers are in a memory that the processor cannot see at all. All these libraries therefore work in the same way, and Python does, too:

> The tensor belongs to the library. The program has a handle, and names the operations.

```kl
// The numbers stay where the library calculates with them, in 32 bits. Here they are read and written as 'Float'.
pub opaque record Tensor { handle: Int }

impl Resource for Tensor { ... }
impl RandomAccess<Float> for Tensor { ... }     // at, advance, before
```

- **This record is a view on foreign memory.** It implements `RandomAccess<Float>`, so `max_by`, `find` and every other algorithm of the SKL work directly on the memory of ONNX Runtime ⚙.
- **It cannot outlive the memory.** Other languages need special rules for this, such as the lifetimes of Swift [5]. In Kilan, the rule for resources is enough ⚙: `this value can contain a resource that is closed before the value is returned`.
- **Reading a number costs 3 to 6 ns** instead of 1 ns from an array ✔. Copying everything first and then reading costs 3 ns, so for a single pass it gains little.
- llama.cpp fits as well: of the 237 functions of its interface, 172 need only numbers, texts and handles, 4 have a callback ✔.

## 4. A view inside of Kilan

`ByteView` is useful for something else: parts of a buffer. `slice` used to copy them. In the SKL, this happened when texts and lines were read, and `to_string` then copied a second time.

A view needs nothing from the compiler. It is a record of 30 lines in Kilan ⚙:

```kl
// A part of a buffer, without a copy of its elements.
pub opaque record View<T> { items: Buffer<T>, start: Int, length: Int }

impl<T> RandomAccess<T> for View<T> { ... }
```

- **Measured:** a format that is nested 200 times in 200,000 bytes is read in 0.02 to 0.03 s instead of 0.20 s ⚙.
- **It is an ordinary value.** Whoever changes the buffer afterwards changes a copy, and the view keeps the old content ⚙. Nobody has to think about lifetimes. Views in C# and Swift are windows on memory that somebody else can change [5, 6].
- **For every type of element, not only for bytes.** `View<Byte>` is the case of the author. `slice` of a `Vector` still returns a `Vector`: all four places in the SKL that use it need one.
- **One type comes, one foreign function goes:** `slice` returns a `View<T>` instead of a copy, and is no longer a foreign function. `to_string` and the writing of files accept a `View<Byte>`. Who needs a copy collects the elements.
- **Bytes are views everywhere.** If a file is written with views, it must be read with views as well, otherwise `for bytes in input { output.write(bytes) }` would not compile. The same holds for `text.bytes()`. A `Buffer` is left for building.
- **Two costs:** a small view keeps a large buffer in memory. And as long as a view exists, the first change of the buffer copies it.
- **Slower in the interpreter, except for large parts.** An access through a view is one more call and a check of its own, which the interpreter does not remove ⚙:

| | Before | With views |
|---|---|---|
| 2,000 parts of 64 KB | 0.30 s | 0.05 to 0.11 s |
| 2,000 parts of 16 bytes | 0.11 s | 0.15 to 0.19 s |
| 14,000 lines, 717 KB | 3.1 s | 3.8 to 4.5 s |
| 10,000 rows of CSV, 495 KB | 6.1 s | 6.6 to 7.6 s |
| Sort 5,000 texts, which compares their bytes | 3.8 s | 6.0 s |
| Copy 100 MB | 0.5 s | 0.5 s |

What a compiler makes of it is not measured yet. The programs are in `docs/measurements/views`.

**At the border,** an argument can then be a `View<Byte>`. C receives a pointer and a length, both `const`, and nothing is copied. Java receives a copy as before, because a `byte[]` can be changed by anybody.

## 5. Smaller numbers

Models use 32, 16, 8 and 4 bits, to save memory and time. This does not have to become a matter of the language:

> Small numbers are formats for storing, not types for calculating.

- **Nobody notices the difference.** Calculating with 64 bits and rounding the result to 32 bits gave the same as calculating with 32 bits in 100 million random cases: `+`, `-`, `*`, `/` and the square root ✔. This holds for each single operation that is stored afterwards.
- **The time is saved in the library.** The fast loops are in OpenBLAS or on the graphics card, not in Kilan.
- **A type would be expensive.** `Int8` or `Float32` needs literals, conversions, rules for mixing and overflow, and a place in every function for numbers. Kilan has exactly one type for whole numbers and two for the others, and each has its reason (`Number-Models.md`).
- For formats such as GGUF or a protocol, functions of `View<Byte>` read a number from its place, such as `bytes.float_32(position)`, which returns a `Float`. They come with the first program that needs them.
- **The limit:** a loop in Kilan itself over many numbers needs twice the memory. Who writes such loops wants a library anyway.

## 6. C++

LibTorch has only a small part in C, so its adapter must be written in C++. C++ has exceptions and its own texts, so more can be taken from the author than in C:

> The author writes ordinary C++ in `torch.cpp`. The compiler generates the border in C around it.

```cpp
namespace dev_kilan_torch {

struct Failed { std::string message; };

int64_t product(int64_t first, int64_t second) { ... throw Failed {...}; ... }
std::vector<uint8_t> saved(int64_t tensor) { ... }

}
```

- **Errors work as in Java:** what is thrown with the name of a variant is this error, everything else is a defect. No exception leaves the border, and nobody handles `malloc`.
- **Types:** a `String` arrives as `std::string_view` and returns as `std::string`, a `Buffer<Byte>` as `std::span<const uint8_t>` and `std::vector<uint8_t>`, an `Option` as `std::optional`.
- **Tried with LibTorch 2.16.0** ✔: a product of two matrices, and a linear model that learns `2a - 3b + 1` in 1,000 steps. A program in C called it, as one from QBE would. The generator was a script of 33 lines (`torch/border.py`), not the compiler of Kilan.

| Mistake | Found by g++ ✔ |
|---|---|
| Another type | `'torch.cpp' needs 'int64_t zeros(int64_t, int64_t)'` |
| A missing function | `'size' is not a member of 'dev_kilan_torch'` |
| A missing field of an error | `'const struct dev_kilan_torch::Failed' has no member named 'message'` |
| A wrong shape, while running | `Failed: mm: mat1 and mat2 shapes cannot be multiplied (2x3 and 2x3)` |
| A closed handle, while running | `defect: this handle is closed` |

- **The price is time:** translating this adapter takes 13 s, because the header files of LibTorch are large. The result is cached.
- A file has either `.c` or `.cpp` beside it, not both.
- An adapter for LibTorch offers what a program needs, not its thousands of operations. Its first use would be training or refining a model; for everything else, ONNX Runtime is smaller.

## 7. Delivery

This is the hard part, not the calls. ONNX Runtime has 93 MB with the binaries for all systems, and nobody translates LibTorch while installing a package.

| Platform | Way | State |
|---|---|---|
| **JVM** | The Java libraries bring their binaries along. Maven Central has ONNX Runtime from Microsoft, and LibTorch, OpenBLAS and llama.cpp from others ✔. A line in `[java]` is enough | possible at once |
| **QBE** | The library is installed in the system, or the store offers binaries | open, with the backend |

`Foreign-Models.md` §7 leaves out translated files in a package. That remains: on the JVM they come from Maven Central and are fixed by a checksum. For QBE, an exception will be necessary, and it should be decided with a library that exists by then.

**Order:**

1. `View<T>` in the SKL. It is small and useful without any of this.
2. `dev.kilan.onnx` for the JVM, after `dev.kilan.http`. It covers most models that come from PyTorch.
3. `dev.kilan.llama`, when a program needs a language model in its own process.
4. Tensors with OpenBLAS, and LibTorch, when a program needs them.

## Sources

1. [llama.cpp 1.0.0, rules for its interface](https://www.developer-tech.com/news/llama-cpp-promises-stable-api-major-version-rules/)
2. [LibTorch, plans for a stable binary interface](https://dev-discuss.pytorch.org/t/libtorch-abi-stable-plans-2026/3380)
3. [LibTorch, the stable part](https://docs.pytorch.org/docs/main/notes/libtorch_stable_abi.html)
4. [PyTorch, TorchScript is deprecated](https://docs.pytorch.org/docs/2.9/jit_unsupported.html)
5. [Swift, safe access to contiguous storage](https://forums.swift.org/t/pitch-2-safe-access-to-contiguous-storage/72745)
6. [C#, all about Span](https://msdn.microsoft.com/en-us/magazine/mt814808.aspx)
