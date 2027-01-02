# Kilan Concurrency

**2026-12-31 · decided by the author; the rules are in `Kilan-Core.md` §12.8, this document gives the reasons. §8 on the implementation is a proposal**

⚙ marks what was tried with the prototype before tasks existed: they were replaced by functions that run at once.

## 1. Ideas of the author

- Types: `AsyncTask`, `Shared<T>` instead of `Ref<T>` for common state, `Channel<T>` (many senders, many receivers), `AtomicInt`, `AtomicBool`
- Runtime: virtual threads on the JVM; stackful fibers with work stealing for QBE
- Rules: no `Ref` enters a task, no orphaned tasks, failures of tasks are isolated

## 2. What the language already gives

| Decision made earlier | Effect on concurrency |
|---|---|
| Values behave like copies | Tasks can read the same data without a lock |
| No module state | Everything that a task shares was captured or passed as a service |
| `using` | A signature shows which services a task uses |
| Scopes clean up in reverse order | A task scope inside of a file's scope ends before the file is closed |
| Binding to scopes (`Lifetimes`) | A task cannot use a file that is closed before its task scope ends ⚙ |
| `capture` | A failure becomes a value, without a second mode for tasks ⚙ |
| Lambdas cannot change outer variables | The most common data race cannot be written |

No `async` and `await`: a function that waits looks like any other. `AsyncTask` can therefore simply be `Task`.

## 3. Findings on the sample

The sample with `scope.start` and `join` passes the checker after small changes ⚙. Six points:

1. **`llm` may not enter the task.** §2.7 of the memory model admits only `Value`. A client has a connection, so it is not one ⚙. A second category is missing (§4).
2. **Nothing stops a `Ref`.** The lambda hides it, and the checker accepts a captured `Ref` ⚙. The type of the callback must say that it runs in a task (§4).
3. **An error can disappear.** Two tasks, one fails with `OtherError`, only the other is joined: the function declares only `LlmError`, is accepted, and returns a result ⚙. `cleanup` cannot raise errors, so the end of the `with` cannot report it.
4. **`join` in order waits too long.** If the last task fails at once, the first `join` still waits for the first task. If the scope cancels it instead, `join` must raise an error of another task, which its type does not name.
5. **Fixed slices distribute badly.** With durations that vary strongly, as with an LLM, 8 slices of 200 entries take 1.30 times the ideal time, taking the next entry when one is done 1.08 times (simulation, log-normal, sigma 0.8).
6. **Details.** Parameters have no default values. `chunks(concurrency)` reads like the size of a slice, not their number. `Buffer.slice` copies; slices without copies need a view. `AsyncTask.scope()` would be a free function `task_scope()`.

Java met point 4 as well: with JDK 27, `StructuredTaskScope` got a third type parameter for the exception of `join`.

## 4. What may enter a task

**Decided:** a marker trait `ThreadSafe` (idea and name of the author). The compiler checks it and adds it by itself where it follows from the structure of a type, as with `Value`. It is no unchecked promise like an annotation in Java.

| Type | `Value` | `ThreadSafe` |
|---|---|---|
| Records, unions, collections of such types | yes | yes |
| `Shared<T>`, `Channel<T>`, `AtomicInt` | no | yes |
| Record that contains only such parts | – | yes |
| `Ref<T>` | no | no |
| Resource, such as a connection or a transaction | no | no, unless its package promises it |
| Function | no | only `task fn` |

