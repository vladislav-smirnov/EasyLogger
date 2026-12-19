import java.util.Properties

pluginManagement {
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "easylogger"
includeBuild("plugins")
include("sample")

val includeAndroid = providers.gradleProperty("includeAndroid").orNull?.let {
    it.toBooleanStrictOrNull() ?: error("Use -PincludeAndroid=true or -PincludeAndroid=false")
}
if (includeAndroid != false) {
    val properties = Properties()
    val local = file("local.properties")
    if (local.isFile) local.inputStream().use { properties.load(it) }
    val hasSdk = listOfNotNull(properties.getProperty("sdk.dir"), providers.environmentVariable("ANDROID_HOME").orNull)
        .any { it.isNotBlank() && file(it).resolve("platforms").isDirectory }

    if (hasSdk) {
        include("sample-android")
    } else if (includeAndroid == true) {
        error("Android SDK not found. Set sdk.dir in local.properties or ANDROID_HOME to the SDK root and install platforms;android-36.")
    }
}
