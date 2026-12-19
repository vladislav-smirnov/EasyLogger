import org.gradle.api.publish.maven.MavenPublication

plugins {
    kotlin("jvm")
    `java-library`
    `maven-publish`
}

kotlin {
    jvmToolchain(17)
    compilerOptions.allWarningsAsErrors.set(true)
}

dependencies {
    implementation(libs.kotlin.stdlib)
    compileOnly(libs.kotlin.compilerEmbeddable)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.compilerEmbeddable)
}

val compilerPluginJar = tasks.jar.flatMap { it.archiveFile }

tasks.test {
    classpath -= sourceSets.main.get().output
    inputs.file(compilerPluginJar)
    systemProperty("compilerPluginJar", compilerPluginJar.get().asFile)
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