- A trait for a service states it: `trait LlmClient: ThreadSafe`. An `impl` with a `Ref` inside is then an error at the `impl`.
- The marker stands at the trait, not at its use. `using (policies: Policies & ThreadSafe)` does not exist, until an example needs it.
- Only services that cross the border into a task need it. What is built inside of the task, such as a repository of the request, does not.
- `impl ThreadSafe for Pool {}` by hand is a promise that the compiler cannot check. A resource is an object that can be changed through every access to it, so its fields say nothing: a file whose only field is an `Int` would otherwise count as safe. The promise is allowed only for resources and opaque records, in modules with an implementation in another language.
- It excludes data races, but not wrong sequences: `if !repo.exists(id) { repo.save(draft) }` can still run twice at the same time. Such steps need one function of the service, or a transaction.
- A callback that runs in a task has the type `task fn(T) -> U raises E`. Everything that such a lambda captures, services included, must be `ThreadSafe`.
- **Why this must be stated.** The compiler could follow a callback from `parallel_each` down to the function that starts tasks. Then the body of a library function would decide what its callers may do, against the rule that generic code is checked against its signature. For a callback that is stored, such as `Route.handle`, it could only suspect every function that is stored in a `Route` anywhere. With `task fn`, each step is a local check, and the error appears where the `Ref` is captured.
- No callee has to be examined: without module state, a function reaches only its arguments and its services.
- **Why `task`.** `async` promises a result that must be awaited, as in JavaScript, C# and Rust. `thread_safe` would be the only keyword of two words. `pure` has a meaning already, and it is a promise, while `task` is checked.
- Eight tasks on one database transaction, a classic mistake, are thereby a compile error.
- Services that a task needs are built before it starts. Otherwise two tasks could build the same one.
- Results may contain a `Ref`, as in §2.7. Resources may not leave.

## 5. Two ways to start tasks

### A: scope and handles

```kl
with (tasks = task_scope()) {
    const rating = tasks.start(() => http.get(url))
    const customer = db.find(id)
    return render(customer, rating.join())
}
```

Flexible, but needs `Task`, `join`, a rule for tasks that nobody joins, and an answer to points 3 and 4.

### B: functions only

```kl
pub fn parallel_map<T: ThreadSafe, U, E, F, I: InputIterator<T, E>>(
    items: I, limit: Int, action: task fn(T) -> U raises F) -> Vector<U> raises E | F

pub fn both<A, B, E>(
    first: task fn() -> A raises E, second: task fn() -> B raises E) -> Both<A, B> raises E
```

The sample becomes ⚙:

```kl
fn extract_all(entries: Vector<String>, limit: Int) -> Vector<ParishEntryScan>
    using (llm: LlmClient)
    raises LlmError
{
    return parallel_map(entries.iterator(), limit, entry => llm.extract(entry))
}
```

- A call returns when all of its tasks have ended. An orphan cannot be written, so no rule is needed.
- `raises E | F` names every error ⚙. Points 3 and 4 do not arise.
- **`parallel_map` gives the same result and the same error as a loop,** no matter which task is faster, as long as the items share no changing state such as a `Shared`. Results have the order of the input. If a task fails, no new one starts, later ones are cancelled, earlier ones run to their end, and the error of the first item in the order of the input counts. The price is the wait for the earlier ones. Later items may already have had effects, which a loop would not have reached.
- `both` cannot promise this: one side can be endless, such as a server. A failure of one side cancels the other at once. Only if both fail by themselves at the same time, time decides.
- `limit` is required. The iterator is read only as fast as tasks finish, so a large file does not fill the memory.
- A server is the same with a variant without results: `parallel_each(system.requests(), 1000, request => ...)`.

| Need | B |
|---|---|
| Same work for many | `parallel_map`, `parallel_each` |
| Different work | `both`, nested if necessary |
| A time limit | `within` |
| Refresh in the background | `both` around the server |
| Start something deep inside that outlives the call | Send it through a `Channel` to a `parallel_each` further out |
| Any graph of dependencies | Only with nesting; A is better here |

`first_of`, which returns the fastest answer, is left out: its result would depend on time by design, and no program needs it yet.

**Decided: B.** A can be added later without breaking a program, if an example needs it. Removing it later would not be possible.

### Time limit

