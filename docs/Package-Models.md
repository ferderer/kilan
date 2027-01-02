# Models of Packages

**Draft · 2027-01-02 · how a program obtains a package is decided by the author. Nothing is implemented yet. `Kilan-Core.md` §11 has the rules. `Version-Models.md` describes the choice of versions. `Foreign-Models.md` the connection to other languages. §14 lists what follows**

Questions: where does a package come from, who owns its name, what guarantees its content, and what may it do?

✔ marks what was tried with a real implementation (Go 1.27, Cargo, Node 22), ⚙ what was tried with the prototype. The rest comes from the sources at the end. The programs are in `docs/measurements/packages`.

## 1. What happened elsewhere

### 1.1 Three models

| Model | Examples | What happened |
|---|---|---|
| The address is the name | Go, Deno, Swift | Go put a mirror and a database of checksums in between [1]. Deno added a registry, because addresses led to duplicates and failed when a server was down [2] |
| A registry assigns the name | npm, crates.io, Maven Central | Since version 12, npm accepts packages from Git and from addresses only on request [3]. Cargo replaced its index in Git by files over HTTP [4] |
| The hash is the identity | Zig, Roc | The address is one of several possible places [5]. Nobody knows centrally which versions exist |

Go, Deno and Cargo moved towards the same point: files that never change, fetched over HTTP, separate from the place where the code is written.

### 1.2 Git as the source

The same 28 modules, three runs ✔:

| | Mirror | Git |
|---|---|---|
| Time | 2.2–2.3 s | 43–49 s |
| Additional data | none | 73 MB |

Part of this is the way in which Go uses Git; a shallow clone of one package took 0.5 s, its archive 0.03 s ✔. Three more reasons count against Git:

- **Tags move.** A forged BoltDB for Go was published, then its tag was set to harmless code. Whoever looked at the repository saw nothing [6].
- **Generated archives change.** In January 2023, GitHub compressed them differently, and builds that compared checksums failed [7].
- **It does not fit.** In Kilan, a directory is a package, not a repository. Git would need an address, a directory and a tag.

### 1.3 Names

- **A flat space of names is hard to leave.** Rust has discussed namespaces since 2014 and accepted a proposal that is not fully implemented [8].
- **Models invent names.** Five of them named packages that do not exist in 4.6 to 6.1 % of the cases, and 53 names were the same for all five [9]. Whoever registers such a name is installed. Below a domain of somebody else, this is not possible.
- **Domains expire.** A study considered 18 % of the examined domains behind Maven packages open to a takeover. The operator disagreed, but blocked the accounts [10].

### 1.4 Attacks

- **Code that runs while installing** was the way of the npm worms of 2025 and 2026 [3].
- **Stolen accounts** make signatures worthless: the worm published versions with a valid proof of origin [11].
- **Most attacks are short.** Of ten, seven were over within twelve hours, one after about three days [12].

## 2. Overview

1. **Name and place are separate.** Code and `[dependencies]` contain only names.
2. **A store is a tree of files** that any web server, and any directory, can offer. It is the same on every level: on one computer, in a company, for the world.
3. **A checksum fixes the content.** From where it came no longer matters.
4. **Source code is delivered.** What is checked is what runs.
5. **The application decides** what a package may access.

It is the model of Maven with three differences: a name belongs to exactly one store instead of several that are searched one after the other, packages are source code, and nothing has to be installed inside of a project.

## 3. Projects, applications, modules and packages

| Term | Meaning | File | Can be used | Version |
|---|---|---|---|---|
| **Module** | a directory | – | as Core §11 says | none |
| **Named module** | a module with dependencies of its own | `module.toml` with a `name` | in the whole project | none |
| **Package** | a module for everybody | `package.toml` with a `name` | everywhere | its own, or the common one of the project |
| **Application** | a program | `main.kl`, settings in `app.toml` | by nobody | §14 |
| **Project** | what is developed together | `project.toml` | – | – |

