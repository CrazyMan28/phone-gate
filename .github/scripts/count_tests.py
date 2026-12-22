"""Print how many tests ran. Fails if none did, so a green check always means something."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ran = skipped = bad = 0
for path in sorted(Path(sys.argv[1]).rglob("TEST-*.xml")):
    root = ET.parse(path).getroot()
    for suite in root.iter("testsuite"):
        cases = suite.findall("testcase")
        for case in cases:
            is_skipped = case.find("skipped") is not None
            is_bad = case.find("failure") is not None or case.find("error") is not None
            skipped += is_skipped
            bad += is_bad
            ran += not is_skipped
            print(("SKIP " if is_skipped else "FAIL " if is_bad else "ok   ") + f"{case.get('classname')}: {case.get('name')}")
print(f"TOTAL ran={ran} skipped={skipped} failed={bad}")
sys.exit(1 if ran == 0 or bad else 0)
