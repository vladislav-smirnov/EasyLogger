package com.example.sample

import io.github.airdaydreamers.easylogger.annotation.EasyLog

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class CustomLog

@EasyLog fun builtin() = "builtin"
@CustomLog fun custom() = "custom"
@EasyLog @CustomLog fun both() = "both"

fun main() {
    println(listOf(builtin(), custom(), both()).joinToString(","))
}
