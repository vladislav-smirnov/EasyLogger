package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isInt
import org.jetbrains.kotlin.ir.types.isLong
import org.jetbrains.kotlin.ir.types.isNullableAny
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.isStatic
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

internal class LogSymbols(
    val mode: LogType,
    val output: IrSimpleFunctionSymbol,
    val nanoTime: IrSimpleFunctionSymbol,
    val minus: IrSimpleFunctionSymbol,
    val div: IrSimpleFunctionSymbol
)

@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun resolveLogSymbols(context: IrPluginContext, mode: LogType, report: (String) -> Unit): LogSymbols? {
    val finder = context.finderForBuiltins()
    val builtIns = context.irBuiltIns

    fun missing(signature: String, hint: String = ""): LogSymbols? {
        report("EasyLogger: $mode requires exactly one public $signature.$hint")
        return null
    }

    // Java statics live on the class. Their String parameters may have platform nullability.
    fun staticMethods(className: String, methodName: String): Sequence<IrSimpleFunction> {
        val symbol = finder.findClass(ClassId.topLevel(FqName(className)))
        if (symbol == null || !symbol.isBound || symbol.owner.visibility != DescriptorVisibilities.PUBLIC) {
            return emptySequence()
        }
        return symbol.owner.functions.filter { method ->
            method.name.asString() == methodName && method.visibility == DescriptorVisibilities.PUBLIC &&
                method.isStatic && method.parameters.all { it.kind == IrParameterKind.Regular }
        }
    }

    val output = when (mode) {
        LogType.PRINTLN -> finder.findFunctions(CallableId(FqName("kotlin.io"), Name.identifier("println")))
            .filter { it.isBound }
            .singleOrNull { symbol ->
                val function = symbol.owner
                val parameter = function.parameters.singleOrNull()
                function.visibility == DescriptorVisibilities.PUBLIC &&
                    parameter?.kind == IrParameterKind.Regular && parameter.type.isNullableAny() &&
                    function.returnType.classOrNull == builtIns.unitClass
            } ?: return missing("kotlin.io.println(Any?): Unit")
        LogType.LOG_D -> staticMethods("android.util.Log", "d").singleOrNull { method ->
            method.parameters.size == 2 && method.parameters.all { it.type.classOrNull == builtIns.stringClass } &&
                method.returnType.isInt()
        }?.symbol ?: return missing(
            "static android.util.Log.d(String, String): Int",
            " Add the Android SDK to the compilation classpath or choose PRINTLN."
        )
    }

    val nanoTime = staticMethods("java.lang.System", "nanoTime").singleOrNull {
        it.parameters.isEmpty() && it.returnType.isLong()
    }?.symbol ?: return missing("static java.lang.System.nanoTime(): Long")

    fun longOperator(name: String): IrSimpleFunctionSymbol? {
        val long = builtIns.longClass
        if (!long.isBound) return null
        return long.owner.functions.singleOrNull {
            val parameters = it.parameters
            it.name.asString() == name && it.visibility == DescriptorVisibilities.PUBLIC && parameters.size == 2 &&
                parameters[0].kind == IrParameterKind.DispatchReceiver &&
                parameters[1].kind == IrParameterKind.Regular &&
                parameters.all { p -> p.type.classOrNull == long } && it.returnType.classOrNull == long
        }?.symbol
    }

    return LogSymbols(
        mode, output, nanoTime,
        longOperator("minus") ?: return missing("Long.minus(Long): Long"),
        longOperator("div") ?: return missing("Long.div(Long): Long")
    )
}
