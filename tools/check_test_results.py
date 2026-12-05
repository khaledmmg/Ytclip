#!/usr/bin/env python3
"""Fails when a Gradle test run produced no results, or when a test failed.

    python3 tools/check_test_results.py app/build/test-results/testDebugUnitTest

The unit tests live in src/test/java. When the build does not register that folder as a Kotlin source
directory there is nothing to compile, Gradle skips the test task and the build still reports success.
Standard library only.
"""
import glob
import sys
import xml.etree.ElementTree as ET


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    folder = sys.argv[1].rstrip("/")
    files = sorted(glob.glob(folder + "/*.xml"))
    cases = failures = 0
    for path in files:
        root = ET.parse(path).getroot()
        cases += len(root.findall("testcase"))
        failures += int(root.get("failures", 0)) + int(root.get("errors", 0))
    print("check_test_results: %d test cases in %d classes, %d failed" % (cases, len(files), failures))
    if cases == 0:
        sys.exit("check_test_results: no test results in %s: did the tests run?" % folder)
    if failures:
        sys.exit("check_test_results: %d test(s) failed" % failures)


main()
