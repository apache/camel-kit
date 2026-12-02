# Independent Camel Kit releases

The repository contains three Maven release targets and a separate index-data release.
Run all commands below from the repository root with `./mvnw`.

| Target | POM | Tag | Scope |
|---|---|---|---|
| Shared parent | `pom.xml` | `camel-kit-parent-X.Y.Z` | Parent POM only (`-N`) |
| Kit | `kit/pom.xml` | `camel-kit-X.Y.Z` | Kit and its five modules |
| Knowledge | `knowledge/pom.xml` | `camel-kit-knowledge-X.Y.Z` | Knowledge code; excludes index data |
| Index | `knowledge/index/src/main/resources/` | `knowledge-index-v2-YYYY.MM.DD-HHMMSS` | Validated ZIP and manifest |

Versions and release schedules are independent. A product release must reference an
already published, released `org.apache.camel:camel-kit-parent` version. A parent
release does not change either product version. A Knowledge release does not update
Kit's server pin automatically.

## Prepare a Maven release

Use JDK 21 or later for every release target; the release and snapshot workflows use JDK 21.
Kit release validation rejects snapshot, timestamped snapshot, and prerelease Camel CLI host pins.
Set `camel.cli.version` in `distribution.properties` to a tested released Aesh-based Camel host
(4.24.0 or later), synchronize the Maven mirror, and run the hosted compatibility suite before staging.
Development builds may use snapshot versions of the host and the Camel MCP runner. Before staging Kit, set
`camel.mcp.version` to the tested release in Maven Central and update `camel-mcp-version` in `docs/antora.yml`.
Repeat the catalog checks for all shipped runtime profiles and the documented Red Hat example. Record the tested
runner and results in `docs/modules/ROOT/pages/mcp.adoc` and update the unreleased entry in `CHANGELOG.md`.
Generated integration pins are independent.

Build the full reactor and run `python3 tools/verify_bundle_licenses.py`. Inspect the candidate
JARs against the runtime dependencies and license records in each bundle's
`src/main/legal/dependencies.tsv`. The plugin and Ship Resolver ship their generated
license and notice under `META-INF/`. The Knowledge runner ships `LICENSE.txt` and
`NOTICE.txt` at its root. The contributor guide describes how to update the inputs
to `tools/BundleLicenses.java` when a dependency or bundled model changes. Plain Apache-2.0
records check the resolved version's effective POM declarations. Supplemental terms require
the exact version reviewed.

