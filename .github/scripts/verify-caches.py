"""Run with Python 3.11+ and the same JDK as the corresponding sample."""
import argparse
import os
import re
import shlex
import shutil
import subprocess
import tempfile
import tomllib
from pathlib import Path

from verification.junit import JUnitReportError, validate_reports

ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT / "plugins/gradle-plugin/src"
MODULES = ("gradle-plugin", "kotlin-plugin", "easylogger-annotations")
NO_CACHE = ["--no-configuration-cache", "--no-build-cache"]
JVM = ["-PincludeAndroid=false", "help", ":sample:run"]
ANDROID = ["-PincludeAndroid=true", ":sample-android:assembleDebug", ":sample-android:assembleRelease",
           ":sample-android:testDebugUnitTest"]
PLUGINS = ["-p", "plugins", *(f":{module}:jar" for module in MODULES)]
PLUGIN_CLEAN = ["-p", "plugins", *(f":{module}:clean" for module in MODULES)]
PLUGIN_CLASSES = [f"plugins/{module}/build/classes/kotlin/main" for module in MODULES]


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def checkout(project, fixture=None):
    for pattern in ("gradle/libs.versions.toml", "gradle/robolectric.gradle.kts", "plugins/*.gradle.kts",
                    "plugins/gradle.properties", "plugins/*/build.gradle.kts", "plugins/*/src/main"):
        for path in ROOT.glob(pattern):
            dest = project / path.relative_to(ROOT)
            dest.parent.mkdir(parents=True, exist_ok=True)
            if path.is_dir():
                shutil.copytree(path, dest)
            else:
                shutil.copy(path, dest)
    if fixture == "android":
        shutil.copytree(FIXTURES / "androidFunctionalTest/resources/android-project", project, dirs_exist_ok=True)
        return
    for name in ("settings.gradle.kts", "build.gradle.kts", "gradle.properties"):
        shutil.copy(ROOT / name, project)
    if fixture == "jvm":
        shutil.copytree(FIXTURES / "test/resources/jvm-options", project / "sample")
        return
    for name in ("sample", "sample-android"):
        shutil.copytree(ROOT / name / "src", project / name / "src")
        shutil.copy(ROOT / name / "build.gradle.kts", project / name)


def gradle(project, label, args, expected):
    cmd = [str(ROOT / "gradlew"), "--console=plain", "--max-workers=4", f"-Dmaven.repo.local={work}/maven",
           "-Dorg.gradle.java.installations.fromEnv=JDK17_HOME,JAVA_HOME_17_X64,JAVA_HOME_21_X64", *args]
    print(label, shlex.join(cmd), flush=True)
    log = reports / f"{label}.log"
    with log.open("w") as stream:
        print(project, shlex.join(cmd), file=stream, flush=True)
        result = subprocess.run(cmd, cwd=project, stdout=stream, stderr=subprocess.STDOUT)
    output = log.read_text()
    tasks = {name: status or "EXECUTED" for name, status in
             re.findall(r"^> Task (:\S+)(?: ([A-Z-]+))?$", output, re.M)}
    with (reports / "tasks.tsv").open("a") as stream:
        for name, status in tasks.items():
            print(label, name, status, sep="\t", file=stream)
    require(result.returncode == 0, f"{log}\n{output[-4000:]}")
    for name, status in expected.items():
        require(tasks.get(name) == status, f"{log}: expected {name} {status}, got {tasks.get(name)}")
    return output


def snapshot(project, label, paths, output, test=None):
    dest = reports / label
    dest.mkdir()
    files = {}
    for path in paths:
        classes = sorted((project / path).rglob("*.class"))
        require(classes, f"{label}: missing bytecode in {path}")
        for item in classes:
            relative = item.relative_to(project)
            (dest / relative).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(item, dest / relative)
            files[relative] = item.read_bytes()
    if test:
        for path in sorted((project / test).glob("TEST-*.xml")):
            shutil.copy(path, dest)
        try:
            suites = validate_reports(dest)
        except JUnitReportError as error:
            raise SystemExit(str(error)) from error
        output = "\n".join(suite.findtext("system-out", "") for suite in suites.values())
    lines = [line for line in output.splitlines() if line.startswith(("⇢", "⇠", "Log.d/")) or " ShadowLog=" in line]
    events = re.sub(r"\[ran in \d+ ms\]", "[ran in N ms]", "\n".join(lines))
    (dest / "events.txt").write_text(events + "\n")
    return files, events


