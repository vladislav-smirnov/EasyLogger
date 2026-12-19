plugins {
    alias(libs.plugins.kotlin.jvm)
    id("io.github.airdaydreamers.easylogger.plugin") version libs.versions.easylogger.get()
    application
}

kotlin {
    jvmToolchain(17)
    compilerOptions.freeCompilerArgs.add("-Xverify-ir=error")
}

application {
    mainClass.set("consumer.MainKt")
}

apply(from = "verify-resolution.gradle")
