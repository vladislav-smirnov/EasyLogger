package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.util.concurrent.TimeUnit

internal val compilerPluginJar = File(System.getProperty("compilerPluginJar"))
internal const val TEST_PLUGIN_ID = "io.github.airdaydreamers.easylogger.plugin"
private val stdlib = File(Unit::class.java.protectionDomain.codeSource.location.toURI())

internal fun TemporaryFolder.compile(
    classes: File, options: Array<out String>, code: String, withPlugin: Boolean = true
): Pair<ExitCode, String> {
    val source = newFolder().resolve("Main.kt")
    source.writeText(code)
    val arguments = buildList {
        add("-Xverify-ir=error")
        add("-Werror")
        addAll(listOf("-no-stdlib", "-no-reflect", "-classpath", stdlib.path, "-jvm-target", "17", "-d", classes.path))
        if (withPlugin) add("-Xplugin=${compilerPluginJar.path}")
        for (option in options) addAll(listOf("-P", "plugin:$TEST_PLUGIN_ID:$option"))
        add(source.path)
    }
    val output = ByteArrayOutputStream()
    val exitCode = PrintStream(output, true, Charsets.UTF_8.name()).use {
        K2JVMCompiler().exec(it, *arguments.toTypedArray())
    }
    return exitCode to output.toString(Charsets.UTF_8.name())
}

internal fun TemporaryFolder.runFixture(classes: File, vararg args: String): String {
    val output = newFile()
    val process = ProcessBuilder(
        File(System.getProperty("java.home"), "bin/java").path,
        "-cp", listOf(classes, stdlib).joinToString(File.pathSeparator), "fixture.MainKt", *args
    ).redirectErrorStream(true).redirectOutput(output).start()
    try {
        assertTrue("Fixture timed out: ${args.toList()}", process.waitFor(15, TimeUnit.SECONDS))
        val text = output.readText().trimEnd()
        assertEquals(text, 0, process.exitValue())
        return text
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}