| Language | If the time is over |
|---|---|
| Kotlin | `withTimeout` throws, `withTimeoutOrNull` returns nothing |
| Rust (`tokio`) | `timeout` returns a `Result` with the error `Elapsed` |
| Python | `asyncio.timeout` raises `TimeoutError` |
| Go | The function receives a context and has to look at it |

- **Kilan returns an `Option`.** The type forces the program to say what happens then, with `or` or `match`. An error of its own would appear in every signature above, although the reason is mostly a decision of the one who has set the limit.
- `within` needs no foreign function. It starts the action and a second task that sleeps and then fails, which cancels the action. A quick action cancels the sleeping task in the same way.
- After the end, the clock is asked again. A `test` runs the action first and the alarm not at all; only this question makes both ways agree.
- A replaced clock that only counts belongs into a `test`. In `verify`, two tasks that sleep at the same time would add their times.

### Example: web server

One request after another:

```kl
for request in server.requests() {
    request.reply(answer(request))
}
```

Up to 1000 at the same time:

```kl
parallel_each(server.requests(), 1000, request => {
    request.reply(answer(request))
})
```

`answer` finds the route and calls its handler. An application writes only routes and handlers; the loop is part of the web library. Inside of the library, the loop goes over connections, because one connection can carry several requests:

```kl
fn serve(listener: Listener, limit: Int) using (routes: all Route) raises NetworkError {
    parallel_each(listener, limit, accepted => {
        converse(accepted, routes) catch error => log_failure(error)
    })
}

fn converse(accepted: Accepted, routes: Vector<Route>) raises NetworkError {
    with (connection = accepted.open()) {
        for request in connection.requests() {
            connection.write(dispatch(request, routes))
        }
    }
}

fn dispatch(request: Request, routes: Vector<Route>) -> Response {
    // finds the route, then:
    with (request) { return route.handle(request) }
}
```

A simplified version with one request per task, services per request, `all Route` and a mock that runs one after another works ⚙. A failure of one connection ends in the `catch` and does not reach the others.

- **B is enough.** The server never needs the handle of a request.
- **A handler cannot stop the server with an error.** The type of `Route.handle` has no `raises`, so an error that is not turned into a response is a compile error ⚙.
- `Route.handle` becomes `task fn(Request) -> Response`. Its services must be `ThreadSafe`: the connection pool is, a single database connection is not.
- Services of the application are built once, before the first task. Those of a request belong to the `with` in its task and need not be `ThreadSafe`, as long as the handler starts no tasks of its own.
- **The connection must be opened in the task.** A resource belongs to the scope that is active when it is created. If the listener returned open connections, all of them would stay open until the server ends. It therefore returns only a ticket.
- `limit` counts connections here, idle ones included. A limit for running requests is a second one.
- **Shutdown:** the listener ends, no new tasks start, and `parallel_each` waits for the running ones.
- If the client disconnects, the task is cancelled the next time it waits. Something must watch the connection for this; open.
- A response that is streamed must be written inside of the `with (request)`, because it can use services of the request.
- **Two things become necessary:** a boundary for defects, so that an index error gives a response with status 500 (§6), and a `Channel` for work after the response and for messages between connections.

## 6. Three ways to end early

| | Error | Defect | Cancellation |
|---|---|---|---|
| Cause | Expected, such as a missing file | Mistake in the program | Nobody needs the result any more |
| In the signature | `raises` | no | no |
| Stopped by | `catch` | `guard` | nothing; it ends the task |
| `cleanup` runs | yes | only if the program continues | yes |

**Errors.** §5 states which one leaves a call. Isolation is written by the program: `parallel_map(items, 8, i => capture(() => work(i)))` returns a `Vector<Result<...>>` ⚙. No supervisor is needed.

**Cancellation.** If it were an error, every function that waits would have to declare it. It takes effect only where a task waits: input and output, `sleep`, `update` of a `Shared`, the end of inner tasks. A loop that only calculates is not interrupted, and neither is `cleanup`. A commit that is cancelled can have happened or not; the database library should finish it.

