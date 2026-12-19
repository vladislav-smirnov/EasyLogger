package io.github.airdaydreamers.easylogger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.InvokeDynamicInsnNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import java.io.File
import java.util.zip.ZipFile

private const val TIMER = "java/lang/System.nanoTime()J"
private const val GREETING = "(Ljava/lang/String;)Ljava/lang/String;"
internal const val EASY_LOG_DESCRIPTOR = "Lio/github/airdaydreamers/easylogger/annotation/EasyLog;"

internal enum class Output(val call: String?) {
    LOG_D("android/util/Log.d(Ljava/lang/String;Ljava/lang/String;)I"),
    PRINTLN("java/io/PrintStream.println(Ljava/lang/Object;)V"),
    SILENT(null)
}

internal fun checkBytecode(component: String, directory: File, output: Output): ByteArray {
    val type = when (component.substringAfterLast('.')) {
        "app" -> "Greeting"
        "host" -> "GreetingTest"
        "device" -> "DeviceProbe"
        else -> error("Unexpected component $component")
    }
    val file = directory.resolve("fixture/$type.class")
    assertTrue("$component missing $file", file.isFile)
    val bytes = file.readBytes()
    val node = ClassNode()
    ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG)
    assertEquals(component, "fixture/$type", node.name)
    assertEquals(component, Opcodes.V17, node.version)

    fun verify(name: String, call: String?) {
        val label = "$component $type.$name$GREETING"
        val methods = node.methods.filter { it.name == name && it.desc == GREETING }
        assertEquals("$label must exist exactly once", 1, methods.size)
        val method = methods.single()
        val annotated = method.invisibleAnnotations.orEmpty().any { it.desc == EASY_LOG_DESCRIPTOR }
        assertEquals("$label @EasyLog", name == "greet", annotated)
        val instructions = method.instructions
        val calls = instructions.filterIsInstance<MethodInsnNode>()
            .filter {
                it.owner == "android/util/Log" || it.owner == "java/io/PrintStream" ||
                    it.name == "println" || it.name == "nanoTime"
            }
            .map { "${it.owner}.${it.name}${it.desc}" }
        val expected = if (call == null) emptyList() else listOf(call, TIMER, TIMER, call)
        assertEquals(label, expected, calls)

        // JVM 17 concatenation recipes can carry the entire message without a single LDC.
        val strings = instructions.flatMap {
            when (it) {
                is LdcInsnNode -> listOf(it.cst)
                is InvokeDynamicInsnNode -> it.bsmArgs.asList()
                else -> emptyList()
            }
        }.filterIsInstance<String>().map { it.replace('\u0001', '#') }
        val messages = strings.filter {
            "⇢" in it || "⇠" in it || "[ran in " in it || " ms]" in it || "name=" in it || it == type
        }
        if (call == null) {
            assertTrue("$label unexpected message fragments $messages", messages.isEmpty())
        } else {
            assertTrue("$label missing entry $strings", messages.any { "⇢ greet(" in it })
            assertTrue("$label missing exit $strings", messages.any { "⇠ greet [ran in " in it })
        }
        println("$label @EasyLog=$annotated calls=$calls messages=$messages")
    }

    verify("greet", output.call)
    if (type == "Greeting") verify("control", null)
    return bytes
}

internal fun checkDexDefinitions(apk: File) {
    val dexFiles = ZipFile(apk).use { zip ->
        zip.entries().asSequence().count { it.name.matches(Regex("""classes\d*\.dex""")) }
    }
    val tool = File(System.getenv("ANDROID_HOME"), "build-tools/36.0.0/dexdump")
    val process = ProcessBuilder(tool.path, "-n", apk.path).redirectErrorStream(true).start()
    var opened = 0
    val definitions = mutableSetOf<String>()
    // dexdump emits "Class descriptor" only for class_defs, unlike annotation/type references.
    process.inputStream.bufferedReader().useLines { lines ->
        for (line in lines) {
            if (line.startsWith("Opened ")) opened++
            if (line.trimStart().startsWith("Class descriptor")) {
                definitions += line.substringAfter("'").substringBefore("'")
            }
        }
    }
    assertEquals(apk.name, 0, process.waitFor())
    assertEquals(apk.name, dexFiles, opened)
    assertTrue("${apk.name} missing Greeting", "Lfixture/Greeting;" in definitions)
    assertTrue("${apk.name} packages EasyLog", EASY_LOG_DESCRIPTOR !in definitions)
    println("${apk.name} DEX files=$opened class definitions=${definitions.size} EasyLog definitions=0")
}
