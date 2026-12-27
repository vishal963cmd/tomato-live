"""Generate the production method inventory from compiled classes and audit references."""

import argparse
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--classes", default="target/release-verification/classes")
    parser.add_argument("--output", default="docs/engineering-method-matrix.md")
    parser.add_argument("--reports", default="target/release-verification/surefire-reports")
    args = parser.parse_args()
    classes = Path(args.classes)
    javap = shutil.which("javap")
    if not javap or not classes.is_dir():
        raise SystemExit("Compile the project and make javap available before generating the matrix.")
    names = sorted(str(path.relative_to(classes).with_suffix("")).replace("\\", ".").replace("/", ".")
                   for path in (classes / "com" / "tomato" / "live").rglob("*.class"))
    if not names:
        raise SystemExit("No Tomato classes found.")
    result = subprocess.run([javap, "-p", "-classpath", str(classes), *names],
                            capture_output=True, text=True, check=True)
    audit = Path("docs/engineering-completion-audit.md").read_text(encoding="utf-8-sig")
    references = {}
    for line in audit.splitlines():
        match = re.match(r"\| `([^`]+)` — `([^`]+\.java)`.*\|$", line)
        if match:
            references[match.group(1)] = sorted(set(re.findall(r"\b[A-Z][A-Za-z0-9]*Test\b", line)))

    reports = {}
    for report in Path(args.reports).glob("TEST-*.xml"):
        suite = ET.parse(report).getroot()
        total = int(suite.get("tests", "0"))
        skipped = int(suite.get("skipped", "0"))
        failed = int(suite.get("failures", "0")) + int(suite.get("errors", "0"))
        reports[suite.get("name", "").rsplit(".", 1)[-1]] = (total - skipped - failed, skipped, failed)

    def evidence(tests):
        results = [reports[test] for test in tests if test in reports]
        if any(failed for _, _, failed in results):
            return "FAILED in recorded report"
        if any(passed for passed, _, _ in results):
            return "CLASS_TEST_PASSED in recorded report"
        if results and all(skipped for _, skipped, _ in results):
            return "BLOCKED in recorded report"
        return "UNTESTED in available reports"

    output = ["# Production method matrix", "",
              "Generated from compiled Java classes with `scripts/generate-method-inventory.py`. "
              "Signatures include constructors, nested types and generated record methods. "
              "Compiler-generated lambda methods are omitted. Test references are at class scope. "
              "A passing class test does not establish coverage of each method. "
              "Reports may predate the current source. Class results do not prove method coverage. "
              "The source audit records integration blockers and historical evidence.", "",
              "| Class | Method signature | Implementation | Associated tests | Recorded evidence |",
              "|---|---|---|---|---|"]
    current = None
    for line in result.stdout.splitlines():
        match = re.search(r"\b(?:class|interface|enum) ([\w.$]+)", line)
        if match and not line.startswith(" "):
            current = match.group(1)
            continue
        signature = line.strip()
        if not current or not line.startswith("  ") or "(" not in signature or not signature.endswith(";"):
            continue
        if "lambda$" in signature or "$deserializeLambda$" in signature:
            continue
        top = current.rsplit(".", 1)[-1].split("$", 1)[0]
        tests = references.get(top, [])
        state = "CONTRACT" if " abstract " in f" {signature} " else "IMPLEMENTED"
        safe = signature.replace("|", "\\|").replace("`", "\\`")
        output.append(f"| `{current}` | `{safe}` | {state} | "
                      + (", ".join(f"`{test}`" for test in tests) if tests else "No direct reference")
                      + f" | {evidence(tests)} |")
    Path(args.output).write_text("\n".join(output) + "\n", encoding="utf-8")
    print(f"Wrote {sum(line.startswith('| `') for line in output)} method rows to {args.output}")


if __name__ == "__main__":
    main()
