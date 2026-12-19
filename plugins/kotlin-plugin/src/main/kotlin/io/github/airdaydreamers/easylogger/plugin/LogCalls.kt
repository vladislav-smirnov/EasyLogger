package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.IrStatementsBuilder
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irConcat
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irLong
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrFile
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.declarations.name
import org.jetbrains.kotlin.ir.expressions.IrExpression

internal fun IrBuilderWithScope.logEntry(symbols: LogSymbols, function: IrFunction): IrExpression {
    val message = irConcat().apply {
        arguments.add(irString("⇢ ${function.name}("))
        val parameters = function.parameters.filter { it.kind == IrParameterKind.Regular }
        parameters.forEachIndexed { index, parameter ->
            if (index > 0) arguments.add(irString(", "))
            arguments.add(irString("${parameter.name}="))
            arguments.add(logValue(parameter))
        }
        arguments.add(irString(")"))
    }
    return logCall(symbols, function, message)
}

internal fun IrStatementsBuilder<*>.logExit(
    symbols: LogSymbols, function: IrFunction, start: IrVariable, result: IrVariable?
): IrExpression {
    // Long operators have a dispatch receiver at index 0 and one regular operand.
    val nanos = irCall(symbols.minus).apply {
        arguments[0] = irCall(symbols.nanoTime)
        arguments[1] = irGet(start)
    }
    val millis = irTemporary(irCall(symbols.div).apply {
        arguments[0] = nanos
        arguments[1] = irLong(1_000_000L)
    }, "millis")
    val message = irConcat().apply {
        arguments.add(irString("⇠ ${function.name} [ran in "))
        arguments.add(irGet(millis))
        arguments.add(irString(" ms]"))
        if (result != null) {
            arguments.add(irString(" = "))
            arguments.add(logValue(result))
        }
    }
    return logCall(symbols, function, message)
}

private fun IrBuilderWithScope.logCall(symbols: LogSymbols, function: IrFunction, message: IrExpression) =
    irCall(symbols.output).apply {
        when (symbols.mode) {
            LogType.PRINTLN -> arguments[0] = message
            LogType.LOG_D -> {
                arguments[0] = irString(logTag(function))
                arguments[1] = message
            }
        }
    }

private fun logTag(function: IrFunction): String {
    val tag = when (val parent = function.parent) {
        is IrClass -> parent.name.asString()
        is IrFile -> parent.name.substringAfterLast('/').substringBeforeLast('.')
        else -> "DefaultTag"
    }
    return tag.ifBlank { "DefaultTag" }.take(23)
}
