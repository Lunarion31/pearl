"""Writes THIRD-PARTY.txt: what is linked into the Metal library, and the licenses that ask to be named.

Run it from the project folder after changing native/Cargo.lock: python3 native/notices.py
"""
import json, pathlib, re, subprocess

MIT = """Permission is hereby granted, free of charge, to any person obtaining a copy of this
software and associated documentation files (the "Software"), to deal in the Software
without restriction, including without limitation the rights to use, copy, modify, merge,
publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons
to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or
substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED,
INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR
PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE
FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR
OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER
DEALINGS IN THE SOFTWARE."""

root = pathlib.Path(__file__).resolve().parent
meta = json.loads(subprocess.run(
    ["cargo", "metadata", "--offline", "--locked", "--format-version", "1", "--filter-platform", "aarch64-apple-darwin"],
    cwd=root, capture_output=True, check=True, text=True).stdout)
packages = {p["id"]: p for p in meta["packages"]}
nodes = {n["id"]: n for n in meta["resolve"]["nodes"]}
linked, todo = set(), [meta["resolve"]["root"]]
while todo:
    here = todo.pop()
    if here in linked:
        continue
    linked.add(here)
    for dep in nodes[here]["deps"]:
        normal = any(k["kind"] is None for k in dep["dep_kinds"])
        # Macros run while building and leave nothing of their own in the library.
        macro = any("proc-macro" in t["kind"] for t in packages[dep["pkg"]]["targets"])
        if normal and not macro:
            todo.append(dep["pkg"])
linked.discard(meta["resolve"]["root"])

texts, missing = {}, []
for package in sorted((packages[i] for i in linked), key=lambda p: (p["name"], p["version"])):
    folder = pathlib.Path(package["manifest_path"]).parent
    files = sorted(f for f in folder.iterdir() if re.match(r"(LICEN[SC]E|COPYING|COPYRIGHT|UNLICENSE)", f.name, re.I))
    # Where there is a choice, MetalPearl takes the MIT license.
    chosen = [f for f in files if "MIT" in f.name.upper()] or [f for f in files if "APACHE" not in f.name.upper()] or files
    title = f'{package["name"]} {package["version"]} ({package["license"]}), {package["repository"] or "crates.io"}'
    if chosen:
        texts.setdefault(chosen[0].read_text(errors="replace").strip(), []).append(title)
    else:
        assert "MIT" in package["license"], title
        missing.append(title + ", by " + (", ".join(re.sub(r" <.*?>", "", a) for a in package["authors"]) or "its authors"))

out = ["MetalPearl's Metal library is written in Rust and contains the following libraries.", ""]
for text, titles in texts.items():
    out += ["=" * 78, *titles, "-" * 78, text, ""]
if missing:
    out += ["=" * 78, "These come without a license file of their own. MetalPearl uses them under the MIT license.", *missing, "-" * 78, MIT, ""]
out += ["=" * 78, "The Rust standard library (MIT OR Apache-2.0), https://github.com/rust-lang/rust",
        "Copyright (c) The Rust Project Contributors", ""]
(root.parent / "THIRD-PARTY.txt").write_text("\n".join(out))
print(len(linked), "libraries,", len(texts), "license texts,", len(missing), "without a file:", [m.split(" (")[0] for m in missing])
