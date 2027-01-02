# Models of Versions

**Draft · 2027-01-02 · decided by the author. Nothing is implemented yet. `Kilan-Core.md` §11.4 has the rules. How a program obtains a package is described in `Package-Models.md`**

Questions: what does `"1.0"` in `[dependencies]` allow, which version is chosen, who decides if two packages disagree, and when is a new version incompatible?

✔ marks what was tried with Cargo 1.100 and Maven 3.9, ⚙ what was tried with the prototype. The rest comes from the sources at the end. The programs are in `docs/measurements/packages`.

## 1. What happened elsewhere

| | Meaning of `1.2.0` | Chosen | Two versions in one program |
|---|---|---|---|
| Maven | a wish | the one nearest to the application, even if it is lower [1] | no |
| Gradle | at least | the highest that is asked for [1] | no |
| Cargo | at least, below 2.0.0 [2] | the newest that is allowed | yes, if they are incompatible [2] |
| Go | at least | the highest that is asked for [3] | yes, the name contains the number: `/v2` [4] |

Four findings:

- **Authors make mistakes with numbers.** On Maven Central, 20.1 % of the releases that should have been compatible were not [5]. Of the 1,000 most used packages in Rust, 17.2 % have had at least one such release [6].
- **Stated minimums are often untested.** Cargo chooses the newest version, so nobody notices if a package states a version that is too old. Of twelve common packages, two do not compile with the lowest versions that are allowed ✔: `tracing-subscriber` and `rayon`.
- **The lowest version is safer, the newest is better tested.** With the rule of Go, somebody must have written down a version before it gets into a program. An attacker who publishes a new version reaches nobody until then. In return, errors in new versions are found later [7].
- **A stated version is forgotten** (example of the author). Spring brings Jackson along, Jackson has a security hole, and the project states the corrected version. Later, Spring itself requires a newer one. Maven does not say that the entry is obsolete, and even lowers Jackson with it ✔:

| Spring Boot | `jackson-databind` stated | In the program | Warnings |
|---|---|---|---|
| 3.1.0 | – | 2.15.0 | |
| 3.1.0 | 2.15.3 | 2.15.3 | |
| 3.3.0 | – | 2.17.1 | |
| 3.3.0 | 2.15.3, forgotten | **2.15.3** | none |

## 2. What breaks a user

A small library was changed in 24 ways, each time with the same program that uses it ⚙ (`changes.py`).

**16 changes break the program:**

| Changed | How |
|---|---|
| Record | a field without a default; a second field, even with a default, because `Circle(1)` needs exactly one; the record becomes opaque |
| Opaque record | a private field that cannot be compared: the type is no longer `Hashable` |
| Enum, union | a variant, a variant of an error, a member |
| Function | a parameter, another type of the result, a bound of a type parameter |
| `raises` | one more error, **and one less**: `nothing here can fail (omit 'catch')` |
| `using` | one more service, even if it has a default |
| Trait | a function without a body |
| `provide` | a second one for the same type |

**7 changes do not:** a new function, a new type, a further field with a default, a `default` function in a trait, `provide` becoming `default provide`, another name of a parameter, and another body of a function.

**1 change is not noticed, but alters the output:** a new function that has the name of a function in a trait of the user. §8 deals with it.

**`kilan api` shows every one of these changes except the new body.** The compiler can therefore decide by itself whether the interface is still compatible. What a function does, it cannot compare. Elm has the same limit: its check ends at the types [8].

## 3. Checking the number

> The first number that is not zero counts incompatible changes. `publish` rejects a version whose number is too small for what has changed.

```text
$ kilan publish dev.example.money
dev.example.money 1.5.0 is not compatible with 1.4.2 (use 2.0.0)
    enum Kind: new variant 'Cheque'
    fn find: no longer raises 'StoreError'
```

