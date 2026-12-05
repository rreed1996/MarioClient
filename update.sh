#!/bin/sh
# MarioClient updater for Linux/macOS: pulls the latest code, rebuilds,
# launches. Needs a Java 21 JDK and git; Apache Ant is downloaded into
# tools/ if it is not installed.
set -u
cd "$(dirname "$0")" || exit 1

ANT_VER=1.10.15
ANT_DIR="$PWD/tools/apache-ant-$ANT_VER"
ANT_URL="https://archive.apache.org/dist/ant/binaries/apache-ant-$ANT_VER-bin.zip"

fail() { echo "$1"; exit 1; }

command -v javac >/dev/null 2>&1 || fail "A Java 21 JDK is needed (https://adoptium.net)."

if command -v git >/dev/null 2>&1 && [ -d .git ]; then
    echo "Checking for updates..."
    git pull --ff-only || echo "Could not update automatically; continuing with the code you have."
else
    echo "git not found or not a git checkout; skipping update."
fi

if command -v ant >/dev/null 2>&1; then
    ANT=ant
elif [ -x "$ANT_DIR/bin/ant" ]; then
    ANT="$ANT_DIR/bin/ant"
else
    echo "Downloading Apache Ant $ANT_VER..."
    mkdir -p tools
    curl -L -f -o tools/ant.zip "$ANT_URL" || fail "Download failed."
    (cd tools && unzip -q ant.zip && rm ant.zip) || fail "Could not unpack Ant."
    chmod +x "$ANT_DIR/bin/ant"
    ANT="$ANT_DIR/bin/ant"
fi

echo "Building..."
if ! "$ANT" -q; then
    [ -f bin/hafen.jar ] || fail "BUILD FAILED and there is no previous build to launch."
    echo "BUILD FAILED - launching the previous build instead."
fi

echo "Starting MarioClient..."
exec java -Xmx2g -Dsun.java2d.uiScale.enabled=false -jar bin/hafen.jar