def compare(left, right, message):
    require(left[0] == right[0], f"{message}: different bytecode")
    require(left[1] == right[1], f"{message}: different events")
    with (reports / "results.txt").open("a") as stream:
        detail = f"{len(left[1].splitlines())} identical event lines" if left[1] else "JAR build only"
        if message == "android-configuration":
            detail = "test UP-TO-DATE on reuse, XML from first execution"
        elif message == "android-build":
            detail += ", fresh XML from each execution"
        print(message, len(left[0]), "identical classes,", detail, file=stream)


def cache_pair(kind, configuration):
    label = kind + ("-configuration" if configuration else "-build")
    project = work / label
    checkout(project)
    args = {"android": ANDROID, "jvm": JVM, "plugins": PLUGINS}[kind]
    test = None
    if kind == "plugins":
        clean = PLUGIN_CLEAN
        paths = PLUGIN_CLASSES
        compile_tasks = [f":{module}:compileKotlin" for module in MODULES]
    elif kind == "jvm":
        clean = ["-PincludeAndroid=false", ":sample:clean"]
        paths = ["sample/build/classes/kotlin/main"]
        compile_tasks = [":sample:compileKotlin"]
    else:
        clean = ["-PincludeAndroid=true", ":sample-android:clean"]
        variants = ("debug", "release", "debugUnitTest")
        paths = [f"sample-android/build/intermediates/built_in_kotlinc/{v}" for v in variants]
        compile_tasks = [f":sample-android:compile{v[0].upper() + v[1:]}Kotlin" for v in variants]
        test = "sample-android/build/test-results/testDebugUnitTest"
    if configuration:
        args = [*args, "--configuration-cache", "--configuration-cache-problems=fail", "--no-build-cache"]
    else:
        cache = work / (kind + "-cache")
        cache.mkdir()
        if kind != "plugins":
            paths.extend(PLUGIN_CLASSES)
            compile_tasks.extend(f":plugins:{module}:compileKotlin" for module in MODULES)
        args = [*args, "--build-cache", "--no-configuration-cache", "--init-script", str(work / "cache.gradle"),
                f"-Dverification.cache={cache}"]
        if test:
            args.append("--rerun")

    def build(first):
        run = label + ("-first" if first else "-second")
        status = "EXECUTED" if first else ("UP-TO-DATE" if configuration else "FROM-CACHE")
        expected = dict.fromkeys(compile_tasks, status)
        if test:
            expected[ANDROID[-1]] = "UP-TO-DATE" if configuration and not first else "EXECUTED"
        if kind == "jvm":
            expected[JVM[-1]] = "EXECUTED"
        output = gradle(project, run, args, expected)
        if configuration:
            state = "stored" if first else "reused"
            require(f"Configuration cache entry {state}." in output, f"{run}: entry not {state}")
        # An UP-TO-DATE test leaves the XML from the first execution in place.
        files, events = snapshot(project, run, paths, output, test)
        if kind == "android":
            greeting = "\n".join(["Log.d/Sample ⇢ greet(name=World)",
                                  "Log.d/Sample ⇠ greet [ran in N ms] = Hello, World!"])
            require(greeting in events, f"{run}: missing the Android greeting events\n{events}")
        elif kind == "jvm":
            require(events.splitlines() == ["⇢ greet(name=World)", "⇠ greet [ran in N ms] = Hello, World!",
                    "⇢ test(newNameExample=WOOOW)", "⇠ test [ran in N ms] = My name is WOOOW!"], f"{run}: {events}")
        return files, events

    before = build(True)
    if not configuration:
        require(any(cache.iterdir()), f"{label}: empty local build cache")
        for cleanup in ([clean] if kind == "plugins" else [clean, PLUGIN_CLEAN]):
            suffix = "-plugins-clean" if cleanup == PLUGIN_CLEAN else "-clean"
            gradle(project, label + suffix, [*cleanup, *NO_CACHE],
                   {task: "EXECUTED" for task in cleanup if task.endswith(":clean")})
        require(not any((project / path).exists() for path in before[0]), f"{label}: clean left classes")
    compare(before, build(False), label)