For a Knowledge release, include the Windows native libraries and their linkage in the
Camel PMC's review of the release candidate. DJL Tokenizers loads `libwinpthread-1.dll`,
`libgcc_s_seh-1.dll` and `libstdc++-6.dll` alongside `tokenizers.dll`. The C++ runtime
imports both other DLLs, and the GCC runtime imports winpthreads. The PE import table
of `tokenizers.dll` lists the Microsoft runtime. DJL explicitly loads the MinGW DLLs.
The runner reproduces
the GCC Runtime Library Exception, GPLv3 and MinGW-w64 runtime notices. Record the
PMC's determination about the combination in the release vote. If the ASF product
modules and the GCC runtime are not combined, the PMC should seek further guidance
from ASF Legal Affairs before distribution.
[ASF GCC Runtime Library Exception policy](https://www.apache.org/legal/resolved.html#gcc-exception)
and [DJL's Windows loader](https://github.com/deepjavalibrary/djl/blob/v0.40.0/extensions/tokenizers/src/main/java/ai/djl/huggingface/tokenizers/jni/LibUtils.java).

For Kit, install the candidate and run `python3 tools/verify_installed_plugin.py`. This resolves the published
POM shape in an independent Maven project and checks the duplicate-pack diagnostic. Repeat the packaged migration
and MCP checks with the candidate GAV on both Camel hosts when a module version changes:

```bash
python3 tools/verify_camel_launcher.py --jbang-host /path/to/jbang-backed/camel \
  --plugin "org.apache.camel:camel-jbang-plugin-kit:$KIT_VERSION" --work-dir "$TMPDIR/kit-jbang" \
  --maven-repository "$HOME/.m2/repository"
# In a shell with a full JDK and no jbang on PATH:
python3 tools/verify_camel_launcher.py --launcher /path/to/Camel/bin/camel.sh \
  --plugin "org.apache.camel:camel-jbang-plugin-kit:$KIT_VERSION" --work-dir "$TMPDIR/kit-launcher" \
  --maven-repository "$HOME/.m2/repository"
```

Set `KIT_VERSION` to the candidate version and choose two new working directories under a writable `TMPDIR`.
The launcher primes the selected Knowledge runner online. To use local data, pass `--knowledge-index` with
a v1 directory for the released 0.0.2 runner. Lucene 10 runners accept v1 and v2.

1. Start from reviewed source on a release branch. Change only the selected product
   POM version and its child parent versions (or only the root version for a parent
   release). Set its SCM tag. Keep the other product's version unchanged.
2. For a product release, set its shared parent to the intended released version.
   Confirm that this parent resolves from the public repository with an empty local
   Maven repository. Do not rely on a locally installed snapshot parent.
3. For Kit, choose the tested Knowledge runner explicitly using
   `knowledge.mcp.group-id` and `knowledge.mcp.version` in `distribution.properties`.
   Version 0.0.2 remains under `io.github.luigidemasi`; migrated Knowledge builds use
   `org.apache.camel`. Verify the exact runner before changing these pins.
   Synchronize distribution mirrors with `python3 tools/sync_distribution_mirrors.py`
   and launcher fallback versions with
   `./mvnw -B -f kit/pom.xml -N antrun:run@sync-jbang-launcher-versions`.
4. Update the product README/changelog and shared Antora docs. Run
   `./mvnw -B -Psourcecheck validate`, then
   `./mvnw -B -Plinux-ship-certification -Deval.requireVectors=true clean install`
   on Linux. The Knowledge quality gate must have a working vector leg.
5. Validate the selected target, for example
   `python3 tools/release_target.py kit --tag camel-kit-X.Y.Z`.
   Review and sign the source commit and tag; record its full SHA.
6. Dispatch **Stage Maven Release** with the target, exact tag, and expected SHA.
   It tests and signs only the selected reactor and uploads a validated Central
   staging deployment. `autoPublish` is disabled. No product release command should
   deploy the entire root reactor.
7. Prepare the source release candidate, signatures, checksums, verification and PMC
   vote following the [Camel release guide](https://camel.apache.org/manual/release-guide.html)
   and [ASF release policy](https://www.apache.org/legal/release-policy.html).
   The staging workflow is an artifact-building aid, not a complete ASF release
   process. Promote artifacts and publish release announcements only after approval.
8. Advance only the released target to its next snapshot and restore its SCM tag to
   `HEAD`. For Kit, synchronize launcher fallback versions again. Verify clean-cache
   installation of the released CLI/plugin or standalone Knowledge runner.

Before the nightly and manual Kit snapshot deployments, `python3 tools/check_camel_mcp_runner.py` resolves the
pinned runner with an empty Maven repository. When the pin is a snapshot and its release JAR appears on Maven
Central, the check stops deployment and identifies the version to verify and select.

The nightly snapshot workflow builds the root reactor. Manual snapshot dispatch can
select just the parent, Kit, or Knowledge. Independent product builds require their
chosen shared parent to be available locally or in the configured Maven repository.

## Publish index data

Index production is maintainer-triggered and independent of server releases.

1. On a branch, run
   `./mvnw -B -pl knowledge/index -am -Prebuild-index install`.
   This updates the committed index and manifest skeleton; a normal build never
   regenerates the corpus.
2. Inspect the generated changes, run
   `./mvnw -B -pl knowledge/mcp -am -Deval.requireVectors=true -Deval.requireIndexMajor=10 test`, and submit the
   signed index update for review.
3. After merge, dispatch **Index Release** from `main` with the reviewed full SHA.
   It packages the unchanged, tested index with a SHA-256 manifest under a unique
   `knowledge-index-v2-...` tag. It does not mark data as the repository's latest
   product release and does not overwrite previous assets.

The first v2 release requires a reviewed rebuild with the Lucene 10 indexer. The release
gate checks the on-disk Lucene major as well as manifest `formatVersion: 2`. Release
the compatible Knowledge server before publishing the first v2 index. Keep v1 tags
and assets available for Lucene 9 clients. Both channels use
`granite-embedding-small-english-r2-q8` with 384 dimensions. See the
[Knowledge README](../knowledge/README.md#index-distribution) for discovery, pinning,
cache fallback and legacy manifest overrides.

## Migration and Git history

Knowledge was imported as a subtree merge without rewriting its original commits.
The subsequent layout and namespace changes are separate from that import. Preserve
the merge ancestry when landing this migration: squash merging or rebasing the
import would discard the original commit identities. Historical Knowledge tags
retain their original names and targets; transfer them only after checking for
collisions. Existing release assets remain at their original repository URLs.

The migration changes Java packages to `org.apache.camel.kit` and Knowledge Maven
coordinates to `org.apache.camel`. Java consumers must update imports and Maven
dependencies; MCP clients continue to use the same protocol and tool names. Keep
legacy artifacts and download locations available for existing installations. New
index discovery becomes usable once the first compatible index release is published
in `apache/camel-kit`; until then, use an explicit legacy manifest URL or local index.
