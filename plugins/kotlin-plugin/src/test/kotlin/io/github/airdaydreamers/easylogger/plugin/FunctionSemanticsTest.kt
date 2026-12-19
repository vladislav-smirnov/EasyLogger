package io.github.airdaydreamers.easylogger.plugin

import org.jetbrains.kotlin.cli.common.ExitCode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.spi.ToolProvider

class FunctionSemanticsTest {
    companion object {
        @ClassRule @JvmField val temp = TemporaryFolder()

        private val source = requireNotNull(FunctionSemanticsTest::class.java.getResource("/Semantics.kt")).readText()

        private fun compile(enabled: Boolean? = null): File {
            val classes = temp.newFolder()
            val options = if (enabled == null) emptyArray() else arrayOf("enabled=$enabled", "logAnnotation=fixture.Log")
            val (code, diagnostics) = temp.compile(classes, options, source, withPlugin = enabled != null)
            assertEquals(diagnostics, ExitCode.OK, code)
            return classes
        }

        private val disabled by lazy { compile(enabled = false) }
        private val enabled by lazy { compile(enabled = true) }
    }

    @Test
    fun returnedCallRunsOnce() {
        checkScenario("counter", """
            ⇢ counted()
            ⇠ counted [ran in N ms] = 1
            value=1, calls=1
        """)
        for (classes in listOf(disabled, enabled)) {
            val text = StringWriter()
            val writer = PrintWriter(text)
            val javap = ToolProvider.findFirst("javap").orElseThrow()
            assertEquals(0, javap.run(writer, writer, "-c", "-p", classes.resolve("fixture/Counter.class").path))
            val calls = text.toString().lines().mapNotNull { line ->
                when {
                    "PrintStream.println:" in line -> "println"
                    "System.nanoTime:()J" in line -> "clock"
                    "Method next:()I" in line -> "next"
                    else -> null
                }
            }
            val expected = if (classes == enabled) {
                listOf("println", "clock", "next", "clock", "println")
            } else listOf("next")
            assertEquals(text.toString(), expected, calls)
        }
    }

    @Test
    fun disabledProducesTheSameClassesAsNoPlugin() {
        assertSameClasses(compile(), disabled)
    }

    private fun assertSameClasses(plain: File, actual: File) {
        fun classFiles(root: File) = root.walk().filter { it.extension == "class" }.map { it.relativeTo(root) }.toSet()
        val files = classFiles(plain)
        assertTrue(files.isNotEmpty())
        assertEquals(files, classFiles(actual))
        for (file in files) {
            assertArrayEquals(file.path, plain.resolve(file).readBytes(), actual.resolve(file).readBytes())
        }
    }

    @Test
    fun earlyReturnsAndLoopFallthrough() = checkScenario("paths", """
        ⇢ branch(n=-1)
        ⇠ branch [ran in N ms] = -1
        value=-1
        ⇢ branch(n=0)
        ⇠ branch [ran in N ms] = 0
        value=0
        ⇢ branch(n=1)
        ⇠ branch [ran in N ms] = 10
        value=10
        ⇢ branch(n=2)
        visit=2
        ⇠ branch [ran in N ms] = 20
        value=20
        ⇢ branch(n=3)
        visit=2
        visit=3
        ⇠ branch [ran in N ms] = 30
        value=30
        ⇢ branch(n=4)
        visit=2
        visit=3
        ⇠ branch [ran in N ms] = 40
        value=40
    """)

    @Test
    fun nullableAndUnitIncludingFallthrough() = checkScenario("types", """
        ⇢ maybe(text=null)
        ⇠ maybe [ran in N ms] = null
        value=null
        ⇢ maybe(text=ok)
        ⇠ maybe [ran in N ms] = OK
        value=OK
        ⇢ empty()
        ⇠ empty [ran in N ms]
        ⇢ explicit()
        explicit
        ⇠ explicit [ran in N ms]
        ⇢ finish(early=true)
        before
        ⇠ finish [ran in N ms]
        ⇢ finish(early=false)
        before
        after
        ⇠ finish [ran in N ms]
        units=4
    """)

    @Test
    fun localFunctionLambdaAndReceivers() = checkScenario("nested", """
        ⇢ nested(suffix=!)
        ⇢ local(n=-2)
        ⇠ local [ran in N ms] = 2
        ⇠ nested [ran in N ms] = prefix3!
        value=prefix3!
    """)

