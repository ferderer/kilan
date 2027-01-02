#!/bin/sh
# Runs the package 'net' with Java and with C, and shows which mistakes are found. Needs JDK 21, Maven, gcc and python3.
# 'prototype.patch' connects Java files in a copy of the prototype. Usage: run.sh <empty directory>
set -e
here=$(cd "$(dirname "$0")" && pwd)
repository=$(cd "$here/../../.." && pwd)
mkdir -p "$1" && cd "$1"
mkdir kilan www app && echo "hello from the server" > www/hello.txt
cp -r "$repository/src" "$repository/pom.xml" kilan
(cd kilan && patch -s -p1 < "$here/prototype.patch" && mvn -q -B -DskipTests package)
cp -r "$here/main.kl" "$here/net" app
(cd www && exec python3 -m http.server 8123 > /dev/null 2>&1) & server=$!
trap 'kill $server' EXIT
sleep 1
kilan() { java -jar kilan/target/kilan.jar "$@" 2>&1 | grep -v 'Picked up' || true; }

echo "== Java, through the interpreter"; kilan run app
echo "== C, called from Java"
(cd app/net && gcc -Wall -O2 -shared -fPIC net.c -o libnet.so && java --enable-preview --source 21 Call.java 2>&1 | grep -v 'WARNING\|Note\|Picked')

mistake() {
    echo "== $1"; rm -rf changed; cp -r app changed; sed -i "$3" "changed/net/$2"; kilan check changed | grep -v compiled | head -2
}
mistake "another type of a parameter" Net.java 's/long open(String host, long port)/long open(String host, int port)/'
mistake "a missing function" Net.java 's/static void close(/static void shut(/'
mistake "an exception that is no variant" net.kl 's/UnknownHost, Interrupted }/Interrupted }/'
mistake "an exception that Java does not handle" Net.java 's/throw new UnknownHost(e);/throw e;/'
echo "== no file"; rm changed/net/Net.java; kilan check changed
echo "== another type of a parameter in C"
sed 's/open(kl_bytes host, int64_t port/open(kl_bytes host, int port/' app/net/net.c > app/net/changed.c; gcc -c app/net/changed.c -o changed.o 2>&1 | head -1 || true

mkdir wrong && printf 'foreign = true\n' > wrong/module.toml
cat > wrong/Main.java <<'J'
final class Main {
    private static byte[] kept;
    static String a_text() { return null; }
    static double a_number() { return 0.0 / 0.0; }
    static String a_bad_text() { return "a\uD800"; }
    static long fails() { return 1 / new int[0].length; }
    static byte[] keep(byte[] bytes) { kept = bytes; return bytes; }
    static void change_later() { kept[0] = 'X'; }
}
J
for call in 'print(a_text())' 'print("{a_number()}")' 'print(a_bad_text())' 'print("{fails()}")'; do
    cat > wrong/main.kl <<K
import skl { print }
import skl.memory { Buffer }

foreign fn a_text() -> String
foreign fn a_number() -> Float
foreign fn a_bad_text() -> String
foreign fn fails() -> Int
foreign fn keep(bytes: Buffer<Byte>) -> Buffer<Byte>
foreign fn change_later()

fn main() {
    const bytes = "abc".bytes()
    const kept = keep(bytes)
    change_later()
    print("{bytes.to_string()} {kept.to_string()}")
    $call
}
K
    echo "== $call"; kilan run wrong | grep -v 'compiled\|  at '
done
