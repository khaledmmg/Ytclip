#!/usr/bin/env python3
"""Turns the reason of a failed build into GitHub Actions error annotations.

    python3 tools/ci_failure_notes.py build-tests.log [more logs...]

Every log is searched for the part that explains the failure: Gradle's "What went wrong" block, failed
tasks, compiler and lint errors, and the failed rows of the APK report (apk-report.md). At most ten
annotations are written, so the reason shows on the run page and through the API without opening the log.
The script always exits with 0: it only reports.
"""
import re
import sys
from pathlib import Path

MAX_NOTES = 10
MAX_LENGTH = 3000
MAX_ERROR_LINES = 12

TASK_FAILED = re.compile(r"^> Task .* FAILED$")
COMPILER_LINE = re.compile(r"^[ew]: ")
ERROR_LINE = re.compile(r"\b(error|Error|FAIL|FAILED):")
REPORT_ROW = re.compile(r"^\|\s*FAIL\s*\|")          # a failed row of the APK report
REPORT_SUMMARY = re.compile(r"mandatory check\(s\) failed")
SECTION_END = re.compile(r"^\s*\* (Try|Get more help|Exception is|Suppressed)")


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


def error_lines(lines):
    """The lines that name an error, without duplicates and in the order they appear."""
    out = []
    for line in lines:
        s = line.strip()
        if not s:
            continue
        if (TASK_FAILED.match(s) or COMPILER_LINE.match(s) or ERROR_LINE.search(s)
                or REPORT_ROW.match(s) or REPORT_SUMMARY.search(s) or s.startswith("FAILURE:")):
            if s not in out:
                out.append(s)
    return out


def notes_for(path):
    lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
    out = []
    block = what_went_wrong(lines)
    if block:
        out.append(("What went wrong in %s" % path.name, block))
    errors = error_lines(lines)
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