- **What is compared:** the interface of all exported modules with the newest version of the same line. 1.4.3 is compared with 1.4.2, even if 2.0.0 exists already. A line is everything from one incompatible version to the next: 1.0.0 up to 2.0.0, or 0.4.0 up to 0.5.0.
- **What is compatible:** declarations that are new, and the changes in §2 that break nobody. Every other difference is incompatible. In doubt, the answer is "incompatible".
- **Types of other packages count with their line.** If a package shows `Money` of `dev.money` in its interface and now requires 2.0 instead of 1.0, it is incompatible itself. If it uses `dev.money` only inside, it is not.
- **A new `provide` function is incompatible,** unless its type is new as well. Otherwise, two could fit. A `default provide` for a type of the package itself that had none is compatible.
- **The author can always choose a larger number.** That is necessary if only the behaviour has changed.
- The difference between the second and the third number has no effect, so it is not checked. What needs more access or replaces a service is no matter of the number, but of `[uses]` and `[replaces]`.
- **`withdraw` compares as well.** If the replacement is not compatible, it says so and asks. A correction that needs an incompatible change must remain possible.
- The SKL is compared in the same way when Kilan is released.

**The price.** Every new variant of an error needs an incompatible version. Rust has `#[non_exhaustive]` for this, which forces users to write an arm for everything else. Then the compiler no longer names the places that do not know the new error. In Kilan, complete errors are a promise of the language, so there is no such way out. §6 shows why an incompatible version costs less here than elsewhere.

## 4. What a number in `[dependencies]` means

> At least this version, and below the next incompatible one.

| Stated | Allowed |
|---|---|
| `"1.0"`, short for `"1.0.0"` | 1.0.0 up to, but without, 2.0.0 |
| `"1.4.2"` | 1.4.2 up to, but without, 2.0.0 |
| `"0.4"` | 0.4.0 up to, but without, 0.5.0 |
| `"2.0.0-rc.1"` | only this one |

- **There is nothing else:** no ranges, no upper limits, no `^` or `~`. An upper limit claims something about versions that do not exist yet. Without it, choosing needs no search: among given requirements of one line, the highest always satisfies all of them. §5.1 deals with requirements that change meanwhile.
- **`add` writes the complete number,** such as `"1.0.3"`, because this is what was tried. `update` raises it.
- **`publish` checks and tests a package with exactly the versions that it states,** not with newer ones from its lock file. A minimum that is too low is found before it reaches anybody (§1).
- **Versions for trying out** have a suffix. Nobody gets one who does not name it, and a version without a suffix cannot be published as long as it requires one with a suffix.
- `"project"`, `"local"` and a directory satisfy every requirement, also those of other packages. `check` shows whether it really fits.

## 5. Which version is chosen

> For each package, the highest version that is asked for. Only `update` takes newer ones.

The application asks for `http` 1.2.0 and `csv` 1.0.3. `http` asks for `money` 1.1.0, `csv` for `money` 1.4.0, and the newest one is 1.6.2:

| | `money` |
|---|---|
| `kilan add dev.kilan.csv` | 1.4.0 |
| `kilan update` | 1.6.2 |
| `kilan update dev.kilan.money` | 1.6.2, all others stay |

- **`add` changes as little as possible.** The package that is named comes in its newest version. What it brings along comes in the version that its author has stated and tested. What is already in the lock file stays, unless a higher version is needed.
- **`update` raises everything,** also what is needed only indirectly. Otherwise, corrections deep inside would never arrive.
- **The three days** (`Package-Models.md` §11) count for everything that is newer than what is stated. Versions that somebody states exist at least as long as the package that states them.
- If a version is `withdrawn` or `blocked`, the next one of its line is taken.
- Packages for tests take part in the choice. With a version of their own, the tests would check something else than what runs.
- If `update` leads to a conflict (§6), it changes nothing and names the way. Packages can then be updated one by one.

### 5.1 The requirements change while choosing

The highest version is right for a given set of requirements. But every version that is chosen has requirements of its own, so the set changes (remark of the author). It can also become smaller: `a` 1.0 asks for `x` 1.3, `b` asks for `a` 1.1, and `a` 1.1 asks only for `x` 1.1. Who looked at `a` 1.0 first must not keep `x` 1.3.

