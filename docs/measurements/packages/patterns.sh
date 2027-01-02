#!/bin/sh
# Which files the same patterns choose in Cargo, npm, Git and Java. Usage: patterns.sh <empty directory>
set -e
mkdir -p "$1" && cd "$1" && mkdir -p src pages/login
echo 'pub fn a() {}' > src/lib.rs
for file in index.html pages/list.html pages/login/form.html pages/login/.secret.html; do echo x > "$file"; done
git init -q . && git add -A
cat > Patterns.java <<'J'
import java.nio.file.*;
class Patterns {
    public static void main(String[] args) throws Exception {
        var matcher = FileSystems.getDefault().getPathMatcher("glob:" + args[0]);
        try (var files = Files.walk(Path.of(""))) {
            files.filter(file -> Files.isRegularFile(file) && matcher.matches(file)).sorted().forEach(System.out::println);
        }
    }
}
J
for pattern in '*.html' '**/*.html' 'pages/*.html' 'pages/**' 'pages' 'missing/*.html'; do
    printf '[package]\nname = "x"\nversion = "0.1.0"\nedition = "2021"\nlicense = "MIT"\ndescription = "x"\ninclude = ["src/", "%s"]\n' "$pattern" > Cargo.toml
    printf '{"name":"x","version":"1.0.0","files":["%s"]}' "$pattern" > package.json
    echo "== $pattern"
    echo "Cargo: $(cargo package --list --allow-dirty 2>/dev/null | grep html | tr '\n' ' ')"
    echo "npm:   $(npm pack --dry-run 2>&1 | grep -oE '[^ ]+\.html' | tr '\n' ' ')"
    echo "Git:   $(git ls-files -- "$pattern" | grep html | tr '\n' ' ')"
    echo "Java:  $(java Patterns.java "$pattern" | grep html | tr '\n' ' ')"
done
