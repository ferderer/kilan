# Models of CSV

**Working paper · 2026-12-31 · variant C is decided and works in the prototype; `Kilan-Core.md` §12.10 has the rules**

Question: how does a Kilan program read a CSV file, so that no value changes silently, a wrong file is reported with its place, and a large one does not fill the memory?

✔ marks what was tried with a real library (Python 3.13 `csv`, Go 1.27 `encoding/csv`, Rust `csv` 1.4, Commons CSV 1.12, Jackson 2.18, csv-parse 7.0, Papa Parse 5.7, CsvHelper 33.0, Ruby `csv` 3.2, pandas 3.0, Polars 2.2, DuckDB 2.0), ⚙ what was tried with the prototype. The programs and files are in `docs/measurements/csv`.

There is no binding standard. RFC 4180 describes what most programs do, and its status is informational.

## 1. What goes wrong elsewhere

### 1.1 Rows that do not fit

With default settings ✔:

| File | Error | Reported beside the data | Silent |
|---|---|---|---|
| A row has one field too many | Go, Rust, Jackson, csv-parse, Polars | Papa Parse | Python and Ruby keep it without a name. Commons CSV and CsvHelper drop it. **pandas shifts every column: `id` contains the names.** DuckDB reads one single column |
| A row has one field too few | Go, Rust, csv-parse | Papa Parse | DuckDB reads one single column again. All others: the value is missing or null |
| `"Ann"x`, text behind the closing quote | Go, Commons CSV, Jackson, csv-parse, Ruby, Polars | Papa Parse | Python, Rust and pandas read `Annx`, DuckDB `"Ann"x`, CsvHelper null |
| The closing quote is missing | Go, Commons CSV, Jackson, csv-parse, Ruby, pandas, Polars | Papa Parse | **Python and Rust put the rest of the file into one field.** DuckDB and CsvHelper read something else |

Go names two lines for the last case, the one where the row starts and the one where the file ends. The first is the one that helps.

### 1.2 Headers

| File | Result ✔ |
|---|---|
| Starts with a byte order mark, as Excel writes it | Python, Go, Commons CSV, csv-parse and Ruby make it part of the first name. The column `id` is then missing |
| Two columns with the same name | Python, Commons CSV, Jackson, csv-parse and CsvHelper keep only the last. pandas, Polars, DuckDB and Papa Parse rename it. Go and Ruby keep both |
| Separated by `;`, read with the default | One column `id;name` everywhere, without an error. Only DuckDB found the separator |

### 1.3 Types that are guessed

`01234,NA,...,+4917012345` ✔:

| | Postal code | Namibia | Telephone |
|---|---|---|---|
| pandas | **1234** | **missing** | **4917012345** |
| Polars | **1234** | `NA` | `+4917012345` |
| DuckDB | `01234` | `NA` | `+4917012345` |

A guess depends on the rows that the library has looked at. If the first 300,000 rows contain numbers and the next one contains `A1`, DuckDB and Polars stop with an error, and pandas returns a column with two types ✔. The same program therefore works for one file and not for the next.

### 1.4 Types that the program states

Rust and Jackson read into a type of the program ✔:

| File | Rust | Jackson |
|---|---|---|
| A column is missing | Error with the name of the field | **null, or 0 for a number** |
| An empty field for a number | Error | **0** |
| `2;5` for a number | Error with line and number of the field | Error with line, column and name |
| A column that the type does not have | Ignored | Error |

### 1.5 Empty or missing?

`1,` and `1,""` are different texts. Ruby and Polars distinguish them, all others do not ✔. Excel writes no quotes around an empty field, so the difference depends on the program that wrote the file.

### 1.6 Writing

Python and Go write a text such as `=1+1` as it is ✔. A spreadsheet runs it as a formula. OWASP recommends a character before it, which stays in the data and can disturb every other reader. Whether a file is for people or for programs is something the library cannot know.

## 2. Variants

| | Variant | For | Against |
|---|---|---|---|
| A | The library guesses the types | Shortest for a first look at data | §1.3. Breaks principle 7: the same program behaves differently |
| B | Rows of texts, converted by the program | Nothing hidden; suits files whose columns are not known | Every program converts and checks by itself; a wrong name is found late |
| **C** | **The record states the columns and their types; it is built on B** | The compiler knows the types; the header is checked before the first row; every error has a line and a column | The record must exist |

**Decided: C, with B as its public lower half.**

## 3. How C looks

```kl
import skl.csv { read_csv }

pub record Customer { id: Int, name: String, city: Option<String>, limit: Decimal = 100.0 }

fn convert(source: Path, target: Path) using (files: Files) raises IoError | TextError | CsvError {
    with (input = files.read(source)) {
        files.write(target, output => {
            var start = "["
            for customer in read_csv<Customer>(input, b';', name => name) {
                output.write("{start}\n{format_json(customer.to_json())}".bytes())
                start = ","
            }
            output.write("\n]\n".bytes())
        })
    }
}
```

If a row is wrong, `files.write` keeps the old target ⚙.

```kl
pub fn csv_rows(pieces, separator) -> CsvRows           // InputIterator of CsvRow
pub record CsvRow { line: Int, fields: Vector<String> }

pub fn read_csv(pieces, separator, column_of) -> CsvRecords   // InputIterator of T

pub trait FromCsv { fn from_csv(text: String) -> Option<Self> }

pub enum CsvError: CsvPlace { WrongQuote, WrongCount, MissingColumn, RepeatedColumn, WrongValue }
pub record CsvPlace { line: Int, column: String = "" }
```