> Choose in rounds: each package gets the highest version that is asked for by the packages which the application reaches with the versions of the round before. It ends when a round changes nothing.

- **The first round starts with the lock file.** What is in there is not lowered within its line as long as the package is needed. If the lock file already fits, the first round changes nothing.
- **All packages of a round change together.** The result therefore does not depend on an order, neither of the files nor of the answers from the store.
- **Conflicts are judged at the end.** A requirement of a version that is not chosen in the end does not count, and neither does a disagreement on the way. `[overrides]` are applied whenever a requirement is read.
- **It ends, unless names form a circle.** When everything that asks for a package is fixed, the package is fixed one round later. In 20,000 invented stores with 12 packages, ten rounds were enough, and in every fourth one, a version of the first round was not the final one ✔ (`resolve.py`).
- **If a state comes back, no version is lowered any more.** A circle can exist over several versions, although no single program has one: `a` 1.0 asks for `b` 1.1, and `b` 1.1 for `a` 1.1, which no longer needs `b`. The rounds then repeat the same four states for ever ✔. Versions that only rise must come to an end, here with `a` 1.1 and `b` 1.1. The price is that a version can be higher than necessary in this rare case.

Go takes another way: every requirement that is found on the way counts, also those of versions that are not chosen [3]. This always ends, but in the first example `x` 1.3 stays, without a package that asks for it.

### 5.2 Entries that are no longer needed

With Jackson (§1), nothing has to be remembered:

| The correction is | What is done | When Spring has caught up |
|---|---|---|
| in the same line | `kilan update dev.jackson 2.15.3`. Only the lock file changes | The higher requirement applies by itself |
| in another line | An entry in `[overrides]` (§6) | `check` reports the entry as an error |

- `update` accepts a version. Otherwise, an urgent correction would have to wait three days, or need an entry in `[dependencies]` that the application has no use for.
- **A stated version never lowers anything,** because it means "at least".
- **An entry in `[dependencies]` can become obsolete, too.** This is the case if the application imports nothing from the package, reaches it without the entry, and another package asks for at least the same version. `update` removes such an entry together with its other changes and names it, `update --check` only names it. It is no error in `check`, because `add` writes the entry before the first `import` exists.

So the compiler watches over every exception that the project has made: `[uses]`, `[replaces]` and `[overrides]` contain nothing that has no effect any more.

## 6. Two packages disagree

**Each package exists once in a program.** With two versions, types no longer fit, although they have the same name ⚙: `expected 'Money', found 'Money'`. Every service would exist twice as well, and an `impl` would count for one of the two. Cargo allows it, but the need is small: of 163 entries in the lock file of a small program, four packages occur twice ✔.

Who wants to offer a new design beside the old one gives it a new name. Go demands this for every incompatible version [4], so every import changes each time, also if nothing that is used has changed.

**Different lines are an error that the application can decide:**

```text
'dev.a' asks for 'dev.money' 1.0.0, the application for 2.0.0
    (if 'dev.a' works with it: "dev.a" = ["dev.money 1.0.0 -> 2.0.0"] in [overrides])
```

```toml
[overrides]
"dev.a" = ["dev.money 1.0.0 -> 2.0.0"]
```

- **The entry replaces the requirement of this one package.** After that, the rule of §5 applies as usual.
- **Both sides are needed** (idea of the author). With only the new version, an entry that raises could later lower without notice: if `dev.a` asks for 3.0.0 after an update, `dev.money 2.0.0` would still apply. Both sides have the meaning of §4, so the entry survives what does not concern it:

| `dev.a` asks later for | `1.0.0 -> 2.0.0` |
|---|---|
| 1.6.0 | still applies: the same line |
| 2.1.0 | an error, because it is no longer needed |
| 3.0.0 | an error, because it was agreed for something else |

```text
app.toml:12:1: this entry is for 'dev.money' 1.0.0, but 'dev.a' now asks for 3.0.0
```

