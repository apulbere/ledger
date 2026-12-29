#!/bin/sh
# Runs in the build container: compiles the demo and replaces dist/ on the host.
set -eu
cd /work
# The wrapper jar directly: gradlew needs xargs, which the GraalVM image does not have.
# Its project cache goes to the build volume, so unchanged steps are skipped in the next container too.
java -jar gradle/wrapper/gradle-wrapper.jar -p web-demo --project-cache-dir /work/web-demo/build/gradle-cache \
    --no-daemon --console=plain site
rm -rf /host/dist/*
mkdir -p /host/dist
cp -R web-demo/build/site/. /host/dist/
# Docker Desktop maps ownership itself; on Linux root would own the files.
chown -R "$(stat -c %u:%g /host)" /host/dist
