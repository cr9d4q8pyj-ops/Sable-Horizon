#!/usr/bin/env python3
"""Package own compiled main classes/resources only. Does not launch Gradle or Minecraft.

The result belongs in preview/, never dist/: loader/game acceptance is still required.
"""
import hashlib
import json
from pathlib import Path
import re
import zipfile

root = Path(__file__).resolve().parent.parent
environment = json.loads((root / "artifacts/compile-check/environment.json").read_text())
assert environment["exit_code"] == 0, "Compile sources first"
sources = sorted(path for tree in ("main", "gametest", "smoketest")
                 for path in (root / f"source/src/{tree}/java").rglob("*.java"))
fingerprint = hashlib.sha256()
for path in sources:
    fingerprint.update(str(path.relative_to(root)).encode() + b"\0" + path.read_bytes() + b"\0")
assert fingerprint.hexdigest() == environment.get("java_fingerprint"), "Sources changed since compilation"
properties = dict(line.split("=", 1) for line in (root / "source/gradle.properties").read_text().splitlines()
                  if "=" in line and not line.startswith("#"))
version = properties["mod_version"]
assert environment.get("neo_version")==properties["neo_version"], "Compiled APIs differ from the declared build target"
destination = root / "artifacts/preview" / f"sablehorizon-1.21.1-{version}-unverified.jar"
destination.parent.mkdir(parents=True, exist_ok=True)
allowed = set()
for path in (root / "source/src/main/java").rglob("*.java"):
    package = re.search(r"package\s+([\w.]+)\s*;", path.read_text()).group(1)
    allowed.add(package.replace(".", "/") + "/" + path.stem)
entries = {}
classes = Path(environment["output"])
for path in classes.rglob("*.class"):
    name = path.relative_to(classes).as_posix()
    if name[:-6].split("$")[0] in allowed:
        entries[name] = path.read_bytes()
assert all(name + ".class" in entries for name in allowed), "Missing compiled main classes"
for path in (root / "source/src/main/resources").rglob("*"):
    if not path.is_file():
        continue
    name = path.relative_to(root / "source/src/main/resources").as_posix()
    data = path.read_bytes()
    if name == "META-INF/neoforge.mods.toml":
        data = data.replace(b"${mod_version}", version.encode())
    entries[name] = data
entries["META-INF/MANIFEST.MF"] = b"Manifest-Version: 1.0\r\nFMLModType: MOD\r\n\r\n"
entries["SABLEHORIZON-CANDIDATE.txt"] = (
    f"{version}: compile-only candidate. Loader, client UI, native flight, redstone and restart acceptance NOT RUN.\n"
    "Built from explicit own main classes/resources; no third-party jars or GameTest classes are included.\n"
).encode()
with zipfile.ZipFile(destination, "w", zipfile.ZIP_DEFLATED) as archive:
    for name, data in sorted(entries.items()):
        info = zipfile.ZipInfo(name, date_time=(2026, 11, 30, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        archive.writestr(info, data)
report = {"file": destination.name, "sha256": hashlib.sha256(destination.read_bytes()).hexdigest(),
          "neo_version":properties["neo_version"],
          "java_fingerprint": fingerprint.hexdigest(), "entries": len(entries),
          "classes": sum(name.endswith(".class") for name in entries),
          "status": "UNVERIFIED: compiled and packaged; no game or mod loader was launched"}
destination.with_suffix(".json").write_text(json.dumps(report, indent=2))
print(json.dumps(report, indent=2))
