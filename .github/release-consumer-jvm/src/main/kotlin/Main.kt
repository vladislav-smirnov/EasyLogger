package consumer

import io.github.airdaydreamers.easylogger.annotation.EasyLog

@EasyLog
fun greet(name: String): String = "Hello, $name!"

fun main() {
    val greeting = greet("World")
    check(greeting == "Hello, World!")
    println(greeting)
}
