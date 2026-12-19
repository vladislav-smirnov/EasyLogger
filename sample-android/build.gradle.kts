import io.github.airdaydreamers.easylogger.LogType

plugins {
    id("com.android.application")
    id("io.github.airdaydreamers.easylogger.plugin")
}

android {
    namespace = "com.example.sample"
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
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

kotlin {
    compilerOptions.freeCompilerArgs.add("-Xverify-ir=error")
}

easyLogger {
    logType = LogType.LOG_D
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

apply(from = rootProject.file("gradle/robolectric.gradle.kts"))
