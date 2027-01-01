#!/usr/bin/env python3
"""Build in a colon-free staging path; keep the user-selected project name intact."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import re

root = Path(__file__).resolve().parent.parent
stage = Path(tempfile.gettempdir()) / ("sablehorizon-" + hashlib.sha256(str(root).encode()).hexdigest()[:12])
stage.mkdir(exist_ok=True)
# ':' is a JVM classpath separator on macOS/Linux, even inside a quoted argument.
# Copy inputs so Gradle never emits a classpath containing the project-folder colon.
if (stage / "source").exists():
    shutil.rmtree(stage / "source")
shutil.copytree(root / "source", stage / "source")
shutil.copytree(root / "dependencies", stage / "dependencies", dirs_exist_ok=True)
if (stage / "runtime").is_symlink():
    (stage / "runtime").unlink()
if (root / "runtime").is_dir():
    shutil.copytree(root / "runtime", stage / "runtime", dirs_exist_ok=True)
else:
    # A fresh public source checkout contains no game instances or saves.
    (stage / "runtime").mkdir(exist_ok=True)
if "runGameTestServer" in os.sys.argv[1:] and "-PfreshGameTests" in os.sys.argv[1:]:
    # Only disposable staging worlds: failed runs may leave valid saved bindings
    # which would otherwise auto-restore and consume the next run's retention limit.
    test_world=stage/"runtime/gametest/world"
    if test_world.exists():shutil.rmtree(test_world)
environment = os.environ.copy()
if "GRADLE_USER_HOME" in environment:
    # Keep *all* loader classpaths consistent and ASCII. Gradle canonicalizes
    # symlinked caches, so seed an isolated cache rather than aliasing individual
    # runtime JARs. Only immutable artifacts may share inodes; metadata is copied.
    shared = Path(environment["GRADLE_USER_HOME"])
    isolated = stage / "gradle-isolated"
    if not (isolated / ".seeded").exists():
        def seed_file(source, destination):
            source = Path(source)
            if source.suffix in {".jar", ".zip"} or "assets/objects" in str(source):
                try:
                    os.link(source, destination)
                    return destination
                except OSError:
                    pass
            return shutil.copy2(source, destination)
        for relative in ["wrapper", "caches/modules-2", "caches/neoformruntime"]:
            if (shared / relative).exists():
                shutil.copytree(shared / relative, isolated / relative, dirs_exist_ok=True,
                                copy_function=seed_file, ignore=shutil.ignore_patterns("*.lock", "*.lck", "*.part"))
        (isolated / ".seeded").touch()
    environment["GRADLE_USER_HOME"] = str(isolated)
command = [str(stage / "source/gradlew"), "--project-cache-dir", str(stage / ".cache"), *os.sys.argv[1:]]

# A staging directory survives version changes. Copy this build's JARs back
# without reviving retired releases or removing the previous workspace build.
properties = (stage / "source/gradle.properties").read_text()
version = re.search(r"^mod_version\s*=\s*(\S+)", properties, re.M)
current = version[1] if version else None
for argument in os.sys.argv[1:]:
    if argument.startswith("-Pmod_version="):
        current = argument.split("=", 1)[1]

def skip_other_builds(directory, names):
    path = Path(directory)
    if not current or path not in (stage / "artifacts/dist", stage / "artifacts/build/libs"):
        return []
    return [name for name in names
            if re.fullmatch(r"sablehorizon-(?:standalone-)?1\.21\.1-.*\.jar", name)
            and not name.endswith((f"1.21.1-{current}.jar", f"1.21.1-{current}-sources.jar"))]

try:
    started = time.time()
    result = subprocess.run(command, cwd=stage / "source", env=environment)
finally:
    if (stage / "artifacts").exists():
        shutil.copytree(stage / "artifacts", root / "artifacts", dirs_exist_ok=True,
                        ignore=skip_other_builds)
    if (stage / "runtime").exists():
        shutil.copytree(stage / "runtime", root / "runtime", dirs_exist_ok=True)
code = result.returncode
if code == 0 and "runGameTestServer" in os.sys.argv[1:]:
    # NeoForge can return exit code 0 on a pre-loading failure. A successful
    # Gradle invocation alone is not evidence that GameTests actually ran.
    log = stage / "runtime/gametest/logs/latest.log"
    content = log.read_text(errors="replace") if log.exists() else ""
    if (not log.exists() or log.stat().st_mtime < started
            or not re.search(r"All \d+ required tests passed", content)
            or "required tests failed" in content
            or "Failed to start the minecraft server" in content):
        print("GameTest verification failed: no fresh successful test summary.", file=os.sys.stderr)
        code = 1
raise SystemExit(code)
