#!/bin/sh
# Two versions of a package in one program, a package with a newer dependency than it asks for, and functions with the
# same name. Usage: versions.sh <kilan.jar> <empty directory>
jar=$(realpath "$1")
mkdir -p "$2" && cd "$2" || exit 1
kilan() { java -jar "$jar" "$@" 2>&1 | grep -v 'Picked up'; }
package() { mkdir -p "$1" && printf '[package]\nname = "%s"\nversion = "%s"\n[dependencies]\n%s\n' "$2" "$3" "$4" > "$1/module.toml"; }

echo "== two versions: a uses money 1.0, b uses money 2.0"
mkdir two && cd two
package one dev.money 1.0.0 ''
package two dev.moneytwo 2.0.0 ''
echo 'pub record Money { cents: Int }' | tee one/money.kl > two/money.kl
package a dev.a 1.0.0 '"dev.money" = "1.0"'
package b dev.b 1.0.0 '"dev.moneytwo" = "2.0"'
printf 'import one { Money }\n\npub fn price() -> Money { return Money(5) }\n' > a/a.kl
printf 'import two { Money }\n\npub fn pay(amount: Money) -> Int { return amount.cents }\n' > b/b.kl
printf 'import a { price }\nimport b { pay }\nimport skl { print }\n\nfn main() { print("{pay(price())}") }\n' > main.kl
kilan run .
cd ..

echo "== a asks for money 1.0 and gets 2.0, where Kind has a new variant; a does not use Kind"
mkdir newer && cd newer
package money dev.money 2.0.0 ''
printf 'pub record Money { cents: Int }\npub enum Kind { Cash, Card, Cheque }\n' > money/money.kl
package a dev.a 1.0.0 '"dev.money" = "1.0"'
printf 'import money { Money }\n\npub fn cents(money: Money) -> Int { return money.cents }\n' > a/a.kl
printf 'import a { cents }\nimport money { Money }\nimport skl { print }\n\nfn main() { print("{cents(Money(5))}") }\n' > main.kl
kilan run .
echo "== the same, but a uses Kind"
printf 'import money { Kind, Money }\n\npub fn cents(money: Money) -> Int { return money.cents }\n\npub fn name(kind: Kind) -> String {\n    return match kind {\n        Cash => "cash"\n        Card => "card"\n    }\n}\n' > a/a.kl
kilan run .
cd ..

echo "== a function of the type and one of a trait have the same name: directly, and through the trait"
mkdir names names/library && cd names
printf 'pub record Money { cents: Int }\n\npub fn describe(self: Money) -> String { return "library" }\n' > library/library.kl
cat > main.kl <<'K'
import library { Money }
import skl { print }

trait Described {
    fn describe(self) -> String
}

impl Described for Money {
    fn describe(self) -> String { return "user" }
}

fn through_trait<T: Described>(value: T) -> String { return value.describe() }

fn main() {
    const price = Money(5)
    print("{price.describe()} {through_trait(price)}")
}
K
kilan run .
echo "== the same with two traits"
printf 'pub record Money { cents: Int }\n\npub trait Shown {\n    fn describe(self) -> String\n}\n\nimpl Shown for Money {\n    fn describe(self) -> String { return "library" }\n}\n' > library/library.kl
kilan run .
