"""Check the license and notice shipped by each packager after a reactor build."""
from pathlib import Path
from zipfile import ZipFile
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]


def verify(module, license_path, notice_path, required_text, classifier=""):
    module = ROOT / module
    pom = ET.parse(module / "pom.xml")
    artifact = pom.findtext("{*}artifactId")
    version = pom.findtext("{*}version") or pom.findtext("{*}parent/{*}version")
    jar = module / "target" / f"{artifact}-{version}{classifier}.jar"
    with ZipFile(jar) as archive:
        license_text = archive.read(license_path).decode()
        notice = archive.read(notice_path).decode()
        project_notice = (ROOT / "NOTICE").read_text().splitlines()
        assert notice.splitlines()[:len(project_notice)] == project_notice, f"{jar}: missing project notice"
        assert license_text.count("TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION") == 1, f"{jar}: expected one Apache license"
        for text in required_text:
            assert text in license_text, f"{jar}: missing {text}"
        for line in license_text.splitlines():
            if line.startswith("  META-INF/bundled-licenses/"):
                assert archive.getinfo(line.strip()).file_size, f"{jar}: empty {line.strip()}"


if __name__ == "__main__":
    verify("kit/camel-kit-core", "META-INF/LICENSE", "META-INF/NOTICE", [])
    verify("kit/camel-kit-ship-resolver", "META-INF/LICENSE", "META-INF/NOTICE",
           ["QOS.ch", "INRIA", "Sonatype", "/licenses/extreme.indiana.edu.license.TXT"])
    verify("kit/camel-jbang-plugin-kit", "META-INF/LICENSE", "META-INF/NOTICE",
           ["Copyright TamboUI Contributors", "Copyright 2017-2026 freva", "The ANTLR Project",
            "/META-INF/thirdparty-LICENSE"])
    verify("knowledge/mcp", "LICENSE.txt", "NOTICE.txt",
           ["Microsoft Corporation", "Azul Systems", "/ThirdPartyNotices.txt", "/META-INF/NOTICE.md"], "-runner")
