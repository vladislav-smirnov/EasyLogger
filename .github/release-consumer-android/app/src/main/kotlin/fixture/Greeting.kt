package fixture

import io.github.airdaydreamers.easylogger.annotation.EasyLog

class Greeting {
    @EasyLog
    fun greet(name: String): String = "Hello, $name!"

    fun control(name: String): String = "Hello, $name!"
}
