#!/usr/bin/env bash
# Builds and tests the shared core and the Linux app using only a JDK (17+). No Gradle, no downloads.
set -euo pipefail
cd "$(dirname "$0")"
OUT=build
rm -rf "$OUT" && mkdir -p "$OUT/core" "$OUT/test" "$OUT/desktop"

javac --release 17 -Xlint:all -d "$OUT/core" $(find core/src/main -name '*.java')
javac --release 17 -cp "$OUT/core" -d "$OUT/test" $(find core/src/test -name '*.java')
java -cp "$OUT/core:$OUT/test" app.sidekick.core.CoreTests

javac --release 17 -Xlint:all -cp "$OUT/core" -d "$OUT/desktop" $(find desktop/src/main -name '*.java')
mkdir -p "$OUT/dist"
printf 'Main-Class: app.sidekick.desktop.Sidekick\n' > "$OUT/manifest.txt"
jar --create --file "$OUT/dist/sidekick.jar" --manifest "$OUT/manifest.txt" \
    -C "$OUT/core" . -C "$OUT/desktop" .
echo "Built $OUT/dist/sidekick.jar  (run: java -jar $OUT/dist/sidekick.jar help)"
