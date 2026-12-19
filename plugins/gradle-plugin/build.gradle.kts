import java.util.Properties

plugins {
    `java-gradle-plugin`
    kotlin("jvm")
    `maven-publish`
}

kotlin {
    jvmToolchain(17)
    compilerOptions.allWarningsAsErrors.set(true)
}

gradlePlugin {
    plugins {
        create("simplePlugin") {
            id = "io.github.airdaydreamers.easylogger.plugin"
            implementationClass = "io.github.airdaydreamers.easylogger.EasyLoggerGradlePlugin"
        }
    }
}

val androidTests = sourceSets.create("androidFunctionalTest")
val publicationTests = sourceSets.create("publicationTest")

dependencies {
    implementation(libs.kotlin.stdlib)
    compileOnly(libs.kotlin.gradlePluginApi)
    compileOnly(libs.android.gradleApi) { isTransitive = false }

    testImplementation(gradleTestKit())
    testImplementation(libs.junit)

    add(androidTests.implementationConfigurationName, gradleTestKit())
    add(androidTests.implementationConfigurationName, libs.junit)
    add(androidTests.implementationConfigurationName, libs.asm.tree)

    add(publicationTests.implementationConfigurationName, gradleTestKit())
    add(publicationTests.implementationConfigurationName, libs.junit)
}

val generatePluginVersionKt by tasks.registering {
    val pluginVersion = version.toString()
    val outputDir = layout.buildDirectory.dir("generated/sources/pluginVersion/main/kotlin")
    inputs.property("pluginVersion", pluginVersion)
    outputs.dir(outputDir)

    doLast {
        val versionFile = outputDir.get().file("PluginVersion.kt").asFile
        versionFile.parentFile.mkdirs()
        versionFile.writeText("""
            package io.github.airdaydreamers.easylogger.plugin.internal

            internal object PluginVersion {
                const val VERSION = "$pluginVersion"
            }
        """.trimIndent() + "\n")
    }
}

kotlin.sourceSets.main {
    kotlin.srcDir(generatePluginVersionKt)
}

tasks.processTestResources {
    from(rootDir.parentFile) {
        into("checkout")
        include("settings.gradle.kts", "build.gradle.kts", "gradle.properties", "gradle/libs.versions.toml")
        include("plugins/*.gradle.kts", "plugins/gradle.properties", "plugins/*/build.gradle.kts", "plugins/*/src/main/**")
        include("sample/build.gradle.kts", "sample/src/main/**")
    }
}

tasks.test {
    systemProperty("gradleInstallation", requireNotNull(gradle.gradleHomeDir))
}

tasks.register<Test>(publicationTests.name) {
    group = "verification"
    description = "Tests published artifacts with external consumers prepared by verify-publication.sh or verify-k2.sh."
    testClassesDirs = publicationTests.output.classesDirs
    classpath = publicationTests.runtimeClasspath
    outputs.upToDateWhen { false }
    val mode = providers.gradleProperty("publicationMode")
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(mode.map { JavaLanguageVersion.of(if (it == "android") 21 else 17) })
    })
    systemProperty("gradleInstallation", requireNotNull(gradle.gradleHomeDir))
    systemProperty("gradleUserHome", gradle.gradleUserHomeDir)
    providers.systemProperty("maven.repo.local").orNull?.let { systemProperty("maven.repo.local", it) }
    for (key in listOf(
        "publicationMode", "publicationStage", "publicationWorkspace", "publicationOutput",
        "publicationVersion", "publicationKotlin", "publicationValidator", "releaseCheckRepository", "robolectricMavenLocal",
    )) {
        providers.gradleProperty(key).orNull?.let { systemProperty(key, it) }
    }
    providers.gradleProperty("publicationOutput").orNull?.let {
        reports.junitXml.outputLocation.set(file("$it/publicationTest/xml"))
        reports.html.outputLocation.set(file("$it/publicationTest/html"))
    }
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
}

tasks.named<ProcessResources>(androidTests.processResourcesTaskName) {
    from(rootDir.parentFile) {
        into("android-project")
        include("gradle/libs.versions.toml", "gradle/robolectric.gradle.kts")
        include("plugins/*.gradle.kts", "plugins/gradle.properties", "plugins/*/build.gradle.kts", "plugins/*/src/main/**")
    }
}

tasks.register<Test>(androidTests.name) {
    group = "verification"
    description = "Tests built-in Kotlin Android compilations, bytecode and runtime logging (SDK 36, JDK 21)."
    testClassesDirs = androidTests.output.classesDirs
    classpath = androidTests.runtimeClasspath
    outputs.upToDateWhen { false }
    systemProperty("androidTestValidator", rootDir.parentFile.resolve(".github/scripts/verify-tests.py").absolutePath)
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL

    val local = providers.fileContents(rootProject.layout.projectDirectory.file("../local.properties")).asText
    val sdkDir = local.orNull?.let { Properties().apply { load(it.reader()) }.getProperty("sdk.dir") }
    val sdk = listOfNotNull(sdkDir, providers.environmentVariable("ANDROID_HOME").orNull)
        .filter { it.isNotBlank() }.map { rootDir.parentFile.resolve(it) }
        .firstOrNull { it.resolve("platforms/android-36/android.jar").isFile && it.resolve("build-tools/36.0.0").isDirectory }
    if (sdk == null) {
        doFirst {
            throw GradleException(
                "Android SDK not found. Set sdk.dir in the checkout's local.properties or ANDROID_HOME " +
                    "and install platforms;android-36 and build-tools;36.0.0."
            )
        }
        return@register
    }
    environment("ANDROID_HOME", sdk.absolutePath)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    val jdk17 = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }
    systemProperty("jdk17", jdk17.get().metadata.installationPath.asFile)
    systemProperty("offline", gradle.startParameter.isOffline)
    val runtimeCache = providers.gradleProperty("robolectricMavenLocal").orElse(".gradle/robolectric")
    environment("ORG_GRADLE_PROJECT_robolectricMavenLocal", rootProject.file(runtimeCache.get()).absolutePath)
    providers.gradleProperty("robolectricRepoUrl").orNull?.takeIf { it.isNotBlank() }?.let {
        environment("ORG_GRADLE_PROJECT_robolectricRepoUrl", it)
    }
}
