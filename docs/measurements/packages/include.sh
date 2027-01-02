#!/bin/sh
# What Cargo and npm pack if only the directory src is listed. Usage: include.sh <empty directory>
set -e
mkdir -p "$1/src" && cd "$1"
echo 'pub fn a() {}' > src/lib.rs
echo readme > README.md
echo licence > LICENSE
printf '[package]\nname = "x"\nversion = "0.1.0"\nedition = "2021"\nlicense = "MIT"\ndescription = "x"\ninclude = ["src/"]\n' > Cargo.toml
printf '{"name":"x","version":"1.0.0","files":["src"]}' > package.json
echo "Cargo:"; cargo package --list --allow-dirty
echo "npm:"; npm pack --dry-run 2>&1 | grep -E 'notice [0-9.]+ ?k?B'
