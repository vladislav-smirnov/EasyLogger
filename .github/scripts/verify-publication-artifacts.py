import json
import re
import subprocess
import sys
import tomllib
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def check_pom(path, artifact, packaging, dependencies):
    pom = ElementTree.parse(path)
    namespace = {"": "http://maven.apache.org/POM/4.0.0"}
    fields = ("groupId", "artifactId", "version")
    coordinates = tuple(pom.findtext(field, namespaces=namespace) for field in fields)
    require(coordinates == (group, artifact, version), f"{path}: unexpected coordinates {coordinates}")
    require(pom.findtext("packaging", "jar", namespace) == packaging, f"{path}: expected packaging {packaging}")
    actual = [
        tuple(dep.findtext(field, namespaces=namespace) for field in fields)
        for dep in pom.findall("dependencies/dependency", namespace)
    ]
    require(actual == dependencies, f"{path}: unexpected dependencies {actual}")
    print(f"{':'.join(coordinates)} ({packaging}), POM dependencies: {actual}")


def artifact_path(artifact, extension):
    return repository / group.replace(".", "/") / artifact / version / f"{artifact}-{version}.{extension}"


repository, reports = map(Path, sys.argv[1:3])
javap = sys.argv[3]
versions = tomllib.loads(Path("gradle/libs.versions.toml").read_text())["versions"]
group = "io.github.airdaydreamers.easylogger.plugin"
version = versions["easylogger"]
stdlib = ("org.jetbrains.kotlin", "kotlin-stdlib", versions["kotlin"])
gradle_class = "io.github.airdaydreamers.easylogger.EasyLoggerGradlePlugin"
annotation = "io.github.airdaydreamers.easylogger.annotation.EasyLog"
annotation_class = annotation.replace(".", "/") + ".class"
marker = group + ".gradle.plugin"

check_pom(artifact_path(marker, "pom"), marker, "pom", [(group, "gradle-plugin", version)])
for artifact in ("gradle-plugin", "kotlin-plugin", "easylogger-annotations"):
    check_pom(artifact_path(artifact, "pom"), artifact, "jar", [stdlib])
    with ZipFile(artifact_path(artifact, "jar")) as jar:
        classes = [entry for entry in jar.namelist() if entry.endswith(".class")]
        require(classes, f"{jar.filename}: no class files")
        for entry in classes:
            major = int.from_bytes(jar.read(entry)[6:8], "big")
            require(major == 61, f"{artifact}/{entry}: expected JVM 17 (major 61), got {major}")
        print(f"{artifact}: {len(classes)} classes target JVM 17 (major 61)")

with ZipFile(artifact_path("gradle-plugin", "jar")) as jar:
    require(gradle_class.replace(".", "/") + ".class" in jar.namelist(), "Missing Gradle plugin class")
    descriptor = jar.read(f"META-INF/gradle-plugins/{group}.properties").decode().splitlines()
    require(f"implementation-class={gradle_class}" in descriptor, "Unexpected Gradle plugin descriptor")
    print(f"Gradle plugin descriptor points to {gradle_class}")

constants = subprocess.check_output(
    [javap, "-constants", "-classpath", str(artifact_path("gradle-plugin", "jar")), f"{group}.internal.PluginVersion"],
    text=True,
)
(reports / "plugin-version-javap.txt").write_text(constants)
require(f'VERSION = "{version}";' in constants, f"Unexpected PluginVersion in implementation JAR: {constants}")
print(f"Gradle implementation JAR contains PluginVersion.VERSION = {version}")

with ZipFile(artifact_path("kotlin-plugin", "jar")) as jar:
    for service in ("CompilerPluginRegistrar", "CommandLineProcessor"):
        provider = f"{group}.EasyLogger{service}"
        entry = f"META-INF/services/org.jetbrains.kotlin.compiler.plugin.{service}"
        descriptor = jar.read(entry).decode().splitlines()
        require(descriptor == [provider], f"Unexpected {service} provider: {descriptor}")
        require(provider.replace(".", "/") + ".class" in jar.namelist(), f"Missing {provider} class")
        print(f"Kotlin compiler plugin service {service} points to {provider}")

artifact = "easylogger-annotations"
annotation_jar = artifact_path(artifact, "jar")
with ZipFile(annotation_jar) as jar:
    classes = [entry for entry in jar.namelist() if entry.endswith(".class")]
    require(classes == [annotation_class], f"Unexpected annotation JAR classes: {classes}")
    kotlin_modules = [entry for entry in jar.namelist()
                      if entry.startswith("META-INF/") and entry.endswith(".kotlin_module")]
    require(len(kotlin_modules) == 1, f"Expected one Kotlin module metadata entry, got {kotlin_modules}")
    print(f"Annotation JAR contains {annotation_class} and {kotlin_modules[0]}")

module = json.loads(artifact_path(artifact, "module").read_text())
component = module["component"]
require((component["group"], component["module"], component["version"]) == (group, artifact, version),
        f"Unexpected annotation module coordinates: {component}")
variants = {variant["name"]: variant for variant in module["variants"]}
for name in ("apiElements", "runtimeElements"):
    variant = variants[name]
    require(variant["attributes"]["org.gradle.jvm.version"] == 17, f"{name}: expected JVM 17")
    require([file["url"] for file in variant["files"]] == [annotation_jar.name], f"{name}: unexpected artifact")
    dependencies = [(dep["group"], dep["module"], dep["version"]["requires"])
                    for dep in variant.get("dependencies", [])]
    require(dependencies == [stdlib], f"{name}: unexpected dependencies {dependencies}")
    print(f"Annotation Gradle metadata {name}: JVM 17, dependencies {dependencies}")

bytecode = subprocess.check_output([javap, "-v", "-classpath", str(annotation_jar), annotation], text=True)
(reports / "easylog-javap.txt").write_text(bytecode)
require("major version: 61" in bytecode, "Expected JVM 17 bytecode")
require("ACC_PUBLIC, ACC_INTERFACE, ACC_ABSTRACT, ACC_ANNOTATION" in bytecode, "Expected a public JVM annotation")
metadata = bytecode.partition("\nRuntimeVisibleAnnotations:\n")[2]
for pattern in (
    r"kotlin\.annotation\.Target\(\s+allowedTargets=\[Lkotlin/annotation/AnnotationTarget;\.FUNCTION\]\s+\)",
    r"kotlin\.annotation\.Retention\(\s+value=Lkotlin/annotation/AnnotationRetention;\.BINARY\s+\)",
    r"java\.lang\.annotation\.Target\(\s+value=\[Ljava/lang/annotation/ElementType;\.METHOD\]\s+\)",
    r"java\.lang\.annotation\.Retention\(\s+value=Ljava/lang/annotation/RetentionPolicy;\.CLASS\s+\)",
    r"kotlin\.Metadata\(",
):
    require(re.search(pattern, metadata), f"Missing annotation metadata: {pattern}")
print(f"{annotation}: public annotation, JVM 17 (major 61), Kotlin FUNCTION/BINARY, JVM METHOD/CLASS")
