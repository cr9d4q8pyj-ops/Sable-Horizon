#!/usr/bin/env python3
"""Prepare locally supplied official dependencies without republishing upstream code."""
import hashlib
import json
from pathlib import Path
import shutil
import sys
import zipfile

root = Path(__file__).resolve().parent.parent
lock = json.loads((root / "dependencies/lock.json").read_text())
paths = [Path(arg) for arg in sys.argv[1:]]
if len(paths) in (4, 5, 6):
    lock += json.loads((root / "dependencies/rail-lock.json").read_text())
if len(paths) in (5, 6):
    lock += json.loads((root / "dependencies/flight-lock.json").read_text())
if len(paths) == 6:
    lock += json.loads((root / "dependencies/aeronautics-lock.json").read_text())
if len(paths) != len(lock):
    raise SystemExit("usage: prepare_dependencies.py sable-2.0.6.jar create-6.0.10.jar [simurail-0.1.4.jar simulated-1.3.1.jar [flight-control-0.6.2.jar [aeronautics-bundled-1.3.3.jar]]]")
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
