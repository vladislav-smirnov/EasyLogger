package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irBranch
import org.jetbrains.kotlin.ir.builders.irElseBranch
import org.jetbrains.kotlin.ir.builders.irEqualsNull
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irIfNull
import org.jetbrains.kotlin.ir.builders.irIs
import org.jetbrains.kotlin.ir.builders.irString
import org.jetbrains.kotlin.ir.builders.irWhen
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrValueDeclaration
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.getPrimitiveType
import org.jetbrains.kotlin.ir.types.isStringClassType
import org.jetbrains.kotlin.ir.util.fileOrNull
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.primaryConstructor

// Never invoke an arbitrary toString(): it can mutate state, throw or call the logged function again.
@OptIn(UnsafeDuringIrConstructionAPI::class)
internal fun IrBuilderWithScope.logValue(value: IrValueDeclaration): IrExpression {
    if (value.type.isScalar()) return irGet(value)
    val klass = value.type.classOrNull?.takeIf { it.isBound }?.owner
    val builtIns = context.irBuiltIns
    if (klass?.modality == Modality.FINAL) {
        // A formatter in another file can change without recompiling the logged function.
        if (klass.isData && klass.fileOrNull == value.fileOrNull && klass.hasScalarDataClassFormatter()) {
            return irGet(value)
        }
        return irIfNull(builtIns.stringType, irGet(value), irString("null"), irString("<object>"))
    }

    return irWhen(builtIns.anyNType, buildList {
        add(irBranch(irEqualsNull(irGet(value)), irString("null")))
        for (type in builtIns.primitiveIrTypes + builtIns.stringType) {
            add(irBranch(irIs(irGet(value), type), irGet(value)))
        }
        add(irElseBranch(irString("<object>")))
    })
}

private fun IrType.isScalar() = isStringClassType() || getPrimitiveType() != null

@UnsafeDuringIrConstructionAPI
private fun IrClass.hasScalarDataClassFormatter(): Boolean =
    primaryConstructor?.parameters?.all { it.type.isScalar() } == true &&
        functions.any { it.name.asString() == "toString" && it.origin == IrDeclarationOrigin.GENERATED_DATA_CLASS_MEMBER }
