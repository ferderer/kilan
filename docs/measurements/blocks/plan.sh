#!/bin/sh
# Stands for the compiler: lets 'Html.parse' rewrite the blocks of a program, then runs it. Usage: plan.sh <kilan.jar> <directory>
here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
java -Dkilan.pieces="$work/pieces" -jar "$1" check "$2" > /dev/null 2>&1
mkdir "$work/plan" && cp -r "$2/blocks" "$2/html" "$work/plan"
python3 -I "$here/plan.py" "$work/pieces" > "$work/plan/main.kl"
java -jar "$1" run "$work/plan" 2>/dev/null > "$work/rewritten"
if grep '^mistake' "$work/rewritten"; then exit 1; fi
[ -z "$3" ] || cat "$work/rewritten"
java -Dkilan.plan="$work/rewritten" -jar "$1" run "$2" 2>&1 | grep -v 'Picked up'
