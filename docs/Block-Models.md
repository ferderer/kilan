# Models of Language Blocks

**Draft · 2027-01-02 · idea of the author: blocks as in [Okygraph](https://github.com/ferderer/okygraph), a backtick switches between text and code. Decided by the author, nothing is implemented yet**

Questions: how do HTML, SQL and texts of several lines get into a Kilan program, and what else does the language lack before it is complete?

⚙ marks what was tried with a throwaway copy of the prototype. The programs are in `docs/measurements/blocks`; `run.sh` repeats everything.

## 1. What Okygraph shows

Okygraph has two concepts: a backtick switches between Java and HTML, and braces output an expression. It translates a template in one pass over its tokens, without a tree. What comes out is a sequence of calls:

| In the template | In Java |
|---|---|
| `<p>Hello ` | `html("<p>Hello ")` |
| `{user.name}` | `write(user.name)` |
| `` `for (var f : foods) {` `` | the same code |

Loops, conditions and layouts are therefore ordinary code, and the compiler of the host language checks the types. The old draft of Kilan (§13) had compiler plugins in a sandbox instead. They are not needed: nothing in this table depends on HTML.

## 2. What other languages do

| Language | How | What it means for Kilan |
|---|---|---|
| **C#** | The compiler turns an interpolated string into calls of `AppendLiteral` and `AppendFormatted` on a type that the library defines [1] | The same two calls as in Okygraph, for any purpose |
| **Python 3.14** | A literal `t"..."` yields an object with the texts and the values; an earlier version with a name before the string was given up [2] | One value, but no loops inside |
| **Java** | Templates were previewed twice and withdrawn in JDK 23. The main criticism: creating a template and processing it were one feature instead of two [3] | The language should only separate text from values. What happens to them is a matter of the library |
| **Go, `html/template`** | Recognizes in which context of HTML a value stands and escapes accordingly; branches must end in the same context [4] | The check is possible, but Go makes it when the program runs |
| **Go, `templ`** | Own files, translated to Go code that writes into an `io.Writer` [5] | Writing directly works, with the price that a page can be incomplete after an error |

## 3. The block processor

The author proposed the trait, the choice through `using` and the texts as values. An earlier version had a name before each backtick, as in `` html`...` ``; it is not needed.

```kl
fn food_view(foods: Vector<Food>) using (user: Principal, html: Html) raises IoError {`
    <p>Greetings {user.name}!</p>
    <ul>
    `for food in foods {`
      <li>{food.name}: {food.protein} g</li>
    `}`
    </ul>
`}
```

**A backtick switches between code and text.** The text goes to the block processor of the function, and what stands in braces as well ⚙:

```kl
pub trait BlockProcessor<T, E> {
    fn text(self, text: String) raises E        // the text as it stands in the program
    fn value(self, value: T) raises E           // what stands in braces
    default fn parse(pieces: Vector<Piece>) -> Vector<Piece> | Mistake { return pieces }        // §5
}

impl<T: ToHtml> BlockProcessor<T, IoError> for Html { ... }     // every type with 'ToHtml'
impl BlockProcessor<Parameter, none> for Query { ... }          // what a database accepts
```

- **The processor is a service.** A function with text needs one in its `using`, or stands in a `with` that gives one. The signature therefore says what the text is.
- **The innermost one receives the text.** Two in the same `using` are an error ⚙. This rule is new: for other services, a value with another name does not hide the outer one (Core §12.2).
- Code between backticks can contain everything that Kilan has: `for`, `if`, `match`, `const`, calls.
- In the text, only `` \` `` and `\{` are escapes. Every other backslash stands for itself, as in Okygraph.
- An expression in braces follows the rules of §2 of Core: no braces inside. It may continue on the next line.

After the compiler has chosen the processor, `text` and `value` are ordinary calls. The trait needs nothing new from the type system ⚙. It did uncover a mistake in the compiler: with `impl<T: ToHtml> BlockProcessor<T, IoError> for Html`, nobody checked the condition on `T`, and a `Bool` in a text failed only at run time. The correction is on a branch of its own.

### 3.1 Only the compiler calls `text` and `value`

`html.text(comment)` looks harmless, because functions with this name escape the text in many libraries. Here it would do the opposite.

As with `cleanup` (Core §12.6), no program calls these two. `text` then receives only what stands in the source, never the input of a user. A package that wants to offer a way around the escaping gives it a name of its own, such as `html.raw(markup)`. A search for `.raw(` finds all places.

### 3.2 SQL

```kl
fn search(db: Database, name: Option<String>, at_least: Int) -> Vector<Customer> raises SqlError {
    return db.all(customer, () => {`
        select id, name
        from customer
        where id >= {at_least}
        `match name {
            Some(wanted) => {`
          and name = {wanted}
            `}
            None => { }
        }`
        order by id
    `})
}
```

- The type of the callback supplies the processor: `write: fn() using (Query)`, a rule that exists already (Core §12.5).
- `value` writes a `?` and keeps the value as a parameter. With H2, a search for `x' or '1' = '1` finds the customer with this name and nobody else ⚙.
- Parts that depend on a condition, the usual reason for a query builder, are ordinary code.
- A function can read with SQL and write HTML. Each text reaches the right processor, because the callback is the inner scope ⚙.

### 3.3 Texts as values

Where an expression is expected, backticks are a `String`, also over several lines ⚙:

```kl
const usage = `
    usage: kilan <command>

      check   finds mistakes
`
```

- The place decides: after `=`, `return`, an operator, a comma or an opening bracket stands a value, at the start of a statement stands text for the processor. The lexer sees this from the token before.
- It contains expressions in braces like every string, but no code.
- **It does not open a hole for SQL.** The functions of the database expect a callback, not a `String`: `expected 'fn() using (Query)', found 'String'` ⚙.
- Whoever forgets `return` gets an error, because the function has no processor ⚙.

Two rules decide for both forms which spaces belong to the text:

1. Each line loses the indentation of the line in which the text starts, and one level more.
2. A line in which only code or only the backtick stands writes nothing, not even its end.

A first version also removed a level for each `for` and `if`. It destroyed the indentation of the HTML, because the author of a template does not indent the text there ⚙.

### 3.4 Components and layouts

They need nothing of their own ⚙:

```kl
fn layout(title: String, body: fn() raises IoError) using (html: Html) raises IoError {`
    <title>{title}</title>
    <main>
        `body()`
    </main>
`}

impl ToHtml for Badge {
    fn write_to(self) using (html: Html) raises IoError {`<sl-badge>{self.text}</sl-badge>`}
}
```

`{badge}` then writes a `Badge`. A type without `ToHtml` is an error at its place in the template ⚙.

### 3.5 What it costs

- An editor cannot see from a backtick alone which language follows. It needs the type of the processor, so colours for HTML and SQL come from a language server, not from a simple list of patterns.
- In `db.all(customer, () => {...})`, the reader sees only from the content that the text is SQL. The type is in the signature of `all`.
- `raises IoError` is part of the signature, because writing can fail. A processor that collects the page in memory does not need it. Both are possible.

## 4. Is it right?

- A page with a layout, a condition, a loop and a component was written for Okygraph and for Kilan. Both programs write the same page, apart from the indentation ⚙.
- Errors point to the place in the template: a misspelled field, a missing `raises`, a value that cannot be written ⚙.
- One message is bad: if the last backtick is missing, the text continues until the next one, and the errors appear there.
- All 656 tests of the prototype pass with the change ⚙. A program without a backtick is not affected.
- The trial changes the lexer by about 140 lines and the rest by about 50, `<` of §7 included. The real implementation needs a node in the tree, because the formatter must not touch the text. That `text` and `value` cannot be called is not built yet.

## 5. HTML must be parsed

### 5.1 Why escaping is not enough

Escaping `&`, `<`, `>`, `"` and `'` is right in a text and in an attribute with quotes. Count in the templates of Gitea, 623 files with 10,950 values:

| Place | Share | One escaping is enough |
|---|---:|---|
| Text | 62.5 % | yes |
| Attribute with quotes | 27.0 % | yes |
| Start of a URL | 9.8 % | yes, except for an address such as `javascript:` from a user |
| `<script>`, `onclick`, `style`, name of a tag or attribute, attribute without quotes, comment | 0.6 % | **no** |

The last row is rare and dangerous: there, a value can become code.

The author named a second reason. A block that only knows text and values cannot leave out an attribute without a value, or write `required` without one. A plugin that parses HTML could.

### 5.2 The processor parses while the program is compiled

The compiler runs Kilan anyway and knows which functions do not reach the outside world. So the plugin is an ordinary function of the processor, `parse`:

```kl
pub type Piece = Text | Hole | Code
pub record Text { text: String }
pub record Hole { function: String = "value", name: String = "" }
pub record Code                                 // here stands code between two backticks
```

It receives the pieces of a block in the order of the source, and returns them with two kinds of changes: another text, and another function for a value. The compiler then generates the calls from the result ⚙:

| In the program | After `parse` |
|---|---|
| `<input name="{field.name}" required="{field.is_required}">` | `text("<input")`, `attribute("name", field.name)`, `attribute("required", field.is_required)`, `text(">")` |
| `<a href="/blog/{slug}">{title}</a>` | `text("<a href=\"/blog/")`, `part(slug)`, `text("\">")`, `value(title)`, `text("</a>")` |

`attribute` and `part` are functions of `Html`. Because the name and the quotes are no longer in the text, `attribute` decides about all of it ⚙:

| Value | Output |
|---|---|
| `"St. \"Ada\""` | ` value="St. &quot;Ada&quot;"` |
| `""` | ` value=""`, because an empty text means something, as in `alt=""` |
| `true`, `false` | ` required`, nothing |
| `None` | nothing |

- **The types differ by place.** `attribute` requires `ToAttribute`, `value` requires `ToHtml`. A component in an attribute is a compile error ⚙: `'Badge' does not implement 'ToAttribute'`.
- **Mistakes of the markup are found while compiling** ⚙: a value in a handler, in `<script>`, in a comment or as a name, and an attribute without quotes. The last row of the table above is covered.
- **At run time, nothing is parsed.** Following the context there would cost 40 µs for a page of 20 KB, where writing it takes 6 µs.
- The parser has 130 lines of Kilan, `Html` with its traits 76.

### 5.3 Why this is not a plugin system

- `parse` must be pure, and the compiler stops it after a limit of steps. The result is remembered by the hash of the block, as for a `test`.
- It sees the pieces of one block: no types, no other code, no files.
- It returns as many pieces as it got, in the same order. It cannot add a call, leave out a value or change an expression. So every value of the program is still evaluated exactly once, in the order of the source.
- What it chooses are functions that exist. The compiler checks each call like one in the program.

### 5.4 Limits

- An attribute whose value contains code, such as an `if` between the quotes, stays text, and its values go to `part`. It cannot be left out as a whole. With an `Option` as its only value it can.
- The pieces come in the order of the source, without the branches. This is enough in practice: read like this, all 623 files of Gitea end outside of a tag.
- `javascript:` in an address is not handled by the trial. `attribute` knows the name, so it can check the value of `href` there.
- For SQL, `parse` could check parentheses. Whether a table exists, it cannot know.
- **In the trial, two scripts stand for the compiler.** They let it write down the pieces, run `parse` with the interpreter and compile again with the result. The compiler itself must check the processor first, then the functions with its blocks.

## 6. What does not belong into blocks

CSS, JavaScript and JSON are full of braces, and each `{` would need a backslash. Okygraph keeps them in files of their own, and Kilan should, too.

## 7. The other gaps of the language

| Point | Today | Decision |
|---|---|---|
| **Comparison for own types** | `Version(1) < Version(2)` is an error, although `Version` is `Comparable`. So are two values of `skl.time` | All six operators stand for a trait, see below ⚙ |
| **Two imports with the same name** | An error without a way out | `as` in the import, see below ⚙ |
| **Union of two types with the same name** | `Paid \| Paid` from two modules is accepted. `type_name()` is `Closed \| Open \| Paid \| Paid` ⚙, and JSON could not be read again | Such a union does not satisfy `UnionInfo`. Only who asks for the names gets the error. An alias does not help, because it belongs to a file and not to the type |
| **Field of type `Int \| Shape`** | The `impl` for `Shape` no longer applies, because the union becomes `Int \| Circle \| Square` | Stays so. A record around `Shape` solves it |
| **`catch` for blocks** | Core §1 calls it "later", Core §10.2 says that there is none | Remove it from §1. A function does the same |
| **`spec`** | An idea of the old draft, without rules | Remove it. `test`, `verify` and `assert` exist; a proof tool would be a project of its own |
| **`Array<T, 7>`** | Later | Stays later. It can be added without breaking a program |
| **Rules for modules** (Core §11) | Candidate | Confirm after C3, as planned |

**All comparisons are uniform.** `==` and `!=` stand for `equals` of `Equatable`, as today. `<`, `<=`, `>` and `>=` stand for `compare` of `Comparable`, also in generic code. Numbers, characters and bytes keep their meaning.

The first two do not follow from `compare`. In Core §9, customers are ordered by their name: two customers with the same name are `Equal` in the order, but not the same customer. With one trait for all six, one of them would vanish from a `Set`. What must hold is the other direction: equal values are `Equal` in the order.

**Aliases.** Until now, two equal names had to be solved at the source. With packages of others this is no longer possible. Ten well-known Java libraries have 7,596 public names, and 33 of the 45 pairs share at least one, such as `Cache`, `Query` or `Parser` (`names.py`). `type OtherPaid = Paid` in a file of its own helps only by half: it names the type, but cannot create a record, take one apart in a pattern, or rename a function ⚙.

```kl
import dev.a { Paid, open }
import dev.b { Paid as OtherPaid, open as open_other }
```

- The alias holds in this file and everywhere there: types, creation, patterns, calls ⚙.
- **An alias is allowed only if the name is taken otherwise**, by another import or a declaration of the file. Otherwise everybody would rename by taste, and a name could no longer be found by a search. If the reason vanishes, the alias becomes an error, as with `[overrides]`. This part is not tried.

Not part of the language are graphemes and time zones (library) and rules for the architecture (tool).

## 8. Decisions

1. `BlockProcessor` with `text` and `value`, chosen through `using`; the innermost one receives the text (§3).
2. Only the compiler calls `text` and `value` (§3.1).
3. Backticks as a `String` where an expression is expected, and the rules for spaces (§3.3).
4. `parse` of the processor runs while compiling and may change texts and choose functions (§5).
5. The four operators of order stand for `compare`, `==` stays with `equals` (§7).
6. `as` in imports, only for names that are taken (§7).
7. A union with two equal names does not satisfy `UnionInfo` (§7).
8. `spec` and `catch` for blocks are removed, `Array<T, 7>` stays later (§7).

## 9. When the language is finished

**Decided.** There are two stages:

1. **Complete:** no rule is open any more. Something new is added only if a real program fails without it.
2. **Frozen, with version 1.0:** after the web server (C5) and the second backend (D2). From then on, no update breaks an old program.

The first stage is reached when Core describes the points of §8 and the rules for modules are confirmed. The second one waits for what can still show mistakes: the implementation of C3, a program in which blocks, tasks, cancellation and resources meet, and a platform that is not the JVM.

## Sources

1. [C#: interpolated string handlers](https://learn.microsoft.com/dotnet/csharp/whats-new/tutorials/interpolated-string-handler)
2. [PEP 750: template strings](https://peps.python.org/pep-0750), [PEP 501 on the change from tagged strings](https://peps.python.org/pep-0501/)
3. [What happened to Java's string templates?](https://nipafx.dev/inside-java-newscast-71/)
4. [Go: html/template](https://pkg.go.dev/html/template), [its errors](https://go.dev/src/html/template/error.go)
5. [templ](https://templ.guide/llms.md)
6. [Okygraph](https://github.com/ferderer/okygraph), its decisions 0038, 0039, 0047, 0092 and 0118
7. [Gitea, templates](https://github.com/go-gitea/gitea), state of 2027-01-02
