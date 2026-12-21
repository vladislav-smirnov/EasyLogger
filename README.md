# EasyLogger 📝

[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-blue.svg?logo=kotlin)](gradle/libs.versions.toml)
[![Platform](https://img.shields.io/badge/Platform-JVM%20%7C%20Android-green.svg)](#-kotlin-compatibility-matrix)

EasyLogger instruments annotated Kotlin functions at compile time. It records the arguments on entry and the elapsed time and result on successful return. Choose stdout or Android Logcat.

> **Local candidate `0.0.23` · K2 only.** The checks use a temporary Maven repository. Public availability of this candidate has not been verified. K1 is unsupported.

## 📋 Kotlin compatibility matrix

The [version catalog](gradle/libs.versions.toml) pins Kotlin and the Kotlin Gradle plugin (KGP) to **2.4.21** for required CI checks. Each row below passed local compiler tests and external JVM and Android consumer checks for EasyLogger 0.0.23.

| Scenario | Kotlin used to build EasyLogger | Consumer Kotlin / KGP | Compiler tests | JVM | Android debug / release |
| --- | --- | --- | --- | --- | --- |
| Baseline | 2.4.21 | 2.4.21 | Passed | Passed | Passed |
| Same artifacts, older consumer | 2.4.21 | 2.4.20 | Passed | Passed | Passed |
| Separate rebuild | 2.4.20 | 2.4.20 | Passed | Passed | Passed |

With the baseline artifacts, the 2.4.20 consumer resolved `kotlin-stdlib` 2.4.21 at compile time and 2.4.20 at runtime. The separate rebuild used 2.4.20 for both. Other version combinations remain unverified. See the [verification environment](#-verification-environment) to reproduce the matrix.

## 🚀 Run from a checkout

For the JVM sample and plugin checks, set `JAVA_HOME` to a JDK 17 installation and select the same JDK for Gradle in your IDE. Open the repository root and sync Gradle. Gradle builds both plugins and the annotations JAR from `plugins/` as an included build. The first run downloads external dependencies and requires no local publication.

```sh
./gradlew -PincludeAndroid=false help :sample:run
./gradlew -p plugins check --warning-mode all
```

The compiler tests load the packaged JAR. Both the tests and the sample compile consumer code with `-Xverify-ir=error`. The TestKit test compares clean and incremental builds after changes to annotations, function bodies and the enabled flag. It uses a fresh Gradle User Home and an empty Maven Local, so it needs network access even if the outer build is cached.

For the [Android checkout](#-android-sample), switch Gradle to JDK 21 and install SDK 36.

IntelliJ IDEA 2026.2.3 synced the JVM project when launched with `ORG_GRADLE_PROJECT_includeAndroid=false`. Its bundled Android support rejected AGP 9.3.1 because it supports up to AGP 9.1.0. Android Studio Rabbit 1 (2026.2.1) synced the full project with the Android SDK configured.

## 📦 Use in an external project

### Prepare a local repository

From the checkout on JDK 17, publish the candidate to an empty directory. Keep this shell open for the examples. The wrapper can run in another project without adding the checkout to that project's build.

```sh
export EASYLOGGER_GRADLE="$PWD/gradlew"
export EASYLOGGER_REPO="$(mktemp -d)"
./gradlew -p plugins -PreleaseCheckRepository="$EASYLOGGER_REPO" \
  :gradle-plugin:publishAllPublicationsToReleaseCheckRepository \
  :kotlin-plugin:publishAllPublicationsToReleaseCheckRepository \
  :easylogger-annotations:publishAllPublicationsToReleaseCheckRepository
```

Start each example in its own empty directory outside the checkout. Use this `settings.gradle.kts` in both. Gradle resolves the plugin marker and implementation in `pluginManagement`, then the compiler plugin and annotations in `dependencyResolutionManagement`. Reserve the EasyLogger group for the file repository in both places. The [release fixtures](.github/release-consumer/settings.gradle.kts) additionally exercise POM-only resolution.

```kotlin
pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri(providers.environmentVariable("EASYLOGGER_REPO").get()) } }
            filter { includeGroup("io.github.airdaydreamers.easylogger.plugin") }
        }
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven { url = uri(providers.environmentVariable("EASYLOGGER_REPO").get()) } }
            filter { includeGroup("io.github.airdaydreamers.easylogger.plugin") }
        }
        mavenCentral()
        google()
    }
}
rootProject.name = "example"
```

### JVM application

Use JDK 17. Create `build.gradle.kts` with the following content.

```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
    id("io.github.airdaydreamers.easylogger.plugin") version "0.0.23"
    application
}

kotlin { jvmToolchain(17) }
application { mainClass.set("MainKt") }
```

Save the following as `src/main/kotlin/Main.kt` and run `"$EASYLOGGER_GRADLE" run`. Expect the two log lines shown under [Usage](#-usage), followed by `Hello, World!`.

```kotlin
import io.github.airdaydreamers.easylogger.annotation.EasyLog

@EasyLog
fun greet(name: String): String = "Hello, $name!"

fun main() = println(greet("World"))
```

### Android application

Set `JAVA_HOME` to JDK 21 and `ANDROID_HOME` to the SDK with Platform 36 and Build Tools 36.0.0. Append `include(":app")` to the shared settings above. In the **root** `build.gradle.kts`, put KGP on the same classpath as AGP to select Kotlin 2.4.21. Use [built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin) and leave `org.jetbrains.kotlin.android` unapplied.

```kotlin
buildscript {
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") }
}

plugins {
    id("com.android.application") version "9.3.1" apply false
    id("io.github.airdaydreamers.easylogger.plugin") version "0.0.23" apply false
}
```

In `app/build.gradle.kts` apply both plugins and choose Logcat.

```kotlin
import io.github.airdaydreamers.easylogger.LogType

plugins {
    id("com.android.application")
    id("io.github.airdaydreamers.easylogger.plugin")
}

android {
    namespace = "example.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        minSdk = 24
        targetSdk = 36
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

easyLogger { logType = LogType.LOG_D }
```

Create `app/src/main/AndroidManifest.xml` containing `<manifest><application /></manifest>`. Save the [Usage](#-usage) function with its import in `app/src/main/kotlin/Greeting.kt`. Run `"$EASYLOGGER_GRADLE" :app:assembleDebug :app:assembleRelease`. This minimal app has no launcher. A debug call to `greet` logs with the tag `Greeting`. Release compiles the same annotation without instrumentation. For a runnable UI see the [Android sample](#-android-sample).

The [release check](.github/scripts/verify-publication.sh) publishes the plugin marker, Gradle implementation, compiler plugin and annotations to a disposable file repository. It runs independent consumers for [JVM with a custom annotation](.github/release-consumer), [JVM with the defaults](.github/release-consumer-jvm) and [Android with built-in Kotlin](.github/release-consumer-android).

---

## 📝 Usage

Apply the Gradle plugin, import [`EasyLog`](plugins/easylogger-annotations/src/main/kotlin/io/github/airdaydreamers/easylogger/annotation/EasyLog.kt) and annotate a function. No dependency declaration or `easyLogger` block is required.

```kotlin
import io.github.airdaydreamers.easylogger.annotation.EasyLog

@EasyLog
fun greet(name: String): String = "Hello, $name!"
```

With the default `PRINTLN` output, calling `greet("World")` produces one entry and one successful exit.

```
⇢ greet(name=World)
⇠ greet [ran in 1 ms] = Hello, World!
```

The entry includes regular parameters. Receivers and context parameters are omitted. The timer starts after entry and stops after the function's `finally` blocks. The exit shows the final result and elapsed whole milliseconds. A `Unit` exit omits the result. If an exception escapes, it propagates without an exit message.

EasyLogger prints strings, JVM primitives and `null`. It also prints a directly typed data class defined in the same file when Kotlin generated its `toString()` and every primary constructor property is a string or primitive, including nullable types. Other objects appear as `<object>` so logging cannot trigger a user-defined `toString()`.

**Data exposure.** Arguments and results are written without masking or a length limit. A generated data class string can include sensitive fields. Avoid annotating functions that process secrets, tokens or personal data. JVM main logging is enabled even in production builds unless you set `enabled = false`. Consider who can read stdout, Logcat and archived CI logs.

The tested targets are Kotlin/JVM main and Android application variants with build type `debug`, including flavors. Test compilations are excluded. Android libraries, multiplatform targets, value classes and class-level annotations are outside the verified scope. Only functions with a body and a direct annotation are eligible. The compiler reports an informational message and skips `suspend`, `inline`, `tailrec` and functions with non-local returns.

---

## ⚙️ Configuration

Logging is enabled by default for Kotlin/JVM main and Android application debug variants. Both use `PRINTLN` unless you change it. The [JVM sample](sample/build.gradle.kts) selects `LogType.PRINTLN` explicitly. The [Android sample](sample-android/build.gradle.kts) sends messages to Logcat with this block in `build.gradle.kts`.

```kotlin
import io.github.airdaydreamers.easylogger.LogType

easyLogger {
    logType = LogType.LOG_D
}
```

`enabled` is a Boolean, `logType` is `LogType.PRINTLN` or `LogType.LOG_D` and `annotations` is a list of fully qualified names. With logging enabled, `LOG_D` on JVM fails with a recommendation to use `PRINTLN`. Set `enabled = false` inside the same `easyLogger` block to disable logging.

The Gradle plugin adds `io.github.airdaydreamers.easylogger.plugin:easylogger-annotations` to `compileOnly` at the compiler plugin version. The function annotation has binary retention. Android release sources can import it even though release compilations receive no EasyLogger compiler plugin. Setting `enabled = false` also keeps the annotation available and disables instrumentation. The annotations JAR stays off the application runtime classpath.

### Custom annotations

By default, only `@EasyLog` triggers logging. To use your own function annotation, assign its fully qualified name in `build.gradle.kts`, as in the [custom JVM consumer](.github/release-consumer/src/main/kotlin/Main.kt).

```kotlin
// src/main/kotlin/DebugLog.kt
package consumer

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class DebugLog
```

Apply `@consumer.DebugLog` to the function and configure the module.

```kotlin
easyLogger {
    annotations = listOf("consumer.DebugLog")
}
```

An explicit list replaces the default. To use both annotations, add `"io.github.airdaydreamers.easylogger.annotation.EasyLog"` to the list. Duplicate names are ignored. A function carrying both annotations produces one pair of events on a successful call. An explicit empty list is an error when logging is enabled.

The default annotation comes from the Gradle plugin. When invoking the compiler plugin directly, supply at least one `logAnnotation` option while logging is enabled and put the annotation on the compilation classpath.

---

## 📱 Android sample

Install JDK 21, JDK 17, Android SDK Platform 36 and Build Tools 36.0.0. Set `JAVA_HOME` and your IDE's Gradle JDK to JDK 21 for Android builds. Keep JDK 17 discoverable for the pinned toolchains in the included build and shared samples. If Gradle cannot find it automatically, export `JDK17_HOME` with its installation path and pass `-Dorg.gradle.java.installations.fromEnv=JDK17_HOME`.

Gradle includes [sample-android](sample-android) when `sdk.dir` in the root `local.properties` or `ANDROID_HOME` points to an SDK. Use `-PincludeAndroid=false` to skip Android even with an SDK installed. Use `-PincludeAndroid=true` to fail early if the SDK is missing.

```sh
./gradlew -PincludeAndroid=true --configuration-cache --configuration-cache-problems=fail \
  :sample-android:assembleDebug :sample-android:assembleRelease :sample-android:testDebugUnitTest
./gradlew -PincludeAndroid=true :sample-android:lintDebug
```

Repeat the first command to check configuration cache reuse. The app uses AGP 9.3.1 with [built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin). The [root build](build.gradle.kts) loads AGP and KGP 2.4.21 together. Only debug application variants receive the EasyLogger compiler plugin. The Android sample selects `LOG_D` and the [JVM sample](sample/build.gradle.kts) selects `PRINTLN`. The plugin rejects `LOG_D` for JVM projects with logging enabled.

Tap **Say hello** in the debug app to display `Hello, World!`. Filter Logcat by the `Sample` tag to see the entry and exit. EasyLogger uses the class name or, for a top-level function, the file name without its extension. Tags are limited to 23 characters. The unannotated control stays silent.

Robolectric runs the debug tests on API 36 in a JDK 21 Gradle test worker. The tests assert both versions, and `--info` shows the worker's Java executable. The app compiles against and targets API 36 with a minimum of 24. The JVM bytecode target is 17.

### Android plugin checks

Local `assembleRelease` builds an unsigned, minified APK. It no longer checks bytecode. The **Android Plugin Tests** job in [CI](.github/workflows/ci.yml) runs the following command on JDK 21 with SDK 36. Run it separately from the JVM-only `plugins check`.

```sh
./gradlew -p plugins :gradle-plugin:androidFunctionalTest --warning-mode all
```

[Android TestKit tests](plugins/gradle-plugin/src/androidFunctionalTest) build an independent app with plain, `free` and `paid` variants. They verify the compiler version, EasyLogger JAR and options for each application, unit test and Android test compilation. Before R8, they inspect Kotlin class files for the exact logging and timer calls in debug and for any unexpected calls or message fragments in release, tests and unannotated methods. They check the annotation on compiled methods, inspect the compile and runtime dependency graphs and use the SDK’s `dexdump` to verify that debug and minified release APKs contain no `EasyLog` class definition.

The plain app switches from `LOG_D` to `PRINTLN` and back without cleaning. Robolectric checks the messages, tags, stdout and silent controls. The tests also disable logging and compare incremental class files with clean builds.

Robolectric downloads its runtime from Maven Central. The sample caches it in `.gradle/robolectric` and TestKit uses `plugins/.gradle/robolectric`. Both caches survive `clean`. Pass `-ProbolectricMavenLocal=/path/to/cache` to isolate the cache or `-ProbolectricRepoUrl=https://your-mirror.example/maven2` to select a mirror. CI creates a fresh cache per test job and accepts the optional repository variable `ROBOLECTRIC_REPO_URL`. The [test configuration](gradle/robolectric.gradle.kts) forwards these settings to the Robolectric worker.

---

## 🛠 Verification environment

The JVM example, plugin tests and external JVM consumer use JDK 17. The Android sample uses JDK 21 for Gradle and Robolectric 4.18.1, with JDK 17 available for the pinned toolchains. The Android build uses AGP 9.3.1, R8 9.3.16, SDK Platform 36 and Build Tools 36.0.0. Both builds use Gradle Wrapper 9.5.0 and Kotlin and KGP 2.4.21 with K2. The [shared version catalog](gradle/libs.versions.toml) pins the compiler and library versions.

To repeat the optional comparison, set `JAVA_HOME` to JDK 21, export `JDK17_HOME` and `ANDROID_HOME`, then run `bash .github/scripts/verify-k2.sh 2.4.20` with Python 3.11+ on Linux. It checks the baseline, changes only the consumer Kotlin version, then builds a separate publication with 2.4.20. Each row runs both JVM consumers, the compiler tests against the published JAR and the Android consumer. Reports go to `build/reports/refactoring/16/k2.*/<row>/<version>/<platform>/`.

## 🗂 Cache checks

The [root build](gradle.properties) enables the configuration cache and the local build cache. The standalone `plugins/` build keeps its own defaults. Run the [cache checks](.github/scripts/verify-caches.py) with Python 3.11+ and `JAVA_HOME` set to the JDK for each target. The Android check also needs the SDK and JDK 17 toolchain described above.

| Command | Coverage |
| --- | --- |
| `python3 .github/scripts/verify-caches.py jvm` | JDK 17, standalone plugin JARs, JVM sample and annotation selection |
| `python3 .github/scripts/verify-caches.py android` | JDK 21, debug and release APKs, Robolectric, output mode and annotation selection |

Each configuration check runs the same command twice with strict problem handling and requires Gradle to report reuse. Each build cache check disables configuration caching, populates a private local cache, runs Gradle clean tasks and requires `FROM-CACHE` for every Kotlin compilation under test. The samples run against the restored plugins. Robolectric runs again to collect fresh events.

The option checks disable both caches and compare incremental output with a clean compilation. The script saves class files, normalized events, logs and task outcomes under `build/reports/refactoring/15/<target>/`. CI uploads `caches-jvm` and `caches-android` even on failure.

## 🧪 Release checks

Run the JVM checks on JDK 17 without an Android SDK. The verification scripts use Linux, Bash, GNU utilities and Python 3.11+.

```sh
bash .github/scripts/verify-publication.sh
```

The JVM publication check verifies the greeting and both log entries for each external consumer. The plugin tests cover the first import from source with an empty Gradle User Home and Maven Local. They compare the sample's log events before and after configuration cache reuse, ignoring elapsed time.

For the Android publication check, use JDK 21, export `JDK17_HOME` for the producer toolchain and set `ANDROID_HOME` or `sdk.dir` as described above.

```sh
bash .github/scripts/verify-publication.sh --android
```

The Android check verifies both `Log.d` events on Robolectric API 36 and inspects debug and release Kotlin classes before R8. It then builds both APKs, requires release minification and checks DEX class definitions.

Both publication checks require network access to download Gradle and third-party dependencies. The scripts prepare fixtures outside the checkout and run the [publication TestKit suite](plugins/gradle-plugin/src/publicationTest). Consumers resolve EasyLogger exclusively from the temporary file repository using Maven POMs. A separate build with a fresh Gradle cache must fail to resolve the missing annotations JAR.

Both checks then append `-test` to the EasyLogger version in the temporary catalog, publish to the same repository and rebuild the same consumers without cleaning. TestKit requires `SUCCESS` for resolution and each JVM application run. On Android it requires successful debug and release test tasks, R8 and both packaging tasks for each version. The checks validate fresh JUnit XML from the nested test tasks and the outer TestKit suite. Skipped tests fail verification.

Each invocation prints its report directory under `build/reports/publication/<platform>/run.*/`. Compare the two version directories for the generated source, compiled version constant, marker POM, JAR checksums and resolved classpaths. Each contains `publicationTest/` for the outer reports and a directory per consumer with Gradle logs and task outcomes. Android XML and HTML reports are grouped by test task. CI uploads these directories as `publication-jvm` and `publication-android`.

### Continuous integration

The [CI workflow](.github/workflows/ci.yml) runs five jobs for pull requests targeting `main`. A new commit cancels an older run of the same PR.

| Job | Checks |
| --- | --- |
| Plugin Tests | Compiler, Gradle TestKit and Python validators |
| Android Plugin Tests | Android integration, flavors, bytecode and DEX |
| Android Sample | Debug and release APKs, lint and Robolectric tests |
| JVM Publication | Published plugins in independent JVM applications |
| Android Publication | Published plugins in an independent Android application |

Pushes to `main` and manual runs also execute the JVM and Android [cache checks](#-cache-checks). Android jobs install SDK Platform 36 and Build Tools 36.0.0. CI uploads available logs, test reports, APKs and R8 mappings even on failure.

### Publish a release

Publish stable or pre-release versions through GitHub. Use a SemVer tag with a leading `v` (for example, `v0.0.23`, `v0.0.23-alpha`, or `v0.0.23-rc.1`). The release workflow strips the leading `v` and passes the result to Gradle via `-PeasyloggerVersion`, overriding the default `easylogger` version in [the catalog](gradle/libs.versions.toml). `-SNAPSHOT` tags are rejected because Maven Central release deployments require non-snapshot versions. Outside release workflows, local builds and checks fall back to `easylogger` in `gradle/libs.versions.toml` unless `-PeasyloggerVersion` is passed.

1. In **Settings → Secrets and variables → Actions → Secrets**, configure `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`, `MAVEN_CENTRAL_USERNAME` and `MAVEN_CENTRAL_PASSWORD`. Store the complete armored key, starting with `-----BEGIN PGP PRIVATE KEY BLOCK-----`, in `GPG_PRIVATE_KEY`. The Maven credentials are the Central Portal user token pair for the `io.github.airdaydreamers` namespace. Make the corresponding public key available on a [Sonatype-supported keyserver](https://central.sonatype.org/publish/requirements/gpg/#distributing-your-public-key).
2. Set `ATTACH_JARS_AFTER_PUBLISH` under **Actions → Variables** to control GitHub attachments.
   - With `true` or no setting, publish the GitHub Release. The workflow attaches the three JARs.
   - With `false`, use **Actions → Publish EasyLogger → Run workflow** on the branch you want to release and enter the tag. The workflow creates a draft pinned to that commit and attaches the JARs. Open the draft in **Releases**, add release notes, and publish it. Use this mode for immutable releases.
3. After the GitHub Release goes live, the [release workflow](.github/workflows/release.yml) submits the Maven deployment with Gradle. In draft mode it first compares the SHA-256 digests of the attached JARs with the Maven publication binaries. Check the deployment in the [Central Portal](https://central.sonatype.com/publishing), then click **Publish**.

If a run fails during Maven submission, check the Portal before retrying the workflow. Rerunning an upload replaces assets with the same JAR filenames.

---

## 📌 TODOs

### First release with a built-in `@EasyLog`

- [ ] Publish a versioned release to a public repository and verify the README quick start from a clean external project.

### Compiler, logging and build follow-up

- [ ] Extend support for `suspend`, `inline`, non-local returns, `tailrec`, value classes and class-level annotations. Add dedicated semantic tests for each feature before claiming support. Cover suspension and resumption, return targets, tail recursion, boxed values and which members a class annotation selects.
- [ ] Add argument and return-value masking before formatting, and a limit on message length. Test both output modes with sensitive and oversized values. Benchmark hot paths with logging enabled and disabled, measuring time per call and allocations.
- [ ] For each Kotlin upgrade, check the compiler and KGP APIs, run the IR verifier and semantic tests, and repeat the checkout and published-consumer matrix for JVM and Android before listing the new version as supported.
- [ ] Capture stderr separately in `CompilerFixture.runFixture` so JVM diagnostics from `JAVA_TOOL_OPTIONS` stay out of stdout assertions. Include stderr in failure messages and run the compiler tests with and without the variable set.
- [ ] Prevent the transitive `kotlin-stdlib` dependency of `easylogger-annotations` from upgrading the consumer's compile classpath. Test a non-transitive `compileOnly` dependency and verify the resolved compile and runtime versions for JVM and Android consumers on Kotlin 2.4.20 and 2.4.21.
- [ ] Once CI has enough build history, compare job durations, cache hit rates and failure rates. Consolidate redundant builds where the same regression coverage can be retained, then measure the impact on total runner time and time to feedback.

## 🤝 Contributing

We welcome contributions! English is the project language. See the [Contribution Guide](CONTRIBUTING.md) for local checks, commit conventions and pull request guidance. All participants are expected to follow our [Code of Conduct](CODE_OF_CONDUCT.md).

## 📄 License

Copyright © 2025 Vladislav Smirnov. EasyLogger is licensed under the [Apache License 2.0](LICENSE).

---

Developed with ❤️ by [Vladislav Smirnov](https://github.com/vladislav-smirnov)
