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


def check_pack_selection(consumer, plugin, fixture):
    # A third pack excludes Mule. The stock verifier must detect the loss even as the pack list grows.
    descriptor = Path("META-INF/camel-kit/packs/no-mule/pack.yaml")
    pack = consumer / descriptor
    pack.parent.mkdir(parents=True)
    pack.write_text("id: no-mule\nschema: 1\nrequires: [core]\nexclude: [provider/mule, provider/mule-xml]\n")
    catalog = consumer / "selected.zip"
    subprocess.run(["java", "-cp", os.pathsep.join(map(str, [consumer, plugin])),
                    "org.apache.camel.kit.workflow.SkillPackCompiler", catalog, "no-mule"], check=True)
    candidate = consumer / "three-packs.jar"
    default = "META-INF/camel-kit/default-catalog.zip"
    selection = "META-INF/camel-kit/selected-packs.txt"
    with ZipFile(plugin) as original, ZipFile(candidate, "w") as altered:
        for entry in original.infolist():
            if entry.filename not in (default, selection, "META-INF/camel-kit/catalog.zip", descriptor.as_posix()):
                altered.writestr(entry, original.read(entry))
        altered.write(catalog, default)
        altered.write(pack, descriptor.as_posix())
    verify = ["-cp", candidate, consumer / "VerifyPlugin.java", fixture, catalog]
    missing = subprocess.run(["java", *verify], text=True, capture_output=True)
    if missing.returncode == 0 or "Required migration parser provider/mule-xml is unavailable" not in missing.stderr:
        raise AssertionError(f"Stock build accepted an absent Mule parser or failed unexpectedly: {missing.stderr}")
    with ZipFile(candidate, "a") as altered:
        altered.writestr(selection, "no-mule")
    subprocess.run(["java", *verify], check=True)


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
        fixture = ROOT / "kit/camel-kit-graph/src/test/resources/testdata/mule4"
        subprocess.run(["java", "-cp", jars[0], consumer / "VerifyPlugin.java", fixture], cwd=consumer, check=True)
        check_pack_selection(consumer, jars[0], fixture)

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