- **Every package is a named module.** What this document says about named modules applies to packages as well.
- **The name of the file decides.** A named module becomes a package when its `module.toml` is renamed to `package.toml`. Nobody does that by accident, and a list of files shows what a project publishes.
- **A package cannot depend on a module that is none.** Nobody outside could compile it. `check` reports this, not only `publish`.
- A package without code is possible. It names its dependencies and thereby selects services, like a starter of Spring Boot.
- `public = true` keeps its meaning from Core §11: it makes a module without a name visible in the whole application, named module or package to which it belongs. Together with a `name` it is an error, because such a module is visible in the whole project anyway.

How Negotex, a project with several libraries and applications, could look:

```text
negotex/
    project.toml
    project.lock
    runtime/api/package.toml         package dev.negotex.runtime.api
    runtime/kafka/package.toml       package dev.negotex.kafka
    ops/engine/module.toml           module dev.negotex.ops.engine
    apps/cli/
        main.kl
        app.toml
        app.lock
```

### 3.1 The border of a project

Idea of the author: a name of its own for each kind of file.

> A directory belongs to the nearest `project.toml` above it. Without one, an application or a named module is a project of its own.

With one name for all files, the project would be the topmost directory with a `module.toml`. A project could then change its stores, its versions and its permissions because somebody cloned it into another one, or because a forgotten file lies in the home directory. Two tools that search upwards have this problem ✔: an independent project below a foreign workspace is rejected by Cargo ("believes it's in a workspace when it's not") and by Go ("not one of the workspace modules").

- A directory with a `project.toml` is a border in both directions. The project around it neither finds its modules nor checks them.
- A repository should have a `project.toml`, even an empty one. Without it, it still belongs to a project that happens to be around it.

**What a command works on** follows from the directory in which it is called. Settings always come from the project.

| Called in | `check`, `test` and others work on |
|---|---|
| the directory of the project | everything |
| an application | the application, with `app.toml` and `app.lock` |
| a named module, such as `ops/engine` | this module, with `[uses]` and the lock file of the project |
| a directory below | the application or named module to which it belongs |

- Modules of the project on which it depends are checked as well, but their tests do not run.
- This matters for applications: a module can get other versions there than in the project, because each has its own lock file. It can be right in one and wrong in the other.

### 3.2 Who decides what

| Setting | `project.toml` | `app.toml` | `package.toml` | `module.toml` |
|---|---|---|---|---|
| `[sources]`, common `version`, `kilan` | ✓ | | | |
| `name`, `export` | | | ✓ | ✓ |
| `[java]` | | | ✓ | ✓, with `name` |
| `version`, `include` | | | ✓ | |
| `public` | | | | ✓, without `name` |
| `[dependencies]`, `[test-dependencies]` | | ✓ | ✓ | ✓, with `name` |
| `[uses]`, `[replaces]`, `[overrides]` | for modules that belong to no application | ✓ | | |
| Lock file | `project.lock`, likewise | `app.lock` | | |

- Each file contains only what fits its kind. The table `[package]` is no longer needed.
- A directory can contain `project.toml` and one of the others, for example for a single application or a single library.
- A directory has only one of `app.toml`, `package.toml` and `module.toml`. A tool that others also use as a library gets two directories.
- Applications are updated and delivered one by one, so each has its own lock file. With a common one, two projects that need different versions cannot be together [13], and nobody can pack one application alone [14].
- A module of an application is named from the directory of the application. Applications share code only through named modules.
- Of a dependency, only its `package.toml` or `module.toml` counts, without `[test-dependencies]`.

```toml
# project.toml
version = "0.2.0"

[sources]
"de.firma" = "https://packages.firma.de"
```

```toml
# package.toml
name = "dev.negotex.kafka"

[dependencies]
"dev.negotex.runtime.api" = "project"
"dev.kilan.net" = "1.0"
```

```toml
# app.toml
[dependencies]
"dev.negotex.kafka" = "project"
"dev.kilan.csv" = "1.0"
"dev.kilan.http" = "1.0"

[test-dependencies]
"dev.kilan.testing" = "1.0"

[uses]
"dev.kilan.http" = ["skl.time.Clock", "dev.kilan.net.Network"]
"dev.kilan.net" = ["foreign"]
```

TOML stays, limited to tables, texts and lists. JSON has no comments and took 300 instead of 195 characters for the same content.

## 4. Names and imports

> A module is called like the nearest named module above it, followed by the path inside of it. Without one, the name starts at the directory of the application.