- **Lowering remains possible,** but it has to be written: `3.0.0 -> 2.0.0`.
- **The compiler checks whether it works,** because packages are source code. If `dev.a` uses nothing that has changed, the program runs ⚙. Otherwise, `check` names the place ⚙: `a/a.kl:4:12: 'match' does not cover 'Cheque' (add an arm for it)`. With translated packages, as on the JVM, the same mistake shows up at run time as a `NoSuchMethodError` [1].
- **What stays is behaviour.** That is why the entry is necessary. If the application moves to `dev.money` 3.0.0, the two disagree again, and the question comes again.
- `add` and `update` offer the entry together with access and replaced services, after the check.
- Only `app.toml` and `project.toml` can have the table. A package cannot decide about others, and it cannot be published if its own requirements disagree.

## 7. The version of Kilan

```toml
# project.toml
kilan = "0.3"
```

| | Result |
|---|---|
| The compiler is older | An error that names the version which is needed |
| The compiler is newer | No limit: `check` shows whether it fits |

- **It is a minimum for the whole project.** `publish` writes it into the `package.toml` of each package.
- `add` and `update` leave out packages that need a newer compiler. Cargo has offered this since version 1.84 [9].
- Before 1.0, every version of Kilan can change the language. An upper limit would exclude most packages with each release, although many of them still fit.
- **Open until 1.0:** what happens to old packages if the language changes afterwards, and whether `kilan` loads another version of itself.

## 8. Functions with the same name

A type has a function `describe`, and a trait of the user has one as well. Today the function of the type is called, without a message ⚙. If a library adds one later, the program still compiles and prints something else:

```text
before    100 EUR 200 1 2 1
after     money 200 1 2 1
```

**This is an error,** as it already is for two traits ⚙: `it is not clear which 'describe' is meant`. Core §9 gets this rule.

- Apart from another body, nothing else in §2 can change the output without a message. This closes the gap.
- The new function still counts as compatible. Otherwise, a library could add nothing without an incompatible version. In the rare case, the user gets a message instead of another result.
- The library itself has one such pair ⚙: `Buffer` has functions `at` and `place`, and so have its traits `Forward` and `Writable`. Those of `Buffer` become private, because `buffer[index]` already uses the traits.
- The traits of `skl.inspection` step back, so that an enum can have a function `variant` of its own ⚙.
- Whoever wrote the trait renames its function. If both come from elsewhere, a generic function decides ⚙: `fn through_trait<T: Described>(value: T) -> String { return value.describe() }` calls the one of the trait.

## 9. What it costs

- Kilan will have more incompatible versions than other languages, because errors and services are part of the interface.
- `add` can bring along an older version than necessary. `update --check` names what is newer.
- A single package that has not adapted can hold up `update` for the whole application, until there is an entry in `[overrides]`.
- The check of the number needs the previous version from the store when publishing.
- Behaviour that changes without the interface remains a matter of trust.

## Sources

1. [Gradle, resolution in Gradle and Maven](https://docs.gradle.org/8.2/userguide/dependency_resolution.html), [Maven downgrades a dependency, `NoSuchMethodError`](https://issues.apache.org/jira/browse/MNG-7852)
2. [Cargo, dependency resolution](https://doc.rust-lang.org/cargo/reference/resolver.html)
3. [Go, minimal version selection](https://research.swtch.com/vgo-mvs)
4. [Go, modules from version 2](https://go.dev/blog/v2-go-modules)
5. [Breaking changes in Maven Central, 119,879 updates](https://arxiv.org/pdf/2110.07889)
6. [Violations in Rust, 14,389 releases](https://predr.ag/blog/semver-violations-are-common-better-tooling-is-the-answer/)
7. [Minimal version selection revisited](https://matklad.github.io/2024/12/24/minimal-version-selection-revisited.html)
8. [Elm, limits of the enforced numbers](https://discourse.elm-lang.org/t/semver-enforcement/9263)
9. [Cargo, resolver that knows the version of Rust](https://doc.rust-lang.org/nightly/edition-guide/rust-2024/cargo-resolver.html)
