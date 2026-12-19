import io.github.airdaydreamers.easylogger.EasyLoggerGradlePlugin
import io.github.airdaydreamers.easylogger.LogType
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("io.github.airdaydreamers.easylogger.plugin")
    kotlin("jvm")
    application
}

application { mainClass.set("com.example.sample.MainKt") }
kotlin.compilerOptions.freeCompilerArgs.add("-Xverify-ir=error")

val builtin = "io.github.airdaydreamers.easylogger.annotation.EasyLog"
val custom = "com.example.sample.CustomLog"
val scenario = providers.gradleProperty("easyLoggerScenario").orNull
if (scenario != null) easyLogger {
    when (scenario) {
        "custom" -> annotations = listOf(custom, custom)
        "multiple" -> annotations = listOf(builtin, custom, builtin)
        "empty" -> annotations = emptyList()
        "invalid" -> annotations = listOf("com..example.CustomLog")
        "disabled" -> enabled = false
        "disabledEmpty" -> {
            enabled = false
            annotations = emptyList()
            logType = LogType.LOG_D
        }
        "android" -> logType = LogType.LOG_D
        else -> error("Unknown scenario $scenario")
    }
}

val adapter: KotlinCompilerPluginSupportPlugin = plugins.getPlugin(EasyLoggerGradlePlugin::class.java)
check(adapter.javaClass.classLoader.getResource("com/android/build/api/variant/AndroidComponentsExtension.class") == null)
check(adapter.isApplicable(kotlin.target.compilations.getByName("main")))
check(!adapter.isApplicable(kotlin.target.compilations.getByName("test")))
check(adapter.getCompilerPluginId() == "io.github.airdaydreamers.easylogger.plugin")
check(adapter.getPluginArtifact().artifactId == "kotlin-plugin")

val expectedVersion = libs.versions.easylogger.get()
val annotations = configurations.getByName("compileOnly").dependencies.filter { it.name == "easylogger-annotations" }
check(annotations.size == 1 && annotations.single().group == adapter.getPluginArtifact().groupId &&
    annotations.single().version == expectedVersion && adapter.getPluginArtifact().version == expectedVersion) {
    "Expected one compileOnly easylogger-annotations:$expectedVersion, got $annotations"
}

tasks.named<KotlinCompile>("compileKotlin") {
    doFirst {
        val options = (this as KotlinCompile).pluginOptions.get().flatMap {
            it.allOptions()["io.github.airdaydreamers.easylogger.plugin"].orEmpty()
        }
        options.forEach { println("Compiler option: ${it.key}=${it.value}") }
    }
}

tasks.named<JavaExec>("run") {
    doFirst {
        val jars = (this as JavaExec).classpath.files.filter { it.extension == "jar" }.map { it.name }
        println("JVM runtime JARs: $jars")
        check(jars.none { it.startsWith("easylogger-annotations-") })
    }
}
