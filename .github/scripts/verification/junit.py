"""Validate the XML reports from a single Gradle test task."""
import re
from pathlib import Path
from xml.etree import ElementTree


class JUnitReportError(ValueError):
    """A missing or invalid Gradle JUnit report."""


def _read_report(path: Path) -> ElementTree.Element:
    try:
        suite = ElementTree.parse(path).getroot()
    except (ElementTree.ParseError, OSError, LookupError, ValueError) as error:
        raise JUnitReportError(f"{path}: cannot read JUnit XML ({error})") from error
    if suite.tag != "testsuite":
        raise JUnitReportError(f"{path}: expected <testsuite>, found <{suite.tag}>")

    counts = {}
    for counter in ("tests", "failures", "errors", "skipped"):
        value = suite.get(counter, "")
        try:
            if re.fullmatch(r"[0-9]+", value) is None:
                raise ValueError
            counts[counter] = int(value)
        except ValueError as error:
            raise JUnitReportError(f"{path}: invalid {counter} counter {suite.get(counter)!r}") from error

    cases = len(suite.findall("testcase"))
    if counts["tests"] == 0:
        raise JUnitReportError(f"{path}: tests=0, expected at least one test")
    if counts["tests"] != cases:
        raise JUnitReportError(f"{path}: tests={counts['tests']} disagrees with {cases} <testcase> elements")
    for counter, tag in (("failures", "failure"), ("errors", "error"), ("skipped", "skipped")):
        if counts[counter] != 0:
            raise JUnitReportError(f"{path}: {counter}={counts[counter]}, expected zero")
        if next(suite.iter(tag), None) is not None:
            raise JUnitReportError(f"{path}: unexpected <{tag}> element")
    return suite


def validate_reports(directory: Path) -> dict[Path, ElementTree.Element]:
    """Return reports in file order, raising on any invalid or missing report set."""
    paths = sorted(directory.glob("TEST-*.xml"))
    if not paths:
        raise JUnitReportError(f"{directory}: no TEST-*.xml reports")
    return {path: _read_report(path) for path in paths}
