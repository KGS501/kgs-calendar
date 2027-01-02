#!/usr/bin/env bash
# Called by Xcode with SDK_NAME, ARCHS, CONFIGURATION and signing settings in the environment.
set -euo pipefail
if [[ "$(uname -s)" != Darwin ]]; then
  echo 'Building the Apple framework requires macOS with Xcode.' >&2
  exit 1
fi
if [[ -z "${JAVA_HOME:-}" ]]; then
  export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi
cd "$(dirname "${BASH_SOURCE[0]}")/.."
# Native Release optimization of the whole app needs more heap than the JVM/Android checks:
# 3 GiB ran out of memory once the full app was shared. 6 GiB leaves ~1 GB of the 7 GB macOS runner
# for Xcode, which only waits meanwhile; one worker and two processors. KGS_APPLE_FRAMEWORK_HEAP
# overrides it.
# The compiler keeps the calls between functions in a table that doubles when it is full. Since the
# app has more than 26.8 million of them, that takes 1 GiB in one piece. Java's default collector
# didn't find that piece in 6 GiB; the parallel one moves everything together and does. The small
# limit for new objects leaves the room to the table.
heap="${KGS_APPLE_FRAMEWORK_HEAP:-6144m}"
exec bash ./gradlew :shared:ui:embedAndSignAppleFrameworkForXcode --no-daemon --max-workers=1 \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Dorg.gradle.jvmargs="-Xmx$heap -XX:+UseParallelGC -XX:MaxNewSize=512m -XX:MaxMetaspaceSize=768m -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8"
