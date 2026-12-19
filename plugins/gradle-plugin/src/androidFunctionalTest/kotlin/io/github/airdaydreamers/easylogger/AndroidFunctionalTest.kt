package io.github.airdaydreamers.easylogger

import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Properties

class AndroidFunctionalTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun simpleVariantsAndIncrementalChanges() {
        val project = AndroidProject()
        val initial = project.inspect(Output.LOG_D)
        project.runTests(Output.LOG_D)
        project.assembleAndCheckApks()

        val stdout = project.inspect(Output.PRINTLN)
        project.runTests(Output.PRINTLN)
        val restored = project.inspect(Output.LOG_D)
        project.runTests(Output.LOG_D)
        assertSameClasses("LOG_D after PRINTLN", initial, restored)

        val disabled = project.inspect(Output.SILENT)
        project.runTests(Output.SILENT)
        assertSameClasses("LOG_D after enabled=false", initial, project.inspect(Output.LOG_D))
        assertSameClasses("clean LOG_D", restored, project.inspect(Output.LOG_D, clean = true))
        assertSameClasses("clean PRINTLN", stdout, project.inspect(Output.PRINTLN, clean = true))
        assertSameClasses("clean disabled", disabled, project.inspect(Output.SILENT, clean = true))
    }

    @Test
    fun flavoredVariants() {
        val project = AndroidProject(flavors = true)
        project.inspect(Output.LOG_D)
        project.runTests(Output.LOG_D)
        project.assembleAndCheckApks()
    }

    private fun assertSameClasses(label: String, expected: Map<String, ByteArray>, actual: Map<String, ByteArray>) {
        assertEquals(label, expected.keys, actual.keys)
        expected.forEach { (component, bytes) -> assertArrayEquals("$label $component", bytes, actual.getValue(component)) }
        println("$label matched ${expected.size} class files byte for byte")
    }

    private inner class AndroidProject(private val flavors: Boolean = false) {
        private val checkout = temp.newFolder("consumer")
        private val mavenLocal = temp.newFolder("empty-maven-local")
        private val variants = if (flavors) {
            mapOf("freeDebug" to "freeRelease", "paidDebug" to "paidRelease")
        } else {
            mapOf("debug" to "release")
        }

        init {
            File(requireNotNull(javaClass.getResource("/android-project")).toURI()).copyRecursively(checkout)
        }

        private fun build(output: Output, vararg tasks: String): BuildResult {
            val arguments = buildList {
                addAll(listOf("--max-workers=4", "--no-build-cache", "--warning-mode=all"))
                add("-Dmaven.repo.local=$mavenLocal")
                add("-Dorg.gradle.java.installations.paths=${System.getProperty("jdk17")}")
                if (java.lang.Boolean.getBoolean("offline")) add("--offline")
                if (flavors) add("-Pflavors")
                if (output == Output.SILENT) add("-PdisableLogging")
                if (output == Output.PRINTLN) add("-Pmode=PRINTLN")
                addAll(tasks)
            }
            println("Android ${variants.keys} $output ${tasks.toList()}")
            val result = GradleRunner.create()
                .withProjectDir(checkout)
                .withEnvironment(System.getenv() + ("JAVA_HOME" to System.getProperty("java.home")))
                .withArguments(arguments)
                .forwardOutput()
                .build()
            assertTrue("Unexpected Maven Local contents", mavenLocal.listFiles()!!.isEmpty())
            return result
        }

        fun inspect(output: Output, clean: Boolean = false): Map<String, ByteArray> {
            val inspect = ":app:inspectCompilations"
            val result = if (clean) build(output, ":app:clean", inspect) else build(output, inspect)
            if (clean) assertEquals(TaskOutcome.SUCCESS, result.task(":app:clean")?.outcome)
            assertEquals(TaskOutcome.SUCCESS, result.task(inspect)?.outcome)
            val directories = Properties()
            checkout.resolve("app/build/compilations.properties").inputStream().use { directories.load(it) }
            val expected = buildMap {
                for ((debug, release) in variants) {
                    assertEquals(TaskOutcome.SUCCESS, result.task(":app:compile${debug.capitalized()}Kotlin")?.outcome)
                    put("$debug.debug.app", output)
                    put("$release.release.app", Output.SILENT)
                    put("${debug}UnitTest.debug.host", Output.SILENT)
                    put("${release}UnitTest.release.host", Output.SILENT)
                    put("${debug}AndroidTest.debug.device", Output.SILENT)
                }
            }
            assertEquals("Android components", expected.keys, directories.stringPropertyNames())
            return expected.mapValues { (component, mode) ->
                checkBytecode(component, File(directories.getProperty(component)), mode)
            }
        }

        fun runTests(output: Output) {
            val reports = variants.keys.associate {
                val name = "test${it.capitalized()}UnitTest"
                ":app:$name" to checkout.resolve("app/build/test-results/$name")
            }
            for (directory in reports.values) {
                check(directory.deleteRecursively()) { "Could not delete old test results: $directory" }
            }
            val tasks = reports.keys.flatMap { listOf(it, "--rerun") }
            val result = build(output, *tasks.toTypedArray())
            for (task in reports.keys) assertEquals(task, TaskOutcome.SUCCESS, result.task(task)?.outcome)

            val script = requireNotNull(System.getProperty("androidTestValidator")) { "Missing androidTestValidator" }
            val validator = ProcessBuilder(listOf("python3", script) + reports.values.map { it.path })
                .redirectErrorStream(true).start()
            val message = validator.inputStream.bufferedReader().use { it.readText().trimEnd() }
            assertEquals(message, 0, validator.waitFor())
            println(message)
        }

        fun assembleAndCheckApks() {
            val result = build(Output.LOG_D, ":app:assembleDebug", ":app:assembleRelease")
            for (release in variants.values) {
                val r8 = ":app:minify${release.capitalized()}WithR8"
                assertEquals(r8, TaskOutcome.SUCCESS, result.task(r8)?.outcome)
            }
            val apks = checkout.resolve("app/build/outputs/apk").walk()
                .filter { it.extension == "apk" && it.length() > 0 }.toList()
            assertEquals(apks.toString(), variants.size * 2, apks.size)
            apks.forEach { checkDexDefinitions(it) }
        }
    }

    private fun String.capitalized() = replaceFirstChar(Char::uppercaseChar)
}
