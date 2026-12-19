import com.android.build.api.variant.HostTestBuilder
import io.github.airdaydreamers.easylogger.LogType
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.util.Properties
import java.util.jar.JarFile

plugins {
    id("io.github.airdaydreamers.easylogger.plugin")
    id("com.android.application")
}

android {
    namespace = "fixture.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        minSdk = 24
        targetSdk = 36
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    if (providers.gradleProperty("flavors").isPresent) {
        flavorDimensions += "edition"
        productFlavors {
            create("free") { dimension = "edition" }
            create("paid") { dimension = "edition" }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "fixture.pro")
        }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

kotlin.compilerOptions.freeCompilerArgs.add("-Xverify-ir=error")

val loggingEnabled = !providers.gradleProperty("disableLogging").isPresent
val mode = providers.gradleProperty("mode").getOrElse("LOG_D")
val useCustomLog = providers.gradleProperty("customLog").isPresent
easyLogger {
    enabled = loggingEnabled
    logType = LogType.valueOf(mode)
    if (useCustomLog) annotations = listOf("fixture.CustomLog")
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

val appCompileOnly = configurations.getByName("compileOnly")
configurations.getByName("testCompileOnly").extendsFrom(appCompileOnly)
configurations.getByName("androidTestCompileOnly").extendsFrom(appCompileOnly)

apply(from = rootProject.file("gradle/robolectric.gradle.kts"))

tasks.withType<Test>().configureEach {
    systemProperty("expectedOutput", if (loggingEnabled) mode else "SILENT")
    systemProperty("customLog", useCustomLog)
    testLogging.showStandardStreams = true
}

data class Component(val type: String, val kind: String)
val componentsByName = mutableMapOf<String, Component>()
val appClasspaths = mutableListOf<Pair<Configuration, Configuration>>()
val annotationModule = "io.github.airdaydreamers.easylogger.plugin:easylogger-annotations"
val expectedAnnotation = "$annotationModule:${libs.versions.easylogger.get()}"
val declared = appCompileOnly.dependencies.filter { it.name == "easylogger-annotations" }
check(declared.map { "${it.group}:${it.name}:${it.version}" } == listOf(expectedAnnotation)) {
    "Expected one compileOnly $expectedAnnotation, got $declared"
}

// AGP enables host tests for the tested build type by default. Also compile release unit tests.
androidComponents.beforeVariants {
    it.hostTests.getValue(HostTestBuilder.UNIT_TEST_TYPE).enable = true
}
androidComponents.onVariants { variant ->
    val type = requireNotNull(variant.buildType)
    appClasspaths.add(variant.compileConfiguration to variant.runtimeConfiguration)
    componentsByName[variant.name] = Component(type, "app")
    variant.hostTests.values.forEach { componentsByName[it.name] = Component(type, "host") }
    variant.deviceTests.values.forEach { componentsByName[it.name] = Component(type, "device") }
}

val compilations = kotlin.target.compilations
val expectedKotlin = libs.versions.kotlin.get()
val expectedJar = "kotlin-plugin-${libs.versions.easylogger.get()}.jar"
val report = layout.buildDirectory.file("compilations.properties")

tasks.register("inspectCompilations") {
    dependsOn(compilations.map { it.compileTaskProvider })
    val pluginConfigurations = compilations.associate {
        it.name to configurations.getByName("kotlinCompilerPluginClasspath${it.name.replaceFirstChar(Char::uppercaseChar)}")
    }
    doLast {
        check(JavaVersion.current() == JavaVersion.VERSION_21)
        logger.lifecycle("Components $componentsByName, compilations ${compilations.names}")
        check(componentsByName.keys == compilations.names)
        for ((compile, runtime) in appClasspaths) {
            for (configuration in listOf(compile, runtime)) {
                val modules = configuration.incoming.resolutionResult.allComponents.mapNotNull { it.moduleVersion }
                logger.lifecycle("${configuration.name} $modules")
                val annotations = modules.filter { it.name == "easylogger-annotations" }.map { it.toString() }
                val expected = if (configuration == compile) listOf(expectedAnnotation) else emptyList()
                check(annotations == expected) { "${configuration.name} expected $expected, found $annotations" }
            }
        }
        val outputs = Properties()
        for (compilation in compilations) {
            val name = compilation.name
            val component = componentsByName.getValue(name)
            val compile = compilation.compileTaskProvider.get() as KotlinCompile
            val attached = component == Component("debug", "app")
            val compiler = compile.inputs.files.single { it.name.startsWith("kotlin-compiler-embeddable-") }
            val version = JarFile(compiler).use { it.manifest.mainAttributes.getValue("Implementation-Version") }
            check(version == expectedKotlin) { "${compile.path} uses Kotlin $version, expected $expectedKotlin" }

            val configuration = pluginConfigurations.getValue(name)
            val artifacts = configuration.incoming.artifacts.artifacts
            val options = compile.pluginOptions.get().flatMap {
                it.allOptions()["io.github.airdaydreamers.easylogger.plugin"].orEmpty()
            }.map { "${it.key}=${it.value}" }
            val ids = artifacts.map { "${it.id.componentIdentifier} (${it.file.name})" }
            logger.lifecycle("${compile.path} $component Kotlin $version ${configuration.name} $ids EasyLogger $options")
            check(artifacts.map { it.file }.toSet() == compile.pluginClasspath.files) {
                "${compile.path}: ${configuration.name} $ids differs from task classpath ${compile.pluginClasspath.files}"
            }
            if (attached) {
                val plugins = artifacts.filter { artifact ->
                    JarFile(artifact.file).use {
                        it.getEntry("META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar") != null
                    }
                }
                check(plugins.size == 1) { "${compile.path} expected one compiler plugin, found $ids" }
                val plugin = plugins.single()
                val id = plugin.id.componentIdentifier as? ProjectComponentIdentifier
                check(id?.buildTreePath == ":plugins:kotlin-plugin" && plugin.file.name == expectedJar) {
                    "${compile.path} expected included $expectedJar, found $ids"
                }
            } else {
                check(artifacts.isEmpty()) { "${compile.path} unexpected compiler plugins: $ids" }
            }
            val expected = if (attached) {
                val annotation = if (useCustomLog) "fixture.CustomLog" else "io.github.airdaydreamers.easylogger.annotation.EasyLog"
                listOf("enabled=$loggingEnabled", "logType=$mode", "logAnnotation=$annotation")
            } else emptyList()
            check(options.sorted() == expected.sorted()) { "${compile.path} expected $expected, found $options" }
            outputs["$name.${component.type}.${component.kind}"] = compile.destinationDirectory.get().asFile.path
        }
        report.get().asFile.outputStream().use { outputs.store(it, null) }
    }
}
