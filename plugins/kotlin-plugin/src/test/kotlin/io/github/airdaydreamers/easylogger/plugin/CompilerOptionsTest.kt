package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URLClassLoader
import java.util.ServiceLoader
import java.util.jar.JarFile

@OptIn(ExperimentalCompilerApi::class)
class CompilerOptionsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun jarLoadsOneProcessorAndOneRegistrar() {
        val services = mapOf(
            CommandLineProcessor::class.java to "EasyLoggerCommandLineProcessor",
            CompilerPluginRegistrar::class.java to "EasyLoggerCompilerPluginRegistrar"
        )
        JarFile(compilerPluginJar).use { archive ->
            val entries = archive.entries().toList().filter {
                !it.isDirectory && it.name.startsWith("META-INF/services/")
            }
            assertEquals(services.keys.map { "META-INF/services/${it.name}" }.sorted(), entries.map { it.name }.sorted())
            for ((type, implementation) in services) {
                val descriptor = archive.getJarEntry("META-INF/services/${type.name}")
                assertEquals(
                    listOf("io.github.airdaydreamers.easylogger.plugin.$implementation"),
                    archive.getInputStream(descriptor).bufferedReader().use { it.readLines() }
                )
            }
        }

        URLClassLoader(arrayOf(compilerPluginJar.toURI().toURL()), javaClass.classLoader).use { loader ->
            val processor = ServiceLoader.load(CommandLineProcessor::class.java, loader).single()
            val registrar = ServiceLoader.load(CompilerPluginRegistrar::class.java, loader).single()
            assertEquals(loader, processor.javaClass.classLoader)
            assertEquals(loader, registrar.javaClass.classLoader)
            assertEquals(TEST_PLUGIN_ID, processor.pluginId)
            assertEquals(processor.pluginId, registrar.pluginId)
            assertTrue(registrar.supportsK2)

            val configuration = CompilerConfiguration.create()
            val option = processor.pluginOptions.single { it.optionName == "logAnnotation" }
            processor.processOption(option, "fixture.First", configuration)
            val storage = CompilerPluginRegistrar.ExtensionStorage()
            with(registrar) { storage.registerExtensions(configuration) }
            assertEquals(loader, storage[IrGenerationExtension].single().javaClass.classLoader)
        }
    }

    @Test
    fun disabledWorksWithoutAnnotationsAndSkipsAnnotationValidation() {
        assertEquals(listOf("first,second,both"), compileAndRun("enabled=false").lines())
        assertEquals(
            listOf("first,second,both"),
            compileAndRun("logAnnotation=invalid..name", "logType=LOG_D", "enabled=false").lines()
        )
    }

    @Test
    fun androidLookupIsLazyAndReportsTheFirstAffectedFile() {
        assertEquals(
            "first,second,both",
            compileAndRun("logAnnotation=fixture.Unused", "logType=LOG_D")
        )
        val options = arrayOf("logAnnotation=fixture.First", "logType=LOG_D")
        val (exitCode, output) = temp.compile(temp.newFolder(), options, fixture)
        assertEquals(output, ExitCode.COMPILATION_ERROR, exitCode)
        val errors = output.lines().filter { it.contains("EasyLogger:", ignoreCase = true) }
        assertEquals(output, 1, errors.size)
        val error = errors.single()
        assertTrue(output, error.contains("Main.kt") && error.contains("LOG_D"))
        assertTrue(output, error.contains("android.util.Log.d(String, String)") && error.contains("PRINTLN"))
    }

    @Test
    fun onlyRegularParametersAreLoggedAndTheResultIsEvaluatedOnce() {
        val output = compileAndRun("logAnnotation=fixture.First", source = """
            package fixture

            annotation class First
            data class Item(val id: Int)
            class Host {
                var calls = 0

                context(prefix: String)
                @First fun Int.format(n: Long, text: String?, item: Item): Item {
                    check(prefix == "context" && this == 10 && n == 7L && text == null)
                    return Item(item.id + ++calls)
                }

                @First fun done() {}
            }

            fun main() {
                val host = Host()
                with(host) { with("context") { check(10.format(7L, null, Item(2)) == Item(3)) } }
                check(host.calls == 1)
                host.done()
            }
        """.trimIndent())
        assertEquals(
            listOf(
                "⇢ format(n=7, text=null, item=Item(id=2))", "⇠ format [ran in N ms] = Item(id=3)",
                "⇢ done()", "⇠ done [ran in N ms]"
            ),
            output.replace(Regex("""\d+ ms"""), "N ms").lines()
        )
    }

    @Test
    fun multipleAnnotationsAndDuplicatesProduceOnePairPerFunctionInEitherOptionOrder() {
        val options = arrayOf(
            "logAnnotation=fixture.First", "logAnnotation=fixture.Second",
            "logAnnotation=fixture.First", "enabled=true", "logType=PRINTLN"
        )
        assertEvents(compileAndRun(*options))
        assertEvents(compileAndRun(*options.reversedArray()))
        assertEvents(compileAndRun("logAnnotation=fixture.First", "logAnnotation=fixture.Second"))
    }

    @Test
    fun invalidSettingsReportOneError() {
        assertError("at least one logAnnotation is required")
        assertError("at least one logAnnotation is required", "enabled=true")
        assertError("invalid logAnnotation value", "logAnnotation=")
        assertError("invalid logAnnotation value 'fixture..First'", "logAnnotation=fixture..First", "logAnnotation=fixture.Second.")
        assertError("invalid enabled value 'TRUE'", "enabled=TRUE")
        assertError("invalid logType value 'println'", "logType=println")
        assertError("unsupported plugin option", "LogAnnotation=fixture.First")
    }

    private fun assertEvents(output: String) {
        val lines = output.lines()
        assertEquals("first,second,both", lines.last())
        assertEquals(output, 7, lines.size)
        for ((index, name) in listOf("first", "second", "both").withIndex()) {
            assertEquals("⇢ $name()", lines[index * 2])
            assertTrue(output, lines[index * 2 + 1].matches(Regex("""⇠ $name \[ran in \d+ ms] = $name""")))
        }
    }

    private fun assertError(message: String, vararg options: String) {
        val (exitCode, output) = temp.compile(temp.newFolder(), options, fixture)
        assertFalse(output, exitCode == ExitCode.OK)
        assertEquals(output, 1, output.lineSequence().count { it.startsWith("error:") })
        assertTrue(output, output.contains(message, ignoreCase = true))
        assertFalse(output, output.contains("Exception"))
    }

    private fun compileAndRun(vararg options: String, source: String = fixture): String {
        val classes = temp.newFolder()
        val (exitCode, diagnostics) = temp.compile(classes, options, source)
        assertEquals(diagnostics, ExitCode.OK, exitCode)
        return temp.runFixture(classes)
    }

    private val fixture = """
        package fixture

        annotation class First
        annotation class Second

        @First fun first(): String { return "first" }
        @Second fun second(): String { return "second" }
        @First @Second fun both(): String { return "both" }

        fun main() { println(listOf(first(), second(), both()).joinToString(",")) }
    """.trimIndent()
}
