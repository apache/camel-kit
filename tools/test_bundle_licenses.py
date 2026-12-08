"""Exercise the bundle license gate with the same Maven coordinates used at package time."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]


class BundleLicensesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(temp.cleanup)
        cls.classes = Path(temp.name)
        subprocess.run(["javac", "-d", cls.classes, ROOT / "tools/BundleLicenses.java"], check=True)

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.legal = self.root / "src/main/legal"
        self.legal.mkdir(parents=True)
        (self.legal / "LICENSE").write_text("Fixture 1.0, MIT\n")

    def assemble(self, files, record="", version="1.0", group="example", declarations=""):
        jar = self.root / f"fixture-{version}.jar"
        with ZipFile(jar, "w") as archive:
            for name, contents in files.items():
                archive.writestr(name, contents)
        (self.legal / "dependencies.tsv").write_text(record)
        properties = self.root / "artifacts.properties"
        properties.write_text(f"{group}\\:fixture\\:jar={jar.as_posix()}\n")
        report = self.root / "pom-licenses.tsv"
        report.write_text(declarations)
        return subprocess.run(["java", "-cp", os.pathsep.join(map(str, [self.classes, jar])), "BundleLicenses",
                               ROOT, self.root, self.root / "output", "LICENSE", "NOTICE", "bundle", properties, report],
                              text=True, capture_output=True)

    def test_requires_a_primary_license_or_reviewed_coordinate(self):
        for files in ({}, {"NOTICE": "an attribution"}, {"ThirdPartyNotices.txt": "embedded terms"},
                      {"META-INF/FastDoubleParser-LICENSE": "embedded terms"}, {"META-INF/LICENSE": " \n\t"}):
            with self.subTest(files=files):
                result = self.assemble(files)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("example:fixture (fixture-1.0.jar) has no primary license", result.stderr)
        result = self.assemble({"META-INF/LICENSE.md": "Upstream terms"})
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_review_binds_group_version_and_shipped_terms(self):
        record = "example:fixture\t1.0\tFixture {version}, MIT"
        result = self.assemble({}, record)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Reviewed license: Fixture 1.0, MIT", (self.root / "output/LICENSE").read_text())
        for version, section in (("2.0", record), ("1.0", record.replace("MIT", "BSD"))):
            with self.subTest(version=version, record=section):
                result = self.assemble({"COPYING": "Upstream terms"}, section, version)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("expected fixture-1.0.jar and license section", result.stderr)
        result = self.assemble({}, record, group="other")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("other:fixture", result.stderr)

    def test_plain_apache_upgrade_checks_the_resolved_pom(self):
        record = "example:fixture\t*\tApache-2.0"
        apache = "example:fixture:2.0\tApache License, Version 2.0\thttps://www.apache.org/licenses/LICENSE-2.0.txt\n"
        other = "example:fixture:2.0\tMIT\thttps://opensource.org/license/mit\n"
        result = self.assemble({}, record, version="2.0", declarations=apache)
        self.assertEqual(result.returncode, 0, result.stderr)
        for report in ("", apache.replace(":2.0", ":1.0"), other, apache + other,
                       apache.replace("www.apache.org", "example.invalid")):
            with self.subTest(declarations=report):
                result = self.assemble({}, record, version="2.0", declarations=report)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("expected POM licenses", result.stderr)
        dual = record + " | MIT <https://opensource.org/license/mit>"
        result = self.assemble({}, dual, version="2.0", declarations=other + apache)
        self.assertEqual(result.returncode, 0, result.stderr)
        result = self.assemble({}, dual, version="2.0", declarations=other)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("expected POM licenses", result.stderr)
        result = self.assemble({}, version="2.0", declarations=apache)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("has no primary license", result.stderr)

    def test_reports_all_records_without_a_bundled_jar(self):
        record = "\n".join(("example:fixture\t1.0\tFixture {version}, MIT",
                            "gone:pinned\t1.0\tMissing section", "gone:plain\t*\tApache-2.0"))
        declaration = "gone:plain:1.0\tApache-2.0\thttps://www.apache.org/licenses/LICENSE-2.0\n"
        result = self.assemble({}, record, declarations=declaration)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Unused or stale license records", result.stderr)
        self.assertIn("[gone:pinned, gone:plain]", result.stderr)

    def test_inactive_os_variant_requires_matching_coordinate_version_and_terms(self):
        record = "example:native:windows\t1.0\tFixture {version}, MIT"
        profile = "@inactive-os\texample:native:windows\t1.0\n"
        files = {"LICENSE": "Upstream terms"}
        result = self.assemble(files, record, declarations=profile)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertNotIn("Reviewed license:", (self.root / "output/LICENSE").read_text())
        for row, report in ((record, ""), (record, profile.replace("windows", "linux")),
                            (record, profile.replace("1.0", "2.0")), (record.replace("MIT", "BSD"), profile)):
            with self.subTest(row=row, report=report):
                result = self.assemble(files, row, declarations=report)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("[example:native:windows]", result.stderr)

    def test_keeps_third_party_notice_from_a_nested_bundle(self):
        project = (ROOT / "NOTICE").read_text().strip()
        result = self.assemble({"LICENSE": "Upstream terms", "NOTICE": project + "\n\nA third-party notice"})
        self.assertEqual(result.returncode, 0, result.stderr)
        notice = (self.root / "output/NOTICE").read_text()
        self.assertEqual(notice.count(project), 1)
        self.assertIn("A third-party notice", notice)
