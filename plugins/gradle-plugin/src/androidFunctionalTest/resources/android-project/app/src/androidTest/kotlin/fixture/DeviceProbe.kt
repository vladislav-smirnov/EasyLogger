package fixture

import io.github.airdaydreamers.easylogger.annotation.EasyLog

class DeviceProbe {
    @EasyLog
    fun greet(name: String): String = "Hello, $name!"
}
