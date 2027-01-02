#!/usr/bin/env bash
# JDK 17 and Android SDK 36. Keep compilation in the bounded Gradle heap.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
shared=(core ui host metadata desktop)
android=(debug data app)
case "${1:-}" in
  --release-only) groups=(release); shift ;;
  --integration-only) groups=(integration); shift ;;
  --android-only) groups=("${android[@]}"); shift ;;
  --shared-only) groups=("${shared[@]}"); shift ;;
  --ci)
    read -ra groups <<< "${CI_CHECKS:?No CI checks selected}"
    if (( ${#groups[@]} == 0 )); then echo "No CI checks selected" >&2; exit 2; fi
    shift ;;
  *) groups=("${shared[@]}" "${android[@]}") ;;
esac

tasks=()
for group in "${groups[@]}"; do
  case "$group" in
    core) tasks+=(:core:shared:jvmTest) ;;
    ui) tasks+=(:shared:ui:jvmTest) ;;
    host) tasks+=(:shared:ui:testAndroidHostTest) ;;
    metadata) tasks+=(:shared:ui:compileCommonMainKotlinMetadata) ;;
    desktop) tasks+=(:desktopApp:compileKotlinJvm) ;;
    debug) tasks+=(:app:assembleDebug) ;;
    data) tasks+=(:core:data:testDebugUnitTest) ;;
    app) tasks+=(:app:testDebugUnitTest) ;;
    release) tasks+=(:app:assembleRelease :app:lintRelease) ;;
    # The device tests already build the debug APK. Keep it out of the other CI job.
    integration) tasks+=(:app:assembleDebug :core:data:connectedDebugAndroidTest :app:connectedDebugAndroidTest -PciSmoke) ;;
    *) echo "Unknown verification group: $group" >&2; exit 2 ;;
  esac
done
exec bash ./gradlew --no-daemon --max-workers="${KGS_GRADLE_WORKERS:-1}" \
  -Dorg.gradle.jvmargs='-Xmx4096m -XX:MaxMetaspaceSize=768m -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8' \
  -Pkotlin.compiler.execution.strategy=in-process \
  "${tasks[@]}" "$@"
