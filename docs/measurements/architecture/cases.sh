#!/bin/sh
# Circles of imports without a circle of calls. Run from the root of the repository after 'mvn package'.
root=$(pwd); work=$(mktemp -d); cp -r example "$work/calls"; cd "$work/calls"
echo "== two use cases call the service of the other context"; mkdir policy/cancellation
cat > policy/cancellation/cancellation.kl <<'K'
import claims { Claims }
import policy { Policies }

pub fn can_cancel(id: Int) -> Bool using (policies: Policies, claims: Claims) {
    return policies.exists(id) && claims.count() == 0
}
K
java -jar "$root/target/kilan.jar" run . ; python3 "$root/docs/measurements/architecture/cycles.py" .
echo "== the services themselves need each other"
sed -i '1i import policy { Policies }' claims/service.kl; sed -i '1i import claims { Claims }' policy/service.kl
sed -i 's/using (repository: ClaimRepository)/using (repository: ClaimRepository, _policies: Policies)/' claims/service.kl
sed -i 's/using (repository: PolicyRepository)/using (repository: PolicyRepository, _claims: Claims)/' policy/service.kl
java -jar "$root/target/kilan.jar" check .
echo "== only types"; mkdir -p "$work/types/customer" "$work/types/order"; cd "$work/types"
cat > customer/customer.kl <<'K'
import order { OrderId }
import skl { Option }

pub record CustomerId { value: Int }

pub record Customer { id: CustomerId, last_order: Option<OrderId> }
K
cat > order/order.kl <<'K'
import customer { CustomerId }

pub record OrderId { value: Int }

pub record Order { id: OrderId, customer: CustomerId }
K
cat > main.kl <<'K'
import customer { Customer, CustomerId }
import order { Order, OrderId }
import skl { Some, System, print }

fn main() using (system: System) {
    const order = Order { id: OrderId(1), customer: CustomerId(2) }
    const customer = Customer { id: order.customer, last_order: Some(order.id) }
    print("{customer.id.value}")
}
K
java -jar "$root/target/kilan.jar" run . ; python3 "$root/docs/measurements/architecture/cycles.py" .
