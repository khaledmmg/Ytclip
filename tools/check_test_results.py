#!/usr/bin/env python3
"""Fails when a Gradle test run produced no results, or when a test failed.

    python3 tools/check_test_results.py app/build/test-results/testDebugUnitTest
    python3 tools/check_test_results.py app/build/test-results/testDebugUnitTest \
        --require com.khaledmmg.ytclip.engine.EngineParityTest

The unit tests live in src/test/java. When the build does not register that folder as a Kotlin source
directory there is nothing to compile, Gradle skips the test task and the build still reports success.

--require names a test class that has to be in the results with every test run: a test that is skipped
(the Rust engine was not built for this machine, so EngineParityTest had nothing to compare) would
otherwise pass unnoticed. Standard library only.
"""
# Copyright (C) 2026 khaledmmg
#
# This file is part of YtClip.
# YtClip is free software: you can redistribute it and/or modify it under the terms of the
# GNU General Public License version 3, as published by the Free Software Foundation.
# It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.

import argparse
import glob
import sys
import xml.etree.ElementTree as ET


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("folder", help="the test results folder of Gradle, e.g. app/build/test-results/testDebugUnitTest")
    ap.add_argument("--require", action="append", default=[], metavar="CLASS",
                    help="test class that must have run without a skipped test (repeatable)")
    args = ap.parse_args()

    folder = args.folder.rstrip("/")
    files = sorted(glob.glob(folder + "/*.xml"))
    cases = failures = 0
    suites = {}
    for path in files:
        root = ET.parse(path).getroot()
        cases += len(root.findall("testcase"))
        failures += int(root.get("failures", 0)) + int(root.get("errors", 0))
        skipped = max(int(root.get("skipped", 0)), len(root.findall(".//skipped")))
        suites[root.get("name", "")] = (len(root.findall("testcase")), skipped)
    print("check_test_results: %d test cases in %d classes, %d failed" % (cases, len(files), failures))
    if cases == 0:
        sys.exit("check_test_results: no test results in %s: did the tests run?" % folder)
    if failures:
        sys.exit("check_test_results: %d test(s) failed" % failures)
    for name in args.require:
        if name not in suites:
            sys.exit("check_test_results: %s did not run" % name)
        if suites[name][1]:
            sys.exit("check_test_results: %d test(s) of %s were skipped" % (suites[name][1], name))


main()
