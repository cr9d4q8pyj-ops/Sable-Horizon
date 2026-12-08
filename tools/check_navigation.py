#!/usr/bin/env python3
"""Run data, codec and ideal guidance checks; no game, server, network or Gradle."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parent.parent
report = root / "artifacts/compile-check"
environment = json.loads((report / "environment.json").read_text())
if environment["exit_code"] != 0:
    raise SystemExit("Run check_compile.py successfully first.")
staged = Path(tempfile.gettempdir()) / ("sablehorizon-data-check-" + hashlib.sha256(str(root).encode()).hexdigest()[:12])
if staged.exists():
    shutil.rmtree(staged)
shutil.copytree(environment["output"], staged)
java = Path(os.environ["JAVA_HOME"])/"bin/java" if "JAVA_HOME" in os.environ else root.parent / ".tools/jdk-21/Contents/Home/bin/java"
classpath = ":".join([str(staged), *environment["classpath"]])
result = subprocess.run([str(java), "-cp", classpath,
                         "com.vicoleagues.sablehorizon.navigation.NavigationDataChecks"],
                        capture_output=True, text=True, cwd=staged)
log = result.stdout + result.stderr
(report / "navigation-data-checks.log").write_text(log)
print(log)
raise SystemExit(result.returncode)
