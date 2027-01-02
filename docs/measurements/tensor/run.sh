#!/bin/sh
# Repeats all trials. Needs JDK 21, Maven, gcc, git, python3 and the network. Usage: run.sh <empty directory>
set -e
here=$(cd "$(dirname "$0")" && pwd)
repository=$(cd "$here/../../.." && pwd)
mkdir -p "$1" && cd "$1" && work=$PWD
cp -r "$here"/* . && mkdir kilan && cp -r "$repository/src" "$repository/pom.xml" kilan
(cd kilan && patch -s -p1 < "$here/../foreign/prototype.patch" && mvn -q -B -DskipTests package)
kilan() { java -jar "$work/kilan/target/kilan.jar" "$@" 2>&1 | grep -v 'Picked up\|compiled' || true; }
python3 -m venv python && python/bin/pip -q install numpy onnx onnxruntime scipy-openblas64

echo "== a neural network, in Python"; python/bin/python model.py onnx/digits.onnx
cat > pom.xml <<P
<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion><groupId>x</groupId><artifactId>x</artifactId><version>1</version>
<dependencies><dependency><groupId>com.microsoft.onnxruntime</groupId><artifactId>onnxruntime</artifactId><version>1.20.0</version></dependency></dependencies></project>
P
mvn -q -B dependency:copy-dependencies -DoutputDirectory="$work/onnx/onnx/libraries" -DincludeScope=runtime
echo "== the same, in Kilan"; (cd onnx && kilan run .)
echo "== one number after the other"; java Access.java 2>&1 | grep each
echo "== OpenBLAS"
library=$(python/bin/python -c 'import scipy_openblas64; print(scipy_openblas64.get_lib_dir())')
gcc -O2 cost.c -o cost -L"$library" -l:libscipy_openblas64_.so -Wl,-rpath,"$library" && ./cost
echo "== 32 bits"; python/bin/python rounding.py
echo "== a view in Kilan"; kilan run view
echo "== a view that leaves its scope"; kilan check scope
echo "== llama.h"
git clone -q --depth 1 --branch v1.0.0 --filter=blob:none --sparse https://github.com/ggml-org/llama.cpp llama 2> /dev/null || git clone -q --depth 1 --filter=blob:none --sparse https://github.com/ggml-org/llama.cpp llama
(cd llama && git sparse-checkout set include 2> /dev/null && git log -1 --format='%cs %D')
python3 survey.py llama/include/llama.h