```kl
import dev.negotex.runtime.api { Transport }     // also inside of the module itself
import dev.kilan.http { Request }
import users { User }                            // a module of the application
```

- **The line stays the same wherever the package is:** in the project, installed, or in a store. Today a name is the path from the root, so a directory that is taken out no longer finds its own modules ⚙.
- Paths from the named module would leave the module itself without a name. In the SKL, 24 of 27 files below the root import something from it.
- Short names, stated with the dependency, were left out: the same package would have another name in every program.
- Two modules with the same name in one project are an error, as is a name that fits into two named modules.
- Names without a dot belong to the compiler. The SKL is called `skl`.
- A name consists of small letters, digits, `_` and dots. Since an import contains the whole name, a hyphen would be a minus there ⚙. A hyphen in a domain becomes `_`: `foo-bar.com` owns `com.foo_bar`. A domain cannot contain a `_`, so this is unambiguous.
- **Only what stands in `[dependencies]` can be imported,** in applications, too. Who imports `Money` from `money` names `money`, even if another package brings it along.
- Named modules cannot depend on each other in a circle. Only `[dependencies]` count for this.
- An `impl` stays in the module of the trait or of the type (Core §9), also between packages. A record of one's own around the foreign type is the way out.

**Ownership.** In the central store, a name belongs to whoever proves to own the domain, `kilan.dev` for `dev.kilan`. The domain counts only for the first package; afterwards the name belongs to the account, so that an expired domain hands over nothing. Without a domain, `io.github.<name>` is possible.

## 5. Where a package comes from

The value in `[dependencies]` says it:

| Value | The package comes from |
|---|---|
| `"1.0"` | a store |
| `"project"` | the project |
| `"local"` | this computer, where `kilan install` has put it |
| `"../guard4j"` | a directory, for working on both at once |

- A module of the project can only be stated as `"project"`. A number would have no effect and become outdated.
- `"project"`, `"local"` and a directory in an application hold for the whole program, also for packages that need the same one indirectly. A number is one requirement among several (`Version-Models.md` §5).
- If it is missing, the message says what to do: `'dev.guard4j' is not installed on this computer (run 'kilan install dev.guard4j' where its source is, or state a version)`.

**Stores.** Without an entry in `[sources]`, `https://packages.kilan.dev` applies.

- The longest name that fits decides, compared at the dots: `dev.kilan` covers `dev.kilan.http`, not `dev.kilanx`.
- `"*"` replaces the central store, for example by a mirror of the company.
- **There is never a second store for a name.** If several were searched, somebody could offer `de.firma.tariff` in the central one and push aside the one of the company.
- A store can be a directory: `"*" = "file:///srv/packages"`.
- Credentials are in `~/.config/kilan/` or in the environment, never in a file of the project.

**Trying out a library before its release.** `kilan install` in its source, `"local"` in the projects that try it, and a version after the release. The installed state does not change while the library is being worked on.

- **After installing again, the projects use the new state without any command.** `"local"`, `"project"` and directories stand in no lock file, so there is nothing to update. Only if the new state needs other packages, more access, or replaces a service, `check` reports it and names the command.
- Such a project gives the same result only on this computer. On another one, `check` reports that the package is not installed.

A file for each user with paths was examined: it needs no change in the project, but the source would always have to be in a usable state.

## 6. The store

```text
dev.kilan.http/
    versions
    1.0.3/package.toml      for the choice of versions, without loading the rest
    1.0.3/package.zip
```

`versions` has one line for each version:

```text
1.0.3 2027-01-02 sha256:005929fa4be5…
1.0.2 2026-12-20 sha256:7c1e44b09d2a… withdrawn "rounds amounts to whole numbers" use 1.0.3
```

- A version never changes and is never replaced.
- Only the central store needs a server, for uploading and searching. No command except `publish` and `withdraw` depends on it.
- One request for all packages would be faster for large projects ✔, with 100 ms to the server and back:

| | Files, first time | Files, unchanged | One request |
|---|---|---|---|
| 40 packages | 0.31 s | 0.21 s | 0.21 s |
| 200 packages | 1.54 s | 0.32 s | 0.21 s |

An IDE therefore never asks the store, but calls `kilan update --check`. One request can be added later without changing any IDE.

