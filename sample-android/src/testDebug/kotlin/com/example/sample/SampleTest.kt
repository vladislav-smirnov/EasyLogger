package com.example.sample

import android.os.Build
import android.util.Log
import android.widget.Button
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.ByteArrayOutputStream
import java.io.PrintStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SampleTest {
    private val duration = Regex("""(?<=\[ran in )[0-9]+(?= ms])""")

    @Before
    fun clearLogs() = ShadowLog.clear()

    @Test
    fun runsOnApi36AndJdk21() {
        val api = Build.VERSION.SDK_INT
        val javaVersion = System.getProperty("java.runtime.version")
        println("Robolectric API $api on test JVM $javaVersion (java.home=${System.getProperty("java.home")})")
        assertEquals(36, api)
        assertEquals("21", System.getProperty("java.specification.version"))
    }

    @Test
    fun greetLogsOneEntryAndOneExit() {
        assertGreetingLogs {
            assertEquals("Hello, World!", Sample().greet("World"))
        }
    }

    @Test
    fun unannotatedControlIsSilent() {
        val stdout = captureStdout {
            assertEquals("Hello, World!", Sample().control("World"))
        }
        assertEquals(emptyList<String>(), stdout)
        assertTrue(ShadowLog.getLogs().none { it.type == Log.DEBUG })
    }

    @Test
    fun oneClickDisplaysTheGreetingAndLeavesTheControlSilent() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            ShadowLog.clear()
            assertGreetingLogs {
                activity.findViewById<Button>(R.id.greet).performClick()
            }
            assertEquals("Hello, World!", activity.findViewById<TextView>(R.id.result).text.toString())
        }
    }

    @Test
    fun tagsUseTheFileNameAndFirst23CharactersOfTheClassName() {
        assertEquals("file", topLevel())
        assertEquals("class", ClassWithAVeryLongNameForLogging().member())
        val file = ShadowLog.getLogsForTag("TagExamples")
        val longTag = ShadowLog.getLogsForTag("ClassWithAVeryLongNameForLogging".take(23))
        assertEquals(2, file.size)
        assertEquals("⇢ topLevel()", file.first().msg)
        assertEquals(2, longTag.size)
        assertEquals("⇢ member()", longTag.first().msg)
    }

    private fun assertGreetingLogs(action: () -> Unit) {
        val stdout = captureStdout(action)
        val expected = listOf("⇢ greet(name=World)", "⇠ greet [ran in 0 ms] = Hello, World!")
        assertEquals(emptyList<String>(), stdout)
        val entries = ShadowLog.getLogsForTag("Sample")
        assertEquals(listOf(Log.DEBUG, Log.DEBUG), entries.map { it.type })
        assertEquals(expected, entries.map { duration.replace(it.msg, "0") })
        entries.forEach { println("Log.d/${it.tag} ${it.msg}") }
    }

    private fun captureStdout(action: () -> Unit): List<String> {
        val stdout = System.out
        val buffer = ByteArrayOutputStream()
        PrintStream(buffer, true, Charsets.UTF_8).use { capture ->
            System.setOut(capture)
            try {
                action()
            } finally {
                System.setOut(stdout)
            }
        }
        return buffer.toString(Charsets.UTF_8).reader().buffered().readLines()
    }
}
