#!/bin/sh
# Usage: run.sh kilan.jar
set -e
mkdir -p /tmp/b
python3 - <<'END'
with open('/tmp/b/text.txt', 'w') as f:
    for i in range(14000): f.write(f'This is line number {i} with an ä and some words\n')
with open('/tmp/b/rows.csv', 'w') as f:
    for i in range(10000): f.write(f'{i};"Name {i}";City {i % 50};something else here {i}\n')
END
head -c 100000000 /dev/urandom > /tmp/b/big.bin
for program in lines csv other parts; do java -Xmx400m -jar "$1" run "$(dirname "$0")/$program.kl"; done
