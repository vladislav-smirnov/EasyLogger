package fixture

import io.github.airdaydreamers.easylogger.checkDexDefinitions
import org.junit.Test
import java.io.File

class ApkTest {
    @Test
    fun noAnnotationDefinitions() {
        val directory = File(requireNotNull(System.getProperty("apkDirectory")))
        for (variant in listOf("debug", "release")) {
            val apk = directory.resolve(variant).walk().single { it.extension == "apk" && it.length() > 0 }
            checkDexDefinitions(apk)
        }
    }
}
