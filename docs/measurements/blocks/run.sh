#!/bin/sh
# Repeats the trials of Block-Models.md in a copy of the prototype. Needs JDK 21, Maven, git, python3 and the network.
# 'blocks.patch' builds on the patch for foreign functions, because the SQL example uses a real database. Usage: run.sh <empty directory>
set -e
here=$(cd "$(dirname "$0")" && pwd)
repository=$(cd "$here/../../.." && pwd)
foreign="$repository/docs/measurements/foreign"
mkdir -p "$1" && cd "$1"
# The state for which the patches were made; what they try is partly in the compiler since then
mkdir kilan && git -C "$repository" archive 348e770 | tar x -C kilan
(cd kilan && patch -s -p1 < "$foreign/prototype.patch" && patch -s -p1 < "$here/blocks.patch" && mvn -q -B -DskipTests package)
cp -r "$here/page" "$here/query" "$here/mixed" "$here/compare" "$here/names" "$here/text" .
cp -r "$here/blocks" .
for program in page query mixed text; do cp -r "$here/blocks" $program; done
cp -r page/html text && cp -r page/html mixed
cp -r "$foreign/sql/sql" query/sql && cat query/query.kl >> query/sql/sql.kl && rm query/query.kl query/sql/module.toml
sed -i 's/import skl { Option, Resource, Value }/import blocks { BlockProcessor }\nimport skl { Option, Ref, Resource, Value, snapshot }/' query/sql/sql.kl
mvn -q -B dependency:copy -Dartifact=com.h2database:h2:2.3.232 -DoutputDirectory="$PWD/query/sql/libraries"
cp -r query/sql mixed && echo 'foreign = true' | tee query/module.toml > mixed/module.toml
kilan() { java -jar kilan/target/kilan.jar "$@" 2>&1 | grep -v 'Picked up' || true; }

mkdir literals && mv text/literals.kl literals/main.kl
echo "== the example of the author"; kilan run text
echo "== texts as values"; kilan run literals
echo "== a page, compared with Okygraph"
git clone -q --depth 1 https://github.com/ferderer/okygraph okygraph
plugin=okygraph/okygraph-maven-plugin/src/main
mkdir -p tool site
javac -d tool $plugin/java/dev/okygraph/maven/Transpiler.java $plugin/java/dev/okygraph/maven/Token*.java $plugin/java/dev/okygraph/maven/ParsingContext.java "$here/Run.java"
java -cp tool dev.okygraph.maven.Run "$here/BlogView.oky" > site/BlogView.java
sed 's/\${package}/site/' $plugin/resources/base-classes/STANDALONE.template > site/OkyTemplate.java
javac -d out site/*.java
java -cp out site.BlogView > okygraph.html
rm page/check_cases.kl; "$here/plan.sh" kilan/target/kilan.jar page > kilan.html
same() { sed 's/^ *//; /^$/d' "$1"; }
same okygraph.html > a && same kilan.html > b && diff a b && echo "the same, apart from indentation"
echo "== SQL with a real database"; kilan run query
echo "== SQL and HTML in one function"; kilan run mixed
mistake() {
    echo "== $1"; printf '%s\n' "$2" > mixed/main.kl; kilan check mixed | head -2
}
mistake "no processor" 'fn show() {`<p>x</p>`}
fn main() { show() }'
mistake "two processors" 'import html { Html }
import sql { Query }
import skl.files { IoError }
fn show() using (html: Html, query: Query) raises IoError {`<p>x</p>`}
fn main() { }'
mistake "a text where the database expects a block" 'import skl { Option }
import sql { Database, SqlError }
fn show(name: String) using (db: Database) raises SqlError {
    const found = db.all(row => row.int(1).or(0), `select id from customer where name = {name}`)
}
fn main() { }'
echo "== the tests of 'parse'"; cp "$here/page/check_cases.kl" page; kilan test page; rm page/check_cases.kl
echo "== attributes: HTML is parsed by Kilan code while the program is compiled"
cp -r "$here/form" . && cp -r blocks page/html form && "$here/plan.sh" kilan/target/kilan.jar form show
wrong() {
    echo "== $1"; rm -rf wrong && cp -r form wrong && sed -i "$2" wrong/form/form.kl; "$here/plan.sh" kilan/target/kilan.jar wrong | head -1
}
wrong "a component in an attribute" 's/title="{field.hint}"/title="{Badge("x")}"/'
wrong "a value in a handler" 's/<form action/<form onsubmit="{"x"}" action/'
wrong "an attribute without quotes" "s/size='{field.size}'/size={field.size}/"
echo "== two packages with the same names"; cp -r "$here/alias" . && kilan run alias
echo "== what following the context would cost at run time"; java "$here/Scan.java" kilan.html 2>/dev/null | tail -1
echo "== '<' for comparable types"; kilan run compare
echo "== a union of two types with the same name"; kilan run names
echo "== where templates output values: Okygraph's examples, then Gitea"
python3 -I "$here/contexts.py" oky okygraph/examples
git clone -q --depth 1 --filter=blob:none --sparse https://github.com/go-gitea/gitea gitea && (cd gitea && git sparse-checkout set templates)
python3 -I "$here/contexts.py" go gitea/templates