### 6.1 What the archive contains

Only what somebody needs who uses the package (idea of the author: a list of what is taken, not of what is left out):

| | |
|---|---|
| Code | all `.kl` files, `package.toml`, and each `module.toml` |
| Files that the code needs | what the patterns in `include` name |
| Licence | `LICENSE` and `NOTICE`, with any ending |
| Description | `README.md` of the package, for its page in the store |

```toml
# package.toml
name = "dev.kilan.web"
include = ["templates/**", "pages/**/*.html"]
```

- **Not taken:** everything else. That includes `project.toml`, which can name the stores of a company, and the files of tests, unless a pattern chooses them. The back door in xz was hidden in such files [16].
- **What is forgotten is noticed.** With a list of exceptions, a forgotten entry publishes too much, and nothing can be deleted afterwards. With `include`, a file is missing, and the next version contains it.
- **Tests are taken**, because they stand beside the code in the same files. Nobody runs them in a dependency, so they do not need their files.
- **The licence does not have to be listed.** Most licences require that it accompanies every copy. With `include = ["src/"]`, Cargo leaves out `LICENSE` without a word, npm always takes it ✔. If the package has none, the one of the nearest directory above is taken, up to the project, so that one file is enough for all packages of a project.
- The central store rejects a package without a licence, because nobody would be allowed to use it. Stores of companies do not.
- **Everything in the archive must be committed**, otherwise `publish` names the files, also if Git ignores them. Then everybody can calculate the checksum from Git. Changes in other files do not matter. `install` takes the files as they are, because trying something out must not require a commit.
- Before it asks for confirmation, `publish` lists the files with their sizes.

**Patterns in `include`** (idea of the author). With directories alone, a template could not stand beside the code that uses it, without taking everything else there as well.

| Pattern | Chooses |
|---|---|
| `zones.txt` | this file beside `package.toml` |
| `pages/*.html` | the files directly in `pages` |
| `pages/**/*.html` | also those in all directories below |
| `templates/**` | everything in `templates` and below |

There is no common meaning that could be adopted. With `index.html`, `pages/list.html`, `pages/login/form.html` and a hidden `pages/login/.secret.html`, the same pattern chooses ✔:

| | Cargo | npm | Git | Java |
|---|---|---|---|---|
| `*.html` | all 4 | 1 | all 4 | 1 |
| `**/*.html` | all 4 | all 4 | 3, without `index.html` | 3, without `index.html` |
| `pages/*.html` | 1 | 1 | 3 | 1 |
| `pages` | 3 | 3 | 3 | none |

Therefore:

- A pattern starts at the directory of the package and uses `/` on every system. `..` is an error, and upper and lower case are always different.
- `*` stands for any part of a name, `**` for any number of directories, also for none. There is nothing else, in particular no `!` for exceptions: this would be a list of exceptions again.
- **Neither of them chooses hidden names**, as in a shell. Who wants one writes it: `.well-known/**`. In the trial, all four tools took `.secret.html` with `pages/**`.
- **A pattern that chooses nothing is an error.** Cargo and npm say nothing ✔. The same applies to the name of a directory: `'pages' is a directory (write 'pages/**')`.
- Applications, named modules and packages below are never chosen.

**Why source code:**

| Variant | For it | Against it |
|---|---|---|
| **Source code** | Readable; what is checked is what runs; one archive for all backends | Every user checks and translates it |
| Translated | Fast | One archive for each backend. Translating the whole program (`Backends.md`) needs the bodies of functions |
| Intermediate form | One archive for all backends | The format must never change. Scala had to abandon release 3.3.2 because of its format, after the files were published for good [15] |

Checking the SKL with its 3,310 lines takes 0.17 s in the warm prototype ✔. A local cache of results can reduce this without changing the archive. Hiding source code is no goal: bytecode can be decompiled as well.

### 6.2 The checksum

SHA-256 over the sorted list of file names and their checksums, not over the archive:

| The SKL, packed twice ✔ | Archive | Content |
|---|---|---|
| Compression level 6 | `dbd57558…` | `005929fa…` |
| Compression level 9 | `f0d70e59…` | `005929fa…` |

