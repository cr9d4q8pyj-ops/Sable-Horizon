#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
joml=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.joml/joml" -name 'joml-1.10.5.jar' | head -1)
dir=artifacts/allocator-check
mkdir -p "$dir"
"$JAVA_HOME/bin/javac" -proc:none -cp "$joml" -d "$dir" source/src/main/java/com/vicoleagues/sablehorizon/navigation/ThrustAllocator.java tools/AllocatorChecks.java
"$JAVA_HOME/bin/java" -cp "$dir:$joml" AllocatorChecks
"$JAVA_HOME/bin/javac" -proc:none -d "$dir" source/src/main/java/com/vicoleagues/sablehorizon/navigation/DescentBrake.java tools/BrakeChecks.java
"$JAVA_HOME/bin/java" -cp "$dir" BrakeChecks
