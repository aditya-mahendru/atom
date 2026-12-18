#!/usr/bin/env python3
"""Convert a JaCoCo XML coverage report to Cobertura XML, for GitLab's MR coverage view.

SonarQube reads the JaCoCo XML directly (sonar.coverage.jacoco.xmlReportPaths); this
conversion is only for GitLab's own `coverage_report` artifact, which must be Cobertura.
JaCoCo gives covered/missed instruction counts per line, not hit counts, so each line's
`hits` is 1 if any instruction on it was covered, else 0 - the usual approximation.
"""
import sys
import xml.etree.ElementTree as ET


def convert(jacoco_path: str, source_root: str) -> ET.Element:
    report = ET.parse(jacoco_path).getroot()

    coverage = ET.Element("coverage")
    sources = ET.SubElement(coverage, "sources")
    ET.SubElement(sources, "source").text = source_root
    packages_el = ET.SubElement(coverage, "packages")

    total_lines = total_covered = 0
    for package in report.findall("package"):
        package_el = ET.SubElement(packages_el, "package", name=package.get("name").replace("/", "."))
        classes_el = ET.SubElement(package_el, "classes")
        pkg_lines = pkg_covered = 0

        for sourcefile in package.findall("sourcefile"):
            filename = f"{package.get('name')}/{sourcefile.get('name')}"
            class_el = ET.SubElement(
                classes_el, "class",
                name=sourcefile.get("name").rsplit(".", 1)[0],
                filename=filename,
            )
            lines_el = ET.SubElement(class_el, "lines")
            file_lines = file_covered = 0
            for line in sourcefile.findall("line"):
                hits = 1 if int(line.get("ci", "0")) > 0 else 0
                ET.SubElement(lines_el, "line", number=line.get("nr"), hits=str(hits))
                file_lines += 1
                file_covered += hits
            class_el.set("line-rate", f"{(file_covered / file_lines) if file_lines else 0:.4f}")
            class_el.set("branch-rate", "0")
            pkg_lines += file_lines
            pkg_covered += file_covered

        package_el.set("line-rate", f"{(pkg_covered / pkg_lines) if pkg_lines else 0:.4f}")
        package_el.set("branch-rate", "0")
        total_lines += pkg_lines
        total_covered += pkg_covered

    coverage.set("line-rate", f"{(total_covered / total_lines) if total_lines else 0:.4f}")
    coverage.set("branch-rate", "0")
    return coverage


if __name__ == "__main__":
    jacoco_path, source_root, out_path = sys.argv[1], sys.argv[2], sys.argv[3]
    ET.ElementTree(convert(jacoco_path, source_root)).write(out_path, encoding="utf-8", xml_declaration=True)
