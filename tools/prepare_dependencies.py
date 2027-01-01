#!/usr/bin/env python3
"""Prepare locally supplied official dependencies without republishing upstream code."""
import hashlib
import json
from pathlib import Path
import shutil
import sys
import zipfile

root = Path(__file__).resolve().parent.parent
paths = [Path(arg) for arg in sys.argv[1:]]
lock = []
for name in ("lock.json", "rail-lock.json", "flight-lock.json", "aeronautics-lock.json"):
    lock.extend(json.loads((root / "dependencies" / name).read_text(encoding="utf-8")))
if len(paths) != len(lock):
    raise SystemExit("usage: prepare_dependencies.py " + " ".join(entry["file"] for entry in lock))
# Validate every input before mutating the dependency directory.
for index, (path, entry) in enumerate(zip(paths, lock)):
    actual = hashlib.sha256(path.read_bytes()).hexdigest()
    if actual != entry["sha256"]:
        raise SystemExit(f"SHA-256 mismatch: {path}; expected {entry['sha256']}, actual {actual}")
for directory in ["mods", "compile"]:
    (root / "dependencies" / directory).mkdir(parents=True, exist_ok=True)
for index, (path, entry) in enumerate(zip(paths, lock)):
    destination = root / "dependencies/mods" / entry["file"]
    if path.resolve() != destination.resolve():
        shutil.copy2(path, destination)
    # Only Sable/Create's embedded libraries are needed on the compile path.
    if index >= 2:
        continue
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if name.startswith("META-INF/jarjar/") and name.endswith(".jar"):
                (root / "dependencies/compile" / Path(name).name).write_bytes(archive.read(name))
print("Dependencies verified and prepared.")
