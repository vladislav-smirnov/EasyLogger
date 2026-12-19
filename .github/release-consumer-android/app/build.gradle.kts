import com.android.build.api.variant.HostTestBuilder
import io.github.airdaydreamers.easylogger.LogType
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.application")
    id("io.github.airdaydreamers.easylogger.plugin")
}

android {
    namespace = "fixture.app"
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
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "fixture.pro")
        }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

androidComponents.beforeVariants {
    it.hostTests.getValue(HostTestBuilder.UNIT_TEST_TYPE).enable = true
}

kotlin.compilerOptions.freeCompilerArgs.add("-Xverify-ir=error")

easyLogger {
    logType = LogType.LOG_D
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.asm.tree)
}

apply(from = rootProject.file("gradle/robolectric.gradle.kts"))
apply(from = rootProject.file("verify-resolution.gradle"))

tasks.withType<Test>().configureEach {
    testLogging.showStandardStreams = true
    if (name == "testDebugUnitTest") {
        for (variant in listOf("Debug", "Release")) {
            val classes = tasks.named<KotlinCompile>("compile${variant}Kotlin").flatMap { it.destinationDirectory }
            inputs.dir(classes)
            systemProperty("classes$variant", classes.get().asFile)
        }
    } else if (name == "testReleaseUnitTest") {
        systemProperty("apkDirectory", layout.buildDirectory.dir("outputs/apk").get().asFile)
    }
}
