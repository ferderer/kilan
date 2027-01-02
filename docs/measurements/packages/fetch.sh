#!/bin/sh
# Fetches the same 28 Go modules from the module mirror and directly from Git. Needs go, git and the network.
set -e
work=$(mktemp -d)
trap 'chmod -R u+w "$work"; rm -rf "$work"' EXIT
mkdir "$work/program"
cd "$work/program"
cat > go.mod <<'M'
module example
go 1.22
require github.com/gin-gonic/gin v1.10.0
require github.com/spf13/cobra v1.8.1
M
cat > main.go <<'M'
package main

import (
	_ "github.com/gin-gonic/gin"
	_ "github.com/spf13/cobra"
)

func main() {}
M
GOMODCACHE=$work/first GOPROXY=https://proxy.golang.org go mod tidy 2> /dev/null
modules=$(awk '/^\t/ { print $1 "@" $2 }' go.mod)
echo "modules: $(echo "$modules" | wc -l)"
for run in 1 2 3; do
    for way in https://proxy.golang.org direct; do
        export GOMODCACHE="$work/cache" GOPROXY="$way"
        begin=$(date +%s.%N)
        go mod download $modules
        end=$(date +%s.%N)
        git=$(du -sm "$GOMODCACHE/cache/vcs" 2> /dev/null | cut -f1)
        echo "$way: $(echo "$end - $begin" | bc) s, data of Git: ${git:-0} MB"
        chmod -R u+w "$GOMODCACHE"
        rm -rf "$GOMODCACHE"
    done
done
