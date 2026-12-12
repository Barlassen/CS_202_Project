#!/bin/sh
# Compiles and starts MarketLab. Needs a JDK, version 17 or newer.
cd "$(dirname "$0")" || exit 1
javac=javac
java=java
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  javac=$JAVA_HOME/bin/javac
  java=$JAVA_HOME/bin/java
fi
if ! "$javac" --release 17 -version >/dev/null 2>&1; then
  echo "A JDK, version 17 or newer, wasn't found. Install one or set JAVA_HOME." >&2
  exit 1
fi
rm -rf build
"$javac" --release 17 -encoding UTF-8 -cp "lib/*" -sourcepath src -d build src/marketlab/Main.java || exit 1
exec "$java" -cp "build:lib/*" marketlab.Main
