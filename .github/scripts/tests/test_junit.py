import re
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verification.junit import JUnitReportError, validate_reports


class JUnitReportsTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.directory = Path(scratch.name)

    def report(self, name="TEST-example.xml", content='<testcase name="example"/>', **counters):
        values = dict(tests="1", failures="0", errors="0", skipped="0")
        values.update(counters)
        attributes = " ".join(f'{key}="{value}"' for key, value in values.items() if value is not None)
        path = self.directory / name
        path.write_text(f"<testsuite {attributes}>{content}</testsuite>", encoding="utf-8")
        return path

    def assert_rejected(self, path, reason):
        with self.assertRaisesRegex(JUnitReportError, rf"{re.escape(str(path))}: .*{re.escape(reason)}"):
            validate_reports(self.directory)

    def test_one_report(self):
        path = self.report(content='<testcase name="example"/><system-out>output</system-out>')
        reports = validate_reports(self.directory)
        self.assertEqual(list(reports), [path])
        self.assertEqual(reports[path].findtext("system-out"), "output")

    def test_multiple_reports(self):
        first = self.report("TEST-first.xml")
        second = self.report("TEST-second.xml")
        (self.directory / "metadata.xml").write_text("ignored", encoding="utf-8")
        self.assertEqual(list(validate_reports(self.directory)), [first, second])
        self.report(second.name, failures="1")
        self.assert_rejected(second, "failures=1")

    def test_absent_reports(self):
        self.assert_rejected(self.directory, "no TEST-*.xml reports")

    def test_empty_suite(self):
        self.assert_rejected(self.report(content="", tests="0"), "tests=0")

    def test_malformed_xml(self):
        path = self.directory / "TEST-broken.xml"
        path.write_text("<testsuite><testcase></testsuite>", encoding="utf-8")
        self.assert_rejected(path, "cannot read JUnit XML")

    def test_wrong_root(self):
        path = self.directory / "TEST-broken.xml"
        path.write_text("<testcase/>", encoding="utf-8")
        self.assert_rejected(path, "expected <testsuite>")

    def test_invalid_counters(self):
        for counter in ("tests", "failures", "errors", "skipped"):
            for value in (None, "", "-1", "1.5", "NaN"):
                with self.subTest(counter=counter, value=value):
                    self.assert_rejected(self.report(**{counter: value}), f"invalid {counter} counter")

    def test_tests_count_differs_from_cases(self):
        self.assert_rejected(self.report(tests="2"), "tests=2 disagrees with 1 <testcase>")

    def test_tests_zero_with_case(self):
        self.assert_rejected(self.report(tests="0"), "tests=0")

    def test_nonzero_outcome_counters_without_elements(self):
        for counter in ("skipped", "failures", "errors"):
            with self.subTest(counter=counter):
                self.assert_rejected(self.report(**{counter: "1"}), f"{counter}=1")

    def test_outcome_elements_with_zero_counters(self):
        for tag in ("skipped", "failure", "error"):
            with self.subTest(tag=tag):
                path = self.report(content=f'<testcase name="example"><{tag}/></testcase>')
                self.assert_rejected(path, f"unexpected <{tag}> element")
