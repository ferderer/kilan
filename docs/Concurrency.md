# Kilan Concurrency

**Working paper · 2026-12-31 · ideas of the author with an assessment; only what is marked as decided is decided**

It answers questions 4 to 7 of `Memory-Model.md` §7 with proposals. ⚙ marks what was tried with the prototype. Tasks were replaced by functions that run at once, so this tests types, errors and scopes, not parallel execution.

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

**Candidate:** a marker trait `ThreadSafe` (idea and name of the author). The compiler checks it and adds it by itself where it follows from the structure of a type, as with `Value`. It is no unchecked promise like an annotation in Java.

| Type | `Value` | `ThreadSafe` |
|---|---|---|
| Records, unions, collections of such types | yes | yes |
| `Shared<T>`, `Channel<T>`, `AtomicInt` | no | yes |
| Record that contains only shareable parts, also a resource | – | yes |
| `Ref<T>` | no | no |
| Foreign resource, such as a connection or a transaction | no | no, unless its package promises it |
| Function | no | only `task fn` |

- A trait for a service states it: `trait LlmClient: ThreadSafe`. An `impl` with a `Ref` inside is then an error at the `impl`.
- **Decided on 2026-12-31:** the marker stands at the trait, not at its use. `using (policies: Policies & ThreadSafe)` does not exist, until an example needs it.
- Only services that cross the border into a task need it. What is built inside of the task, such as a repository of the request, does not.
- `impl ThreadSafe for Pool {}` by hand is a promise that the compiler cannot check. It is allowed only for resources with a foreign handle, in packages with `foreign = true`.
- It excludes data races, but not wrong sequences: `if !repo.exists(id) { repo.save(draft) }` can still run twice at the same time. Such steps need one function of the service, or a transaction.
- A callback that runs in a task has the type `task fn(T) -> U raises E`. Everything that such a lambda captures, services included, must be `ThreadSafe`.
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

pub fn both<A, B, E, F>(
    first: task fn() -> A raises E, second: task fn() -> B raises F) -> Both<A, B> raises E | F

pub fn first_of<T, E>(actions: Vector<task fn() -> T raises E>) -> T raises E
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
- Results have the order of the input. If several tasks fail, the first in time counts.
- `limit` is required. The iterator is read only as fast as tasks finish, so a large file does not fill the memory.
- A server is the same with a variant without results: `parallel_each(system.requests(), 1000, request => ...)`.

| Need | B |
|---|---|
| Same work for many | `parallel_map`, `parallel_each` |
| Different work | `both`, nested if necessary |
| The fastest answer, or a time limit | `first_of`, `within` |
| Refresh in the background | `both` around the server |
| Start something deep inside that outlives the call | Send it through a `Channel` to a `parallel_each` further out |
| Any graph of dependencies | Only with nesting; A is better here |

**Recommendation: B.** A can be added later without breaking a program, if an example needs it. Removing it later would not be possible.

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

## 6. Failure and cancellation

1. **An error** cancels the other tasks of the call, waits for their end, and then leaves the call.
2. **Isolation** is written by the program: `parallel_map(items, 8, i => capture(() => work(i)))` returns a `Vector<Result<...>>` ⚙. No supervisor is needed.
3. **Cancellation is not an error.** Otherwise every function that waits would have to declare it. It takes effect where a task waits (input and output, `receive`, `sleep`, a lock, the end of inner tasks), runs `cleanup`, and cannot be caught. A loop that only calculates is not interrupted.
4. **Proposal `guard`:** `guard(action: task fn() -> T raises E) -> Result<T, Defect> raises E` is the boundary for defects (point 6). It starts no task but runs in the current one. Only the rule for what may enter is that of a task, so nobody sees half-changed objects afterwards. It is a scope: after a defect, its resources are cleaned up. A `Shared` that was locked gets back its old content; the price is a copy of the buffer at the first change after each `lock`.
5. **A commit that is cancelled** can have happened or not. That is a matter of the database library, which should finish it.
6. **Defects** (Core §15, point 3). Isolation is sound here, because a task shares no `Ref`: whatever was half changed is lost with it. The exception is a `Shared` that was locked. Proposal: a defect stops the program, except at a boundary that a server states explicitly. There `cleanup` must run, as Core §12.7 already requires for tests.