**Defects.** A defect stops the program, also from inside of a task. A server needs a boundary:

```kl
pub fn guard<T, E>(action: task fn() -> T raises E) -> Result<T, Defect> raises E
```

- It starts no task, but runs in the current one, so a request needs only one.
- It accepts only what may enter a task. What was half changed is therefore out of reach afterwards.
- It is a scope. After a defect, its resources are cleaned up, as Core §12.7 already does for tests.

**Failures inside of `cleanup`** (Core §12.6). Nothing new is needed:

- `cleanup` cannot raise errors, so the compiler already demands a `catch` inside of it ⚙. The author of the resource decides there, for example to write to a log that the resource contains.
- A defect inside of `cleanup` is a defect like any other. The remaining resources are still cleaned up if the program continues, and the first defect counts. The interpreter does this already.
- **What can fail at the end and matters is a function with a callback, not a `with`.** Such a function can raise errors: `write_file(path, writer => ...)` flushes, closes and reports a full disk. `parallel_map` is a function for the same reason.

## 7. Common state

### `Shared<T: ThreadSafe>`

```kl
const id = counter.update(n => n + 1)

cache.update(old => {
    var entries = old
    entries.put(key, value)
    return entries
})

const current = cache.get()
```

Two functions are enough:

```kl
pub fn get<T: ThreadSafe>(self: Shared<T>) -> T
pub fn update<T: ThreadSafe, E>(self: Shared<T>, change: fn(T) -> T raises E) -> T raises E
```

- `update` calls the function once, while no other task can change the content, and returns the new value.
- **Whatever ends the function early, the old content stays:** an error ⚙, a defect or a cancellation. No rule for restoring is needed.
- Nothing locked can leave, because the program receives a value and not access.
- `get` takes constant time and never waits for a long `update`. Whoever reads works with the value as it was.
- An `update` inside of an `update` of the same object is a defect. With two objects in different order, two tasks can block each other; the type does not prevent this.
- **The price is a copy of the changed buffers for each `update`.** With a `Map<Int, Int>` in the interpreter, one `update` took about 0.15 ms with 100 entries and 0.5 ms with 100,000 (1,000 updates, one run each). A `SortedMap` copies only the nodes along one path.
- `counter.update(n => n + 1)` replaces `AtomicInt`.

A version with `with (entries = cache.lock())` was examined. It works in place, but needs a type through which the dot goes, a rule against using it after a defect, and a way for `cleanup` to know how its block ended.

### `Channel<T: ThreadSafe>`

- Always with a capacity. `send` waits if it is full.
- The receiving side is an `InputIterator`, so `for item in channel.items()` works and ends when the channel is closed.
- Open: who closes a channel with several senders. If nobody does, the receivers wait forever.
- Not needed for the first stage, since `parallel_map` already limits and orders. The web server is the first example that needs it (§5).

### Atomics

- `AtomicBool`: its main uses are cancellation (§6) and "only once" (a service). **Leave it out.**
- `AtomicInt`: identical in meaning to `Shared<Int>` with `update`, only faster. Add it when a measurement asks for it, with sequential consistency as the only order.

## 8. Implementation

### Who starts a task

`parallel_each` and the others are written in Kilan. Below them are foreign functions that are visible only in their own file, so no program can start a task in any other way:

```kl
pure foreign fn group<E>(limit: Int, in_order: Bool) -> Group<E>
pure foreign fn has_room<E>(self: Group<E>) -> Bool
pure foreign fn start<T, E>(self: Group<E>, action: task fn() -> T raises E) -> Task<T, E>
pure foreign fn stop<E>(self: Group<E>)
pure foreign fn has_ended<T, E>(self: Task<T, E>) -> Bool
pure foreign fn result<T, E>(self: Task<T, E>) -> T raises E
```

This is variant A of §5, but only for the library. A backend implements these six and, for `Shared`, `lock` and `update`. A resource that contains the group stops it at the end of its scope.

