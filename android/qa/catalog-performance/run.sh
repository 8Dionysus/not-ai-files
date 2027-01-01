#!/usr/bin/env bash
# Pure Kotlin/JVM test of production selection and list presentation; no emulator.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$here/../../телефон/src/main/kotlin"
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
deps=(org.jetbrains.kotlin/kotlin-compiler-embeddable/2.5.0 org.jetbrains.kotlin/kotlin-build-tools-api/2.5.0 org.jetbrains.kotlin/kotlin-stdlib/2.5.0 org.jetbrains.kotlin/kotlin-reflect/1.6.10 org.jetbrains.kotlin/kotlin-daemon-embeddable/2.5.0 org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.0 org.jetbrains/annotations/13.0)
jars=()
for dep in "${deps[@]}"; do
    f="$(find "$cache/$dep" -name '*.jar' -print -quit)"
    [[ -f "$f" ]] || { echo "Missing cached compiler dependency: $dep" >&2; exit 1; }
    jars+=("$f")
done
cp="$(printf '%s:' "${jars[@]}")"
std="${jars[2]}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
"$java" -Xmx512m -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$std" \
    "$here/Immutable.kt" "$src/Model.kt" "$src/ListPresentation.kt" "$here/Fixture.kt" -d "$work/fixture.jar"
"$java" -Xmx512m -cp "$work/fixture.jar:$std" work.maister.polka.local.FixtureKt "$@"
