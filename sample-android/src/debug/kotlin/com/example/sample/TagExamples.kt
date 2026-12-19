package com.example.sample

import io.github.airdaydreamers.easylogger.annotation.EasyLog

@EasyLog
fun topLevel() = "file"

class ClassWithAVeryLongNameForLogging {
    @EasyLog
    fun member() = "class"
}