def options(kind):
    project = work / "options"
    checkout(project, kind)
    android = kind == "android"
    if android:
        task = ":app:testDebugUnitTest"
        compile_task = ":app:compileDebugKotlin"
        paths = ["app/build/intermediates/built_in_kotlinc/debug"]
        test = "app/build/test-results/testDebugUnitTest"
        scenarios = [("default", []), ("println", ["-Pmode=PRINTLN"]),
                     ("custom", ["-Pmode=PRINTLN", "-PcustomLog"])]
    else:
        task = ":sample:run"
        compile_task = ":sample:compileKotlin"
        paths = ["sample/build/classes/kotlin/main"]
        test = None
        scenarios = [("default", []), ("custom", ["-PeasyLoggerScenario=custom"])]

    def run(label, flags):
        args = [*NO_CACHE, "-Pkotlin.incremental=true", *flags, task]
        output = gradle(project, label, args, {compile_task: "EXECUTED", task: "EXECUTED"})
        files, events = snapshot(project, label, paths, output, test)
        if android:
            mode = "PRINTLN" if "-Pmode=PRINTLN" in flags else "LOG_D"
            name = "custom" if "-PcustomLog" in flags else "greet"
            require(f"Verified {mode} on API 36 JVM 21" in output and f"⇢ {name}(" in events, label)
        else:
            name = "custom" if flags else "builtin"
            expected = [line for fn in (name, "both") for line in (f"⇢ {fn}()", f"⇠ {fn} [ran in N ms] = {fn}")]
            require(events.splitlines() == expected, f"{label}: {events}")
        return files, events

    previous = None
    for name, flags in scenarios:
        current = run(name + "-incremental", flags)
        if previous:
            require(previous[0] != current[0] and previous[1] != current[1], f"{name}: option had no effect")
            clean = ":app:clean" if android else ":sample:clean"
            gradle(project, name + "-clean", [*NO_CACHE, clean], {clean: "EXECUTED"})
            compare(current, run(name + "-fresh", flags), name)
        previous = current


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("target", choices=["jvm", "android"])
target = parser.parse_args().target
versions = tomllib.loads((ROOT / "gradle/libs.versions.toml").read_text())["versions"]
require(versions["kotlin"].startswith("2."), "K2 required")
jdk = "17" if target == "jvm" else "21"
require(os.getenv("JAVA_HOME"), f"Set JAVA_HOME to JDK {jdk}")
java = Path(os.environ["JAVA_HOME"]) / "bin/java"
runtime = subprocess.check_output([java, "-version"], stderr=subprocess.STDOUT, text=True)
require(f'version "{jdk}.' in runtime, f"Set JAVA_HOME to JDK {jdk}")
os.environ.pop("ANDROID_SDK_ROOT", None)
if target == "jvm":
    os.environ.pop("ANDROID_HOME", None)
else:
    local = ROOT / "local.properties"
    if not os.getenv("ANDROID_HOME") and local.exists():
        sdk = re.search(r"^sdk.dir=(.+)$", local.read_text(), re.M)
        if sdk:
            os.environ["ANDROID_HOME"] = str((ROOT / sdk[1]).resolve())
    require(os.getenv("ANDROID_HOME"), "Set ANDROID_HOME or sdk.dir for Android SDK 36")

base = ROOT / "build/reports/refactoring/15" / target
base.mkdir(parents=True, exist_ok=True)
reports = Path(tempfile.mkdtemp(dir=base, prefix="run-"))
print("Reports:", reports, flush=True)
(reports / "results.txt").write_text(f"{versions}\n{runtime}")
with tempfile.TemporaryDirectory(prefix="easylogger-cache-") as directory:
    work = Path(directory).resolve()
    require(not work.is_relative_to(ROOT), "Choose TMPDIR outside the checkout")
    (work / "maven").mkdir()
    os.environ.setdefault("ORG_GRADLE_PROJECT_robolectricMavenLocal", str(work / "robolectric"))
    (work / "cache.gradle").write_text("""
settingsEvaluated { settings ->
    settings.buildCache.local.directory = new File(System.getProperty("verification.cache"))
}
""")
    for kind in (["plugins", "jvm"] if target == "jvm" else ["android"]):
        cache_pair(kind, configuration=True)
        cache_pair(kind, configuration=False)
    options(target)
    require(not any((work / "maven").iterdir()), "Unexpected Maven Local contents")
print((reports / "results.txt").read_text())
