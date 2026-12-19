import io.github.airdaydreamers.easylogger.LogType

plugins {
    kotlin("jvm")
    id("io.github.airdaydreamers.easylogger.plugin")
    application
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.add("-Xverify-ir=error")
        allWarningsAsErrors.set(true)
    }
}

application {
    mainClass.set("com.example.sample.MainKt")
}

easyLogger {
    logType = LogType.PRINTLN
}

dependencies {
    implementation(libs.kotlin.stdlib)
}
