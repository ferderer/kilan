#!/bin/sh
# Connects LibTorch through C++ and calls it through C. Needs g++ 13, python3 and the network; loads 550 MB.
# Usage: run.sh <empty directory>
set -e
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$1" && cd "$1"
cp "$here"/* . && python3 -m venv python
python/bin/pip download -q --no-deps torch==2.16.0 nvidia-cuda-runtime nvidia-cuda-cupti -d wheels
python3 - <<'P'
import glob
import pathlib
import zipfile

wanted = ("libtorch_cpu.so", "libc10.so", "libgomp", "libcudart.so", "libcupti.so")
for wheel in glob.glob("wheels/*.whl"):
    archive = zipfile.ZipFile(wheel)
    for name in archive.namelist():
        file = name.rsplit("/", 1)[-1]
        if name.startswith("torch/include/") and file:
            archive.extract(name)
        elif file.startswith(wanted):
            pathlib.Path("libraries").mkdir(exist_ok=True)
            pathlib.Path("libraries", file).write_bytes(archive.read(name))
P
python3 border.py torch.kl dev.kilan.torch
translate() { g++ -std=c++20 -O1 -w "$@" -I. -Itorch/include -Itorch/include/torch/csrc/api/include; }
translate -c torch_border.cpp -o torch.o && gcc -Wall -c main.c -o main.o
g++ main.o torch.o -o main -Llibraries -l:libtorch_cpu.so -l:libc10.so -Wl,-rpath,"$PWD/libraries" -Wl,--allow-shlib-undefined && ./main
mistake() {
    echo "== $1"; cp torch.cpp kept.cpp; sed -i "$2" torch.cpp
    translate -fsyntax-only torch_border.cpp 2>&1 | grep error: | head -1 || true; mv kept.cpp torch.cpp
}
mistake "another type" 's/^int64_t zeros(int64_t rows, /int64_t zeros(int rows, /'
mistake "a missing function" 's/^int64_t size(/int64_t count(/'
mistake "a missing variant" 's/Failed/Broken/g'
mistake "a missing field" 's/struct Failed { std::string message; }/struct Failed { std::string text; }/'