## 7. Common state

### `Shared<T: ThreadSafe>`

```kl
with (entries = cache.lock()) {
    entries.put(key, value)
}
const current = cache.snapshot()
```

- **The dot must not go through it,** unlike with `Ref`. `shared.count = shared.count + 1` would lock twice and lose changes.
- `lock` returns a resource. The scope rule already prevents that it is kept.
- **Not reentrant.** A second `lock` by the same task would give two accesses to one object, which §2.3 of the memory model forbids. It is a defect. `ReentrantLock` can be used on the JVM with a check of `isHeldByCurrentThread`.
- `snapshot` takes constant time, because values are shared. Readers then need no lock. The price: the next write copies the buffer once.
- Two locks in different order can still block each other. The type does not prevent this.

### `Channel<T: ThreadSafe>`

- Always with a capacity. `send` waits if it is full.
- The receiving side is an `InputIterator`, so `for item in channel.items()` works and ends when the channel is closed.
- Open: who closes a channel with several senders. If nobody does, the receivers wait forever.
- Not needed for the first stage, since `parallel_map` already limits and orders. The web server is the first example that needs it (§5).

### Atomics

- `AtomicBool`: its main uses are cancellation (§6) and "only once" (a service). **Leave it out.**
- `AtomicInt`: identical in meaning to `Shared<Int>`, only faster. Add it when a measurement asks for it, with sequential consistency as the only order.

## 8. Implementation

### Who starts a task

`parallel_each` and the others are ordinary functions of the SKL. Below them are a few foreign functions that are visible only in their own file, so no program can start a task in any other way:

```kl
foreign fn start<T, E>(self: Tasks<T, E>, action: task fn() -> T raises E)
foreign fn wait_for_one<T, E>(self: Tasks<T, E>) -> T raises E
```

The compiler knows only `task fn` and `ThreadSafe`. A failed task must also interrupt the caller while it waits for the next item; this is the duty of the runtime.

### Configuration

| Setting | Belongs to | Where |
|---|---|---|
| `limit`: how many tasks at once | The program, because it depends on the work | Argument; its value can come from a service with `default provide`, such as `ServerSettings` |
| Number of OS threads below | The runtime | Default: number of processors. Changed only when starting the program, never in the code or in `module.toml` |

- A program must not depend on the second one, and there are no several pools to choose from.
- Work that only calculates gains nothing from a `limit` above the number of processors. `System` should offer this number.

### JVM

- Virtual threads, one per task. `ReentrantLock` does not pin them, also on JDK 21.
- `Value.shared` needs no atomic access. It only ever changes to `true`, a captured value is marked before the task starts, and each task marks the inner parts itself before it changes its copy. This follows from reading the code and is not tested under load.
- The interpreter needs deep stacks. On JDK 21, a virtual thread reaches the same depth as an ordinary one with the default size (10,700 calls of an empty function), and 761,000 with `-Xss64m`. `Main` uses 512 MB today.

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

## 9. Decisions

1. A or B for starting tasks (recommended: B)
2. `ThreadSafe` and `task fn` (§4)
3. Cancellation as a third way out, beside errors and defects
4. Boundary for defects, and `cleanup` after them; required for the web server
5. `Shared` with `lock` and `snapshot`, not reentrant
6. `Channel` and `AtomicInt` later, no `AtomicBool`
7. QBE: threads first, fibers later

## Sources

- [JEP 533 in JDK 27](https://www.infoq.com/news/2026/05/jep-533-jdk-27/)
- [QBE intermediate language](https://c9x.me/compile/doc/il.html)
- [Lean and Koka: objects marked as multi-threaded](https://leanprover-community.github.io/archive/stream/113488-general/topic/Reference.20counting.20and.20multithreading.html)
- [Perceus](https://microsoft.com/en-us/research/uploads/prod/2020/11/perceus-tr-v4.pdf)
