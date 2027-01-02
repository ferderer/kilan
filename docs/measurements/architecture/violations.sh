#!/bin/sh
# The violations of Recursive Modulith, written in Kilan. Run from the root of the repository after 'mvn package'.
root=$(pwd); work=$(mktemp -d); cp -r example/. "$work"; cd "$work"
check() {
    echo "== $1"; mkdir -p "$(dirname "$2")"; cat > "$2"
    java -jar "$root/target/kilan.jar" check . 2>&1 | grep -v 'Picked up' || echo accepted
    rm "$2"
}
check "claims uses policy.common" claims/trial.kl <<'K'
import policy.common { PolicyDraft }

fn number(draft: PolicyDraft) -> Int { return draft.id }
K
check "a use case imports a service of config" claims/trial.kl <<'K'
import config { database }
K
check "a use case imports a record of config" claims/trial.kl <<'K'
import config { SqlDatabase }
K
check "configuration below a context" policy/config/trial.kl <<'K'
pub trait Mail { fn send(self, text: String) }

record NoMail

impl Mail for NoMail { fn send(self, _text: String) {} }

provide fn mail() -> Mail { return NoMail }
K
check "a use case imports another one, which has 'pub'" policy/renewal/trial.kl <<'K'
import policy.creation { create_policy }
K
sed -i 's/^pub //' policy/creation/creation.kl
check "the same without 'pub'" policy/renewal/trial.kl <<'K'
import policy.creation { create_policy }
K
check "policy and claims import from each other" policy/trial.kl <<'K'
import claims { Claims }

fn total() -> Int using (claims: Claims) { return claims.count() }
K
