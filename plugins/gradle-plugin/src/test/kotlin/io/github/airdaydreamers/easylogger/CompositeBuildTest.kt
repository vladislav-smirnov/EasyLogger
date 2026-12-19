package io.github.airdaydreamers.easylogger

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.gradle.tooling.GradleConnector
import org.gradle.tooling.model.kotlin.dsl.EditorReportSeverity
import org.gradle.tooling.model.kotlin.dsl.KotlinDslScriptsModel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Files
import java.util.Properties
import java.util.jar.JarFile
import java.util.spi.ToolProvider

class CompositeBuildTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun firstImportAndRunFromSources() {
        val checkout = temp.newFolder("easylogger")
        File(requireNotNull(javaClass.getResource("/checkout")).toURI()).copyRecursively(checkout)
        val gradleHome = temp.newFolder("gradle-home")
        val mavenLocal = temp.newFolder("maven-local")
        val arguments = listOf("-Dmaven.repo.local=$mavenLocal", "--max-workers=4", "--warning-mode", "all", "--no-build-cache")
        val environment = System.getenv() - setOf("GRADLE_RO_DEP_CACHE", "ANDROID_HOME", "ANDROID_SDK_ROOT") +
            ("GRADLE_USER_HOME" to gradleHome.path)

        fun runner(vararg tasks: String) = GradleRunner.create()
            .withProjectDir(checkout)
            .withTestKitDir(gradleHome)
            .withEnvironment(environment)
            .withArguments(arguments + tasks)
            .forwardOutput()

        fun build(vararg tasks: String) = runner(*tasks).build()

        val help = build("help")
        assertEquals(TaskOutcome.SUCCESS, help.task(":plugins:gradle-plugin:jar")?.outcome)

        val missingSdk = runner("-PincludeAndroid=true", "help").buildAndFail().output
        assertTrue(missingSdk, "sdk.dir" in missingSdk && "ANDROID_HOME" in missingSdk)

        GradleConnector.newConnector()
            .forProjectDirectory(checkout)
            .useInstallation(File(System.getProperty("gradleInstallation")))
            .useGradleUserHomeDir(gradleHome)
            .connect().use { connection ->
                val scripts = connection.model(KotlinDslScriptsModel::class.java)
                    .setEnvironmentVariables(environment)
                    .withArguments(arguments)
                    .get()
                for ((file, model) in scripts.scriptModels) {
                    assertTrue("$file: ${model.exceptions}", model.exceptions.isEmpty())
                    val errors = model.editorReports.filter { it.severity == EditorReportSeverity.ERROR }
                    assertTrue("$file: $errors", errors.isEmpty())
                }
                val sample = scripts.scriptModels.getValue(checkout.resolve("sample/build.gradle.kts"))
                // Gradle may expose a cached copy of the included build's JAR to the editor.
                val localJar = checkout.resolve("plugins/gradle-plugin/build/libs").listFiles()!!
                    .single { it.extension == "jar" }
                val scriptJar = sample.classPath.single { it.name == localJar.name }
                assertEquals(-1L, Files.mismatch(localJar.toPath(), scriptJar.toPath()))
                JarFile(scriptJar).use { jar ->
                    val pluginId = "io.github.airdaydreamers.easylogger.plugin"
                    val descriptor = jar.getJarEntry("META-INF/gradle-plugins/$pluginId.properties")
                    val properties = Properties().apply { jar.getInputStream(descriptor).use { load(it) } }
                    assertEquals(
                        "io.github.airdaydreamers.easylogger.EasyLoggerGradlePlugin",
                        properties.getProperty("implementation-class")
                    )
                    assertTrue(jar.getEntry("META-INF/services/org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin") == null)
                    for (type in listOf("EasyLoggerGradleExtension", "LogType")) {
                        assertTrue(type, jar.getEntry("io/github/airdaydreamers/easylogger/$type.class") != null)
                    }
                }
            }

        val classpath = "kotlinCompilerPluginClasspathMain"
        val configurations = build(":sample:resolvableConfigurations").output
        assertTrue(configurations.contains("Configuration $classpath"))
        val insight = build(
            ":sample:dependencyInsight", "--configuration", classpath, "--dependency", "kotlin-plugin"
        ).output
        assertTrue(insight, insight.lineSequence().any {
            it.startsWith("io.github.airdaydreamers.easylogger.plugin:kotlin-plugin:") &&
                it.endsWith(" -> project :plugins:kotlin-plugin")
        })

