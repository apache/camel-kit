"""Resolve the installed Kit plugin like a downstream Maven consumer and check its packaging contract."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
PLUGIN = ROOT / "kit/camel-jbang-plugin-kit"


def main():
    version = ET.parse(ROOT / "kit/pom.xml").findtext("{*}version")
    with tempfile.TemporaryDirectory() as work:
        consumer = Path(work) / "consumer"
        shutil.copytree(PLUGIN / "src/it/consumer", consumer)
        classpath = consumer / "runtime.txt"
        wrapper = ROOT / ("mvnw.cmd" if os.name == "nt" else "mvnw")
        subprocess.run([wrapper, "-B", "-f", consumer / "pom.xml", f"-Dkit.version={version}",
                        "dependency:build-classpath", "-DincludeScope=runtime", f"-Dmdep.outputFile={classpath}"],
                       cwd=consumer, check=True)
        jars = [Path(p) for p in classpath.read_text().strip().split(os.pathsep)]
        if len(jars) != 1 or jars[0].name != f"camel-jbang-plugin-kit-{version}.jar":
            raise AssertionError(f"Expected one installed plugin JAR, resolved {jars}")
        subprocess.run(["java", "-cp", jars[0], consumer / "VerifyPlugin.java",
                        ROOT / "kit/camel-kit-graph/src/test/resources/testdata/mule4"], cwd=consumer, check=True)

        # A second module can bring an identical resource after the catalog has already been compiled.
        duplicate = "META-INF/camel-kit/packs/core/pack.yaml"
        other = consumer / "second-pack.jar"
        with ZipFile(jars[0]) as plugin, ZipFile(other, "w") as second:
            second.writestr(duplicate, plugin.read(duplicate))
        result = subprocess.run(["java", "-cp", os.pathsep.join(map(str, [jars[0], other])),
                                 PLUGIN / "src/build-tools/CheckPackOrigins.java", consumer / "selected.zip"], capture_output=True, text=True)
        if result.returncode == 0 or f"Duplicate {duplicate}" not in result.stderr or str(other) not in result.stderr:
            raise AssertionError(f"Expected both origins in the duplicate resource diagnostic: {result.stderr}")


if __name__ == "__main__":
    main()
