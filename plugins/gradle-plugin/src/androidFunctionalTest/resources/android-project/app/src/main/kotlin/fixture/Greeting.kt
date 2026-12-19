package fixture

import io.github.airdaydreamers.easylogger.annotation.EasyLog

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class CustomLog

class Greeting {
    @EasyLog
    fun greet(name: String): String = "Hello, $name!"

    fun control(name: String): String = "Hello, $name!"

    @CustomLog
    fun custom(name: String): String = "Hello, $name!"
}
