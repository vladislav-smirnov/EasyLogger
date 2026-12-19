package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.backend.common.IrElementTransformerVoidWithContext
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.getCompilerMessageLocation
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.cli.CliDiagnostics
import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactoryToRendererMap
import org.jetbrains.kotlin.diagnostics.KtSourcelessDiagnosticFactory
import org.jetbrains.kotlin.diagnostics.Severity
import org.jetbrains.kotlin.diagnostics.rendering.BaseSourcelessDiagnosticRendererFactory
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.builders.irBlockBody
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irReturnableBlock
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrExpressionBody
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.symbols.IrReturnTargetSymbol
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.name.FqName

class EasyLoggerIrGenerationExtension(
    private val logAnnotations: List<FqName>,
    private val logType: LogType
) : IrGenerationExtension {
    override fun generate(moduleFragment: IrModuleFragment, pluginContext: IrPluginContext) {
        moduleFragment.transform(EasyLoggerIrTransformer(pluginContext, logAnnotations, logType), null)
    }
}

private class EasyLoggerIrTransformer(
    private val context: IrPluginContext,
    private val annotations: List<FqName>,
    logType: LogType
) : IrElementTransformerVoidWithContext() {
    private val symbols by lazy(LazyThreadSafetyMode.NONE) {
        resolveLogSymbols(context, logType) { message ->
            context.diagnosticReporter.report(
                CliDiagnostics.CLASSPATH_RESOLUTION_ERROR, message,
                currentFunction?.irElement?.getCompilerMessageLocation(currentFile)
            )
        }
    }

    override fun visitFunctionNew(declaration: IrFunction): IrStatement {
        super.visitFunctionNew(declaration)
        if (declaration !is IrSimpleFunction) return declaration
        // Delegated methods can carry a copy of the interface annotation.
        if (declaration.origin != IrDeclarationOrigin.DEFINED &&
            declaration.origin != IrDeclarationOrigin.LOCAL_FUNCTION
        ) return declaration
        val body = declaration.body
        if (body !is IrBlockBody && body !is IrExpressionBody) return declaration
        if (annotations.none { declaration.hasAnnotation(it) }) return declaration

        val returns = FunctionReturns(declaration.symbol)
        body.acceptChildrenVoid(returns)
        val unsupported = when {
            declaration.isSuspend -> "suspend function"
            declaration.isInline -> "inline function"
            declaration.isTailrec -> "tailrec function"
            returns.hasNonLocalReturn -> "non-local return"
            else -> null
        }
        if (unsupported != null) {
            context.diagnosticReporter.report(
                LogDiagnostics.skipped,
                "EasyLogger: skipping '${declaration.name}' (unsupported $unsupported).",
                declaration.getCompilerMessageLocation(currentFile)
            )
            return declaration
        }

        val calls = symbols ?: return declaration
        val builder = DeclarationIrBuilder(context, declaration.symbol, declaration.startOffset, declaration.endOffset)
        declaration.body = builder.irBlockBody {
            +logEntry(calls, declaration)
            val start = irTemporary(irCall(calls.nanoTime), "start")

            // Leaving this block runs the original finally clauses before we observe the result.
            val result = irReturnableBlock(declaration.returnType) {
                for (exit in returns.local) exit.returnTargetSymbol = returnableBlockSymbol
                when (body) {
                    is IrExpressionBody -> +irReturn(body.expression).apply {
                        returnTargetSymbol = returnableBlockSymbol
                    }
                    is IrBlockBody -> +body.statements
                }
            }
            val value = if (result.type.isUnit()) {
                +result
                null
            } else {
                irTemporary(result, "result")
            }
            +logExit(calls, declaration, start, value)
            if (value != null) +irReturn(irGet(value))
        }
        return declaration
    }
}

private object LogDiagnostics : BaseSourcelessDiagnosticRendererFactory() {
    val skipped = KtSourcelessDiagnosticFactory("EASY_LOGGER_SKIPPED_FUNCTION", Severity.INFO, this)
    override val MAP by KtDiagnosticFactoryToRendererMap("EasyLogger") { it.put(skipped, MESSAGE_PLACEHOLDER) }
}

private class FunctionReturns(private val target: IrReturnTargetSymbol) : IrVisitorVoid() {
    val local = mutableListOf<IrReturn>()
    var hasNonLocalReturn = false
        private set
    private var depth = 0

    override fun visitElement(element: IrElement) = element.acceptChildrenVoid(this)

    override fun visitFunction(declaration: IrFunction) {
        depth++
        super.visitFunction(declaration)
        depth--
    }

    override fun visitReturn(expression: IrReturn) {
        if (expression.returnTargetSymbol == target) {
            if (depth == 0) local += expression else hasNonLocalReturn = true
        }
        super.visitReturn(expression)
    }
}
