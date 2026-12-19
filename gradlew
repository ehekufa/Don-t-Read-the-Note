#!/bin/sh
# Gradle wrapper script — Don't Read the Note
# Если файла gradle/wrapper/gradle-wrapper.jar нет, сгенерируй его установленным Gradle.
APP_BASE_NAME=`basename "$0"`
APP_HOME=`cd "${0%/*}" >/dev/null 2>&1 && pwd`
CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
if [ ! -f "$CLASSPATH" ]; then
  echo "gradle-wrapper.jar не найден. Установи Gradle 8.7 и запусти: gradle wrapper --gradle-version 8.7"
  exit 1
fi
exec java -classpath "$CLASSPATH" org.gradle.wrapper.GradleWrapperMain "$@"
