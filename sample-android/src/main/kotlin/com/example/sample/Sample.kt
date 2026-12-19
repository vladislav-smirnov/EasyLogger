package com.example.sample

import io.github.airdaydreamers.easylogger.annotation.EasyLog

class Sample {
    @EasyLog
    fun greet(name: String): String = "Hello, $name!"

    fun control(name: String): String = "Hello, $name!"
}
