package io.github.airdaydreamers.easylogger

import io.github.airdaydreamers.easylogger.plugin.internal.PluginVersion
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

private const val PLUGIN_ID = "io.github.airdaydreamers.easylogger.plugin"

class EasyLoggerGradlePlugin : KotlinCompilerPluginSupportPlugin {

  private val debugVariants = mutableSetOf<String>()

  override fun apply(target: Project) {
    // Sources still need EasyLog when instrumentation is disabled or excluded (Android release).
    val annotations = "$PLUGIN_ID:easylogger-annotations:${PluginVersion.VERSION}"
    target.pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
      target.dependencies.add("compileOnly", annotations)
    }
    target.pluginManager.withPlugin("com.android.application") {
      target.dependencies.add("compileOnly", annotations)
      registerDebugVariants(target, debugVariants)
    }
    target.extensions.create(
        "easyLogger",
        EasyLoggerGradleExtension::class.java
    )
  }

  override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean =
      when (kotlinCompilation.platformType) {
        KotlinPlatformType.jvm -> kotlinCompilation.name == KotlinCompilation.MAIN_COMPILATION_NAME
        KotlinPlatformType.androidJvm -> kotlinCompilation.name in debugVariants
        else -> false
      }

  override fun applyToCompilation(
      kotlinCompilation: KotlinCompilation<*>
  ): Provider<List<SubpluginOption>> {
    val project = kotlinCompilation.target.project
    val extension = project.extensions.getByType(EasyLoggerGradleExtension::class.java)

    val isJvm = kotlinCompilation.platformType == KotlinPlatformType.jvm
    return project.providers.provider {
      if (isJvm && extension.enabled && extension.logType == LogType.LOG_D) {
        throw GradleException("EasyLogger: LOG_D requires Android. Use PRINTLN for JVM compilations.")
      }
      buildList {
        add(SubpluginOption(key = "enabled", value = extension.enabled.toString()))
        add(SubpluginOption(key = "logType", value = extension.logType.name))
        extension.annotations.distinct().forEach { annotation ->
          add(SubpluginOption(key = "logAnnotation", value = annotation))
        }
      }
    }
  }

  override fun getCompilerPluginId(): String = PLUGIN_ID

  override fun getPluginArtifact(): SubpluginArtifact {
    return SubpluginArtifact(
        groupId = PLUGIN_ID,
        artifactId = "kotlin-plugin",
        version = PluginVersion.VERSION
    )
  }
}
