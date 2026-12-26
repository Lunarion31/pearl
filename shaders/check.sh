#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for stage in vert frag; do
    glslangValidator -G triangle.$stage -o "$tmp/in"
    spirv-val --target-env opengl4.5 "$tmp/in"
    spirv-opt -O "$tmp/in" -o "$tmp/out"
    spirv-val --target-env opengl4.5 "$tmp/out"
    spirv-cross "$tmp/out" --msl --fixup-clipspace > "$tmp/$stage.metal"
    grep -Fq '[[user(locn0)]]' "$tmp/$stage.metal"
    if [[ ${1:-} == --update ]]; then cp "$tmp/$stage.metal" .; fi
    diff -u "$stage.metal" "$tmp/$stage.metal"
done
grep -Fq '[[color(0)]]' frag.metal
glslangValidator -G binding.frag -o "$tmp/binding"
spirv-val --target-env opengl4.5 "$tmp/binding"
spirv-cross "$tmp/binding" --msl --msl-decoration-binding > "$tmp/resource"
grep -Fq '[[texture(3)]]' "$tmp/resource"
grep -Fq '[[sampler(3)]]' "$tmp/resource"