- `has_room` waits until another task can start and reports a failure, `result` waits for one task.
- `in_order` decides which tasks a failure cancels: the later ones for `parallel_map`, all others for `both`.
- A failure does not yet interrupt an iterator that waits by itself. None exists so far; the web server needs it.

**In a `test`, tasks run one after another,** in the order of the input. All functions of §5 allow this. A `test` therefore gives the same result in every run, also with `Shared`, and can be skipped if it is green and unchanged. Mistakes that only appear with real parallelism are found by `verify`.

### Configuration

| Setting | Belongs to | Where |
|---|---|---|
| `limit`: how many tasks at once | The program, because it depends on the work | Argument; its value can come from a service with `default provide`, such as `ServerSettings` |
| Number of OS threads below | The runtime | Default: number of processors. Changed only when starting the program, never in the code or in `module.toml` |

- A program must not depend on the second one, and there are no several pools to choose from.
- Work that only calculates gains nothing from a `limit` above the number of processors. `System` should offer this number.

### JVM

- Virtual threads, one per task. `ReentrantLock` does not pin them, also on JDK 21.
- `Value.shared` needs no atomic access. It only ever changes to `true`, a captured value is marked before the task starts, and each task marks the inner parts itself before it changes its copy. `ConcurrencyTest` changes copies of the same nested value in 400 tasks.
- **The interpreter uses ordinary threads.** It needs 512 MB of stack for the deepest recursion that Kilan allows, and a virtual thread gets no more than the default size (10,700 calls of an empty function on JDK 21). The system only reserves this memory: 5,000 such threads started in 94 µs each.
- Every thread has an interpreter of its own, which another task uses afterwards. Only the types are common and have a lock.

| Program in the interpreter, 2 processors, one or two runs each | `limit` 1 | More |
|---|---|---|
| 8 tasks, each adds 600,000 numbers | 7.2 s | 5.7 s with 2 |
| 20,000 tasks that do almost nothing, start of the JVM included | 5.8 s | 6.4 s with 4 |

A task therefore costs about 0.25 ms here. The gain with two processors is small, because the JVM needs the second one as well while it compiles the interpreter; this is an assumption, not a measurement.

### QBE

- The IL has no atomic operations and no fences, but thread-local data. Every atomic operation is a call into a small runtime in C or assembler, as is switching between fibers.
- Fibers with work stealing also need: stacks that cannot grow (QBE has no stack maps), input and output without blocking on three operating systems, a way out for blocking foreign functions, and care with thread-local data after a move to another thread.
- **Recommendation:** start with one operating system thread per task, bounded by `limit`. A fixed pool would be wrong: a task that waits for inner tasks occupies its thread, and with all threads occupied, nothing continues. QBE is meant for the compiler and tools, which calculate and rarely wait; servers run on the JVM. With B, a program cannot see the difference, so fibers can follow.

### Counting references

| Way | Assessment |
|---|---|
| Always atomic | Slows down every program, also those without tasks |
| Copy on entry | Simple, but large data is copied for each task |
| **Mark on entry** | What enters a task is marked once, and only marked objects are counted atomically. Koka and Lean do this. Costs one walk through the data |

### WASM

Everything can run one after another in the playground. B allows this; a `Channel` does not, without switching stacks.

## 9. Later

- `Channel` with the first program that needs it
- `AtomicInt` after a measurement; no `AtomicBool`
- In QBE threads first, fibers later

## Sources

- [JEP 533 in JDK 27](https://www.infoq.com/news/2026/05/jep-533-jdk-27/)
- [QBE intermediate language](https://c9x.me/compile/doc/il.html)
- [Lean and Koka: objects marked as multi-threaded](https://leanprover-community.github.io/archive/stream/113488-general/topic/Reference.20counting.20and.20multithreading.html)
- [Perceus](https://microsoft.com/en-us/research/uploads/prod/2020/11/perceus-tr-v4.pdf)