    @Test
    fun finallyCanReplaceEitherAReturnOrAnException() = checkScenario("finally", """
        ⇢ guarded(mode=0)
        effect=1
        finally
        ⇠ guarded [ran in N ms] = 1
        value=1
        ⇢ guarded(mode=1)
        effect=1
        finally
        effect=2
        ⇠ guarded [ran in N ms] = 2
        value=2
        ⇢ guarded(mode=2)
        effect=1
        finally
        caught=IllegalArgumentException:replacement
        ⇢ guarded(mode=3)
        finally
        caught=IllegalStateException:original
        ⇢ guarded(mode=4)
        finally
        effect=2
        ⇠ guarded [ran in N ms] = 2
        value=2
        ⇢ guarded(mode=5)
        finally
        caught=IllegalArgumentException:replacement
        ⇢ fail()
        caught=original
    """)

    @Test
    fun resultIsFormattedAfterFinallyMutatesIt() = checkScenario("mutation", """
        ⇢ update(state=State(count=null))
        ⇠ update [ran in N ms] = State(count=1)
        count=1
    """)

    @Test
    fun noBodyOrNoDirectAnnotationLeavesBytecodeUnchanged() {
        checkScenario("controls", "value=5")
        for (type in listOf("Contract", "Implementation", "Delegate")) {
            val path = "fixture/$type.class"
            assertArrayEquals(path, disabled.resolve(path).readBytes(), enabled.resolve(path).readBytes())
        }
    }

    @Test
    fun throwingToString() = checkFormatting("throwing")

    @Test
    fun recursiveToString() = checkFormatting("recursive")

    private fun checkFormatting(scenario: String) = checkScenario(scenario, """
        ⇢ echo(value=<object>)
        ⇠ echo [ran in N ms] = <object>
        ⇢ wrapped(value=<object>)
        ⇠ wrapped [ran in N ms] = <object>
        ⇢ custom(value=<object>)
        ⇠ custom [ran in N ms] = <object>
        ⇢ identity(value=<object>)
        ⇠ identity [ran in N ms] = <object>
        formats=0
    """)

    @Test
    fun genericScalars() = checkScenario("generic", """
        ⇢ identity(value=null)
        ⇠ identity [ran in N ms] = null
        value=null
        ⇢ identity(value=ok)
        ⇠ identity [ran in N ms] = ok
        value=ok
        ⇢ identity(value=4)
        ⇠ identity [ran in N ms] = 4
        value=4
        ⇢ identity(value=true)
        ⇠ identity [ran in N ms] = true
        value=true
    """)

    @Test
    fun unsupportedFunctionsAreSkippedWithDiagnosticsBeforeChangingAnyReturns() {
        val code = requireNotNull(javaClass.getResource("/Unsupported.kt")).readText()
        fun compileUnsupported(active: Boolean): File {
            val classes = temp.newFolder()
            val (exit, diagnostics) = temp.compile(
                classes, arrayOf("enabled=$active", "logAnnotation=fixture.Log"), code
            )
            assertEquals(diagnostics, ExitCode.OK, exit)
            assertEquals("1\n2\n3\nstart\n4\nstart\n5", temp.runFixture(classes))
            val messages = diagnostics.lines().filter { it.contains("EasyLogger:", ignoreCase = true) }
            assertEquals(diagnostics, if (active) 4 else 0, messages.size)
            if (active) {
                val reasons = mapOf(
                    "suspended" to "suspend", "inlined" to "inline",
                    "countdown" to "tailrec", "nonLocal" to "non-local return"
                )
                for ((name, reason) in reasons) {
                    val message = messages.single { "'$name'" in it }
                    assertTrue(diagnostics, "Main.kt" in message && "unsupported $reason" in message)
                }
            }
            return classes
        }
        assertSameClasses(compileUnsupported(false), compileUnsupported(true))
    }

    private fun checkScenario(name: String, expected: String) {
        fun behavior(lines: List<String>) = lines.filterNot { it.startsWith("⇢") || it.startsWith("⇠") }
        val trace = expected.trimIndent().lines()
        val baseline = temp.runFixture(disabled, name).lines()
        assertEquals(name, behavior(trace), baseline)
        val actual = temp.runFixture(enabled, name).lines()
        assertEquals(name, baseline, behavior(actual))

        val duration = Regex("""\[ran in ([0-9]+) ms]""")
        val normalized = actual.map { line ->
            if (!line.startsWith("⇠")) return@map line
            val match = requireNotNull(duration.find(line)) { line }
            assertTrue(line, match.groupValues[1].toLong() >= 0L)
            line.replaceRange(match.range, "[ran in N ms]")
        }
        assertEquals(name, trace, normalized)
    }
}