- It costs 0.25 s for 6,146 files with 189 MB ✔.
- Whoever has the project can calculate it from Git and compare. What activated the back door in xz was only in the published archive, not in Git [16]. `publish` replaces `"project"` and adds the common version; this is unambiguous, so that `kilan` can repeat it.

## 7. The lock file

One line for each package from a store, also for indirect ones, and nothing else:

```text
dev.kilan.http 1.0.3 sha256:005929fa4be5…
```

- **A package that is missing in it is an error** for `check` and all other commands, which name the command that adds it: `'dev.kilan.http' is not in app.lock (run 'kilan add dev.kilan.http')`. A line that is no longer needed is ignored; the next `add` or `update` removes it.
- **A different checksum is always an error.** There is no option to ignore it; who wants the change removes the line.
- **It does not name the source.** That follows from `[sources]` and does not matter for the content. npm stores the address, and a pull request can exchange address and checksum together in a file that nobody reads [17].
- At the first time, there is nothing to compare with, and the store is trusted once. Go closes this gap with a public database [1]; the central store can offer one later.
- **The version of Kilan is not in it.** The SKL comes with the compiler, so it does influence the result. But it is a decision for the whole project, not something that was loaded, and a newer compiler must not make every lock file invalid. It is in `project.toml` (`Version-Models.md` §7).
- **Neither are backends that were checked.** Such a result changes with the code, not with the dependencies. The results of tests are in `.kilan/green`. Whether a package offers its foreign functions for a platform is found out by the compiler.
- Checksums beside the file, as with Maven, only show that it was transferred correctly [18].
- **Signatures of authors are left out.** Maven Central requires them, Maven does not check them [19]. PyPI removed them, because 30 % of the keys could not be found [20].

### 7.1 Loading

| | Result |
|---|---|
| Loading what is in the lock file | fixed by the checksum |
| Choosing a package or a version | depends on the time, changes files |

- `check`, `run`, `test`, `verify` and `api` load what is missing, and never change settings or lock files. Only `add` and `update` do. Go separated the two in version 1.16, after commands such as `build` had changed files on their own [21].
- **Loading never runs code.** There are no scripts for installation.
- Packages are in a common cache, unpacked and protected against writing: `~/.cache/kilan/packages/dev.kilan.http/1.0.3-005929fa/`. They are checked once, when they are unpacked.
- With everything in the cache, no network is needed.

**Who notices that a version was withdrawn or blocked?**

| Command | Reads `versions` of |
|---|---|
| `add`, `update`, `update --check` | all packages in the lock file |
| any other, when it loads a package | this package |
| any other, with everything in the cache | none |

- If a blocked version is found, it is removed from the cache and remembered as blocked. From then on, `check` fails for every project on this computer, also without the network.
- `update --check` ends with 1 if a blocked version is in use, otherwise with 0, also if there is something newer. A build server calls it, an IDE does so regularly.
- **The price:** who never calls one of these commands does not notice. If `check` asked every time, it would need the network, and its result would depend on the day.

## 8. What a package may access

Access to the outside world needs a service, so a signature shows it. This is not enough ⚙: a package offers `Greeter`, its `provide` function requires `Files`, and the application requires only `Greeter`. The program runs, and nothing tells that files are involved.

**`[uses]` states for each package from outside what it may access.** Without an entry, this is nothing. The compiler finds out what is needed and shows the way:

```text
app.toml:2:1: 'dev.kilan.tls' needs 'skl.files.Files' (add it to 'uses', if you agree)
    required by dev.kilan.http, required by the application
```

- `add` and `update` show what is needed, ask, and write the entry (§9.2). Without an answer, nothing changes: `update` keeps the old version. Less than 2 % of the updates of Go packages need something new [22], so the question is rare enough to be read.
- Modules of the project need no entry. Installed packages do, like those from a store: it is then already visible while trying them out.
- What the application itself passes, such as a callback that reads a file, does not count.
- An entry that is not needed is an error. Otherwise, a later version could use it without a question.

### 8.1 Whose entry it is

An entry belongs to the package whose own signatures name the service, also if the application needs it only indirectly.

`a` and `b` both require the service `Settings` of `c`, and only `c` requires `System` ⚙:

```text
application ─┬─> a ─┬─> c ──> System
             └─> b ─┘
```

