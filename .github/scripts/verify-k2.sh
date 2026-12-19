#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
root=$PWD
source .github/scripts/prepare-consumer.sh
: "${JDK17_HOME:?Set JDK17_HOME}" "${JAVA_HOME:?Set JAVA_HOME to JDK 21}" "${ANDROID_HOME:?Set ANDROID_HOME}"
android_java=$JAVA_HOME
alternative=${1:-2.4.20}
[[ $alternative =~ ^2\.[0-9]+\.[0-9]+$ ]]
catalog=gradle/libs.versions.toml
baseline=$(sed -n 's/^kotlin = "\([^"]*\)"$/\1/p' "$catalog")
candidate=$(sed -n 's/^easylogger = "\([^"]*\)"$/\1/p' "$catalog")
[[ -n $candidate && $baseline == 2.* && $alternative != "$baseline" ]]
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
work=$(cd "$work" && pwd -P)
[[ "$work/" != "$(pwd -P)/"* ]] || { echo "Choose TMPDIR outside the checkout"; exit 1; }
mkdir -p build/reports/refactoring/16
reports=$(mktemp -d "$root/build/reports/refactoring/16/k2.XXXXXXXX")
echo "Reports: $reports"
mkdir "$work/maven"

args=(--console=plain --max-workers=4 --no-build-cache --no-configuration-cache
    "-Dmaven.repo.local=$work/maven" -Dorg.gradle.java.installations.fromEnv=JDK17_HOME,JAVA_HOME
    -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx2048m
    "-ProbolectricMavenLocal=$work/robolectric")

publish() {
    local producer="$work/producer-$1"
    prepare_producer "$producer"
    mkdir -p "$repo"
    sed -i "s/^kotlin = .*/kotlin = \"$1\"/" "$producer/$catalog"
    (cd "$producer/plugins" && "$root/gradlew" "${args[@]}" "-PreleaseCheckRepository=$repo" \
        :kotlin-plugin:dependencyInsight --configuration compileClasspath --dependency kotlin-compiler-embeddable \
        :gradle-plugin:dependencyInsight --configuration compileClasspath --dependency kotlin-gradle-plugin-api \
        :gradle-plugin:publishAllPublicationsToReleaseCheckRepository \
        :kotlin-plugin:publishAllPublicationsToReleaseCheckRepository \
        :easylogger-annotations:publishAllPublicationsToReleaseCheckRepository) 2>&1 | tee "$out/publish.log"
    for module in kotlin-compiler-embeddable kotlin-gradle-plugin-api; do
        grep -Fx "org.jetbrains.kotlin:$module:$1" "$out/publish.log"
    done
    (cd "$producer" && python3 "$root/.github/scripts/verify-publication-artifacts.py" \
        "$repo" "$out" "$JAVA_HOME/bin/javap") | tee "$out/artifacts.txt"
    (cd "$repo" && find . -type f \( -name '*.jar' -o -name '*.pom' \) | sort | xargs sha256sum) > "$out/manifest"
}

verify() {
    local project="$work/$1" kotlin=$2
    mkdir -p "$project/ir/gradle" "$project/ir/src"
    prepare_consumers "$project" jvm matrix
    prepare_consumers "$project" android matrix
    for target in builtin custom android; do
        sed -i "s/^kotlin = .*/kotlin = \"$kotlin\"/" "$project/$target/$catalog"
    done

    cp "$project/builtin/$catalog" "$project/ir/gradle/"
    cp -R plugins/kotlin-plugin/src/test "$project/ir/src/"
    echo 'pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }' > "$project/ir/settings.gradle.kts"
    cat > "$project/ir/build.gradle.kts" <<'EOF'
plugins { alias(libs.plugins.kotlin.jvm) }
repositories { mavenCentral() }
dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.compilerEmbeddable)
}
tasks.test {
    val jar = fileTree(providers.gradleProperty("releaseCheckRepository").get()).single { it.name.matches(Regex("kotlin-plugin-.*\\.jar")) }
    systemProperty("compilerPluginJar", jar)
    inputs.file(jar)
    println("IR plugin $jar")
}
EOF
    local host="$work/producer-$baseline"
    (unset ANDROID_HOME ANDROID_SDK_ROOT
        test_consumers "$host" "$project" "$out/$candidate/jvm" jvm matrix "$repo" "$candidate" "$kotlin")
    JAVA_HOME=$android_java test_consumers "$host" "$project" "$out/$candidate/android" android matrix "$repo" "$candidate" "$kotlin"
    (cd "$repo" && sha256sum -c "$repo.manifest") | tee "$out/checksums.log"
}

export JAVA_HOME=$JDK17_HOME
for row in baseline fixed rebuilt; do
    out="$reports/$row"
    mkdir "$out"
    if [[ $row != fixed ]]; then
        version=$baseline
        if [[ $row == rebuilt ]]; then version=$alternative; fi
        repo="$work/repo-$version"
        publish "$version"
        cp "$out/manifest" "$repo.manifest"
    fi
    if [[ $row == baseline ]]; then verify "$row" "$baseline"; else verify "$row" "$alternative"; fi
done
(cd .github/scripts && python3 -m verification.publication "$reports" k2 "$candidate")
test -z "$(ls -A "$work/maven")"
