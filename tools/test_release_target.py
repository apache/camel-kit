import io
import os
import shutil
import subprocess
import tarfile
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

from release_target import validate


class ReleaseTargetTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / "distribution.properties").write_text("camel.cli.version=4.24.0\ncamel.mcp.version=4.22.3\n")
        self.pom("pom.xml", "camel-kit-parent", "1.0.0", modules=["kit", "knowledge"])
        self.pom("kit/pom.xml", "camel-kit", "0.4.2", "camel-kit-parent", "1.0.0", ["core"])
        self.pom("kit/core/pom.xml", "camel-kit-core", None, "camel-kit", "0.4.2")
        self.pom("knowledge/pom.xml", "camel-kit-knowledge", "0.0.3-SNAPSHOT", "camel-kit-parent", "1.0.0", ["mcp"])
        self.pom("knowledge/mcp/pom.xml", "camel-kit-knowledge-mcp", None, "camel-kit-knowledge", "0.0.3-SNAPSHOT")

    def pom(self, path, artifact, version, parent=None, parent_version=None, modules=()):
        content = '<project xmlns="http://maven.apache.org/POM/4.0.0">'
        if parent:
            content += f"<parent><groupId>org.apache.camel</groupId><artifactId>{parent}</artifactId><version>{parent_version}</version></parent>"
        content += f"<artifactId>{artifact}</artifactId>"
        if version:
            content += f"<version>{version}</version>"
            content += f"<scm><tag>{artifact}-{version}</tag></scm>"
        if artifact == "camel-kit":
            content += "<properties><camel.cli.version>4.24.0</camel.cli.version></properties>"
        content += "<modules>" + "".join(f"<module>{m}</module>" for m in modules) + "</modules></project>"
        destination = self.root / path
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_text(content)

    def test_kit_release_ignores_knowledge_snapshot(self):
        self.assertEqual(("0.4.2", ["-f", "kit/pom.xml"]), validate(self.root, "kit", "camel-kit-0.4.2-rc1"))

    def test_parent_cannot_recurse_into_products(self):
        self.assertEqual(("1.0.0", ["-N"]), validate(self.root, "parent", "camel-kit-parent-1.0.0-rc1"))

    def test_kit_release_requires_a_released_camel_host(self):
        for version in ["4.24.0-SNAPSHOT", "4.24.0-20261117.143648-37", "4.24.0-RC1", ""]:
            with self.subTest(version=version):
                (self.root / "distribution.properties").write_text(f"camel.cli.version={version}\n")
                with self.assertRaisesRegex(ValueError, "released Camel CLI host"):
                    validate(self.root, "kit", "camel-kit-0.4.2-rc1")

    def test_kit_release_requires_a_release_version_for_the_mcp_runner(self):
        for version in ("", "4.22.3-SNAPSHOT", "4.22.3-20261125.143528-32", "4.22.3-RC1"):
            with self.subTest(version=version):
                (self.root / "distribution.properties").write_text(
                    f"camel.cli.version=4.24.0\ncamel.mcp.version={version}\n")
                with self.assertRaisesRegex(ValueError, "released Camel MCP runner"):
                    validate(self.root, "kit", "camel-kit-0.4.2-rc1")

    def test_snapshot_pins_are_allowed_for_development_and_other_products(self):
        (self.root / "distribution.properties").write_text(
            "camel.cli.version=4.24.0-SNAPSHOT\ncamel.mcp.version=4.22.3-SNAPSHOT\n")
        self.pom("kit/pom.xml", "camel-kit", "0.4.2-SNAPSHOT", "camel-kit-parent", "1.0.0", ["core"])
        self.pom("kit/core/pom.xml", "camel-kit-core", None, "camel-kit", "0.4.2-SNAPSHOT")
        self.assertEqual("0.4.2-SNAPSHOT", validate(self.root, "kit", snapshot=True)[0])
        self.assertEqual("1.0.0", validate(self.root, "parent")[0])
        self.assertEqual("0.0.3-SNAPSHOT", validate(self.root, "knowledge", snapshot=True)[0])

    def test_kit_release_rejects_an_older_picocli_host(self):
        (self.root / "distribution.properties").write_text("camel.cli.version=4.22.1\n")
        pom = self.root / "kit/pom.xml"
        pom.write_text(pom.read_text().replace("4.24.0", "4.22.1"))
        with self.assertRaisesRegex(ValueError, "released Camel CLI host"):
            validate(self.root, "kit")

    def test_kit_release_rejects_a_stale_host_mirror(self):
        pom = self.root / "kit/pom.xml"
        pom.write_text(pom.read_text().replace("4.24.0", "4.24.0-SNAPSHOT"))
        with self.assertRaisesRegex(ValueError, "Synchronize the Camel CLI host"):
            validate(self.root, "kit")

    def test_knowledge_snapshot_has_its_own_scope(self):
        self.assertEqual(("0.0.3-SNAPSHOT", ["-f", "knowledge/pom.xml"]), validate(self.root, "knowledge", snapshot=True))
        with self.assertRaises(ValueError):
            validate(self.root, "knowledge")

    def test_product_requires_released_parent(self):
        self.pom("kit/pom.xml", "camel-kit", "0.4.2", "camel-kit-parent", "1.0.0-SNAPSHOT", ["core"])
        with self.assertRaisesRegex(ValueError, "released shared parent"):
            validate(self.root, "kit")

    def test_mismatched_module_is_rejected(self):
        self.pom("kit/core/pom.xml", "camel-kit-core", None, "camel-kit", "0.4.1")
        with self.assertRaisesRegex(ValueError, "versions must match"):
            validate(self.root, "kit")

    def test_wrong_product_tag_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "Tag must be"):
            validate(self.root, "kit", "camel-kit-knowledge-0.4.2-rc1")

    def test_staging_requires_a_numbered_candidate(self):
        for suffix in ("", "-rc", "-rc0", "-rc01", "-rc1-extra"):
            with self.subTest(suffix=suffix), self.assertRaisesRegex(ValueError, "Tag must be"):
                validate(self.root, "kit", "camel-kit-0.4.2" + suffix)
        self.assertEqual("0.4.2", validate(self.root, "kit", "camel-kit-0.4.2-rc12")[0])

    def test_scm_tag_must_identify_the_selected_release(self):
        path = self.root / "kit/pom.xml"
        path.write_text(path.read_text().replace("<tag>camel-kit-0.4.2</tag>", "<tag>HEAD</tag>"))
        with self.assertRaisesRegex(ValueError, "SCM tag must match"):
            validate(self.root, "kit", "camel-kit-0.4.2-rc1")

    def test_source_archive_contains_the_selected_product_at_the_tag(self):
        repository = Path(__file__).resolve().parent.parent
        for path in ("LICENSE", "NOTICE", "README.md", "CONTRIBUTING.md", "CHANGELOG.md", "docs/releasing.md",
                     ".mvn/wrapper/maven-wrapper.properties", "mvnw", "mvnw.cmd", "camel-kit-formatter-config.xml",
                     ".github/workflows/release.sh", "tools/release_target.py", "tools/sync_distribution_mirrors.py"):
            (self.root / path).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(repository / path, self.root / path)
        (self.root / "jbang-catalog.json").write_text("{}")
        self.pom("knowledge/pom.xml", "camel-kit-knowledge", "0.0.3", "camel-kit-parent", "1.0.0", ["mcp"])
        self.pom("knowledge/mcp/pom.xml", "camel-kit-knowledge-mcp", None, "camel-kit-knowledge", "0.0.3")

        def git(*args):
            subprocess.run(["git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                            "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false", *args],
                           cwd=self.root, check=True, capture_output=True)

        git("init")
        git("add", ".")
        git("commit", "-m", "Candidate fixture")
        for target, final_tag in (("parent", "camel-kit-parent-1.0.0"), ("kit", "camel-kit-0.4.2"),
                                  ("knowledge", "camel-kit-knowledge-0.0.3")):
            with self.subTest(target=target):
                tag = final_tag + "-rc1"
                git("tag", tag)
                (self.root / "NOTICE").write_text("uncommitted change")
                result = subprocess.check_output([repository / "tools/release_source.sh", target, tag], cwd=self.root)
                prefix = "apache-" + final_tag + "-src/"
                with tarfile.open(fileobj=io.BytesIO(result), mode="r:gz") as archive:
                    names = archive.getnames()
                    self.assertEqual((repository / "NOTICE").read_bytes(), archive.extractfile(prefix + "NOTICE").read())
                    self.assertIn(prefix + "LICENSE", names)
                    self.assertTrue(archive.getmember(prefix + "mvnw").mode & 0o100)
                    self.assertEqual(target == "kit", prefix + "kit/core/pom.xml" in names)
                    self.assertEqual(target == "knowledge", prefix + "knowledge/mcp/pom.xml" in names)
                    self.assertEqual(target == "kit", prefix + "jbang-catalog.json" in names)
        git("add", "NOTICE")
        git("commit", "-m", "Move HEAD beyond candidate")
        result = subprocess.run([repository / "tools/release_source.sh", "kit", "camel-kit-0.4.2-rc1"],
                                cwd=self.root, capture_output=True)
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(b"", result.stdout)

    def test_central_release_stops_at_validation(self):
        pom = ET.parse(Path(__file__).resolve().parents[1] / "pom.xml")
        release = pom.find(".//{*}profile[{*}id='release']")
        plugin = release.find(".//{*}plugin[{*}artifactId='central-publishing-maven-plugin']/{*}configuration")
        self.assertEqual("false", plugin.findtext("{*}autoPublish"))
        self.assertEqual("validated", plugin.findtext("{*}waitUntil"))

    def test_release_script_invokes_only_the_selected_reactor(self):
        repository = Path(__file__).resolve().parent.parent
        (self.root / "tools").mkdir()
        shutil.copy(repository / "tools/release_target.py", self.root / "tools/release_target.py")
        shutil.copy(repository / "tools/sync_distribution_mirrors.py", self.root / "tools/sync_distribution_mirrors.py")
        wrapper = self.root / "mvnw"
        wrapper.write_text('#!/usr/bin/env bash\nprintf "%s\\n" "$@"\n')
        wrapper.chmod(0o755)
        self.pom("knowledge/pom.xml", "camel-kit-knowledge", "0.0.3", "camel-kit-parent", "1.0.0", ["mcp"])
        self.pom("knowledge/mcp/pom.xml", "camel-kit-knowledge-mcp", None, "camel-kit-knowledge", "0.0.3")
        for target, tag, scope in [
            ("parent", "camel-kit-parent-1.0.0-rc1", ["-N"]),
            ("kit", "camel-kit-0.4.2-rc1", ["-f", "kit/pom.xml"]),
            ("knowledge", "camel-kit-knowledge-0.0.3-rc1", ["-f", "knowledge/pom.xml"]),
        ]:
            with self.subTest(target=target):
                result = subprocess.run(["bash", str(repository / ".github/workflows/release.sh")],
                                        cwd=self.root, capture_output=True, text=True, check=True,
                                        env={**os.environ, "RELEASE_TARGET": target, "RELEASE_TAG": tag,
                                             "GPG_ID": "test-key"})
                arguments = result.stdout.splitlines()
                self.assertEqual(scope, arguments[1:1 + len(scope)])
                self.assertNotIn("-am", arguments)
                self.assertEqual(["clean", "deploy"], arguments[-2:])


if __name__ == "__main__":
    unittest.main()