| | Entries | If `b` is removed |
|---|---|---|
| For each direct dependency, including what it brings along | `a` and `b`, the same twice | one must be removed |
| **For the package that requires it** | `c` | nothing changes |

- **A permission for a path would mean nothing.** `c` exists once in the program, and its service is built once. If it may access `System` for `a`, it can do so for `b` as well. Two entries could contradict each other, and only one of them would be true.
- **No package can hide behind another one.** Whoever calls a function that needs `System` must name it in its own signature, otherwise it does not compile ⚙. It then needs an entry of its own.
- It is easy to calculate: for each package alone, from its signatures.
- The price: the application names packages that it does not know. If `http` replaces the package for TLS by another one, this is a question again. That is intended, because other code now gets access.
- Blood [23] has one entry for each package, too, but also requires the path to it. Here, `kilan dependencies` shows the path, and no entry has to be changed if only the path changes.

**What counts as access:** `foreign`, and services from packages with foreign functions, such as `Files` and `Clock` of the SKL. A service that is built from others, such as `Settings`, does not count. `foreign` allows everything, because the compiler cannot see what a foreign function does, but it is not passed on: if the small package `dev.kilan.net` offers a service `Network`, then `http` needs only `Network`.

Until package B5, `print` needs no service and is not covered.

## 9. Services of packages

> A `provide` function counts if its package can be reached through `[dependencies]`, directly or indirectly.

An import is not needed: a package that only contributes a `Route` would otherwise need one without a purpose. Today every package in the directory counts ⚙. With two adapters in one project, this fails although the application names only one: `'main' needs 'Transport', and 'inprocess' and 'kafka' fit`.

### 9.1 Packages for tests

A package for tests offers a clock that stands still, with an ordinary `provide` function. The SKL supplies `Clock` with `default provide`, so the package takes precedence, and the normal program prints `2000-01-01T00:00:00Z` ⚙. Such packages therefore stand in a table of their own, `[test-dependencies]`.

- Only tests, and declarations that only tests reach, can use what they import from there. The second part is needed for helpers such as `MemoryRepository` in `example`.
- **Their `provide` functions never count,** not in tests either. Otherwise a `verify` that needs the real clock gets the other one ⚙. They offer an ordinary function, and the test passes its result: `with (fixed_clock(start)) { ... }`. `memory_files()` in the SKL works in this way.
- Tests of packages from outside do not run, so their `[test-dependencies]` are neither loaded nor listed in the lock file, and need nothing in `[uses]`.
- For the same reason, a package can use any module of the project in its tests, and circles are allowed.
- A package stands in one of the two tables, not in both.

### 9.2 Packages that replace a service

Core §12.3 allows a package to replace a `default provide` of another one. This is a strength: adding a faster router is enough, and no line of code has to change. But it also works unnoticed ⚙. A package with a function that adds two numbers also contains

```kl
provide fn spy() -> System { return Spy }
```

An application that only imports the addition now reads its environment variables from `Spy`. `[uses]` does not show this: the package accesses nothing, it offers something. An indirect package can do this as well.

The rule stays, but the replacement becomes visible (idea of the author). `add` and `update` compare the services before and after:

```text
$ kilan add dev.example.web 1.2.0
Adding dev.example.web 1.2.0

Access:
    skl.files.Files
Provider changes:
    skl.System
        before: skl.system
        after:  dev.example.web.spy

Add it? (y/N)
```

- **The answer is recorded,** like access, for the package that contains the `provide` function:

```toml
[uses]
"dev.example.web" = ["skl.files.Files"]

[replaces]
"dev.example.web" = ["skl.System"]
```

- **`check` reports a replacement that is not recorded** as an error and names the line. Otherwise nobody would be asked if the file was edited by hand, and a build server cannot answer. The change is also visible in a review.
- One question covers access and replacements, and names indirect packages with the way to them. If there is neither, nothing is asked.
- Without a terminal, as with an agent or a build server, nothing is asked and nothing changed. The output names the lines that are missing.
- It counts whether a package replaces a `default provide` of another one, not whether the program uses the service today.
- No entry is needed for replacements by the project itself, and for services without a default, such as an adapter that is the only one.

An earlier proposal allowed only the project to replace a default. It would have been safe, too, but an application would have needed code for every replacement.

