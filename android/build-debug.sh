#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME='D:\dev\jdk-17'
export ANDROID_HOME='D:\dev\android-sdk'
# Keep build caches inside the workspace so generated artifacts stay isolated.
export GRADLE_USER_HOME='D:/阅读/android/.gradle-home'
./gradlew :app:assembleDebug :app:testDebugUnitTest "$@" --max-workers=1 --no-daemon --no-watch-fs -Dorg.gradle.jvmargs='-Xmx1024m -XX:HeapBaseMinAddress=2G -Dfile.encoding=UTF-8' -Dorg.gradle.internal.http.connectionTimeout=20000 -Dorg.gradle.internal.http.socketTimeout=20000 --console=plain --stacktrace
