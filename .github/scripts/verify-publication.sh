#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../.."
root=$PWD
case "$#:${1:-}" in
    0:) mode=jvm; jdk=17; unset ANDROID_HOME ANDROID_SDK_ROOT ;;
    1:--android)
        mode=android; jdk=21
        sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null || true)}
        if [[ ! -f "$sdk/platforms/android-36/android.jar" || ! -x "$sdk/build-tools/36.0.0/dexdump" ]]; then
            echo "Set ANDROID_HOME or sdk.dir with Android SDK 36 and Build Tools 36.0.0" >&2
            exit 1
        fi
        ANDROID_HOME=$(cd "$sdk" && pwd -P)
        export ANDROID_HOME
        unset ANDROID_SDK_ROOT
        ;;
    *) echo "Usage: $0 [--android]" >&2; exit 2 ;;
esac
java="${JAVA_HOME:+$JAVA_HOME/bin/}java"
if ! "$java" -XshowSettings:properties -version 2>&1 | grep -Eq "java.specification.version = $jdk$"; then
    echo "$mode verification requires JDK $jdk" >&2
    exit 1
fi

reports="$root/build/reports/publication/$mode"
mkdir -p "$reports"
reports=$(mktemp -d "$reports/run.XXXXXXXX")
echo "Reports: $reports"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
work=$(cd "$work" && pwd -P)
if [[ "$work/" == "$(pwd -P)/"* ]]; then
    echo "Choose a TMPDIR outside the checkout" >&2
    exit 1
fi
repository="$work/repository"
maven_local="$work/maven-local"
export GRADLE_USER_HOME="$work/gradle" HOME="$work/home" ANDROID_USER_HOME="$work/home/.android"
export JAVA_TOOL_OPTIONS="-Duser.home=$HOME"
unset GRADLE_RO_DEP_CACHE
mkdir -p "$repository" "$maven_local" "$HOME" "$work/producer/gradle"
printf 'Maven Local before publication and consumer builds (empty): %s\n' "$maven_local" \
    | tee "$reports/maven-local.txt"

source .github/scripts/prepare-consumer.sh
prepare_producer "$work/producer"
args=(--console=plain --max-workers=4 --no-daemon --no-build-cache --no-configuration-cache "-Dmaven.repo.local=$maven_local"
    -Dorg.gradle.java.installations.fromEnv=JDK17_HOME,JAVA_HOME_17_X64,JAVA_HOME_21_X64
    -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx2048m)
if [[ $mode == android ]]; then args+=("-ProbolectricMavenLocal=$work/robolectric"); fi
gradle_build() {
    local project=$1 repo=$2
    shift 2
    (cd "$project" && "$root/gradlew" "${args[@]}" "-PreleaseCheckRepository=$repo" "$@")
}

catalog="$work/producer/gradle/libs.versions.toml"
version=$(sed -n 's/^easylogger = "\([^"]*\)"$/\1/p' "$catalog")
kotlin=$(sed -n 's/^kotlin = "\([^"]*\)"$/\1/p' "$catalog")
[[ -n $version && $kotlin == 2.* ]]
candidate=$version

publish_and_check() {
    local output=$1
    mkdir -p "$output"
    gradle_build "$work/producer/plugins" "$repository" \
        :gradle-plugin:publishAllPublicationsToReleaseCheckRepository \
        :kotlin-plugin:publishAllPublicationsToReleaseCheckRepository \
        :easylogger-annotations:publishAllPublicationsToReleaseCheckRepository 2>&1 | tee "$output/publish.log"
    grep -Fx '> Task :gradle-plugin:generatePluginVersionKt' "$output/publish.log"
    grep -Fx '> Task :gradle-plugin:compileKotlin' "$output/publish.log"
    cp "$work/producer/plugins/gradle-plugin/build/generated/sources/pluginVersion/main/kotlin/PluginVersion.kt" "$output/"
    grep -Fx "    const val VERSION = \"$version\"" "$output/PluginVersion.kt"
    (cd "$repository" && find . -type f \( -name '*.pom' -o -name '*.jar' -o -name '*.module' \) | sort) \
        | tee "$output/artifacts.txt"
    (cd "$work/producer" && python3 "$root/.github/scripts/verify-publication-artifacts.py" \
        "$repository" "$output" "${JAVA_HOME:+$JAVA_HOME/bin/}javap") | tee "$output/artifact-checks.txt"
    (cd "$repository" && find . -path "*/$version/*.pom" -exec cp --parents {} "$output/" \; \
        -o -path "*/$version/*.jar" -exec sha256sum {} +) > "$output/jars.sha256"
}
publish_and_check "$reports/$version"
prepare_consumers "$work" "$mode" candidate
test_consumers "$work/producer" "$work" "$reports/$version" "$mode" candidate "$repository" "$version" "$kotlin"

version="$candidate-test"
sed -i "s/^easylogger = .*/easylogger = \"$version\"/" "$catalog"
publish_and_check "$reports/$version"
for consumer in "$work"/{builtin,custom,android}; do
    if [[ -d "$consumer" ]]; then cp "$catalog" "$consumer/gradle/"; fi
done
test_consumers "$work/producer" "$work" "$reports/$version" "$mode" changed "$repository" "$version" "$kotlin"
(cd .github/scripts && python3 -m verification.publication "$reports" "$mode" "$candidate")
test -z "$(ls -A "$maven_local")"
printf 'Maven Local after publication and consumer builds: empty\n' | tee -a "$reports/maven-local.txt"