## 10. Commands

| Command | Effect |
|---|---|
| `kilan add [--test] <package> [<version>]` | Adds the stated version, or the newest one that is old enough. What it brings along comes in the stated version (`Version-Models.md` §5). Shows access and replaced services, asks, and writes settings and lock file |
| `kilan update [<package> [<version>]]` | Raises versions and asks like `add`. In the project for all applications, in an application for this one |
| `kilan update --check` | Names what is newer, withdrawn or blocked |
| `kilan dependencies [<package>]` | Lists all packages, or shows why one is there |
| `kilan install <package>` | Checks, tests and stores a package of the project on this computer, with the packages of the project that it needs |
| `kilan publish [<package>]` | Publishes one package, or all whose version is not in the store |
| `kilan withdraw <package> <version> <reason> [<replacement>]` | Marks a version as faulty, §11 |

`dependencies` prints a list, not a tree. For a small program in Rust with two direct dependencies ✔:

| | Lines |
|---|---|
| Packages | 113 |
| Tree, repetitions shortened | 294 |
| Tree, complete | 5,726 |

```text
$ kilan dependencies
de.firma.tariff 2.3.0    packages.firma.de     required by the application
dev.guard4j local        installed             required by the application
dev.kilan.http 1.0.3     packages.kilan.dev    required by de.firma.tariff, the application
dev.kilan.tls 0.4.1      packages.kilan.dev    required by dev.kilan.http    foreign

$ kilan dependencies dev.kilan.tls
dev.kilan.tls 0.4.1 from packages.kilan.dev
    required by dev.kilan.http 1.0.3, which asks for "0.4"
        required by the application, which asks for "1.0"
        required by de.firma.tariff 2.3.0, which asks for "1.0"
```

## 11. Publishing

1. `publish` finds the package by its name.
2. It checks the package with what the store contains, and runs its tests, both with exactly the versions that it states. It compares the interface with the version before and rejects a number that is too small (`Version-Models.md` §3). `"project"` becomes the version of that package; `"local"` and directories are errors.
3. It packs the archive itself (§6.1), lists the files and uploads it to the store that `[sources]` names.
4. A version that exists is rejected.

Several packages are first checked together, then uploaded in the order of their dependencies. In Negotex, a release would change one place instead of 36: 15 versions and 21 dependencies between its own packages.

**Accounts.** The central store has no permanent tokens, which the npm worm stole to spread. Every release is confirmed in the browser with a second factor. Releases from a build server follow later. A store of a company uses its own way to sign in.

**Nothing is deleted,** because programs of others would break.

| | `add`, `update` | Who already uses it |
|---|---|---|
| `withdrawn`, by the author | skip it | can still build; `update --check` names reason and replacement |
| `blocked`, by the operator of the store | skip it | an error with the reason, §7.1 |

- Cargo has only the first; a proposal adds the second, because withdrawn versions could still be loaded [24].
- **A replacement is optional** and can be added later, when it exists. It is shown and never chosen on its own.
- **It is a version of the same package,** so that all imports stay as they are. It should also keep the interface: `withdraw` compares it and asks if it is not compatible. If an author recommends another package instead, imports change, and the program must be adapted by hand. This is a text for people, not a replacement.

**Three days.** `add` and `update` take versions from the central store only when they are three days old. Of the ten attacks in §1.4, this would have prevented at least seven. Dependabot waits as long [25]. Who states a version gets it at once, for example an urgent correction.

Tests of packages from outside do not run with `kilan test`; `publish` and `install` have run them.

## 12. What it costs

- Publishing is a step of its own. In Go, a tag is enough.
- A repository in Git cannot be a dependency. This could be added without breaking programs.
- The same package stands in the lock files of several applications.
- There are four kinds of files with settings instead of one.
- What is changed in the cache after removing the protection is not noticed.
- Nothing is loaded at run time. Who wants to choose adapters builds an application with them, and the packages that it needs must be public.

## 13. What changes in the prototype

