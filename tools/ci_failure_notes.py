#!/usr/bin/env python3
"""Turns the reason of a failed build into GitHub Actions error annotations.

    python3 tools/ci_failure_notes.py build-tests.log [more logs...]

Every log is searched for the part that explains the failure: Gradle's "What went wrong" block, failed
tasks, compiler and lint errors (with the lines that say where they are), and the failed rows of the APK
report (apk-report.md). At most ten annotations are written, so the reason shows on the run page and
through the API without opening the log. The script always exits with 0: it only reports.
"""
# Copyright (C) 2026 khaledmmg
#
# This file is part of YtClip.
# YtClip is free software: you can redistribute it and/or modify it under the terms of the
# GNU General Public License version 3, as published by the Free Software Foundation.
# It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.

import re
import sys
from pathlib import Path

MAX_NOTES = 10
MAX_LENGTH = 3000
MAX_ERROR_LINES = 12
MAX_BLOCK_LINES = 6          # a compiler diagnostic: the error, its place and the line it points at

TASK_FAILED = re.compile(r"^> Task .* FAILED$")
COMPILER_LINE = re.compile(r"^[ew]: ")
ERROR_LINE = re.compile(r"\b(error|Error|FAIL|FAILED):")
DIAGNOSTIC = re.compile(r"^error(\[[A-Za-z0-9]+\])?: ")   # rustc, at the start of a line
REPORT_ROW = re.compile(r"^\|\s*FAIL\s*\|")          # a failed row of the APK report
REPORT_SUMMARY = re.compile(r"mandatory check\(s\) failed")
SECTION_END = re.compile(r"^\s*\* (Try|Get more help|Exception is|Suppressed)")
ANSI = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")           # cargo and other tools colour their output


def what_went_wrong(lines):
    """The text of Gradle's "* What went wrong:" block, or an empty string."""
    for i, line in enumerate(lines):
        if line.strip().startswith("* What went wrong"):
            block = []
            for follow in lines[i + 1:]:
                if SECTION_END.match(follow):
                    break
                block.append(follow.rstrip())
            text = "\n".join(block).strip()
            if text:
                return text
    return ""


def error_entries(lines):
    """The parts that name an error, without duplicates and in the order they appear. A compiler
    diagnostic keeps the lines under it that say where it is."""
    out = []
    i = 0
    while i < len(lines):
        s = lines[i].strip()
        if DIAGNOSTIC.match(s):
            block = [s]
            j = i + 1
            while j < len(lines) and lines[j].strip() and len(block) < MAX_BLOCK_LINES:
                block.append(lines[j].rstrip())
                j += 1
            entry = "\n".join(block)
            if entry not in out:
                out.append(entry)
            i = j
            continue
        if (TASK_FAILED.match(s) or COMPILER_LINE.match(s) or ERROR_LINE.search(s)
                or REPORT_ROW.match(s) or REPORT_SUMMARY.search(s) or s.startswith("FAILURE:")):
            if s not in out:
                out.append(s)
        i += 1
    return out


def notes_for(path):
    lines = [ANSI.sub("", line) for line in path.read_text(encoding="utf-8", errors="replace").splitlines()]
    out = []
    block = what_went_wrong(lines)
    if block:
        out.append(("What went wrong in %s" % path.name, block))
    errors = error_entries(lines)
    if errors:
        out.append(("Errors in %s" % path.name, "\n".join(errors[:MAX_ERROR_LINES])))
    return out


def main():
    notes = []
    for name in sys.argv[1:]:
        path = Path(name)
        if path.is_file():
            notes += notes_for(path)
    if not notes:
        print("ci_failure_notes: no log with a failure was given")
        return
    for title, message in notes[:MAX_NOTES]:
        # a workflow command is one line: %, CR and LF are written as escapes
        text = message[:MAX_LENGTH].replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        print("::error title=%s::%s" % (title, text))


main()
