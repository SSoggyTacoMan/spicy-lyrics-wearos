"""Print unit-test coverage per module from the JaCoCo XML reports.

Run the reports first:
    ./gradlew :core:jacocoTestReport :wearproto:jacocoTestReport :app:jacocoDebugUnitTestReport
"""

import pathlib
import sys
import xml.etree.ElementTree as ET

REPORTS = {
    ":core": "core/build/reports/jacoco/test/jacocoTestReport.xml",
    ":wearproto": "wearproto/build/reports/jacoco/test/jacocoTestReport.xml",
    ":app": "app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml",
}


def main() -> int:
    root = pathlib.Path(__file__).resolve().parents[1]
    missing = []
    for module, relpath in REPORTS.items():
        path = root / relpath
        if not path.is_file():
            missing.append(module)
            continue
        counters = {
            c.get("type"): (int(c.get("covered")), int(c.get("missed")))
            for c in ET.parse(path).getroot().findall("counter")
        }
        print(module)
        for kind in ("INSTRUCTION", "BRANCH", "LINE", "METHOD", "CLASS"):
            if kind not in counters:
                continue
            covered, missed = counters[kind]
            total = covered + missed
            pct = 100 * covered / total if total else 0.0
            print(f"  {kind:<12} {covered}/{total} = {pct:.1f}%")
    if missing:
        print(
            "Missing reports for: " + ", ".join(missing) + "\n"
            "Run ./gradlew :core:jacocoTestReport :wearproto:jacocoTestReport "
            ":app:jacocoDebugUnitTestReport first",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