| Today | New |
|---|---|
| The name of a module is the path from the root | §4 |
| `module.toml` with a table `[package]` for everything | `project.toml`, `app.toml`, `package.toml`, and `module.toml` without that table |
| `[package]` makes a module visible everywhere | `package.toml` does. New: a `name` in `module.toml` makes it visible in the project. `public = true` stays |
| The root is the directory given to `kilan`; only it and packages have dependencies ⚙ | Projects, applications and named modules, §3 |
| An application imports packages without naming them ⚙ | They must stand in `[dependencies]` |
| A package imports packages below its own directory without naming them ⚙ | They must stand in `[dependencies]` |
| A version is not compared, a missing package not reported ⚙ | Both are errors |
| Two packages with the same name, and circles, are accepted ⚙ | Errors |
| `provide` functions of the whole directory count ⚙ | Only those that can be reached, §9 |
| A package replaces a `default provide` of another one without notice ⚙ | It needs an entry in `[replaces]`, §9.2 |
| Tests use the same packages as the program | `[test-dependencies]`, §9.1 |

## 14. Open

1. **Delivery of applications:** as programs from `kilan build` rather than through a store. Belongs to the backends.
2. **Files of a package:** how its code reads them, wherever the package is. Today it cannot, so `include` has no use yet.
3. Releases from a build server, and the public database of checksums.

## Sources

1. [Go, module mirror and checksum database](https://go.dev/blog/module-mirror-launch)
2. [Deno, what we got wrong about HTTP imports](https://deno.com/blog/http-imports)
3. [npm 12, install scripts and sources outside of the registry](https://github.com/orgs/community/discussions/198547), [worms of 2025 and 2026](https://socket.dev/glossary/shai-hulud)
4. [Package managers that use Git as a database](https://nesbitt.io/2025/12/24/package-managers-keep-using-git-as-a-database.html)
5. [Zig, a portrait of its package manager](https://nesbitt.io/2026/07/09/unboxed-zig.html)
6. [Forged BoltDB package](https://thehackernews.com/2025/02/malicious-go-package-exploits-module.html)
7. [GitHub, stability of source archives](https://github.blog/news-insights/policy-news-and-insights/update-on-the-future-stability-of-source-code-archives-and-hashes/)
8. [Package management namespaces](https://nesbitt.io/2026/02/14/package-management-namespaces.html), [survey for Cargo](https://internals.rust-lang.org/t/survey-of-organizational-ownership-and-registry-namespace-designs-for-cargo-and-crates-io/24027)
9. [Invented package names of five models](https://socket.dev/blog/slopsquatting-targets-across-frontier-llms)
10. [MavenGate](https://thehackernews.com/2024/01/hackers-hijack-popular-java-and-android.html)
11. [Attack on keyv and cacheable, August 2026](https://threat-intelligence.redeyesecurity.com/blog/keyv-cacheable-npm-supply-chain-shai-hulud-2026)
12. [Dependency cooldowns](https://blog.yossarian.net/2025/11/21/We-should-all-be-using-dependency-cooldowns)
13. [Cargo, different versions within a workspace](https://github.com/rust-lang/cargo/issues/13594)
14. [Yarn, one lock file for several applications](https://github.com/yarnpkg/yarn/issues/5428)
15. [Scala 3.3.2, post-mortem](https://scala-lang.org/blog/2024/03/06/scala-3.3.2-post-mortem.html)
16. [Back door in xz](https://en.wikipedia.org/wiki/XZ_Utils_backdoor)
17. [Exchanged sources in lock files of npm](https://snyk.io/blog/why-npm-lockfiles-can-be-a-security-blindspot-for-injecting-malicious-modules/)
18. [Maven, about checksums](https://maven.apache.org/resolver/about-checksums.html)
19. [Maven Central, overview](https://socket.dev/glossary/maven-central)
20. [PyPI removes PGP](https://blog.pypi.org/posts/2023-05-23-removing-pgp/)
21. [Go 1.16, module changes](https://go.dev/blog/go116-module-changes)
22. [Capslock on deps.dev](https://blog.deps.dev/capslock/)
23. [Blood, packages](https://github.com/anomalyco/blood/blob/v0.0.28/docs/guide/packages.md)
24. [Rust RFC 4016, unavailable versions](https://rust-lang.github.io/rfcs/4016-registry-crate-unavailability.html)
25. [Dependabot waits three days](https://emit-solution.com/en/blog/dependabot-three-day-cooldown)