        val cachedRun = arrayOf("--configuration-cache", "--configuration-cache-problems=fail", ":sample:run")
        val first = build(*cachedRun).output
        assertGreeting(first)
        val reused = build(*cachedRun).output
        assertTrue(reused, "Configuration cache entry reused." in reused)
        assertGreeting(reused)
        assertEquals("Sample events after configuration cache reuse", events(first), events(reused))
        check(checkout.resolve("sample").renameTo(checkout.resolve("demo")))
        val settings = checkout.resolve("settings.gradle.kts")
        settings.writeText(settings.readText().replace("\"sample\"", "\"demo\""))
        val annotationsModule = "io.github.airdaydreamers.easylogger.plugin:easylogger-annotations"
        val annotationInsight = build(
            ":demo:dependencyInsight", "--configuration", "compileClasspath", "--dependency", "easylogger-annotations"
        ).output
        assertTrue(annotationInsight, annotationInsight.lineSequence().any {
            it.startsWith("$annotationsModule:") && it.endsWith(" -> project :plugins:easylogger-annotations")
        })
        val runtime = build(":demo:dependencies", "--configuration", "runtimeClasspath").output
        assertTrue(runtime, "kotlin-stdlib" in runtime && "easylogger-annotations" !in runtime)
        assertGreeting(build(":demo:clean", ":demo:run").output)
        verifyIncrementalBuilds(checkout.resolve("demo")) { tasks -> runner(*tasks) }
        // The composite can build the Gradle plugin during configuration. On reuse that
        // work is absent from TestKit's task graph. Request the generator directly.
        verifyVersionChange(checkout, runner(
            "-p", "plugins", "--configuration-cache", "--configuration-cache-problems=fail",
            ":gradle-plugin:generatePluginVersionKt"
        ))
        assertGreeting(build(":demo:run").output)
        assertTrue(mavenLocal.listFiles()!!.isEmpty())
    }

    private fun verifyIncrementalBuilds(demo: File, runner: (Array<out String>) -> GradleRunner) {
        val script = demo.resolve("build.gradle.kts")
        val originalScript = script.readText()
        script.appendText("\n" + """
            extensions.configure<io.github.airdaydreamers.easylogger.EasyLoggerGradleExtension>("easyLogger") {
                enabled = !providers.gradleProperty("disableLogging").isPresent
                logType = io.github.airdaydreamers.easylogger.LogType.valueOf(
                    providers.gradleProperty("output").getOrElse("PRINTLN")
                )
            }
        """.trimIndent() + "\n")

        val source = demo.resolve("src/main/kotlin/Main.kt")
        val originalSource = source.readText()
        val bytecode = demo.resolve("build/classes/kotlin/main/com/example/sample/MainKt.class")
        val javap = ToolProvider.findFirst("javap").orElseThrow()
        fun writeSource(annotated: Boolean, value: Int) {
            source.writeText("""
                package com.example.sample
                import io.github.airdaydreamers.easylogger.annotation.EasyLog

                ${if (annotated) "@EasyLog" else ""}
                fun probe(): Int = $value
                fun main() { check(probe() == $value) }
            """.trimIndent())
        }

        fun compare(value: Int, annotated: Boolean = true, enabled: Boolean = true) {
            val instrumented = annotated && enabled
            val expected = if (instrumented) {
                listOf("⇢ probe()", "⇠ probe [ran in N ms] = $value")
            } else emptyList()
            fun compileAndRun(vararg extra: String): ByteArray {
                val flags = if (enabled) emptyArray() else arrayOf("-PdisableLogging")
                val built = runner(arrayOf(*extra, ":demo:run", *flags, "-Pkotlin.incremental=true")).build()
                assertEquals(built.output, TaskOutcome.SUCCESS, built.task(":demo:compileKotlin")?.outcome)
                val events = built.output.replace(Regex("""\d+ ms"""), "N ms").lines().filter { "⇢" in it || "⇠" in it }
                assertEquals(built.output, expected, events)
                return bytecode.readBytes()
            }
            val incremental = compileAndRun()
            val text = StringWriter()
            val writer = PrintWriter(text)
            assertEquals(0, javap.run(writer, writer, "-c", bytecode.path))
            val instructions = text.toString()
            assertEquals(instructions, instrumented, "java/lang/System.nanoTime:()J" in instructions)
            assertEquals(instructions, false, "android/util/Log" in instructions)
            assertEquals(instructions, instrumented, "java/io/PrintStream.println:" in instructions)

            val clean = compileAndRun(":demo:clean")
            assertArrayEquals("probe($value), enabled=$enabled, annotated=$annotated", clean, incremental)
        }

        writeSource(annotated = false, value = 1)
        runner(arrayOf(":demo:run")).build()
        writeSource(annotated = true, value = 1)
        compare(1)
        writeSource(annotated = true, value = 2)
        compare(2)
        val invalid = runner(arrayOf(":demo:compileKotlin", "-Poutput=LOG_D")).buildAndFail().output
        assertTrue(invalid, "EasyLogger: LOG_D requires Android. Use PRINTLN" in invalid)
        compare(2, enabled = false)
        compare(2)
        writeSource(annotated = false, value = 2)
        compare(2, annotated = false)
        script.writeText(originalScript)
        source.writeText(originalSource)
    }

    @Test
    fun annotationOptionsWithoutAgp() {
        val checkout = temp.newFolder("options")
        val mavenLocal = temp.newFolder("maven-local")
        File(requireNotNull(javaClass.getResource("/checkout")).toURI()).copyRecursively(checkout)
        File(requireNotNull(javaClass.getResource("/jvm-options")).toURI())
            .copyRecursively(checkout.resolve("sample"), overwrite = true)

        fun runner(scenario: String?, task: String) = GradleRunner.create()
            .withProjectDir(checkout)
            .withEnvironment(System.getenv() - setOf("ANDROID_HOME", "ANDROID_SDK_ROOT"))
            .withArguments(buildList {
                addAll(listOf("-Dmaven.repo.local=$mavenLocal", "--max-workers=4", "--warning-mode=all", "--no-build-cache"))
                if (scenario != null) add("-PeasyLoggerScenario=$scenario")
                add(":sample:$task")
            })
            .forwardOutput()

        fun verify(
            scenario: String?, annotations: List<String>, functions: List<String>,
            enabled: Boolean = true, mode: String = "PRINTLN"
        ) {
            val output = runner(scenario, "run").build().output
            val options = listOf("enabled=$enabled", "logType=$mode") + annotations.map { "logAnnotation=$it" }
            val prefix = "Compiler option: "
            assertEquals(output, options, output.lines().filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) })
            assertTrue(output, "builtin,custom,both" in output.lines())
            val events = output.lines().filter { it.startsWith("⇢") || it.startsWith("⇠") }
            assertEquals(output, functions.flatMap { listOf("⇢ $it()", "⇠ $it [ran in N ms] = $it") },
                events.map { it.replace(Regex("""\d+ ms"""), "N ms") })
        }

        val builtin = "io.github.airdaydreamers.easylogger.annotation.EasyLog"
        val custom = "com.example.sample.CustomLog"
        verify(null, listOf(builtin), listOf("builtin", "both"))
        verify("custom", listOf(custom), listOf("custom", "both"))
        verify("multiple", listOf(builtin, custom), listOf("builtin", "custom", "both"))
        verify("disabled", listOf(builtin), emptyList(), enabled = false)
        verify("disabledEmpty", emptyList(), emptyList(), enabled = false, mode = "LOG_D")

        for ((scenario, error) in mapOf(
            "empty" to "at least one logAnnotation is required",
            "invalid" to "invalid logAnnotation value 'com..example.CustomLog'",
            "android" to "LOG_D requires Android. Use PRINTLN"
        )) {
            val failure = runner(scenario, "compileKotlin").buildAndFail()
            val errors = failure.output.lineSequence().filter { it.contains("EasyLogger:", ignoreCase = true) }.toList()
            assertEquals(failure.output, 1, errors.size)
            assertTrue(failure.output, errors.single().contains(error))
        }
        assertTrue(mavenLocal.listFiles()!!.isEmpty())
    }

    private fun verifyVersionChange(checkout: File, runner: GradleRunner) {
        val task = ":gradle-plugin:generatePluginVersionKt"
        val source = checkout.resolve("plugins/gradle-plugin/build/generated/sources/pluginVersion/main/kotlin/PluginVersion.kt")
        val catalog = checkout.resolve("gradle/libs.versions.toml")
        val version = Regex("""(?m)^easylogger = "([^"]+)"$""")
        val originalVersion = requireNotNull(version.find(catalog.readText())).groupValues[1]
        assertEquals(TaskOutcome.UP_TO_DATE, runner.build().task(task)?.outcome)
        assertTrue(source.readText().contains("VERSION = \"$originalVersion\""))

        val changedVersion = "$originalVersion-test"
        catalog.writeText(catalog.readText().replace(version, "easylogger = \"$changedVersion\""))
        val changed = runner.build()
        assertEquals(changed.output, TaskOutcome.SUCCESS, changed.task(task)?.outcome)
        assertTrue(changed.output, "Configuration cache entry stored." in changed.output)
        assertTrue(source.readText().contains("VERSION = \"$changedVersion\""))
        val reused = runner.build()
        assertEquals(reused.output, TaskOutcome.UP_TO_DATE, reused.task(task)?.outcome)
        assertTrue(reused.output, "Configuration cache entry reused." in reused.output)
        assertTrue(source.readText().contains("VERSION = \"$changedVersion\""))
    }

    private fun events(output: String) = output.lineSequence()
        .filter { it.startsWith("⇢ ") || it.startsWith("⇠ ") }
        .map { it.replace(Regex("""\[ran in \d+ ms]"""), "[ran in N ms]") }
        .toList()

    private fun assertGreeting(output: String) {
        val events = output.lines().filter { it.startsWith("⇢ greet") || it.startsWith("⇠ greet") }
        assertEquals(events.toString(), 2, events.size)
        assertEquals("⇢ greet(name=World)", events.first())
        assertTrue(events.last(), events.last().matches(Regex("""⇠ greet \[ran in \d+ ms] = Hello, World!""")))
    }
}
