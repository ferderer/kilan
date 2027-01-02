"""Which changes of a package stop its users from compiling, or change their output, and whether `kilan api` shows them.

Usage: changes.py <kilan.jar> <empty directory>
"""
import pathlib
import subprocess
import sys

jar, root = sys.argv[1], pathlib.Path(sys.argv[2])

LIBRARY = """import skl { System }

pub enum Status { Open, Closed }
pub enum StoreError { Missing }
pub enum OtherError { Broken }
pub record Circle { radius: Int }
pub record Square { side: Int }
pub record Line { length: Int }
pub type Shape = Circle | Square
pub record Money { cents: Int, currency: String }
pub opaque record Token { text: String }

pub trait Store {
    fn load(self, id: Int) -> String raises StoreError
}

pub trait Clock {
    fn now(self) -> Int
}

record SystemClock

impl Clock for SystemClock {
    fn now(self) -> Int { return 1 }
}

provide fn system_clock() -> Clock { return SystemClock {} }

pub fn token(text: String) -> Token { return Token(text) }

pub fn total(a: Money, b: Money) -> Int { return a.cents + b.cents }

pub fn half(number: Int) -> Int { return number / 2 }

pub fn find(id: Int) -> String raises StoreError {
    if id == 0 { raise Missing }
    return "found"
}

pub fn status(id: Int) -> Status { return id == 0 ? Open : Closed }

pub fn shape(id: Int) -> Shape { return id == 0 ? Circle(1) : Square(2) }

pub fn twice<T>(value: T, change: fn(T) -> T) -> T { return change(change(value)) }

pub fn lowest<T>(a: T, b: T) -> T { return a }
"""

USER = """import library {
    Circle, Clock, Money, Shape, Square, Status, Store, StoreError, Token,
    find, half, lowest, shape, status, token, total, twice
}
import skl { print }
import skl.collections { Map }

record Memory

impl Store for Memory {
    fn load(self, id: Int) -> String raises StoreError {
        if id == 0 { raise Missing }
        return "memory"
    }
}

trait Described {
    fn describe(self) -> String
}

impl Described for Money {
    fn describe(self) -> String { return "{self.cents} {self.currency}" }
}

record Plain { value: Int }

fn name(status: Status) -> String {
    return match status {
        Open => "open"
        Closed => "closed"
    }
}

fn size(shape: Shape) -> Int {
    return match shape {
        Circle(radius) => radius
        Square(side) => side
    }
}

fn found(id: Int) -> String {
    return find(id) catch {
        Missing => "missing"
    }
}

fn total_of(price: Money) -> Int { return total(price, price) }

fn main() using (clock: Clock) {
    const price = Money { cents: 100, currency: "EUR" }
    const names: Map<Token, Int> = [token("a"): 1]
    const halves = [2, 4].iterator().map(half).count()
    const plain = lowest(Plain(1), Plain(2))
    const sum: Int = total_of(price)
    print("{price.describe()} {sum} {names.get(token("a")).or(0)} {halves} {plain.value}")
    print("{name(status(0))} {size(shape(0))} {found(0)} {clock.now()} {twice(1, n => n + 1)}")
}
"""

CHANGES = [
    ("nothing", None, None),
    ("+ function", "pub fn token", "pub fn other() -> Int { return 1 }\n\npub fn token"),
    ("+ type", "pub trait Store", "pub record Extra { value: Int }\n\npub trait Store"),
    ("+ field with default", "currency: String }", "currency: String, note: String = \"\" }"),
    ("+ field with default, second one of a record", "{ radius: Int }", "{ radius: Int, name: String = \"\" }"),
    ("+ field without default", "currency: String }", "currency: String, note: String }"),
    ("+ variant of an enum", "{ Open, Closed }", "{ Open, Closed, Paused }"),
    ("+ variant of an error", "{ Missing }", "{ Missing, Locked }"),
    ("+ member of a union", "Circle | Square", "Circle | Square | Line"),
    ("+ error in raises", "-> String raises StoreError {\n    if", "-> String raises StoreError | OtherError {\n    if"),
    ("- error in raises", "-> String raises StoreError {\n    if id == 0 { raise Missing }", "-> String {"),
    ("+ using, with a default service", "total(a: Money, b: Money) -> Int {", "total(a: Money, b: Money) -> Int using (system: System) {"),
    ("+ using, service without provider", "total(a: Money, b: Money) -> Int {", "total(a: Money, b: Money) -> Int using (store: Store) {"),
    ("+ parameter", "half(number: Int)", "half(number: Int, by: Int)"),
    ("+ function of a trait, without body", "raises StoreError\n}", "raises StoreError\n    fn close(self)\n}"),
    ("+ function of a trait, default", "raises StoreError\n}", "raises StoreError\n    default fn close(self) {}\n}"),
    ("+ bound of a type parameter", "lowest<T>", "lowest<T: Clock>"),
    ("+ function with the name that a trait of the user has", "pub fn token", "pub fn describe(self: Money) -> String { return \"money\" }\n\npub fn token"),
    ("+ second provide for a type", "pub fn token", "provide fn other_clock() -> Clock { return SystemClock {} }\n\npub fn token"),
    ("provide becomes default provide", "provide fn system", "default provide fn system"),
    ("+ private field that cannot be compared", [("Token { text: String }", "Token { text: String, change: fn(Int) -> Int }"), ("Token(text)", "Token { text: text, change: half }")], None),
    ("parameter renamed", "half(number: Int) -> Int { return number", "half(count: Int) -> Int { return count"),
    ("result of another type", "total(a: Money, b: Money) -> Int { return a.cents + b.cents }", "total(a: Money, b: Money) -> String { return \"1\" }"),
    ("record becomes opaque", "pub record Money", "pub opaque record Money"),
    ("only the body", "number / 2", "number / 2 + 1"),
]


def run(command, *arguments):
    result = subprocess.run(["java", "-jar", jar, command, str(root), *arguments], capture_output=True, text=True)
    lines = [line for line in (result.stdout + result.stderr).splitlines() if "Picked up" not in line and line.strip()]
    return result.returncode, lines


def check(library):
    (root / "library").mkdir(parents=True, exist_ok=True)
    (root / "library" / "library.kl").write_text(library)
    (root / "main.kl").write_text(USER)
    return *run("run"), run("api", "library")[1]


_, expected, interface = check(LIBRARY)
for name, old, new in CHANGES:
    library = LIBRARY
    for before, after in old if isinstance(old, list) else [(old, new)] if old else []:
        if library.count(before) != 1:
            sys.exit(f"{name}: the text to change occurs {library.count(before)} times")
        library = library.replace(before, after)
    code, lines, changed = check(library)
    print(f"{'ERROR' if code else 'ok   ' if lines == expected else 'OTHER'} {name}{'' if changed != interface else ' (not visible in the interface)'}")
    for line in lines[:3] if lines != expected else []:
        print(f"          {line}")
