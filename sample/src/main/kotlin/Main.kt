package com.example.sample

import io.github.airdaydreamers.easylogger.annotation.EasyLog
import java.lang.Thread.sleep

class Sample {
    @EasyLog
    fun greet(name: String): String {
        sleep(1000)
        val message = "Hello, $name!"
        return message
    }

    @EasyLog
    fun test(newNameExample: String): String {
        val message = "My name is $newNameExample!"

        return message
    }
}

fun main() {
    println("Starting sample application...")

    val sample = Sample()
    check(sample.greet("World") == "Hello, World!")
    check(sample.test("WOOOW") == "My name is WOOOW!")

    println("Sample application finished.")
}
