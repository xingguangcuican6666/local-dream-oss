#!/usr/bin/env bash
# Requires CMake, Ninja, a Linux C++17 compiler and initialized sd.cpp + ggml
# submodules. Work on a clean copy to catch patch conflicts on CI checkouts.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
cpp="$root/app/src/main/cpp"
sd="$cpp/3rdparty/stable-diffusion.cpp"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/src/ggml"
git -C "$sd" archive HEAD | tar -x -C "$tmp/src"
git -C "$sd/ggml" archive HEAD | tar -x -C "$tmp/src/ggml"
cd "$tmp/src"
for pass in 1 2; do
    cmake -DSDCPP_DIR="$PWD" -P "$cpp/dit/ApplyPatches.cmake"
done
cxx=${CXX:-c++}
"$cxx" -std=c++17 -I"$cpp/include" -Iinclude -Iggml/include -fsyntax-only "$cpp/dit/DitEngine.cpp"
if [[ $(uname -m) == aarch64 ]]; then
    "$cxx" -std=c++17 -O3 -I"$cpp/dit" "$root/tests/q4_repack.cpp" -o "$tmp/repack"
    "$tmp/repack"
fi
cmake -S . -B "$tmp/build" -G Ninja -DCMAKE_POLICY_VERSION_MINIMUM=3.10 \
    -DSD_BUILD_EXAMPLES=OFF -DSD_WEBP=OFF -DSD_WEBM=OFF -DGGML_CCACHE=OFF \
    -DGGML_OPENMP=OFF -DGGML_NATIVE=OFF -DCMAKE_BUILD_TYPE=Debug
cmake --build "$tmp/build" --target ggml -j 3
"$cxx" -std=c++17 -Wno-deprecated-declarations -DGGML_MAX_NAME=160 -DGGML_USE_CPU \
    -I. -Isrc -Iinclude -Isrc/core -Ithirdparty -Iggml/include -ffunction-sections \
    -fdata-sections "$root/tests/dit_graph.cpp" src/core/{ggml_graph_cut,ggml_extend,ggml_extend_backend,util}.cpp \
    -Wl,--gc-sections -L"$tmp/build/ggml/src" -lggml -lggml-cpu -lggml-base -pthread -o "$tmp/graphs"
"$tmp/graphs"
