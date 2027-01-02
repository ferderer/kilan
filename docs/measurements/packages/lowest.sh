#!/bin/sh
# Do packages compile with the lowest versions that they and their dependencies state? Needs cargo and the network.
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work" && mkdir src && echo 'fn main() {}' > src/main.rs
for package in 'axum = "0.7"' 'regex = "1"' 'serde_json = "1"' 'clap = { version = "4", features = ["derive"] }' \
    'tokio = { version = "1", features = ["full"] }' 'tracing-subscriber = "0.3"' 'rayon = "1"' 'itertools = "0.13"' \
    'chrono = "0.4"' 'uuid = { version = "1", features = ["v4"] }' 'rand = "0.8"' 'hyper = { version = "1", features = ["full"] }'; do
    printf '[package]\nname = "example"\nversion = "0.1.0"\nedition = "2021"\n\n[dependencies]\n%s\n' "$package" > Cargo.toml
    for choice in newest lowest; do
        rm -rf Cargo.lock target
        if [ $choice = lowest ]; then
            RUSTC_BOOTSTRAP=1 cargo generate-lockfile -Z minimal-versions 2> /dev/null
        fi
        result=$(cargo check 2>&1) && echo "ok    $choice $package" || echo "ERROR $choice $package: $(echo "$result" | grep '^error: could not' | head -1)"
    done
done
