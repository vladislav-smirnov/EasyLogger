buildscript {
    repositories {
        mavenCentral()
        google()
    }
    dependencies {
        // Built-in Kotlin and AGP need a shared classloader. Override AGP's default KGP.
        classpath(libs.kotlin.gradlePlugin)
        if (findProject(":sample-android") != null) {
            classpath(libs.android.gradlePlugin)
        }
    }
}
