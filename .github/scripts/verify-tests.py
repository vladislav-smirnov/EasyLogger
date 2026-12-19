"""Validate every JUnit XML report in each supplied Gradle task directory."""
import argparse
from pathlib import Path

from verification.junit import JUnitReportError, validate_reports


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directories", nargs="+", type=Path)
    for directory in parser.parse_args().directories:
        try:
            reports = validate_reports(directory)
        except JUnitReportError as error:
            raise SystemExit(str(error)) from error
        for path, suite in reports.items():
            print(f"{path}: {suite.get('tests')} passed")


if __name__ == "__main__":
    main()
