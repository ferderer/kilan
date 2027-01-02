#!/bin/sh
# Compares the size of a tree of dependencies with a plain list. Needs cargo and the network.
set -e
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
mkdir src
echo 'fn main() {}' > src/main.rs
cat > Cargo.toml <<'M'
[package]
name = "example"
version = "0.1.0"
edition = "2021"

[dependencies]
axum = "0.7"
reqwest = "0.12"
M
echo "packages: $(cargo tree --prefix none --no-dedupe 2> /dev/null | sort -u | wc -l)"
echo "tree, repetitions shortened: $(cargo tree 2> /dev/null | wc -l) lines"
echo "tree, complete: $(cargo tree --no-dedupe 2> /dev/null | wc -l) lines"
echo "entries of the lock file: $(grep -c "^name" Cargo.lock), names that occur twice: $(grep "^name" Cargo.lock | sort | uniq -d | wc -l)"
