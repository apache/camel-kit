"""Check the license and notice shipped by each packager after a reactor build."""
from pathlib import Path
import re
from zipfile import ZipFile
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]


def verify(module, license_path="META-INF/LICENSE", notice_path="META-INF/NOTICE",
           required_text=(), classifier=""):
    module = ROOT / module
    pom = ET.parse(module / "pom.xml")
    artifact = pom.findtext("{*}artifactId")
    version = pom.findtext("{*}version") or pom.findtext("{*}parent/{*}version")
    jar = module / "target" / f"{artifact}-{version}{classifier}.jar"
    with ZipFile(jar) as archive:
        license_text = archive.read(license_path).decode()
        notice = archive.read(notice_path).decode()
        project_notice = (ROOT / "NOTICE").read_text().strip()
        notice = notice.replace("\r\n", "\n")
        assert notice.startswith(project_notice) and notice.count(project_notice) == 1, f"{jar}: expected one project notice"
        if not required_text:
            assert license_text.splitlines() == (ROOT / "LICENSE").read_text().splitlines(), f"{jar}: changed project license"
            assert notice.strip() == project_notice, f"{jar}: changed project notice"
        extra_notice = module / "src/main/legal/NOTICE"
        if extra_notice.exists():
            assert extra_notice.read_text().strip() in notice, f"{jar}: missing supplemental notice"
        assert license_text.count("TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION") == 1, f"{jar}: expected one Apache license"
        for text in required_text:
            assert text in license_text, f"{jar}: missing {text}"
        if required_text:
            _, inventory = license_text.split("Bundled runtime artifacts (paths are relative to the root of this archive):\n")
            for entry in inventory.strip().split("\n\n"):
                name, *coverage = entry.splitlines()
                assert name.endswith(".jar") and coverage, f"{jar}: uncovered dependency {name}"
        for line in license_text.splitlines():
            if line.startswith("  META-INF/bundled-licenses/"):
                assert archive.getinfo(line.strip()).file_size, f"{jar}: empty {line.strip()}"
        if classifier == "-runner":
            resources = module / "src/main/resources"
            references = re.findall(r"(?<![\w/-])(?:META-INF/licenses|LICENSES)/[\w.-]+\.txt\b", license_text + notice)
            for name in set(references):
                assert archive.read(name) == (resources / name).read_bytes(), f"{jar}: changed {name}"


if __name__ == "__main__":
    for module in ("kit/camel-kit-core", "kit/camel-kit-graph", "kit/camel-kit-main",
                   "knowledge/schema", "knowledge/embedding", "knowledge/indexer", "knowledge/index"):
        verify(module)
    verify("kit/camel-kit-ship-resolver", "META-INF/LICENSE", "META-INF/NOTICE",
           ["QOS.ch", "INRIA", "Sonatype", "/licenses/extreme.indiana.edu.license.TXT"])
    verify("kit/camel-jbang-plugin-kit", "META-INF/LICENSE", "META-INF/NOTICE",
           ["Copyright TamboUI Contributors", "Copyright 2017-2026 freva", "The ANTLR Project",
            "/META-INF/FastDoubleParser-LICENSE", "/META-INF/FastDoubleParser-ThirdParty-LICENSE",
            "/META-INF/Schubfach-LICENSE"])
    verify("knowledge/mcp", "LICENSE.txt", "NOTICE.txt",
           ["Microsoft Corporation", "Azul Systems", "/ThirdPartyNotices.txt", "/META-INF/NOTICE.md",
            "META-INF/licenses/jna-libffi.txt", "META-INF/licenses/mingw-w64-runtime.txt",
            "onnx-community/granite-embedding-small-english-r2-ONNX", "Xenova/ms-marco-MiniLM-L-6-v2"], "-runner")
