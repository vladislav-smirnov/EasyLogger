package fixture

import android.os.Build
import android.util.Log
import io.github.airdaydreamers.easylogger.Output
import io.github.airdaydreamers.easylogger.checkBytecode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GreetingTest {
    @Test
    fun messages() {
        assertEquals(36, Build.VERSION.SDK_INT)
        assertEquals("21", System.getProperty("java.specification.version"))
        ShadowLog.clear()
        val greeting = Greeting()
        assertEquals("Hello, World!", greeting.greet("World"))
        assertEquals("Hello, World!", greeting.control("World"))
        val debug = ShadowLog.getLogs().filter { it.type == Log.DEBUG }
        println("API ${Build.VERSION.SDK_INT} JVM ${System.getProperty("java.runtime.version")} Log.d ${debug.map { it.tag to it.msg }}")
        assertEquals(listOf("Greeting", "Greeting"), debug.map { it.tag })
        val duration = Regex("""(?<=\[ran in )[0-9]+(?= ms])""")
        assertEquals(
            listOf("⇢ greet(name=World)", "⇠ greet [ran in N ms] = Hello, World!"),
            debug.map { duration.replace(it.msg, "N") }
        )
    }
}

class BytecodeTest {
    @Test
    fun beforeR8() {
        checkBytecode("debug.app", File(requireNotNull(System.getProperty("classesDebug"))), Output.LOG_D)
        checkBytecode("release.app", File(requireNotNull(System.getProperty("classesRelease"))), Output.SILENT)
    }
}
