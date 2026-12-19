import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verification.junit import JUnitReportError
from verification.publication import check_run, check_stage


class PublicationReportsTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def report(self, directory, suite, *cases):
        directory.mkdir(parents=True, exist_ok=True)
        path = directory / f"TEST-{suite}.xml"
        tests = "".join(f'<testcase name="{case}"/>' for case in cases)
        path.write_text(f'<testsuite name="{suite}" tests="{len(cases)}" timestamp="2026-01-02T00:00:00Z" '
                        f'failures="0" errors="0" skipped="0">'
                        f'{tests}</testsuite>', encoding="utf-8")
        return path

    def outer(self, directory, *consumers):
        for consumer in consumers:
            (directory / consumer).mkdir(parents=True, exist_ok=True)
            (directory / consumer / "build.tasks").write_text(":build\tSUCCESS\n")
        return self.report(directory / "publicationTest/xml", "PublicationTest",
                           *(f"example[{consumer}]" for consumer in consumers))

    def test_both_versions_required(self):
        self.outer(self.root / "1", "builtin", "custom", "missing-annotations")
        with self.assertRaisesRegex(JUnitReportError, "1-test/publicationTest/xml: no TEST"):
            check_run(self.root, "jvm", "1")
        self.outer(self.root / "1-test", "builtin", "custom")
        check_run(self.root, "jvm", "1")

    def test_filtered_consumer_even_with_build_logs(self):
        self.outer(self.root, "builtin", "custom")
        for missing, remaining in (("builtin", "custom"), ("custom", "builtin")):
            with self.subTest(consumer=missing):
                self.outer(self.root, remaining)
                with self.assertRaisesRegex(JUnitReportError, f"missing TestKit result for {missing}"):
                    check_stage(self.root, "jvm", "changed")

    def test_skipped_testkit_result(self):
        path = self.outer(self.root, "builtin", "custom")
        path.write_text(path.read_text().replace('skipped="0"', 'skipped="1"'))
        with self.assertRaisesRegex(JUnitReportError, "skipped=1"):
            check_stage(self.root, "jvm", "changed")

    def test_android_tasks_require_independent_fixtures(self):
        self.outer(self.root, "android")
        debug = self.root / "android/testDebugUnitTest/xml"
        release = self.root / "android/testReleaseUnitTest/xml"
        self.report(debug, "fixture.GreetingTest", "messages")
        with self.assertRaisesRegex(JUnitReportError, "fixture.BytecodeTest"):
            check_stage(self.root, "android", "changed")
        bytecode = self.report(debug, "fixture.BytecodeTest", "beforeOptimization")
        with self.assertRaisesRegex(JUnitReportError, "testReleaseUnitTest/xml: no TEST"):
            check_stage(self.root, "android", "changed")
        self.report(release, "fixture.Unrelated", "example")
        with self.assertRaisesRegex(JUnitReportError, "fixture.ApkTest"):
            check_stage(self.root, "android", "changed")
        self.report(release, "fixture.ApkTest", "packaging")
        check_stage(self.root, "android", "changed")
        bytecode.write_text(bytecode.read_text().replace("2026-01-02", "2026-01-01"))
        with self.assertRaisesRegex(JUnitReportError, "BytecodeTest.xml: stale report"):
            check_stage(self.root, "android", "changed")

    def test_each_matrix_row_has_its_own_results(self):
        for row in ("baseline", "fixed", "rebuilt"):
            path = self.root / row / "1"
            with self.assertRaisesRegex(JUnitReportError, f"{row}/1/jvm/publicationTest/xml"):
                check_run(self.root, "k2", "1")
            self.outer(path / "jvm", "builtin", "custom", "ir")
            self.report(path / "jvm/ir/test/xml", "IrTest", "example")
            self.outer(path / "android", "android")
            for suite in ("GreetingTest", "BytecodeTest"):
                self.report(path / "android/android/testDebugUnitTest/xml", f"fixture.{suite}", "example")
            self.report(path / "android/android/testReleaseUnitTest/xml", "fixture.ApkTest", "example")
        check_run(self.root, "k2", "1")
