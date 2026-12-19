"""Check the complete publication run, including independent TestKit scenarios."""
import argparse
from datetime import datetime
from pathlib import Path

from .junit import JUnitReportError, validate_reports


def timestamp(path, suite):
    try:
        value = datetime.fromisoformat(suite.get("timestamp", ""))
        if value.tzinfo is None:
            raise ValueError
        return value
    except ValueError as error:
        raise JUnitReportError(f"{path}: invalid Gradle suite timestamp") from error


def check_stage(directory: Path, platform: str, stage: str):
    outer = directory / "publicationTest/xml"
    reports = validate_reports(outer)
    cases = [case.get("name", "") for suite in reports.values() for case in suite.findall("testcase")]
    consumers = ["builtin", "custom"] if platform == "jvm" else ["android"]
    if stage == "candidate":
        consumers.append("missing-annotations")
    if stage == "matrix" and platform == "jvm":
        consumers.append("ir")
    for consumer in consumers:
        if not any(case.endswith(f"[{consumer}]") for case in cases):
            raise JUnitReportError(f"{outer}: missing TestKit result for {consumer}")
        if not any((directory / consumer).glob("*.tasks")):
            raise JUnitReportError(f"{directory / consumer}: no TestKit task outcomes")

    # All builds run on the same host. Copying an old XML can change its mtime,
    # but the nested suite cannot have started before this TestKit invocation.
    started = min(timestamp(path, suite) for path, suite in reports.items())

    def nested_suites(xml):
        nested = validate_reports(xml)
        for path, suite in nested.items():
            if timestamp(path, suite) < started:
                raise JUnitReportError(f"{path}: stale report predates {outer}")
        return {suite.get("name") for suite in nested.values()}

    if platform == "android":
        # A filtered-out fixture produces no <skipped> element. Both debug suites are required.
        for task, expected in (
            ("testDebugUnitTest", {"fixture.GreetingTest", "fixture.BytecodeTest"}),
            ("testReleaseUnitTest", {"fixture.ApkTest"}),
        ):
            xml = directory / "android" / task / "xml"
            missing = expected - nested_suites(xml)
            if missing:
                raise JUnitReportError(f"{xml}: missing suites {sorted(missing)}")
    elif stage == "matrix":
        nested_suites(directory / "ir/test/xml")


def check_run(root: Path, mode: str, version: str):
    if mode == "k2":
        for row in ("baseline", "fixed", "rebuilt"):
            for platform in ("jvm", "android"):
                check_stage(root / row / version / platform, platform, "matrix")
    else:
        check_stage(root / version, mode, "candidate")
        check_stage(root / f"{version}-test", mode, "changed")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("mode", choices=("jvm", "android", "k2"))
    parser.add_argument("version")
    args = parser.parse_args()
    try:
        check_run(args.root, args.mode, args.version)
        print(f"{args.root}: verified all {args.mode} publication scenarios")
    except JUnitReportError as error:
        raise SystemExit(str(error)) from error
