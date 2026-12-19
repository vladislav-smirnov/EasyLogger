package io.github.airdaydreamers.easylogger

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File

private fun property(name: String) = requireNotNull(System.getProperty(name)) { "Missing $name" }

@RunWith(Parameterized::class)
class PublicationTest(private val consumer: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun consumers(): List<String> = buildList {
            val stage = property("publicationStage")
            if (stage == "candidate") add("missing-annotations")
            when (property("publicationMode")) {
                "jvm" -> {
                    add("builtin")
                    add("custom")
                    if (stage == "matrix") add("ir")
                }
                "android" -> add("android")
                else -> error("Expected jvm or android")
            }
        }
    }

    private val workspace = File(property("publicationWorkspace"))
    private val project = workspace.resolve(consumer)
    private val output = File(property("publicationOutput")).resolve(consumer)
    private val repository = File(property("releaseCheckRepository"))
    private val version = property("publicationVersion")
    private val kotlin = property("publicationKotlin")
    private val android = property("publicationMode") == "android"

    @Test
    fun publishedArtifacts() {
        check(output.mkdir()) { "Expected a new report directory: $output" }
        assertEquals(if (android) 21 else 17, Runtime.version().feature())
        val catalog = project.resolve("gradle/libs.versions.toml").readLines()
        check("easylogger = \"$version\"" in catalog && "kotlin = \"$kotlin\"" in catalog && kotlin.startsWith("2."))
        when (consumer) {
            "missing-annotations" -> missingAnnotations()
            "builtin", "custom" -> {
                val annotation = if (consumer == "custom") listOf("-PexpectedAnnotation=consumer.DebugLog") else emptyList()
                build("jvm", annotation + listOf(":build", ":verifyResolution", ":run"))
                    .requireSuccess(":verifyResolution", ":run")
            }
            "android" -> androidApplication()
            "ir" -> {
                val result = test(":test", listOf(
                    ":dependencyInsight", "--configuration", "testRuntimeClasspath", "--dependency", "kotlin-compiler-embeddable",
                ))
                check("org.jetbrains.kotlin:kotlin-compiler-embeddable:$kotlin" in result.output.lines())
            }
            else -> error("Unknown consumer $consumer")
        }
    }

    private fun missingAnnotations() {
        val incomplete = workspace.resolve("incomplete")
        repository.copyRecursively(incomplete)
        val jar = incomplete.walk().single { it.name == "easylogger-annotations-$version.jar" }
        check(jar.delete())
        val compile = if (android) ":app:compileDebugKotlin" else ":compileKotlin"
        val result = build("compile", listOf(compile), incomplete, expectFailure = true)
        assertEquals(compile, TaskOutcome.FAILED, result.task(compile)?.outcome)
        check("Could not find ${jar.name}" in result.output && jar.toURI().toASCIIString() in result.output) {
            "Expected resolution failure for $jar, see $output/compile.log"
        }
    }

    private fun androidApplication() {
        test(":app:testDebugUnitTest", listOf(":app:verifyResolution")).requireSuccess(":app:verifyResolution")

        val outputs = project.resolve("app/build/outputs")
        check(outputs.resolve("apk").deleteRecursively())
        val minify = ":app:minifyReleaseWithR8"
        try {
            build("assemble", listOf(":app:assembleDebug", ":app:assembleRelease", minify, "--rerun"))
                .requireSuccess(minify, ":app:packageDebug", ":app:packageRelease")
        } finally {
            for (path in listOf("apk", "mapping/release/mapping.txt")) {
                val source = outputs.resolve(path)
                if (source.exists()) source.copyRecursively(output.resolve("outputs/$path"))
            }
        }
        test(":app:testReleaseUnitTest")
    }

    private fun test(task: String, before: List<String> = emptyList()): BuildResult {
        val name = task.substringAfterLast(':')
        val buildDir = project.resolve(if (android) "app/build" else "build")
        val results = buildDir.resolve("test-results/$name")
        val html = buildDir.resolve("reports/tests/$name")
        check(results.deleteRecursively() && html.deleteRecursively())
        val snapshot = output.resolve(name)
        val xml = snapshot.resolve("xml")
        val result = try {
            build(name, before + listOf(task, "--rerun"))
        } finally {
            results.listFiles()?.filter { it.name.startsWith("TEST-") && it.extension == "xml" }
                ?.forEach { it.copyTo(xml.resolve(it.name)) }
            if (html.exists()) html.copyRecursively(snapshot.resolve("html"))
        }
        result.requireSuccess(task)
        val validator = ProcessBuilder("python3", property("publicationValidator"), xml.path)
            .redirectErrorStream(true).start()
        val message = validator.inputStream.bufferedReader().readText()
        assertEquals(message, 0, validator.waitFor())
        println(message)
        return result
    }

    private fun BuildResult.requireSuccess(vararg paths: String) {
        val outcomes = paths.associateWith { task(it)?.outcome }
        check(outcomes.values.all { it == TaskOutcome.SUCCESS }) {
            "$consumer $version expected SUCCESS for every task, got $outcomes"
        }
    }

    private fun build(
        label: String,
        tasks: List<String>,
        repo: File = repository,
        expectFailure: Boolean = false,
    ): BuildResult {
        val home = if (expectFailure) workspace.resolve("negative-gradle") else File(property("gradleUserHome"))
        val arguments = buildList {
            addAll(listOf("--max-workers=4", "--no-build-cache", "--no-configuration-cache"))
            add("-Dmaven.repo.local=${property("maven.repo.local")}")
            add("-Dorg.gradle.java.installations.fromEnv=JDK17_HOME,JAVA_HOME_17_X64,JAVA_HOME_21_X64")
            add("-Dorg.gradle.jvmargs=-Xmx2048m")
            add("-Pkotlin.compiler.execution.strategy=in-process")
            add("-PreleaseCheckRepository=$repo")
            if (android) add("-ProbolectricMavenLocal=${property("robolectricMavenLocal")}")
            addAll(tasks)
        }
        val log = output.resolve("$label.log")
        return log.bufferedWriter().use { writer ->
            writer.appendLine("Project $project, Gradle User Home $home, arguments $arguments")
            val runner = GradleRunner.create()
                .withGradleInstallation(File(property("gradleInstallation")))
                .withTestKitDir(home)
                .withEnvironment(System.getenv() + mapOf("JAVA_HOME" to property("java.home"), "GRADLE_USER_HOME" to home.path))
                .withProjectDir(project)
                .withArguments(arguments)
                .forwardStdOutput(writer)
                .forwardStdError(writer)
            val result = if (expectFailure) runner.buildAndFail() else runner.build()
            output.resolve("$label.tasks").writeText(result.tasks.joinToString("\n") { "${it.path}\t${it.outcome}" } + "\n")
            result
        }
    }
}
