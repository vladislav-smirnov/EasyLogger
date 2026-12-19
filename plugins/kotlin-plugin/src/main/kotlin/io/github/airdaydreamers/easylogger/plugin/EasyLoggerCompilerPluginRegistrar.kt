package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.cli.CliDiagnostics
import org.jetbrains.kotlin.cli.report
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.isValidJavaFqName

enum class LogType {
    PRINTLN,
    LOG_D
}

@OptIn(ExperimentalCompilerApi::class)
class EasyLoggerCompilerPluginRegistrar : CompilerPluginRegistrar() {

    override val pluginId: String = PLUGIN_ID
    override val supportsK2: Boolean = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        if (configuration[KEY_ENABLED] == false) {
            return
        }

        val logAnnotations = configuration.getList(KEY_ANNOTATIONS).distinct()
        if (logAnnotations.isEmpty()) {
            configuration.report(
                CliDiagnostics.COMPILER_PLUGIN_INITIALIZATION_ERROR,
                "EasyLogger: at least one logAnnotation is required when enabled."
            )
            return
        }

        val invalidAnnotation = logAnnotations.firstOrNull {
            it.isBlank() || it.any(Char::isISOControl) || !isValidJavaFqName(it)
        }
        if (invalidAnnotation != null) {
            configuration.report(
                CliDiagnostics.COMPILER_PLUGIN_INITIALIZATION_ERROR,
                "EasyLogger: invalid logAnnotation value '$invalidAnnotation'. Expected a fully qualified annotation name."
            )
            return
        }

        IrGenerationExtension.registerExtension(
            EasyLoggerIrGenerationExtension(
                logAnnotations = logAnnotations.map(::FqName),
                logType = configuration.get(KEY_LOG_TYPE, LogType.PRINTLN)
            )
        )
    }
}
