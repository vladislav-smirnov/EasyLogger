buildscript {
    dependencies {
        classpath(libs.kotlin.gradlePlugin)
    }
}

plugins {
    id("com.android.application") version libs.versions.agp.get() apply false
    id("io.github.airdaydreamers.easylogger.plugin") version libs.versions.easylogger.get() apply false
}