### 3.1 The file

- **The separator is always stated,** like the rule of `round`. Nothing is guessed. A wrong one is reported at the first line: `MissingColumn { line: 1, column: id }` ⚙. It is a `Byte`: `b','`, `b';'` or `b'\t'`.
- **Quotes are strict.** One inside of a field without quotes, text behind the closing one, or a missing one is `WrongQuote`. A missing one is reported with the line where the field starts, unless a later quote in the file is found first.
- A field in quotes can contain the separator, `""` for a quote, and ends of lines. Rows end with `\n` or `\r\n`. A byte order mark is left out, also before a quote ⚙.
- **Every row has as many fields as the header,** otherwise `WrongCount`.
- An empty line is skipped, unless there is only one column: there it is an empty value.
- Spaces belong to the field, as in RFC 4180. `" 5"` is no `Int`.

### 3.2 The record

- A column belongs to the field with the same name. `column_of` translates: `name => name == "id" ? "Kunden-Nr." : name`, as in `write_record_as` of `skl.json`.
- **The header is checked before the first row,** also if there is none. A missing column is `MissingColumn`, unless the field has a default value. The default applies only if the whole column is missing, never to an empty field.
- Columns that the record does not have are ignored, as `skl.json` does it. Two columns with one name are an error only if the record reads them.
- **An empty field** is `None` for an `Option`, an empty text for a `String`, and `WrongValue` for everything else. `""` and nothing mean the same (§1.5).
- **`FromCsv` states how a type is read.** The SKL implements it for `String`, `Int`, `Decimal`, `Float`, `Option` and the types of `skl.time`. `Bool` is left out: files contain `true`, `1`, `yes` and `ja`.
- **`1,5` is no `Decimal`.** Whether `1.234` is a small or a large number depends on the country. The program states it with a type of its own: `impl FromCsv for GermanAmount`. This is the same way as for a password in JSON.
- An error contains line and column, but not the value. It could be personal data, and errors end up in logs.

### 3.3 Going on after an error

A `for` ends at the first error. A program that collects the errors of a file calls `next` itself:

```kl
const item = customers.next() catch {
    WrongValue => {
        skipped += 1
        continue
    }
}
```

After `WrongValue` and `WrongCount`, the next call returns the next row ⚙. After any other error, bytes that are no UTF-8 included, it is not known where a row starts, so there are no more rows ⚙.

### 3.4 Left out

- **Writing.** The converter does not need it. The first program that does has to decide about formulas (§1.6).
- **Files without a header** are read with `csv_rows`.
- Comments, other quotes, `\` before a quote, and `\r` alone as the end of a line.

## 4. What the first program shows

### 4.1 Missing in the language: stating only the first type argument

`read_csv<Customer>(input, b';', ...)` was a compile error, because the function has four type parameters: the type of the record, its fields, the errors and the iterator. The program would have had to write all of them, although it knows only the first. Elsewhere, the expected type decides, but the variable of a `for` has none.

| Way | Example |
|---|---|
| The first ones can be stated, the others are inferred | C++: `read<Customer>(input)` |
| A placeholder for each other one | Rust: `read::<Customer, _, _>(input)`, Kotlin: `read<Customer, _>(input)` |
| All or none | Java, TypeScript |

**Decided: the first ones can be stated** (Core §9). In the type checker it takes two changed lines. If one of the others cannot be inferred, the message names it ⚙. A function begins with the type parameters that its callers have to state.

### 4.2 Is the binding to scopes too strict?

Question 1 in `Memory-Model.md` §7. Here it is not ⚙:

- The iterator of the records contains the file and cannot leave the `with`.
- The records can: `with (input = files.read(path)) { return read_csv<Customer>(input, ...).collect() }` is accepted, because a `Vector<Customer>` satisfies `Value`.

No place in the program needed a detour for it. A database cursor is still to be tried.

### 4.3 Memory and speed

- **The memory is constant.** 1,000 and 100,000 rows are converted with the same heap of 16 MB, and all records are right ⚙. After each garbage collection, 8.1 MB are in use, at the beginning as well as later.
- The first attempt failed after a part of the file. The cause was not the module but the interpreter: each `[...]` left the types that it had found out in a list that nobody emptied. Only a long run could show it.
- A row has no limit. If a closing quote is missing, the rest of the file can be read into memory before the error appears.
- The interpreter needs about 3.5 ms per row: 37 s for 10,000 rows, and 67 s with only 16 MB. Most of it goes into the records and `format_json`. This is one more reason for a compiler, not for foreign functions in `skl.csv`.

`convert.kl` is the program, `large.py` writes the file.

### 4.4 Checked

150 files with random fields, among them quotes, separators, umlauts, `€`, `😀` and ends of lines, were cut into pieces of 1 to 7 bytes: all rows were as before ⚙.

## Sources

- [RFC 4180](https://www.rfc-editor.org/rfc/rfc4180)
- [OWASP, CSV injection](https://owasp.org/www-community/attacks/CSV_Injection)
- [Symfony, CVE-2021-41270](https://symfony.com/cve-2021-41270): the recommended character changed over time
