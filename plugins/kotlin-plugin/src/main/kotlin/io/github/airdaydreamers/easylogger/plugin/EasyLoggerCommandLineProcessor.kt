package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CliOptionProcessingException
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey

internal const val PLUGIN_ID = "io.github.airdaydreamers.easylogger.plugin"

@OptIn(ExperimentalCompilerApi::class)
class EasyLoggerCommandLineProcessor : CommandLineProcessor {

  override val pluginId: String = PLUGIN_ID

  override val pluginOptions: Collection<AbstractCliOption> = listOf(
      CliOption(
          optionName = "enabled", valueDescription = "<true|false>",
          description = "whether to enable the plugin or not",
          required = false,
          allowMultipleOccurrences = false
      ),
      CliOption(
          optionName = "logAnnotation", valueDescription = "<fqname>",
          description = "fully qualified name of an annotation that enables logging",
          required = false,
          allowMultipleOccurrences = true
      ),
      CliOption(
          optionName = "logType", valueDescription = "<PRINTLN|LOG_D>",
          description = "the type of logging to use (PRINTLN or LOG_D)",
          required = false,
          allowMultipleOccurrences = false
      )
  )

  override fun processOption(
      option: AbstractCliOption,
      value: String,
      configuration: CompilerConfiguration
  ) = when (option.optionName) {
    "enabled" -> configuration.put(
        KEY_ENABLED,
        value.toBooleanStrictOrNull() ?: throw CliOptionProcessingException(
            "EasyLogger: invalid enabled value '$value'. Expected true or false."
        )
    )
    "logAnnotation" -> configuration.appendList(KEY_ANNOTATIONS, value)
    "logType" -> configuration.put(
        KEY_LOG_TYPE,
        LogType.entries.firstOrNull { it.name == value } ?: throw CliOptionProcessingException(
            "EasyLogger: invalid logType value '$value'. Expected PRINTLN or LOG_D."
        )
    )
    else -> throw CliOptionProcessingException("EasyLogger: unknown option '${option.optionName}'.")
  }
}

internal val KEY_ENABLED = CompilerConfigurationKey<Boolean>("EasyLogger enabled")
internal val KEY_ANNOTATIONS = CompilerConfigurationKey<List<String>>("EasyLogger annotations")
internal val KEY_LOG_TYPE = CompilerConfigurationKey<LogType>("EasyLogger log type")
