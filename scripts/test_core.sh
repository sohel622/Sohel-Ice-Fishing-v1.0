#!/usr/bin/env bash
# Desktop autotest for the C++ game core (no Android needed).
# Needs a host C++17 compiler: g++ (or clang++ / zig c++).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CXX="${CXX:-g++}"
mkdir -p "$ROOT/build"
"$CXX" -std=c++17 -O2 -Wall -Wextra -I"$ROOT/src" \
  "$ROOT/tests/test_core.cpp" "$ROOT/src/ice_core.cpp" \
  -o "$ROOT/build/test_core"
"$ROOT/build/test_core"
