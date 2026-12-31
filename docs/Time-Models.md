# Models of Date and Time

**Working paper · 2026-12-31 · decided by the author and implemented; `Kilan-Core.md` §3.5 has the rules**

Questions: how exact and how large are the types, what happens to a date that does not exist, which texts are accepted, and how does a program ask for the time?

✔ marks what was tried with a real implementation (Java 25, .NET 10, Python 3.13, Node 24, the Rust library chrono 0.4) or with the prototype of Kilan. The rest is general knowledge about these languages.

## 1. Where the languages differ

| Question | Java | C# | Python | JavaScript `Date` | chrono |
|---|---|---|---|---|---|
| Finest step ✔ | 1 ns | 100 ns | 1 µs | 1 ms | 1 ns |
| Years ✔ | ±1,000,000,000 | 1 to 9999 | 1 to 9999 | up to 275,760 | ±262,000 |
| 30 February 2026 ✔ | exception | exception | exception | **2 March** | `None` |
| 31 January plus one month ✔ | 28 February | 28 February | not available; `replace` raises | **3 March** | 28 February |
| Nine digits after the second ✔ | kept | **rounded to seven** | **cut to six** | **cut to three** | kept |
| `23:59:60Z` ✔ | **becomes `23:59:59`** | error | error | error | kept as a leap second |
| `24:00:00Z` ✔ | next day | error | error | next day | error |
| A space instead of `T` ✔ | error | not tried | accepted | accepted | accepted |

Two more traps ✔:

- In JavaScript, `2026-01-01` is midnight in UTC, but `2026-01-01T00:00:00` is midnight at the place of the computer.
- In C#, a time in UTC equals the same digits in local time. One type for both does not know what it means. Java, Python and chrono keep them apart, as the types in the roadmap do.

## 2. The types

| Type | Content | Range |
|---|---|---|
| `Duration` | Whole seconds and nanoseconds | Every distance between two instants, and far more |
| `Instant` | Seconds and nanoseconds since 1970 in UTC | Years 1 to 9999 |
| `Date` | Year, month, day | Years 1 to 9999 |
| `Time` | Hour, minute, second, nanosecond | 00:00 to 23:59:59.999999999 |
| `DateTime` | `Date` and `Time` | As `Date` |

- **One `Int` is not enough.** Nanoseconds in 64 bits end in the year 2262: Java and chrono fail for 2300 ✔. Microseconds would last, but lose digits that Java writes.
- All are opaque records, so an invalid value cannot exist, and each defines its text. The inside can be changed later without breaking a program.
- The calendar is the Gregorian one, also before 1582, as in ISO 8601.
- Leap seconds do not exist: each day has 86,400 seconds, as in Java, C#, Python and Unix.

## 3. Decisions

### 3.1 A date that does not exist

`date(2026, 2, 30)` returns `None`, like `number.to_char()`. A year, a month and a day usually come from outside. The price: a fixed date in a program also needs a `match` or `or`.

### 3.2 Months

`date.plus_months(1)` keeps the day, or takes the last one of the month if there is none: 31 January becomes 28 February. The result depends on the way: 31 January plus one month and again one month is 28 March, plus two months is 31 March ✔ (Java). A program with monthly invoices therefore calculates from the first date.

A result outside of the years 1 to 9999 is a defect, like an `Int` that becomes too large.

### 3.3 Calculating and comparing

`+` and `<` work only with the built-in types ✔. The functions have names:

| Type | Functions |
|---|---|
| `Duration` | `hours(2)`, `minutes(5)`, `seconds(30)`, `milliseconds(100)`, `nanoseconds(1)`, each also negative; `plus`, `minus`, `times(3)`; `total_nanoseconds` as an `Option<Int>` |
| `Instant` | `plus(duration)`, `minus(duration)`, `since(other)`, `to_utc()` |
| `Date` | `date(…)`, `year`, `month`, `day`, `day_of_week`, `plus_days`, `plus_months`, `days_since(other)`, `at(time)` |
| `Time` | `time(…)`, `hour`, `minute`, `second`, `nanosecond` |
| `DateTime` | `date`, `time`; `in_utc()` returns the `Instant` |

- `to_utc` and `in_utc` need no database. They say in their name which place is meant.
- **No `days(1)` for a `Duration`.** When clocks change, a day has 23 or 25 hours. `hours(24)` says what is meant, `plus_days` works with the calendar.
- No `plus_years`: `plus_months(12 * n)`. No week of the year and no difference in months, until a program needs them.
- All of them are `Comparable`. `first.compare(second) == Less` is hard to read for dates. **A question of its own:** should `<` work with every `Comparable`? That is a change of the type checker and is not part of this package.

### 3.4 Texts

One form is written. Reading accepts two more: an offset, and a space instead of the `T`, as SQL databases write it.

| Type | Text |
|---|---|
| `Date`, `Time`, `DateTime` | `2026-12-31`, `10:00:00`, `10:00:00.5`, `2026-12-31T10:00:00` |
| `Instant` | `2026-12-31T10:00:00Z`; also accepts an offset such as `+01:00` and converts it |
| `Duration` | `PT1H30M`, `PT-1.5S`, `PT0S`, as Java writes it ✔ |

- `parse_date(text)` and the others return an `Option`. More than nine digits, `24:00`, `23:59:60` or a missing `Z` yield `None`: nothing is cut and nothing is guessed.
- Seconds are always written, digits after them only if they are not zero.
- `P1D` is not a `Duration`, for the reason in §3.3.
- JSON uses the same texts. Another text is the error `WrongType`.

### 3.5 The clock

```kl
pub trait Clock: ThreadSafe {
    fn now(self) -> Instant
    fn uptime(self) -> Duration
    fn sleep(self, duration: Duration)
}
```

- A service with `default provide`, like `System`. A test replaces it with a record that contains a fixed `Instant`.
- `now` can jump when the computer sets its clock. `uptime` never goes back; its start is unknown, so only the difference of two results means something: `clock.uptime().minus(start)`. It is a `Duration` and not an `Instant`, so nobody can take it for a date.
- `sleep` belongs to the clock and not to the tasks, so that a test replaces both together: time passes without waiting.
- `ThreadSafe`, because a clock enters nearly every task.
- **`Stopwatch`** is `clock.uptime()` with a type of its own, so that nobody compares two starts or takes one for a result. In .NET and in Guava it is an object that can be started, stopped and reset. Kotlin (`markNow().elapsedNow()`) and Go (`time.Since(start)`) manage with a start that never changes. Kilan does the same: a value, which can also enter a task.
- There is no `today()`. Which day it is depends on the place, and time zones come later. `clock.now().to_utc().date()` says that it is the day in UTC.

## 4. Tried with the prototype

- The conversion between a date and the number of its day agrees with counting day by day, in both directions, for all 146,097 days from 1800 to 2199 ✔. `src/test/resources/run/time.kl` repeats this.
- It also yields 1 January 1 and 31 December 9999 for the ends of the range ✔.
- A `Duration` of seconds and nanoseconds with a sign can be compared field by field, as long as the nanoseconds are never negative: -1.5 seconds are -2 seconds and 500,000,000 nanoseconds ✔.
- For 1,000 random instants, durations and months, the results and texts are the same as those of `java.time` ✔. The only difference: Java fills the digits after the second up to three, six or nine.
