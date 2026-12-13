#!/bin/sh
# Source-only bootstrap for the official Gradle wrapper.
set -eu
cd "$(dirname "$0")"
jar=gradle/wrapper/gradle-wrapper.jar
hash=2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046
if [ ! -f "$jar" ]; then
    curl -fsSL --retry 3 https://raw.githubusercontent.com/gradle/gradle/v8.11.1/gradle/wrapper/gradle-wrapper.jar -o "$jar.$$"
    mv "$jar.$$" "$jar"
fi
echo "$hash  $jar" | sha256sum -c - >/dev/null
exec "${JAVA_HOME:+$JAVA_HOME/bin/}java" -classpath "$jar" org.gradle.wrapper.GradleWrapperMain "$@"
