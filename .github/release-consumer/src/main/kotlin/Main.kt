package consumer

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class DebugLog

@DebugLog
fun greet(name: String): String = "Hello, $name!"

fun main() {
    val greeting = greet("World")
    check(greeting == "Hello, World!")
    println(greeting)
}
