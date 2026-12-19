prepare_consumer() {
    local project=$1 fixture=$2 mode=$3
    mkdir -p "$project/gradle"
    cp gradle/libs.versions.toml "$project/gradle/"
    cp .github/release-consumer/settings.gradle.kts .github/scripts/verify-resolution.gradle "$project/"
    cp "$fixture/build.gradle.kts" "$project/"
    if [[ $mode == android ]]; then
        echo 'include(":app")' >> "$project/settings.gradle.kts"
        cp gradle/robolectric.gradle.kts "$project/gradle/"
        mkdir -p "$project/app/src/test/kotlin"
        cp "$fixture/app/build.gradle.kts" "$fixture/app/fixture.pro" "$project/app/"
        cp -R "$fixture/app/src/." "$project/app/src/"
        cp plugins/gradle-plugin/src/androidFunctionalTest/kotlin/io/github/airdaydreamers/easylogger/AndroidBytecode.kt \
            "$project/app/src/test/kotlin/"
    else
        cp -R "$fixture/src" "$project/"
    fi
}

prepare_producer() {
    local producer=$1
    mkdir -p "$producer/gradle"
    cp gradle/libs.versions.toml "$producer/gradle/"
    cp --parents plugins/*.gradle.kts plugins/gradle.properties plugins/*/build.gradle.kts "$producer/"
    cp -R --parents plugins/*/src/main plugins/gradle-plugin/src/publicationTest "$producer/"
}

prepare_consumers() {
    local workspace=$1 platform=$2 stage=$3
    if [[ $stage == candidate ]]; then
        prepare_consumer "$workspace/missing-annotations" ".github/release-consumer-$platform" "$platform"
    fi
    if [[ $platform == jvm ]]; then
        prepare_consumer "$workspace/builtin" .github/release-consumer-jvm jvm
        prepare_consumer "$workspace/custom" .github/release-consumer jvm
    else
        prepare_consumer "$workspace/android" .github/release-consumer-android android
    fi
}

test_consumers() {
    local host=$1 workspace=$2 output=$3 platform=$4 stage=$5 repository=$6 version=$7 kotlin=$8
    mkdir -p "$output"
    (cd "$host/plugins" && "$root/gradlew" "${args[@]}" :gradle-plugin:publicationTest --rerun \
        "-PreleaseCheckRepository=$repository" "-PpublicationWorkspace=$workspace" "-PpublicationOutput=$output" \
        "-PpublicationMode=$platform" "-PpublicationStage=$stage" "-PpublicationVersion=$version" \
        "-PpublicationKotlin=$kotlin" "-PpublicationValidator=$root/.github/scripts/verify-tests.py") \
        2>&1 | tee "$output/testkit.log"
    grep -Fx '> Task :gradle-plugin:publicationTest' "$output/testkit.log"
    python3 .github/scripts/verify-tests.py "$output/publicationTest/xml"
}
