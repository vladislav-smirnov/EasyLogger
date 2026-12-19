package fixture

import io.github.airdaydreamers.easylogger.annotation.EasyLog
import android.os.Build
import android.util.Log
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.ByteArrayOutputStream
import java.io.PrintStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GreetingTest {
    @EasyLog
    fun greet(name: String): String = "Hello, $name!"

    @Test
    fun messages() {
        assertEquals(36, Build.VERSION.SDK_INT)
        assertEquals("21", System.getProperty("java.specification.version"))
        val greeting = Greeting()
        val mode = requireNotNull(System.getProperty("expectedOutput"))
        val custom = java.lang.Boolean.getBoolean("customLog")
        verify(if (custom) "SILENT" else mode) { greeting.greet("World") }
        verify(if (custom) mode else "SILENT", "custom") { greeting.custom("World") }
        verify("SILENT") { greeting.control("World") }
        verify("SILENT") { greet("World") }
        println("Verified $mode on API ${Build.VERSION.SDK_INT} JVM ${System.getProperty("java.runtime.version")}")
    }

    private fun verify(mode: String, name: String = "greet", call: () -> String) {
        ShadowLog.clear()
        val buffer = ByteArrayOutputStream()
        val original = System.out
        PrintStream(buffer, true, Charsets.UTF_8).use { capture ->
            try {
                System.setOut(capture)
                assertEquals("Hello, World!", call())
            } finally {
                System.setOut(original)
            }
        }
        val stdout = buffer.toString(Charsets.UTF_8).reader().buffered().readLines()
        val debug = ShadowLog.getLogs().filter { it.type == Log.DEBUG }
        val expected = listOf("⇢ $name(name=World)", "⇠ $name [ran in 0 ms] = Hello, World!")
        val duration = Regex("""(?<=\[ran in )[0-9]+(?= ms])""")
        println("$mode stdout=$stdout ShadowLog=${debug.map { it.tag to it.msg }}")
        assertEquals(if (mode == "PRINTLN") expected else emptyList(), stdout.map { duration.replace(it, "0") })
        assertEquals(if (mode == "LOG_D") listOf("Greeting", "Greeting") else emptyList(), debug.map { it.tag })
        assertEquals(if (mode == "LOG_D") expected else emptyList(), debug.map { duration.replace(it.msg, "0") })
    }
}
