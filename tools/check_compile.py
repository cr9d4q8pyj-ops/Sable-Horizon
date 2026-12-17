#!/usr/bin/env python3
"""Compile against cached APIs in the filesystem sandbox; never launch a game or Gradle."""
import hashlib
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

root = Path(__file__).resolve().parent.parent
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument("--neo-version",help="Override the API version for a compatibility matrix check")
options=parser.parse_args()
properties=dict(line.split("=",1) for line in (root/"source/gradle.properties").read_text().splitlines() if "=" in line and not line.startswith("#"))
neo_version=options.neo_version or properties["neo_version"]
stage = Path(tempfile.gettempdir()) / ("sablehorizon-" + hashlib.sha256(str(root).encode()).hexdigest()[:12])
check = Path(tempfile.gettempdir()) / ("sablehorizon-javac-" + hashlib.sha256(str(root).encode()).hexdigest()[:12])
deps = check / "deps"
deps.mkdir(parents=True, exist_ok=True)
for original in (root / "dependencies").rglob("*.jar"):
    if "bundled" not in original.name:
        destination = deps / original.name
        if not destination.exists() or destination.stat().st_mtime_ns != original.stat().st_mtime_ns:
            shutil.copy2(original, destination)

cached = stage / "gradle-isolated/caches/modules-2/files-2.1"
if not cached.exists():
    cached = Path.home()/".gradle/caches/modules-2/files-2.1"
if not cached.exists():
    raise SystemExit("No seeded compile dependencies; prepare the normal development environment first.")
api_dir=check/("api-"+neo_version)
api_dir.mkdir(parents=True,exist_ok=True)
for artifact_root in (root/"artifacts/build/moddev/artifacts",stage/"artifacts/build/moddev/artifacts"):
    for original in artifact_root.glob("neoforge-"+neo_version+"*.jar"):
        if "-sources" not in original.name:
            shutil.copy2(original,api_dir/original.name)
api_jars=list(api_dir.glob("*.jar"))
if not any(path.name==f"neoforge-{neo_version}-merged.jar" for path in api_jars):
    raise SystemExit(f"Build NeoForge {neo_version} APIs first; no matching merged jar is cached.")
# Select the loader and mixin versions declared by this exact NeoForge userdev.
userdev=next((cached/"net.neoforged/neoforge"/neo_version).rglob("*userdev.jar"),None)
if userdev is None:raise SystemExit("Missing target NeoForge userdev metadata")
with zipfile.ZipFile(userdev) as archive:
    libraries=json.loads(archive.read("config.json"))["libraries"]
selected={tuple(coordinate.split(":")[:2]):coordinate.split(":")[2] for coordinate in libraries}
def compatible(path):
    if path.name.startswith("neoforge-"):
        return False # Minecraft/NeoForge classes come only from api_jars above.
    parts=path.parts
    if "files-2.1" in parts:
        i=parts.index("files-2.1")
        if len(parts)>i+3:
            version=selected.get((parts[i+1],parts[i+2]))
            if version is not None and parts[i+3]!=version:return False
    return True
classpath = api_jars
classpath += list(deps.glob("*.jar"))
legacy=[Path(line) for line in (root / "artifacts/build/moddev/gameTestServerLegacyClasspath.txt").read_text().splitlines()]
classpath += [path for path in legacy+list(cached.rglob("*.jar")) if compatible(path)]
classpath = list(dict.fromkeys(str(p) for p in classpath if p.exists() and "-sources" not in p.name))
report = root/("artifacts/compile-check" if neo_version==properties["neo_version"] else "artifacts/compatibility/"+neo_version)
output = report/"classes"
if output.exists():
    shutil.rmtree(output)
output.mkdir(parents=True)
sources = list((root / "source/src/main/java").rglob("*.java")) + list((root / "source/src/gametest/java").rglob("*.java"))
sources += list((root / "source/src/smoketest/java").rglob("*.java"))
fingerprint = hashlib.sha256()
for path in sorted(sources):
    fingerprint.update(str(path.relative_to(root)).encode() + b"\0" + path.read_bytes() + b"\0")
arguments = ["--release", "21", "-proc:none", "-encoding", "UTF-8", "-implicit:none", "-sourcepath", "", "-classpath", ":".join(classpath), "-d", str(output)]
arguments += [str(path) for path in sources]
argfile = check / "javac.args"
argfile.write_text("\n".join(json.dumps(value, ensure_ascii=False) for value in arguments))
javac = Path(os.environ["JAVA_HOME"])/"bin/javac" if "JAVA_HOME" in os.environ else root.parent / ".tools/jdk-21/Contents/Home/bin/javac"
result = subprocess.run([str(javac), "-J-Xmx2G", "@" + str(argfile)], capture_output=True, text=True)
(output.parent / "javac.log").write_text(result.stdout + result.stderr)
(output.parent / "environment.json").write_text(json.dumps({"classpath": classpath, "output": str(output), "neo_version":neo_version,"sources": len(sources), "java_fingerprint": fingerprint.hexdigest(), "exit_code": result.returncode}, indent=2))
print(result.stdout + result.stderr)
print(f"Compile-only: NeoForge {neo_version}, {len(sources)} explicit sources, exit {result.returncode}. No game was launched.")
raise SystemExit(result.returncode)
